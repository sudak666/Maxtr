package ua.rytm.app.data

import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.WalletEntity

// Mirrors js/color-picker.js's fbSaveNow()/js/firebase-sync.js's fbLoadNow() for
// the `finance` doc's `wallets` field ONLY — see ANDROID_MIGRATION.md's step-14
// section for exactly what's in/out of scope (categories are synced separately,
// see CategoriesSyncRepository; subcategories/categoryIcons/budgets/tags/etc.
// are NOT synced yet — chesno not done). This is a one-time COLD sync triggered on
// sign-in, not continuous two-way sync (no debounced writes on every local
// edit, no snapshot listener) — that's a bigger future step.
//
// Goes through FinanceDoc and only ever touches the `wallets`/`updatedAt`
// keys — never a full-doc setDoc(..., {merge:false}) — so this can NEVER wipe
// out the many other fields the PWA's finance doc already carries (categories,
// budgets, tags, recurring, goals, ...), even though Android doesn't have Room
// models for any of those yet. A field this doesn't know about is left
// completely alone on the remote doc. `color` is written/read as the PWA's own
// "#rrggbb" hex string, not Android's internal ARGB Long, so a wallet created
// on either platform renders correctly on the other.
class FinanceSyncRepository(private val db: RytmDatabase, private val doc: FinanceDoc) {

    suspend fun syncWalletsOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remoteWallets = doc.read(uid, profileId)["wallets"] as? List<*>
        // [] = never seeded (the last wallet can't be deleted), so push the local seed instead.
        if (!remoteWallets.isNullOrEmpty()) {
            // Remote wins on cold sign-in — same bootstrap direction as the PWA's
            // fbLoadNow() (load-then-render), just without the continuous sync after.
            val entities = remoteWallets.mapNotNull { (it as? Map<*, *>)?.let(::parseRemoteWallet) }
            db.walletDao().replaceAll(entities)
            doc.synced(uid, profileId, "wallets", entities.map { it.toRemoteMap() })
        } else {
            // First-time account (no finance doc yet, or one predating wallets
            // syncing at all) — push this device's local wallets up as the seed.
            doc.seed(uid, profileId, local())
        }
    }

    suspend fun local(): Map<String, Any?> = mapOf("wallets" to db.walletDao().getAllOnce().map { it.toRemoteMap() })

    /**
     * Writes only the wallet fields of moved transactions, so fields this app
     * does not know about stay as they are. One update per doc: a merge would
     * bring back half of an operation deleted on another device.
     */
    fun saveMovedTransactions(uid: String, profileId: String, moved: List<ua.rytm.app.data.local.TransactionEntity>) {
        val collection = doc.transactions(uid, profileId)
        val now = System.currentTimeMillis()
        moved.forEach { tx ->
            collection.document(tx.id).update(mapOf("wallet" to tx.walletId, "targetWallet" to tx.targetWalletId, "updatedAt" to now)).enqueueUnlessDeleted()
        }
    }

    suspend fun saveWalletsSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, local())
}

/** Every wallet field, so a write of the wallets array never drops one (Monobank used to drop openingBalance and kind). */
internal fun WalletEntity.toRemoteMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "name" to name,
    "color" to colorHexToWebString(colorHex),
    "icon" to icon,
    "currency" to currency,
    "kind" to kind,
    "openingBalance" to openingBalance,
    "inCapital" to inCapital,
    "inStats" to inStats,
)

private fun parseRemoteWallet(m: Map<*, *>): WalletEntity? {
    val id = m["id"] as? String ?: return null
    val name = m["name"] as? String ?: return null
    val icon = m["icon"] as? String ?: "card"
    val currency = m["currency"] as? String ?: "UAH"
    return WalletEntity(
        id = id, name = name, colorHex = webStringToColorHex(m["color"] as? String), currency = currency, icon = icon,
        kind = m["kind"] as? String ?: "card",
        openingBalance = (m["openingBalance"] as? Number)?.toDouble() ?: 0.0,
        inCapital = m["inCapital"] != false,
        inStats = m["inStats"] != false,
    )
}
