package ua.rytm.app.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Where edits wait until the server has them; survives a restart. */
interface FinanceOutboxStorage {
    fun load(): Map<String, String>
    fun put(key: String, value: String?)
}

class PrefsOutboxStorage(context: android.content.Context) : FinanceOutboxStorage {
    private val prefs = context.getSharedPreferences("rytm_finance_outbox", android.content.Context.MODE_PRIVATE)
    override fun load(): Map<String, String> = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    override fun put(key: String, value: String?) { prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() }
}

class MemoryOutboxStorage : FinanceOutboxStorage {
    private val map = HashMap<String, String>()
    override fun load(): Map<String, String> = map
    override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
}

/**
 * The list and map fields of the `finance` doc: wallets, limits, categories
 * with subcategories and icons, recurring, goals, tags, rules.
 *
 * They used to be written whole, and a write queued offline replaced whatever
 * another device had changed in the meantime (audit 2026-12-22, SYN-6). Here an
 * edit is kept as a step «from this value to that one» and applied to the
 * server's current value in a transaction ([ThreeWayMerge]). The stored format
 * is the same as before. Until the server answers, [read] shows the steps on
 * top of the doc, so a sync never takes an unsent edit back.
 *
 * Every caller holds [LocalWriteLock]: what [save] compares with is what the
 * last sync put into Room ([synced]).
 */
class FinanceDoc(
    private val firestore: FirebaseFirestore,
    private val storage: FinanceOutboxStorage,
    private val scope: CoroutineScope,
    /** The signed-in account: another account's unsent edits wait for it to come back. */
    private val account: () -> String?,
    /** The server refused an edit (it is dropped): what the screen shows is not what is saved. */
    private val onRejected: (uid: String, profileId: String) -> Unit = { _, _ -> },
) {
    private class Step(val id: String, val field: String, val base: Any?, val mine: Any?)

    /** The doc as this device should see it. */
    class View(private val value: (String) -> Any?) {
        operator fun get(field: String): Any? = value(field)
    }

    private val steps = HashMap<String, List<Step>>()
    private val baseline = HashMap<String, Any?>()
    private val inFlight = HashSet<String>()
    private val direct = java.util.concurrent.Executor { it.run() }
    private var retry: Job? = null
    private var retryMs = RETRY_MS

    init {
        storage.load().forEach { (key, json) -> runCatching { decode(json) }.onSuccess { if (it.isNotEmpty()) steps[key] = it } }
    }

    private fun key(uid: String, profileId: String) = "${account() ?: uid}|$uid|$profileId"
    private fun ref(uid: String, profileId: String) =
        firestore.collection("users").document(uid).collection("max_tracker").document(profileDocName("finance", profileId))
    fun transactions(uid: String, profileId: String) = ref(uid, profileId).collection("transactions")

    suspend fun read(uid: String, profileId: String): View {
        // Taken before the doc: a step sent while it loads may be missing from
        // it, and applying one twice changes nothing.
        val waiting = synchronized(this) { steps[key(uid, profileId)].orEmpty() }
        val snapshot = ref(uid, profileId).get().await()
        return View { field -> waiting.filter { it.field == field }.applyTo(snapshot, field) }
    }

    /** Room now holds [room] for [field]: the next edit is counted from it. */
    @Synchronized
    fun synced(uid: String, profileId: String, field: String, room: Any?) { baseline["${key(uid, profileId)}|$field"] = room }

    /**
     * After a restart Room still holds the last sync plus the steps kept here,
     * so [room] is what the next edit starts from. Without it an edit made
     * offline before the first sync could not tell a deleted item from an
     * unknown one.
     */
    @Synchronized
    fun prime(uid: String, profileId: String, room: Map<String, Any?>) = room.forEach { (field, value) ->
        baseline.putIfAbsent("${key(uid, profileId)}|$field", value)
    }

    /** The doc has no such field yet: Room's value starts it. */
    fun seed(uid: String, profileId: String, fields: Map<String, Any?>) {
        synchronized(this) { fields.keys.forEach { baseline.remove("${key(uid, profileId)}|$it") } }
        save(uid, profileId, fields)
    }

    /** The doc is missing because this device hasn't sent it yet, not because it was deleted. */
    @Synchronized
    fun isNew(uid: String, profileId: String): Boolean = steps[key(uid, profileId)].orEmpty().any { it.base == null }

    /** Queues Room's current value of each field. Returns at once, like [enqueue]. */
    fun save(uid: String, profileId: String, fields: Map<String, Any?>) {
        val key = key(uid, profileId)
        synchronized(this) {
            var queue = steps[key].orEmpty()
            fields.forEach { (field, mine) ->
                val known = "$key|$field" in baseline
                val base = baseline["$key|$field"]
                baseline["$key|$field"] = mine
                if (known && ThreeWayMerge.same(base, mine) && sameOrder(base, mine)) return@forEach
                val last = queue.lastOrNull { it.field == field }
                queue = if (last != null && key !in inFlight && known && ThreeWayMerge.same(last.mine, base)) {
                    queue.map { if (it === last) Step(newId(), field, last.base, mine) else it }
                } else queue + Step(newId(), field, base, mine)
            }
            store(key, queue)
        }
        flush(key)
    }

    /** Sends whatever this account still has waiting, for any of its profiles. */
    fun flushAll() {
        val me = account() ?: return
        synchronized(this) { steps.keys.filter { it.startsWith("$me|") } }.forEach(::flush)
    }

    /** Room was emptied: nothing to count an edit from until the next sync. */
    @Synchronized
    fun cacheCleared() = baseline.clear()

    /** The profile's data was reset or replaced: edits made before that must not come back. */
    @Synchronized
    fun forget(uid: String, profileId: String) {
        val key = key(uid, profileId)
        store(key, emptyList())
        baseline.keys.removeAll { it.startsWith("$key|") }
    }

    /** The account is deleted: nothing of it stays on the device. */
    @Synchronized
    fun forgetAccount(uid: String) = steps.keys.filter { it.startsWith("$uid|") }.forEach { store(it, emptyList()) }

    private fun flush(key: String) {
        synchronized(this) { if (steps[key].isNullOrEmpty() || !inFlight.add(key)) return }
        val (_, uid, profileId) = key.split('|', limit = 3)
        val ref = ref(uid, profileId)
        firestore.runTransaction { t ->
            val snapshot = t.get(ref)
            // Read now, not when it was started: offline it may run much later.
            val waiting = synchronized(this) { steps[key].orEmpty() }
            // The profile was reset elsewhere: edits of what is gone must not bring half of it back.
            if (!snapshot.exists() && waiting.none { it.base == null }) return@runTransaction waiting.map { it.id }
            val changed = LinkedHashMap<String, Any?>()
            waiting.groupBy { it.field }.forEach { (field, list) ->
                val value = list.applyTo(snapshot, field)
                val now = snapshot.get(field)
                // Nothing new for the cloud: a write would only wake every device for another sync.
                if (now == null || !ThreeWayMerge.same(value, now) || !sameOrder(value, now)) changed[field] = value
            }
            if (changed.isNotEmpty()) {
                changed["updatedAt"] = System.currentTimeMillis()
                t.set(ref, changed, SetOptions.mergeFields(changed.keys.toList()))
            }
            waiting.map { it.id }
        }.addOnSuccessListener(direct) { sent ->
            val more = synchronized(this) {
                inFlight -= key
                retryMs = RETRY_MS
                store(key, steps[key].orEmpty().filter { it.id !in sent })
                key in steps
            }
            if (more) flush(key)
        }.addOnFailureListener(direct) { e ->
            val code = (e as? FirebaseFirestoreException)?.code
            val rejected = code == Code.PERMISSION_DENIED || code == Code.INVALID_ARGUMENT
            val edited = synchronized(this) {
                inFlight -= key
                // A viewer's phone may only have tried to start a missing field:
                // nobody edited anything, and syncing again would try it again.
                steps[key].orEmpty().any { it.base != null }.also { if (rejected) store(key, emptyList()) }
            }
            android.util.Log.w("RytmSync", if (rejected) "Settings edit rejected" else "Settings edit waits for the network", e)
            if (!rejected) retryLater()
            else if (edited) {
                SyncWriteErrors.report(e)
                onRejected(uid, profileId)
            }
        }
    }

    /** A sync after the network is back flushes at once; this covers a connection that merely stumbled. */
    @Synchronized
    private fun retryLater() {
        if (retry?.isActive == true) return
        val wait = retryMs
        retryMs = (retryMs * 2).coerceAtMost(MAX_RETRY_MS)
        retry = scope.launch { delay(wait); flushAll() }
    }

    private fun List<Step>.applyTo(snapshot: DocumentSnapshot, field: String): Any? =
        fold(snapshot.get(field)) { theirs, s -> ThreeWayMerge.merge(s.base, s.mine, theirs) }

    private fun sameOrder(a: Any?, b: Any?): Boolean =
        a !is List<*> || b !is List<*> || a.map { (it as? Map<*, *>)?.get("id") } == b.map { (it as? Map<*, *>)?.get("id") }

    private fun store(key: String, queue: List<Step>) {
        if (queue.isEmpty()) steps.remove(key) else steps[key] = queue
        storage.put(key, if (queue.isEmpty()) null else encode(queue))
    }

    private fun newId() = UUID.randomUUID().toString()

    private fun encode(queue: List<Step>): String = JSONArray(queue.map { s ->
        JSONObject().put("id", s.id).put("field", s.field).put("base", JSONObject.wrap(s.base) ?: JSONObject.NULL).put("mine", JSONObject.wrap(s.mine) ?: JSONObject.NULL)
    }).toString()

    private fun decode(json: String): List<Step> = JSONArray(json).let { a ->
        List(a.length()) { i -> a.getJSONObject(i).let { Step(it.getString("id"), it.getString("field"), plain(it.get("base")), plain(it.get("mine"))) } }
    }

    private fun plain(v: Any?): Any? = when (v) {
        JSONObject.NULL, null -> null
        is JSONObject -> v.keys().asSequence().associateWith { plain(v.get(it)) }
        is JSONArray -> List(v.length()) { plain(v.get(it)) }
        else -> v
    }

    private companion object {
        const val RETRY_MS = 30_000L
        const val MAX_RETRY_MS = 10 * 60_000L
    }
}
