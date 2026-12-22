package ua.rytm.app.data

import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.TagEntity
import ua.rytm.app.data.local.TransactionEntity

// Same one-time cold-sync bootstrap pattern as every other synced field on
// the `finance` doc, applied to `tags` (js/state.js's AppState.tags,
// `[{id,name,color}]` — confirmed by reading js/finance.js's addTag()).
// `color` round-trips as the PWA's own "#rrggbb" hex string, same convention
// as FinanceSyncRepository's wallets. Goes through FinanceDoc.
class TagsSyncRepository(private val db: RytmDatabase, private val doc: FinanceDoc) {

    suspend fun syncTagsOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remote = doc.read(uid, profileId)["tags"] as? List<*>
        if (remote != null) {
            val entities = remote.mapNotNull { (it as? Map<*, *>)?.let(::parseRemoteTag) }
            db.tagDao().replaceAll(entities)
            doc.synced(uid, profileId, "tags", entities.map { it.toRemoteMap() })
        } else {
            doc.seed(uid, profileId, local())
        }
    }

    suspend fun local(): Map<String, Any?> = mapOf("tags" to db.tagDao().getAllOnce().map { it.toRemoteMap() })

    suspend fun saveTagsSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, local())

    suspend fun saveTagsAndChangedTransactions(
        uid: String,
        profileId: String = DEFAULT_PROFILE_ID,
        changedTransactions: List<TransactionEntity>,
    ) {
        doc.save(uid, profileId, local())
        val now = System.currentTimeMillis()
        // Only the `tags` field, one update per operation: a batch held at most
        // 499 of them, wrote whole operations from Room over newer edits, and
        // failed altogether when one had been deleted on another device.
        val transactions = doc.transactions(uid, profileId)
        changedTransactions.forEach { tx ->
            transactions.document(tx.id).update(mapOf("tags" to tx.toRemoteMap()["tags"], "updatedAt" to now)).enqueueUnlessDeleted()
        }
    }
}

private fun TagEntity.toRemoteMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "name" to name,
    "color" to colorHexToWebString(colorHex),
)

private fun parseRemoteTag(m: Map<*, *>): TagEntity? {
    val id = m["id"] as? String ?: return null
    val name = m["name"] as? String ?: return null
    return TagEntity(id = id, name = name, colorHex = webStringToColorHex(m["color"] as? String))
}
