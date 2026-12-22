package ua.rytm.app.data

import ua.rytm.app.data.local.BudgetEntity
import ua.rytm.app.data.local.RytmDatabase

// Same one-time cold-sync bootstrap pattern as CategoriesSyncRepository,
// applied to the `finance` doc's `budgets` field
// (js/state.js's AppState.budgets, `Record<expenseCategoryName, number>` —
// confirmed by reading js/settings-managers.js's updateBudget(), no type
// prefix needed since only EXPENSE categories can have a budget on either
// platform — see BudgetEntity's own doc comment). Goes through
// FinanceDoc, same as every other list on the shared `finance` doc.
class BudgetsSyncRepository(private val db: RytmDatabase, private val doc: FinanceDoc) {

    suspend fun syncBudgetsOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remoteBudgets = doc.read(uid, profileId)["budgets"] as? Map<*, *>
        if (remoteBudgets != null) {
            // Remote wins on cold sign-in — same bootstrap direction as every other synced domain.
            val entities = remoteBudgets.mapNotNull { (category, amount) ->
                val name = category as? String ?: return@mapNotNull null
                val value = (amount as? Number)?.toDouble() ?: return@mapNotNull null
                if (value > 0) BudgetEntity(category = name, amount = value) else null
            }
            db.budgetDao().replaceAll(entities)
            doc.synced(uid, profileId, "budgets", entities.associate { it.category to it.amount })
        } else {
            // First-time account (no finance doc yet, or one predating budgets syncing) —
            // push this device's local budgets up as the seed.
            doc.seed(uid, profileId, local())
        }
    }

    suspend fun local(): Map<String, Any?> = mapOf("budgets" to db.budgetDao().getAllOnce().associate { it.category to it.amount })

    suspend fun saveBudgetsSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, local())
}
