package ua.rytm.app.data

import ua.rytm.app.data.local.GoalEntity
import ua.rytm.app.data.local.RytmDatabase

// Same one-time cold-sync bootstrap pattern as recurring/budgets, applied to
// `goals` (js/state.js's AppState.goals, `[{id,walletId,targetAmount,
// targetDate}]` — confirmed by reading js/goals-profile.js's
// confirmAddGoal()). Field names round-trip as-is, no upper/lowercase
// translation needed (unlike recurring's type field).
class GoalsSyncRepository(private val db: RytmDatabase, private val doc: FinanceDoc) {

    suspend fun syncGoalsOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remote = doc.read(uid, profileId)["goals"] as? List<*>
        if (remote != null) {
            val entities = remote.mapNotNull { (it as? Map<*, *>)?.let(::parseRemoteGoal) }
            db.goalDao().replaceAll(entities)
            doc.synced(uid, profileId, "goals", entities.map { it.toRemoteMap() })
        } else {
            doc.seed(uid, profileId, local())
        }
    }

    suspend fun local(): Map<String, Any?> = mapOf("goals" to db.goalDao().getAllOnce().map { it.toRemoteMap() })

    suspend fun saveGoalsSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, local())
}

private fun GoalEntity.toRemoteMap(): Map<String, Any?> = mapOf(
    "id" to id,
    "walletId" to walletId,
    "targetAmount" to targetAmount,
    "targetDate" to targetDate,
)

private fun parseRemoteGoal(m: Map<*, *>): GoalEntity? {
    val id = m["id"] as? String ?: return null
    val walletId = m["walletId"] as? String ?: return null
    return GoalEntity(
        id = id,
        walletId = walletId,
        targetAmount = (m["targetAmount"] as? Number)?.toDouble() ?: 0.0,
        targetDate = m["targetDate"] as? String ?: "",
    )
}
