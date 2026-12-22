package ua.rytm.app.data

import ua.rytm.app.data.local.CategoryEntity
import ua.rytm.app.data.local.CategoryIconEntity
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.SubcategoryEntity
import java.util.UUID

// Same one-time cold-sync bootstrap pattern as FinanceSyncRepository (wallets)/
// ShiftsSyncRepository (shift types), applied to the `finance` doc's `categories`
// field — see ANDROID_MIGRATION.md's step for exactly what's in/out of scope.
//
// Unlike wallets/shift types, the PWA's `categories` field has NO id concept at
// all — it's just `{income: string[], expense: string[]}` (js/state.js's
// AppState.categories). CategoryEntity's own `id` field is purely a local Room
// bookkeeping detail (a random UUID, used only so the manager screen can target
// a row for rename/delete — see FinanceRepository.addCategory()); it has no
// remote counterpart and is never written to Firestore. Identity for sync
// purposes is (type, name) — the same pair the PWA itself uses to dedupe.
//
// Goes through FinanceDoc and only ever touches the `categories`/`updatedAt`
// keys — never a full-doc setDoc(..., {merge:false}) — so this can never wipe
// out subcategories/categoryIcons/budgets/tags/etc., none of which Android has
// Room models for yet (chesno not done, same disclosed scope as wallets/shift
// types before it).
class CategoriesSyncRepository(private val db: RytmDatabase, private val doc: FinanceDoc) {

    suspend fun syncCategoriesOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remoteCategories = doc.read(uid, profileId)["categories"] as? Map<*, *>
        // An empty remote set is treated as "not seeded yet" (see switchProfile's fresh-profile seed).
        if (remoteCategories != null && remoteCategories.values.any { (it as? List<*>)?.isNotEmpty() == true }) {
            // Remote wins on cold sign-in — same bootstrap direction as wallets/shift types.
            val entities = mutableListOf<CategoryEntity>()
            (remoteCategories["income"] as? List<*>)?.forEach { name ->
                (name as? String)?.let { entities += CategoryEntity(id = UUID.randomUUID().toString(), type = "INCOME", name = it) }
            }
            (remoteCategories["expense"] as? List<*>)?.forEach { name ->
                (name as? String)?.let { entities += CategoryEntity(id = UUID.randomUUID().toString(), type = "EXPENSE", name = it) }
            }
            db.categoryDao().replaceAll(entities)
            doc.synced(uid, profileId, "categories", entities.toRemoteCategories())
        } else {
            // First-time account (no finance doc yet, or one predating categories
            // syncing) — push this device's local categories up as the seed.
            doc.seed(uid, profileId, localCategories())
        }
    }

    // Second slice of the `finance` doc's category-adjacent state: `subcategories`
    // (js/state.js's AppState.subcategories, `Record<subKey(type,name), string[]>`
    // — js/core.js's subKey(type,name) => `${type}:${name}`, with `type` the
    // PWA's own lowercase 'income'/'expense' string, NOT Android's uppercase
    // TxType.name). This lower/upper-case translation is the one real gotcha
    // here — get it wrong and every subcategory silently fails to round-trip
    // with a real PWA account even though it round-trips fine
    // Android-to-Android. Goes through FinanceDoc too.
    suspend fun syncSubcategoriesOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remoteSubs = doc.read(uid, profileId)["subcategories"] as? Map<*, *>
        if (remoteSubs != null) {
            val entities = mutableListOf<SubcategoryEntity>()
            remoteSubs.forEach { (key, names) ->
                val parts = (key as? String)?.split(":", limit = 2) ?: return@forEach
                if (parts.size != 2) return@forEach
                val type = parts[0].uppercase()
                val categoryName = parts[1]
                (names as? List<*>)?.forEach { name ->
                    (name as? String)?.let { entities += SubcategoryEntity(categoryType = type, categoryName = categoryName, name = it) }
                }
            }
            db.subcategoryDao().replaceAll(entities)
            doc.synced(uid, profileId, "subcategories", entities.toRemoteSubcategories())
        } else {
            doc.seed(uid, profileId, localSubcategories())
        }
    }

    // Third slice of the `finance` doc's category-adjacent state:
    // `categoryIcons` (js/state.js's AppState.categoryIcons, `Record<name,
    // iconName>` — confirmed by reading js/settings-managers.js's
    // selectCategoryIcon()). No type prefix, same as budgets — see
    // CategoryIconEntity's own doc comment for why a name-only key matches
    // the PWA's own (lack of) type-scoping here. Goes through FinanceDoc too.
    suspend fun syncCategoryIconsOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val remoteIcons = doc.read(uid, profileId)["categoryIcons"] as? Map<*, *>
        if (remoteIcons != null) {
            val entities = remoteIcons.mapNotNull { (name, icon) ->
                val categoryName = name as? String ?: return@mapNotNull null
                val iconName = icon as? String ?: return@mapNotNull null
                CategoryIconEntity(categoryName, iconName)
            }
            db.categoryIconDao().replaceAll(entities)
            doc.synced(uid, profileId, "categoryIcons", entities.associate { it.categoryName to it.iconName })
        } else {
            doc.seed(uid, profileId, localIcons())
        }
    }

    private suspend fun localCategories(): Map<String, Any?> = mapOf("categories" to db.categoryDao().getAllOnce().toRemoteCategories())
    private suspend fun localSubcategories(): Map<String, Any?> = mapOf("subcategories" to db.subcategoryDao().getAllOnce().toRemoteSubcategories())
    private suspend fun localIcons(): Map<String, Any?> = mapOf("categoryIcons" to db.categoryIconDao().getAllOnce().associate { it.categoryName to it.iconName })
    suspend fun local(): Map<String, Any?> = localCategories() + localSubcategories() + localIcons()

    suspend fun saveCategoriesSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, localCategories())

    suspend fun saveSubcategoriesSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, localSubcategories())

    suspend fun saveCategoriesAndSubcategoriesSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) =
        doc.save(uid, profileId, localCategories() + localSubcategories())

    suspend fun saveCategoryIconsSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = doc.save(uid, profileId, localIcons())

    /**
     * A rename or delete: the category lists plus only what [change] touched.
     * It used to write every transaction of the profile whole from Room, so a
     * phone that was offline undid another device's edits and brought back
     * operations deleted there (audit 2026-12-22, SYN-1), while the renamed
     * limits and recurring payments never reached the cloud at all (SYN-2).
     */
    suspend fun saveCategoryChange(uid: String, profileId: String, change: FinanceRepository.CategoryChange) {
        doc.save(uid, profileId, buildMap {
            putAll(local())
            if (change.budgets) put("budgets", db.budgetDao().getAllOnce().associate { it.category to it.amount })
            if (change.recurring) put("recurring", db.recurringDao().getAllOnce().map { it.toRemoteMap() })
            if (change.autoRules) put("autoRules", db.autoRuleDao().getAllOnce().map { it.toRemoteMap() })
        })
        val newName = change.newName ?: return
        val txCollection = doc.transactions(uid, profileId)
        // One update per doc, not a batch: a batch fails as a whole when one of
        // its operations was meanwhile deleted on another device.
        change.transactionIds.forEach { id ->
            txCollection.document(id).update(mapOf("category" to newName, "updatedAt" to System.currentTimeMillis()))
                .enqueueUnlessDeleted()
        }
    }
}

private fun List<CategoryEntity>.toRemoteCategories(): Map<String, Any?> = mapOf(
    "income" to filter { it.type == "INCOME" }.map { it.name },
    "expense" to filter { it.type == "EXPENSE" }.map { it.name },
)

private fun List<SubcategoryEntity>.toRemoteSubcategories(): Map<String, Any?> =
    groupBy({ "${it.categoryType.lowercase()}:${it.categoryName}" }, { it.name })
