package ua.rytm.app.data

import ua.rytm.app.data.local.AutoRuleEntity
import ua.rytm.app.data.local.RytmDatabase

class AutoRulesSyncRepository(private val db: RytmDatabase, private val doc: FinanceDoc) {

    suspend fun syncOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remote = doc.read(uid, profileId)["autoRules"] as? List<*>
        if (remote != null) {
            val entities = remote.mapIndexedNotNull { index, item ->
                val map = item as? Map<*, *> ?: return@mapIndexedNotNull null
                AutoRuleEntity(map["id"] as? String ?: return@mapIndexedNotNull null, map["type"] as? String ?: "expense", map["keyword"] as? String ?: "", map["category"] as? String ?: "", index)
            }
            db.autoRuleDao().replaceAll(entities)
            doc.synced(uid, profileId, "autoRules", entities.map { it.toRemoteMap() })
        } else {
            doc.seed(uid, profileId, local())
        }
    }

    suspend fun local(): Map<String, Any?> = mapOf("autoRules" to db.autoRuleDao().getAllOnce().map { it.toRemoteMap() })

    suspend fun save(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, local())
}

internal fun AutoRuleEntity.toRemoteMap(): Map<String, Any?> =
    mapOf("id" to id, "type" to type.lowercase(), "keyword" to keyword, "category" to category)
