package ua.rytm.app.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ua.rytm.app.data.local.AutoRuleEntity
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.TransactionEntity
import ua.rytm.app.data.local.WalletEntity
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

/** [balance] is the bank's own-money balance from client-info (credit limit taken off); it is not stored. */
data class MonobankAccount(val id: String, val kind: String, val label: String, val currency: String, val balance: Double? = null, val type: String = "")

/**
 * Wallet names for Monobank cards. A bare masked number («Monobank 444111******5129»)
 * made five cards look the same in every list; the card type and the last four
 * digits are what a person recognises.
 */
object MonobankNames {
    private val TYPES = mapOf(
        "black" to "Чорна", "white" to "Біла", "platinum" to "Platinum", "iron" to "Iron",
        "fop" to "ФОП", "yellow" to "Дитяча", "eAid" to "єПідтримка", "madeInUkraine" to "Made in UA",
    )

    fun walletName(account: MonobankAccount): String {
        if (account.kind == "jar") return "Monobank ${account.label}"
        val type = TYPES[account.type] ?: "Картка"
        val last4 = Regex("\\d{4}$").find(account.label)?.value
        val currency = if (account.currency == "UAH") "" else " ${account.currency}"
        return if (last4 != null) "Mono $type$currency ••$last4" else "Mono $type$currency"
    }

    /** The name [MonobankRepository.connect] gave before card types: only such a wallet is renamed. */
    fun isLegacyDefault(walletName: String, account: MonobankAccount): Boolean =
        account.kind != "jar" && account.label.contains('*') && walletName == "Monobank ${account.label}"
}
data class MonobankConnection(
    val token: String,
    val clientName: String,
    val accounts: List<MonobankAccount>,
    val mapping: Map<String, String>,
    val lastSyncAt: Long?,
)
data class MonobankSyncProgress(val current: Int, val total: Int)
class MonobankHttpException(val status: Int, message: String) : Exception(message)
class MonobankNoAccountsException : Exception("no-accounts")
/** The token lives in an owner-only doc, so a shared-profile member can't sync. */
class MonobankOwnerOnlyException : Exception("owner-only")

class MonobankRepository(
    private val db: RytmDatabase,
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val settingsStore: ua.rytm.app.data.local.SettingsStore,
) {
    private val requestMutex = Mutex()
    private var lastRequestAt = 0L

    private fun financeRef(uid: String, profileId: String) = firestore.collection("users").document(uid)
        .collection("max_tracker").document(profileDocName("finance", profileId))

    // The live token lives only in the owner-only `monobank_secret` doc
    // (firestore.rules never grants it to shared members); the finance doc
    // keeps just the non-secret metadata. Mirrors js/firebase-sync.js.
    private fun secretRef(uid: String, profileId: String) = firestore.collection("users").document(uid)
        .collection("max_tracker").document(profileDocName("monobank_secret", profileId))

    suspend fun load(uid: String, profileId: String): MonobankConnection? {
        val map = financeRef(uid, profileId).get().await().get("integrations.monobank") as? Map<*, *> ?: return null
        val meta = parseConnection(map) ?: return null
        val legacyToken = (map["token"] as? String)?.takeIf { it.isNotBlank() }
        if (auth.currentUser?.uid != uid) return meta.copy(token = "")
        val secret = ua.rytm.app.data.suspendRunCatching { secretRef(uid, profileId).get().await().getString("token") }.getOrNull()
        if (!secret.isNullOrBlank()) {
            if (legacyToken != null) stripLegacyToken(uid, profileId)
            return meta.copy(token = secret)
        }
        if (legacyToken != null) {
            secretRef(uid, profileId).set(mapOf("token" to legacyToken, "updatedAt" to System.currentTimeMillis())).await()
            stripLegacyToken(uid, profileId)
            return meta.copy(token = legacyToken)
        }
        return meta.copy(token = "")
    }

    private suspend fun stripLegacyToken(uid: String, profileId: String) {
        ua.rytm.app.data.suspendRunCatching {
            financeRef(uid, profileId).update(mapOf("integrations.monobank.token" to FieldValue.delete(), "updatedAt" to System.currentTimeMillis())).await()
        }
    }

    suspend fun connect(uid: String, profileId: String, rawToken: String): MonobankConnection {
        val token = rawToken.trim()
        require(token.isNotBlank()) { "Введіть токен Monobank" }
        val info = request("client-info", emptyMap(), token) as? JSONObject ?: error("Некоректна відповідь Monobank")
        val accounts = buildAccounts(info)
        if (accounts.isEmpty()) throw MonobankNoAccountsException()
        val existing = db.walletDao().getAllOnce()
        val palette = listOf(0xFF8B5CF6, 0xFF10B981, 0xFF3B82F6, 0xFFF59E0B, 0xFFEC4899, 0xFF06B6D4)
        val wallets = accounts.mapIndexed { index, account ->
            WalletEntity(
                id = UUID.randomUUID().toString(),
                name = MonobankNames.walletName(account),
                colorHex = palette[(existing.size + index) % palette.size],
                currency = account.currency,
                icon = if (account.kind == "jar") "target" else "card",
                // A jar is savings: it stays in the total but out of the daily allowance and forecast.
                kind = if (account.kind == "jar") "deposit" else "card",
                openingBalance = account.balance ?: 0.0,
            )
        }
        secretRef(uid, profileId).set(mapOf("token" to token, "updatedAt" to System.currentTimeMillis())).await()
        db.walletDao().insertAll(wallets)
        val connection = MonobankConnection(token, info.optString("name"), accounts, accounts.mapIndexed { i, a -> a.id to wallets[i].id }.toMap(), null)
        try {
            save(uid, profileId, connection, existing + wallets)
        } catch (error: Throwable) {
            wallets.forEach { db.walletDao().deleteById(it.id) }
            throw error
        }
        return connection
    }

    suspend fun disconnect(uid: String, profileId: String) {
        ua.rytm.app.data.suspendRunCatching { secretRef(uid, profileId).delete().await() }
        financeRef(uid, profileId).set(
            mapOf("integrations" to mapOf("monobank" to null), "updatedAt" to System.currentTimeMillis()),
            SetOptions.merge(),
        ).await()
    }

    suspend fun sync(
        uid: String,
        profileId: String,
        connection: MonobankConnection,
        onProgress: (MonobankSyncProgress) -> Unit,
    ): Pair<MonobankConnection, Int> {
        if (connection.token.isBlank()) throw MonobankOwnerOnlyException()
        val entries = connection.mapping.entries.toList()
        if (entries.isEmpty()) throw MonobankNoAccountsException()
        val nowSec = System.currentTimeMillis() / 1000L
        val fromSec = connection.lastSyncAt ?: nowSec - MAX_WINDOW_SEC
        // Balances first: the bank allows client-info once a minute, and the
        // statements below wait their own minute anyway.
        val bankAccounts = runCatching { buildAccounts(request("client-info", emptyMap(), connection.token) as JSONObject) }
            .getOrNull().orEmpty()
        val bankBalances = bankAccounts.associate { it.id to it.balance }
        val knownIds = MonobankMerge.knownIds(db.transactionDao().getAllMonobankIds())
        // A rule may still name a category that was deleted since.
        val known = db.categoryDao().getAllOnce().mapTo(HashSet()) { it.type to it.name }
        val rules = db.autoRuleDao().getAllOnce().filter { (it.type.uppercase() to it.category) in known }
        val currencies = db.walletDao().getAllOnce().associate { it.id to it.currency }
        val fetched = mutableListOf<MonobankMerge.Row>()
        // Pending card payments: already in the bank's balance, not yet final, so not saved.
        val holds = mutableListOf<MonobankMerge.Row>()
        val holdIds = MonobankMerge.knownIds(db.transactionDao().getAllMonobankIds())

        entries.forEachIndexed { index, entry ->
            onProgress(MonobankSyncProgress(index + 1, entries.size))
            var start = fromSec
            var chunks = 0
            while (start < nowSec && chunks < MAX_CHUNKS) {
                val end = minOf(nowSec, start + MAX_WINDOW_SEC)
                val rows = request("statement", mapOf("account" to entry.key, "from" to start.toString(), "to" to end.toString()), connection.token) as? JSONArray
                    ?: error("Некоректна відповідь Monobank")
                for (rowIndex in 0 until rows.length()) {
                    val row = rows.getJSONObject(rowIndex)
                    val currency = currencies[entry.value] ?: "UAH"
                    if (row.optBoolean("hold")) {
                        buildTransaction(row, entry.value, currency, rules, holdIds, holds.size)
                            ?.let { holds += MonobankMerge.Row(it, row.optLong("time")) }
                    } else {
                        buildTransaction(row, entry.value, currency, rules, knownIds, fetched.size)
                            ?.let { fetched += MonobankMerge.Row(it, row.optLong("time")) }
                    }
                }
                start = end
                chunks++
            }
        }
        // Own-account moves become transfers; operations already saved from a
        // bank push only gain the bank id instead of being added again.
        val merged = MonobankMerge.merge(fetched, db.transactionDao().getAllOnce())
        val imported = merged.added
        val changed = imported + merged.claimed
        if (changed.isNotEmpty()) {
            val collection = financeRef(uid, profileId).collection("transactions")
            changed.chunked(450).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { batch.set(collection.document(it.id), it.toRemoteMap()) }
                batch.commit().await()
            }
            db.transactionDao().insertAll(changed)
        }
        // The bank's figure without pending payments Rytm doesn't hold yet
        // (one saved from the push already counts on both sides).
        val pending = MonobankBalance.pending(holds, db.transactionDao().getAllOnce())
        val settled = connection.mapping.mapNotNull { (accountId, walletId) ->
            bankBalances[accountId]?.let { walletId to MonobankBalance.settled(it, pending, walletId) }
        }.toMap()
        val reconciled = if (connection.lastSyncAt == null) {
            reconcileOpeningBalances(settled)
        } else {
            val at = System.currentTimeMillis()
            settled.forEach { (walletId, amount) -> settingsStore.setBankBalance(uid, profileId, walletId, amount, at, complete = true) }
            false
        }
        val renamed = renameLegacyWallets(connection.mapping, bankAccounts)
        val updated = connection.copy(lastSyncAt = MonobankBalance.nextFrom(nowSec, holds))
        save(uid, profileId, updated, if (reconciled || renamed) db.walletDao().getAllOnce() else null)
        return updated to imported.size
    }

    /** Wallets still carrying the old masked-number default get the card-type name; a name the user chose stays. */
    private suspend fun renameLegacyWallets(mapping: Map<String, String>, bankAccounts: List<MonobankAccount>): Boolean {
        var changed = false
        bankAccounts.forEach { account ->
            val walletId = mapping[account.id] ?: return@forEach
            val wallet = db.walletDao().getAllOnce().firstOrNull { it.id == walletId } ?: return@forEach
            if (MonobankNames.isLegacyDefault(wallet.name, account)) {
                db.walletDao().update(wallet.copy(name = MonobankNames.walletName(account)))
                changed = true
            }
        }
        return changed
    }

    /**
     * First sync only: the statement reaches back a month, so a wallet built
     * from it alone shows that month's net, not the card's money. The opening
     * balance is set so that opening + everything recorded equals the bank.
     * Later syncs leave it alone: a gap then is a missing or wrong operation,
     * which the Finance screen's «Баланс не збігається з банком» card shows
     * instead of hiding it in the opening balance.
     */
    private suspend fun reconcileOpeningBalances(settled: Map<String, Double>): Boolean {
        if (settled.isEmpty()) return false
        val transactions = db.transactionDao().getAllOnce().map { it.toDomain() }
        var changed = false
        settled.forEach { (walletId, bank) ->
            val wallet = db.walletDao().getAllOnce().firstOrNull { it.id == walletId } ?: return@forEach
            val opening = kotlin.math.round((bank - FinanceRepository.walletBalance(transactions, walletId)) * 100) / 100
            if (abs(opening - wallet.openingBalance) >= 0.005) {
                db.walletDao().update(wallet.copy(openingBalance = opening))
                changed = true
            }
        }
        return changed
    }

    private fun buildTransaction(
        row: JSONObject,
        walletId: String,
        currency: String,
        rules: List<AutoRuleEntity>,
        knownIds: MutableSet<String>,
        offset: Int,
    ): TransactionEntity? {
        val monobankId = row.optString("id")
        if (monobankId.isBlank() || !knownIds.add(monobankId)) return null
        val signedMinor = row.optLong("amount")
        val amount = abs(signedMinor) / 100.0
        if (!amount.isFinite() || amount <= 0.0) return null
        val type = if (signedMinor < 0) "EXPENSE" else "INCOME"
        val comment = row.optString("description").trim()
        val category = rules.firstOrNull {
            it.type.equals(type, ignoreCase = true) && it.keyword.isNotEmpty() && comment.contains(it.keyword, ignoreCase = true)
        }?.category ?: "Інше"
        return TransactionEntity(
            id = UUID.randomUUID().toString(), type = type, amount = amount, currency = currency,
            date = Instant.ofEpochSecond(row.getLong("time")).atZone(ZoneId.systemDefault()).toLocalDate().toString(),
            walletId = walletId, targetWalletId = null, targetAmount = null, targetCurrency = null,
            category = category, subcategory = null, comment = comment, tags = "",
            createdAt = System.currentTimeMillis() + offset, monobankId = monobankId,
        )
    }

    private suspend fun save(uid: String, profileId: String, value: MonobankConnection, wallets: List<WalletEntity>? = null) {
        val body = mutableMapOf<String, Any?>(
            "integrations" to mapOf("monobank" to value.toRemoteMap()),
            "updatedAt" to System.currentTimeMillis(),
        )
        if (wallets != null) body["wallets"] = wallets.map { it.toRemoteMap() }
        financeRef(uid, profileId).set(body, SetOptions.merge()).await()
    }

    private suspend fun request(action: String, params: Map<String, String>, token: String): Any = requestMutex.withLock {
        val waitMs = REQUEST_GAP_MS - (System.currentTimeMillis() - lastRequestAt)
        if (waitMs > 0) delay(waitMs)
        try {
            // Android has no CORS, so the app talks to the bank directly and the
            // token never passes through our servers.
            val path = when (action) {
                "client-info" -> "personal/client-info"
                else -> "personal/statement/${encode(params.getValue("account"))}/${encode(params.getValue("from"))}/${encode(params.getValue("to"))}"
            }
            withContext(Dispatchers.IO) {
                val connection = URL("https://api.monobank.ua/$path").openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 20_000
                    connection.readTimeout = 30_000
                    connection.setRequestProperty("X-Token", token)
                    val status = connection.responseCode
                    val text = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (status !in 200..299) throw MonobankHttpException(status, runCatching { JSONObject(text).optString("error") }.getOrNull().orEmpty().ifBlank { "Monobank HTTP $status" })
                    if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
                } finally {
                    connection.disconnect()
                }
            }
        } finally {
            lastRequestAt = System.currentTimeMillis()
        }
    }

    private fun buildAccounts(info: JSONObject): List<MonobankAccount> {
        val result = mutableListOf<MonobankAccount>()
        val accounts = info.optJSONArray("accounts") ?: JSONArray()
        for (i in 0 until accounts.length()) {
            val item = accounts.getJSONObject(i)
            val pans = item.optJSONArray("maskedPan")
            val label = pans?.optString(0).orEmpty().ifBlank { item.optString("type").takeIf(String::isNotBlank)?.let { "Monobank $it" } ?: "Monobank" }
            // Amounts come in kopecks; "balance" includes the credit limit.
            val own = (item.optLong("balance") - item.optLong("creditLimit")) / 100.0
            result += MonobankAccount(item.getString("id"), "account", label, currency(item.optInt("currencyCode")), own, item.optString("type"))
        }
        val jars = info.optJSONArray("jars") ?: JSONArray()
        for (i in 0 until jars.length()) {
            val item = jars.getJSONObject(i)
            result += MonobankAccount(item.getString("id"), "jar", item.optString("title").ifBlank { "Банка" }, currency(item.optInt("currencyCode")), item.optLong("balance") / 100.0)
        }
        return result
    }

    private fun parseConnection(map: Map<*, *>): MonobankConnection? {
        val accounts = (map["accounts"] as? List<*>)?.mapNotNull { raw ->
            val a = raw as? Map<*, *> ?: return@mapNotNull null
            MonobankAccount(a["id"] as? String ?: return@mapNotNull null, a["kind"] as? String ?: "account", a["label"] as? String ?: "Monobank", a["currencyAlpha"] as? String ?: "UAH")
        }.orEmpty()
        val mapping = (map["mapping"] as? Map<*, *>)?.entries?.mapNotNull { (key, value) -> (key as? String)?.let { it to (value as? String ?: return@mapNotNull null) } }?.toMap().orEmpty()
        return MonobankConnection("", map["clientName"] as? String ?: "", accounts, mapping, (map["lastSyncAt"] as? Number)?.toLong())
    }

    private fun MonobankConnection.toRemoteMap() = mapOf(
        "clientName" to clientName,
        "accounts" to accounts.map { mapOf("id" to it.id, "kind" to it.kind, "label" to it.label, "currencyAlpha" to it.currency) },
        "mapping" to mapping, "lastSyncAt" to lastSyncAt,
    )


    private fun currency(code: Int) = java.util.Currency.getAvailableCurrencies().firstOrNull { it.numericCode == code }?.currencyCode ?: "UAH"
    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())

    private companion object {
        const val MAX_WINDOW_SEC = 2_682_000L
        const val REQUEST_GAP_MS = 61_000L
        const val MAX_CHUNKS = 14
    }
}
