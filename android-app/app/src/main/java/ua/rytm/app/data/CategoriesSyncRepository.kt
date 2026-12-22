package ua.rytm.app.data

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
// Uses SetOptions.merge(true) and only ever touches the `categories`/`updatedAt`
// keys — never a full-doc setDoc(..., {merge:false}) — so this can never wipe
// out subcategories/categoryIcons/budgets/tags/etc., none of which Android has
// Room models for yet (chesno not done, same disclosed scope as wallets/shift
// types before it).
class CategoriesSyncRepository(private val db: RytmDatabase, private val firestore: FirebaseFirestore) {

    private val saveMutex = Mutex()

    private fun financeDocRef(uid: String, profileId: String) =
        firestore.collection("users").document(uid).collection("max_tracker").document(profileDocName("finance", profileId))

    suspend fun syncCategoriesOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val docRef = financeDocRef(uid, profileId)
        val snapshot = docRef.get().await()
        val remoteCategories = snapshot.get("categories") as? Map<*, *>
        // An empty remote set is treated as "not seeded yet" (see switchProfile's fresh-profile seed).
        if (snapshot.exists() && remoteCategories != null && remoteCategories.values.any { (it as? List<*>)?.isNotEmpty() == true }) {
            // Remote wins on cold sign-in — same bootstrap direction as wallets/shift types.
            val entities = mutableListOf<CategoryEntity>()
            (remoteCategories["income"] as? List<*>)?.forEach { name ->
                (name as? String)?.let { entities += CategoryEntity(id = UUID.randomUUID().toString(), type = "INCOME", name = it) }
            }
            (remoteCategories["expense"] as? List<*>)?.forEach { name ->
                (name as? String)?.let { entities += CategoryEntity(id = UUID.randomUUID().toString(), type = "EXPENSE", name = it) }
            }
            db.categoryDao().replaceAll(entities)
        } else {
            // First-time account (no finance doc yet, or one predating categories
            // syncing) — push this device's local categories up as the seed.
            val local = db.categoryDao().getAllOnce()
            val remoteMap = mapOf(
                "income" to local.filter { it.type == "INCOME" }.map { it.name },
                "expense" to local.filter { it.type == "EXPENSE" }.map { it.name },
            )
            docRef.setFields(mapOf("categories" to remoteMap, "updatedAt" to System.currentTimeMillis())).enqueue()
        }
    }

    // Second slice of the `finance` doc's category-adjacent state: `subcategories`
    // (js/state.js's AppState.subcategories, `Record<subKey(type,name), string[]>`
    // — js/core.js's subKey(type,name) => `${type}:${name}`, with `type` the
    // PWA's own lowercase 'income'/'expense' string, NOT Android's uppercase
    // TxType.name). This lower/upper-case translation is the one real gotcha
    // here — get it wrong and every subcategory silently fails to round-trip
    // with a real PWA account even though it round-trips fine
    // Android-to-Android. Same SetOptions.merge() safety rule, touching only
    // `subcategories`/`updatedAt`.
    suspend fun syncSubcategoriesOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val docRef = financeDocRef(uid, profileId)
        val snapshot = docRef.get().await()
        val remoteSubs = snapshot.get("subcategories") as? Map<*, *>
        if (snapshot.exists() && remoteSubs != null) {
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
        } else {
            val local = db.subcategoryDao().getAllOnce()
            val remoteMap = local.groupBy({ "${it.categoryType.lowercase()}:${it.categoryName}" }, { it.name })
            docRef.setFields(mapOf("subcategories" to remoteMap, "updatedAt" to System.currentTimeMillis())).enqueue()
        }
    }

    // Third slice of the `finance` doc's category-adjacent state:
    // `categoryIcons` (js/state.js's AppState.categoryIcons, `Record<name,
    // iconName>` — confirmed by reading js/settings-managers.js's
    // selectCategoryIcon()). No type prefix, same as budgets — see
    // CategoryIconEntity's own doc comment for why a name-only key matches
    // the PWA's own (lack of) type-scoping here. Same SetOptions.merge()
    // safety rule, touching only `categoryIcons`/`updatedAt`.
    suspend fun syncCategoryIconsOnSignIn(uid: String, profileId: String = DEFAULT_PROFILE_ID) {
        val docRef = financeDocRef(uid, profileId)
        val snapshot = docRef.get().await()
        val remoteIcons = snapshot.get("categoryIcons") as? Map<*, *>
        if (snapshot.exists() && remoteIcons != null) {
            val entities = remoteIcons.mapNotNull { (name, icon) ->
                val categoryName = name as? String ?: return@mapNotNull null
                val iconName = icon as? String ?: return@mapNotNull null
                CategoryIconEntity(categoryName, iconName)
            }
            db.categoryIconDao().replaceAll(entities)
        } else {
            val local = db.categoryIconDao().getAllOnce()
            val remoteMap = local.associate { it.categoryName to it.iconName }
            docRef.setFields(mapOf("categoryIcons" to remoteMap, "updatedAt" to System.currentTimeMillis())).enqueue()
        }
    }

    suspend fun saveCategoriesSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = saveMutex.withLock {
        val local = db.categoryDao().getAllOnce()
        val remote = mapOf(
            "income" to local.filter { it.type == "INCOME" }.map { it.name },
            "expense" to local.filter { it.type == "EXPENSE" }.map { it.name },
        )
        financeDocRef(uid, profileId).setFields(mapOf("categories" to remote, "updatedAt" to System.currentTimeMillis())).enqueue()
    }

    suspend fun saveSubcategoriesSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = saveMutex.withLock {
        val remote = db.subcategoryDao().getAllOnce().groupBy({ "${it.categoryType.lowercase()}:${it.categoryName}" }, { it.name })
        financeDocRef(uid, profileId).setFields(mapOf("subcategories" to remote, "updatedAt" to System.currentTimeMillis())).enqueue()
    }

    suspend fun saveCategoriesAndSubcategoriesSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = saveMutex.withLock {
        val local = db.categoryDao().getAllOnce()
        financeDocRef(uid, profileId).setFields(mapOf(
            "categories" to mapOf(
                "income" to local.filter { it.type == "INCOME" }.map { it.name },
                "expense" to local.filter { it.type == "EXPENSE" }.map { it.name },
            ),
            "subcategories" to db.subcategoryDao().getAllOnce().groupBy({ "${it.categoryType.lowercase()}:${it.categoryName}" }, { it.name }),
            "updatedAt" to System.currentTimeMillis(),
        )).enqueue()
    }

    suspend fun saveCategoryIconsSnapshot(uid: String, profileId: String = DEFAULT_PROFILE_ID) = saveMutex.withLock {
        val remote = db.categoryIconDao().getAllOnce().associate { it.categoryName to it.iconName }
        financeDocRef(uid, profileId).setFields(mapOf("categoryIcons" to remote, "updatedAt" to System.currentTimeMillis())).enqueue()
    }

    /**
     * A rename or delete: the category lists plus only what [change] touched.
     * It used to write every transaction of the profile whole from Room, so a
     * phone that was offline undid another device's edits and brought back
     * operations deleted there (audit 2026-12-22, SYN-1), while the renamed
     * limits and recurring payments never reached the cloud at all (SYN-2).
     */
    suspend fun saveCategoryChange(uid: String, profileId: String, change: FinanceRepository.CategoryChange) = saveMutex.withLock {
        val categories = db.categoryDao().getAllOnce()
        val subcategories = db.subcategoryDao().getAllOnce()
        val icons = db.categoryIconDao().getAllOnce()
        financeDocRef(uid, profileId).setFields(buildMap {
            put("categories", mapOf(
                "income" to categories.filter { it.type == "INCOME" }.map { it.name },
                "expense" to categories.filter { it.type == "EXPENSE" }.map { it.name },
            ))
            put("subcategories", subcategories.groupBy({ "${it.categoryType.lowercase()}:${it.categoryName}" }, { it.name }))
            put("categoryIcons", icons.associate { it.categoryName to it.iconName })
            if (change.budgets) put("budgets", db.budgetDao().getAllOnce().associate { it.category to it.amount })
            if (change.recurring) put("recurring", db.recurringDao().getAllOnce().map { it.toRemoteMap() })
            if (change.autoRules) put("autoRules", db.autoRuleDao().getAllOnce().map { it.toRemoteMap() })
            put("updatedAt", System.currentTimeMillis())
        }).enqueue()
        val newName = change.newName ?: return@withLock
        val txCollection = financeDocRef(uid, profileId).collection("transactions")
        // One update per doc, not a batch: a batch fails as a whole when one of
        // its operations was meanwhile deleted on another device.
        change.transactionIds.forEach { id ->
            txCollection.document(id).update(mapOf("category" to newName, "updatedAt" to System.currentTimeMillis()))
                .enqueueUnlessDeleted()
        }
    }
}
