package ua.rytm.app.data

import androidx.room.withTransaction
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ua.rytm.app.data.local.DebtEntity
import ua.rytm.app.data.local.DebtEntryEntity
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.ui.screens.debt.DebtEntryKind

// Same one-time cold-sync bootstrap pattern as the rest of this file's siblings,
// applied to the separate top-level `debt` doc (not a field on `finance` — see
// CLAUDE.md's Firebase data model: `users/{uid}/max_tracker/debt`). Real shape,
// confirmed by reading js/color-picker.js's fbSaveNow()/fbLoadNow(): the doc is
// `{data:{debts:[...], currentDebtId}, updatedAt}` — note the `data` wrapper,
// unlike `finance`'s flat top-level fields. Each debt object
// (js/debt.js's addDebt()) is `{id,name,note,currency,startAmount,dueDate,
// entries:[{id,amount,balance,date}]}` — `amount` is a free-form string on the
// PWA side (addDebtEntry() stores the raw input.value), matching
// DebtEntryEntity's own existing `amount: String` field.
//
// `currentDebtId` is NOT synced — on Android it's pure in-memory ViewModel
// state (DebtViewModel.currentDebtId), never persisted locally even on this
// device, so there's nothing meaningful to round-trip yet (chesno not done,
// same disclosed-scope spirit as every previous sync step).
//
// Unlike the `finance` doc, `debt` has no other PWA-only fields to protect
// (its only two keys are `data`/`updatedAt`), so SetOptions.merge() here is a
// belt-and-suspenders consistency choice with the rest of this file's
// repositories, not a hard requirement the way it is for `finance`.
class DebtSyncRepository(private val db: RytmDatabase, private val firestore: FirebaseFirestore) {
    private val saveMutex = Mutex()

    private fun debtDocRef(uid: String, profileId: String) =
        firestore.collection("users").document(uid).collection("max_tracker").document(profileDocName("debt", profileId))

    // What this device last read from / wrote to each doc's `debts` map, as
    // leaf paths. Saves send only the leaves that differ from it, so a write
    // never replaces a loan or payment another device changed meanwhile.
    // Unknown (not synced yet in this process) → every current leaf is sent
    // and nothing is deleted.
    private val baselines = mutableMapOf<String, Map<List<String>, Any?>>()

    suspend fun syncDebtsOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val docRef = debtDocRef(uid, profileId)
        val snapshot = docRef.get().await()
        val map = snapshot.get("debts") as? Map<*, *>
        val legacy = (snapshot.get("data") as? Map<*, *>)?.get("debts") as? List<*>
        val remote: List<Map<*, *>>? = when {
            !snapshot.exists() -> null
            map != null -> map.values.mapNotNull { (it as? Map<*, *>)?.let(::entriesAsList) }
            legacy != null -> legacy.mapNotNull { it as? Map<*, *> }
            else -> null
        }
        if (remote != null) {
            // Remote wins on cold sign-in — same bootstrap direction as every other synced domain.
            val debts = mutableListOf<DebtEntity>()
            val entries = mutableListOf<DebtEntryEntity>()
            remote.forEach { m ->
                val debt = parseRemoteDebt(m) ?: return@forEach
                debts += debt
                (m["entries"] as? List<*>)?.forEach { e ->
                    (e as? Map<*, *>)?.let(::parseRemoteEntry)?.let { entries += it.copy(debtId = debt.id) }
                }
            }
            db.withTransaction {
                db.debtDao().clearAll()
                db.debtEntryDao().clearAll()
                db.debtDao().insertAll(debts)
                db.debtEntryDao().insertAll(entries)
            }
            saveMutex.withLock {
                if (map != null) baselines[key(uid, profileId)] = debtLeaves(debts, entries)
                else {
                    // A doc from before per-loan paths: move it over once, whole.
                    baselines.remove(key(uid, profileId))
                    writeChanges(uid, profileId, (snapshot.get("data") as? Map<*, *>)?.get("currentDebtId"))
                }
            }
        } else {
            // First-time account (no debt doc yet) — push this device's local debts up as the seed.
            saveMutex.withLock {
                baselines.remove(key(uid, profileId))
                writeChanges(uid, profileId, null)
            }
        }
    }

    suspend fun saveSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID, currentDebtId: Long? = null) = saveMutex.withLock {
        writeChanges(uid, profileId, currentDebtId)
    }

    private fun key(uid: String, profileId: String) = "$uid/$profileId"

    private suspend fun writeChanges(uid: String, profileId: String, currentDebtId: Any?) {
        val debts = db.debtDao().getAllOnce()
        val entries = db.debtEntryDao().getAllOnce()
        val leaves = debtLeaves(debts, entries)
        val changes = debtChanges(baselines[key(uid, profileId)], leaves)
        val byDebt = entries.groupBy { it.debtId }
        // `data` is the old whole-array shape, kept so an older app (vc77 and
        // before) still reads current loans; nothing new reads it.
        val fields = mapOf<String, Any?>(
            "data" to mapOf("debts" to debts.map { it.toRemoteMap(byDebt[it.id].orEmpty()) }, "currentDebtId" to currentDebtId),
            "updatedAt" to System.currentTimeMillis(),
        )
        val payload = fields.toMutableMap()
        changes.forEach { (path, value) -> putPath(payload, path, if (value === DebtDelete) FieldValue.delete() else value) }
        val paths = fields.keys.map { FieldPath.of(it) } + changes.keys.map { FieldPath.of(*it.toTypedArray()) }
        debtDocRef(uid, profileId).set(payload, SetOptions.mergeFieldPaths(paths)).enqueue()
        baselines[key(uid, profileId)] = leaves
    }
}

/** Marks a leaf (or a whole loan) to delete in [debtChanges]'s result. */
internal object DebtDelete

/** `debts.<id>.<field>` and `debts.<id>.entries.<entryId>` → value. Pure, for tests. */
internal fun debtLeaves(debts: List<DebtEntity>, entries: List<DebtEntryEntity>): Map<List<String>, Any?> {
    val out = linkedMapOf<List<String>, Any?>()
    val byDebt = entries.groupBy { it.debtId }
    debts.forEach { d ->
        val id = d.id.toString()
        d.metaMap().forEach { (k, v) -> out[listOf("debts", id, k)] = v }
        byDebt[d.id].orEmpty().forEach { e -> out[listOf("debts", id, "entries", e.id.toString())] = e.toRemoteMap() }
    }
    return out
}

/**
 * Leaves to write: changed or new ones, [DebtDelete] for a removed payment or
 * field, and one [DebtDelete] on `debts.<id>` for a removed loan. Without a
 * baseline every leaf is written and nothing deleted. Pure, for tests.
 */
internal fun debtChanges(baseline: Map<List<String>, Any?>?, current: Map<List<String>, Any?>): Map<List<String>, Any?> {
    if (baseline == null) return current
    val out = linkedMapOf<List<String>, Any?>()
    val currentDebts = current.keys.mapTo(HashSet()) { it[1] }
    baseline.keys.map { it[1] }.distinct().filter { it !in currentDebts }.forEach { out[listOf("debts", it)] = DebtDelete }
    current.forEach { (path, value) -> if (!baseline.containsKey(path) || baseline[path] != value) out[path] = value }
    baseline.keys.forEach { path -> if (path[1] in currentDebts && !current.containsKey(path)) out[path] = DebtDelete }
    return out
}

@Suppress("UNCHECKED_CAST")
private fun putPath(root: MutableMap<String, Any?>, path: List<String>, value: Any?) {
    var node = root
    path.dropLast(1).forEach { seg -> node = node.getOrPut(seg) { mutableMapOf<String, Any?>() } as MutableMap<String, Any?> }
    node[path.last()] = value
}

/** A loan from the `debts` map stores payments as a map by id; parsing wants a list. */
private fun entriesAsList(m: Map<*, *>): Map<*, *> {
    val entries = m["entries"] as? Map<*, *> ?: return m
    return m + ("entries" to entries.values.toList())
}

private fun DebtEntity.metaMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "name" to name,
    "note" to note,
    "currency" to currency,
    "startAmount" to startAmount,
    "dueDate" to dueDate,
    "direction" to direction,
    "dueMonthly" to dueMonthly,
    "rate" to rate,
)

// `kind` only when it is not a payment: a payment keeps the shape every
// older client and the PWA write, so their entries never differ from ours.
private fun DebtEntryEntity.toRemoteMap(): Map<String, Any?> {
    val base = mapOf("id" to id, "amount" to amount, "balance" to balance, "date" to date)
    return if (kind == DebtEntryKind.PAYMENT) base else base + ("kind" to kind)
}

private fun DebtEntity.toRemoteMap(entries: List<DebtEntryEntity>): Map<String, Any?> =
    metaMap() + ("entries" to entries.sortedBy { it.id }.map { it.toRemoteMap() })

private fun parseRemoteDebt(m: Map<*, *>): DebtEntity? {
    val id = (m["id"] as? Number)?.toLong() ?: return null
    val name = m["name"] as? String ?: return null
    return DebtEntity(
        id = id,
        name = name,
        note = m["note"] as? String ?: "",
        currency = debtCurrencyCode(m["currency"] as? String),
        startAmount = (m["startAmount"] as? Number)?.toDouble() ?: 0.0,
        dueDate = m["dueDate"] as? String ?: "",
        direction = if (m["direction"] == "owed") "owed" else "owe",
        dueMonthly = m["dueMonthly"] == true,
        rate = (m["rate"] as? Number)?.toDouble()?.takeIf { it in 0.0..1000.0 } ?: 0.0,
    )
}

private fun parseRemoteEntry(m: Map<*, *>): DebtEntryEntity? {
    val id = (m["id"] as? Number)?.toLong() ?: return null
    val amount = m["amount"]?.toString() ?: return null
    val balance = (m["balance"] as? Number)?.toDouble() ?: return null
    val date = m["date"] as? String ?: return null
    // debtId filled in by the caller (copy(debtId=...)) once the parent debt's
    // real id is known — this parse function has no access to it.
    return DebtEntryEntity(id = id, debtId = 0L, amount = amount, balance = balance, date = date, kind = DebtEntryKind.of(m["kind"]))
}

/** Older PWA loans stored a symbol ("$", "грн"); the picker and the Finance prefill need the code. */
internal fun debtCurrencyCode(value: String?): String = when (val v = value?.trim().orEmpty()) {
    "", "грн", "₴" -> "UAH"
    "$" -> "USD"
    "€" -> "EUR"
    "£" -> "GBP"
    else -> v
}
