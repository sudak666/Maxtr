package ua.rytm.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import androidx.room.withTransaction
import ua.rytm.app.data.local.BudgetEntity
import ua.rytm.app.data.local.AutoRuleEntity
import ua.rytm.app.data.local.CategoryEntity
import ua.rytm.app.data.local.CategoryIconEntity
import ua.rytm.app.data.local.GoalEntity
import ua.rytm.app.data.local.RecurringEntity
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.SubcategoryEntity
import ua.rytm.app.data.local.TagEntity
import ua.rytm.app.data.local.TransactionEntity
import ua.rytm.app.data.local.WalletEntity
import ua.rytm.app.ui.screens.finance.Goal
import ua.rytm.app.ui.screens.finance.Recurring
import ua.rytm.app.ui.screens.finance.Tag
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import ua.rytm.app.ui.screens.finance.Wallet

// Mirrors js/core.js's SEED_RATES — the fallback used when a currency code
// has no synced rate yet (a brand-new account before its first FX-widget
// load, or a currency the account owner never manually rated).
val SEED_RATES = mapOf("USD" to 41.0, "EUR" to 44.0, "GBP" to 51.0, "PLN" to 10.5, "AED" to 12.35, "AUD" to 31.86, "AZN" to 26.68, "BDT" to 0.3656, "CAD" to 32.47, "CHF" to 55.13, "CNY" to 6.82, "CZK" to 2.08, "DKK" to 6.78, "DZD" to 0.3343, "EGP" to 0.8096, "GEL" to 17.48, "HKD" to 5.78, "HUF" to 0.1384, "IDR" to 0.0025, "ILS" to 14.49, "INR" to 0.4776, "JPY" to 0.2886, "KRW" to 0.034, "KZT" to 0.1001, "LBP" to 0.0005, "MDL" to 2.52, "MXN" to 2.4, "MYR" to 11.18, "NOK" to 4.91, "NZD" to 25.56, "RON" to 9.48, "RSD" to 0.4312, "SAR" to 12.08, "SEK" to 4.61, "SGD" to 35.48, "THB" to 1.34, "TND" to 15.09, "TRY" to 0.908, "VND" to 0.0018, "ZAR" to 2.72)
val MAIN_CURRENCIES = listOf("USD", "EUR", "GBP", "PLN")

fun convertCurrencyAmount(amount: Double, from: String, to: String, rates: Map<String, Double>): Double {
    if (from == to) return amount
    val fromRate = rates[from] ?: SEED_RATES[from] ?: 1.0
    val toRate = rates[to] ?: SEED_RATES[to] ?: 1.0
    return Math.round(amount * fromRate / toRate * 100) / 100.0
}

// Mirrors js/core.js's subKey(type,name) => `${type}:${name}` — the PWA's own
// composite key for AppState.subcategories, since a category name alone isn't
// unique across income/expense.
fun subKey(type: String, name: String) = "$type:$name"

/** Key of a subcategory limit in `budgets`. Clients that only match category names skip it. */
const val SUB_BUDGET_SEPARATOR = " › "
fun subBudgetKey(category: String, subcategory: String) = "$category$SUB_BUDGET_SEPARATOR$subcategory"

private val ukCollator: java.text.Collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("uk"))

/** Alphabetical the Ukrainian way, «Інше» last (Room's byte order put «Інше» first). */
val categoryOrder: Comparator<CategoryEntity> = compareBy<CategoryEntity> { it.name == BuiltinCategories.OTHER }
    .thenComparator { a, b -> ukCollator.compare(a.name, b.name) }

// Real persistence backing FinanceViewModel — see ANDROID_MIGRATION.md §2/§7
// and FINANCE_SCREEN_SPEC.md §8 for what this replaces (the old in-memory
// SampleFinanceData-only state). seedIfEmpty() uses SampleFinanceData as
// bootstrap content for a genuinely-empty local Room table, harmlessly
// overwritten by the real Firestore cold-sync that runs right after (see
// MainActivity's LaunchedEffect) for any domain that has one.
class FinanceRepository(private val db: RytmDatabase) {

    val wallets: Flow<List<Wallet>> = db.walletDao().observeAll().map { list -> list.map { it.toDomain() } }
    val transactions: Flow<List<Transaction>> = db.transactionDao().observeAll().map { list -> list.map { it.toDomain() } }

    /** name -> TxType, per category — mirrors AppState.categories[type] (js/state.js). */
    val categoriesByType: Flow<Map<TxType, List<String>>> = db.categoryDao().observeAll().map { list ->
        list.sortedWith(categoryOrder).groupBy { TxType.valueOf(it.type) }.mapValues { (_, entities) -> entities.map { it.name } }
    }

    /** id+name pairs, for the manager screen (delete needs the id; the tx form only needs names). */
    val categoryEntriesByType: Flow<Map<TxType, List<Pair<String, String>>>> = db.categoryDao().observeAll().map { list ->
        list.sortedWith(categoryOrder).groupBy { TxType.valueOf(it.type) }.mapValues { (_, entities) -> entities.map { it.id to it.name } }
    }

    /** subKey(type,name) -> subcategory names — mirrors AppState.subcategories (js/core.js's subKey()). */
    val subcategoriesByKey: Flow<Map<String, List<String>>> = db.subcategoryDao().observeAll().map { list ->
        list.groupBy { subKey(it.categoryType, it.categoryName) }.mapValues { (_, entities) -> entities.map { it.name } }
    }

    /** expense category name -> monthly limit — mirrors AppState.budgets (js/state.js). */
    val budgets: Flow<Map<String, Double>> = db.budgetDao().observeAll().map { list -> list.associate { it.category to it.amount } }

    /** mirrors AppState.tags (js/state.js). */
    val tags: Flow<List<Tag>> = db.tagDao().observeAll().map { list -> list.map { Tag(it.id, it.name, it.colorHex) } }
    val autoRules: Flow<List<AutoRuleEntity>> = db.autoRuleDao().observeAll()

    /** category name -> manual icon-name override — mirrors AppState.categoryIcons (js/state.js). */
    val categoryIcons: Flow<Map<String, String>> = db.categoryIconDao().observeAll().map { list -> list.associate { it.categoryName to it.iconName } }

    /** mirrors AppState.recurring (js/state.js). */
    val recurring: Flow<List<Recurring>> = db.recurringDao().observeAll().map { list -> list.map { it.toDomain() } }

    /** mirrors AppState.goals (js/state.js). */
    val goals: Flow<List<Goal>> = db.goalDao().observeAll().map { list -> list.map { Goal(it.id, it.walletId, it.targetAmount, it.targetDate) } }

    /** currency code -> rate to UAH — mirrors AppState.currencyRates (js/core.js). */
    val currencyRates: Flow<Map<String, Double>> = db.currencyRateDao().observeAll().map { list -> list.associate { it.code to it.rateToUah } }

    /** Expenses per date in UAH — the Shifts calendar's daily spending dots and insight. */
    val expensesUahByDate: Flow<Map<String, Double>> = kotlinx.coroutines.flow.combine(transactions, currencyRates) { txs, rates ->
        txs.asSequence()
            .filter { it.type == ua.rytm.app.ui.screens.finance.TxType.EXPENSE }
            .groupBy({ it.date }, { convertCurrency(it.amount, it.currency, "UAH", rates) })
            .mapValues { (_, v) -> v.sum() }
    }

    suspend fun seedIfEmpty() {
        if (db.walletDao().count() == 0) {
            db.walletDao().insertAll(
                listOf(
                    WalletEntity("w_card", "Картка", 0xFF1A8BA4, "UAH", "card"),
                    WalletEntity("w_cash", "Готівка", 0xFFF59E0B, "UAH", "banknote"),
                ),
            )
        }
        if (db.categoryDao().count() == 0) seedPresetCategories()
    }

    private suspend fun seedPresetCategories() {
        db.categoryDao().insertAll(TxType.entries.filter { it != TxType.TRANSFER }.flatMap { type ->
            PresetCategories.of(type.name).map { CategoryEntity(java.util.UUID.randomUUID().toString(), type.name, it.name) }
        })
        db.subcategoryDao().insertAll(presetSubcategories())
    }

    private fun presetSubcategories(): List<SubcategoryEntity> = TxType.entries.filter { it != TxType.TRANSFER }.flatMap { type ->
        PresetCategories.of(type.name).flatMap { p -> p.subcategories.map { (sub, _) -> SubcategoryEntity(type.name, p.name, sub) } }
    }

    /**
     * Adds whatever of the ready-made set this profile lacks; never renames or
     * removes anything. Returns how many categories and subcategories were added.
     */
    suspend fun mergePresetCategories(): Int = db.withTransaction {
        val have = db.categoryDao().getAllOnce().map { it.type to it.name }.toSet()
        val newCategories = TxType.entries.filter { it != TxType.TRANSFER }.flatMap { type ->
            PresetCategories.of(type.name).filter { (type.name to it.name) !in have }
                .map { CategoryEntity(java.util.UUID.randomUUID().toString(), type.name, it.name) }
        }
        val haveSubs = db.subcategoryDao().getAllOnce().map { Triple(it.categoryType, it.categoryName, it.name) }.toSet()
        val newSubs = presetSubcategories().filter { Triple(it.categoryType, it.categoryName, it.name) !in haveSubs }
        db.categoryDao().insertAll(newCategories)
        db.subcategoryDao().insertAll(newSubs)
        newCategories.size + newSubs.size
    }

    /** Fresh-profile defaults: two wallets and the ready-made category set (PresetCategories); no sample transactions. */
    suspend fun seedFreshProfileDefaults() {
        db.walletDao().insertAll(
            listOf(
                WalletEntity("w_card", "Картка", 0xFF1A8BA4, "UAH", "card"),
                WalletEntity("w_cash", "Готівка", 0xFFF59E0B, "UAH", "banknote"),
            ),
        )
        seedPresetCategories()
    }

    /** Mirrors addCategory()'s duplicate-name guard in js/settings-managers.js. Returns false if the name already exists for that type. */
    suspend fun addCategory(type: TxType, name: String): Boolean {
        require(name.isNotBlank() && name.length <= 120) { "Category name must contain 1..120 characters" }
        if (db.categoryDao().countByTypeAndName(type.name, name) > 0) return false
        db.categoryDao().insert(CategoryEntity(id = java.util.UUID.randomUUID().toString(), type = type.name, name = name))
        return true
    }

    // Cascades the rename into subcategories, budgets, recurring AND
    // categoryIcons — mirrors js/settings-managers.js's renameCategory()
    // moving AppState.subcategories[subKey(type,oldName)]/
    // AppState.budgets[oldName]/every AppState.recurring entry of this
    // type+name/AppState.categoryIcons[oldName] to the new key.
    //
    // Limits belong to expense categories only, and an icon is shared by both
    // types' category of that name («Інше» is in both preset sets), so neither
    // may follow a rename of the other type's namesake. A leftover limit or
    // subcategory under the new name (no such category exists) is replaced.
    suspend fun renameCategory(id: String, type: TxType, newName: String): CategoryChange = db.withTransaction {
        require(newName.isNotBlank() && newName.length <= 120) { "Category name must contain 1..120 characters" }
        val old = db.categoryDao().getById(id)
        db.categoryDao().insert(CategoryEntity(id = id, type = type.name, name = newName))
        if (old == null || old.name == newName) return@withTransaction CategoryChange()
        db.subcategoryDao().deleteAllForCategory(type.name, newName)
        db.subcategoryDao().renameCategoryName(type.name, old.name, newName)
        if (type == TxType.EXPENSE) {
            deleteLimits(newName)
            db.budgetDao().renameCategory(old.name, newName)
            db.budgetDao().renameSubLimits(old.name + SUB_BUDGET_SEPARATOR, newName + SUB_BUDGET_SEPARATOR)
        }
        val categories = db.categoryDao().getAllOnce()
        val icons = db.categoryIconDao().getAllOnce().associate { it.categoryName to it.iconName }
        val namesakeHasIcon = newName in icons && categories.any { it.id != id && it.name == newName }
        icons[old.name]?.let { icon -> if (!namesakeHasIcon) db.categoryIconDao().insert(CategoryIconEntity(newName, icon)) }
        if (categories.none { it.name == old.name }) db.categoryIconDao().deleteForCategory(old.name)
        val recurring = db.recurringDao().renameCategory(type.name, old.name, newName)
        val rules = db.autoRuleDao().renameCategory(type.name, old.name, newName)
        val moved = db.transactionDao().idsInCategory(type.name, old.name)
        db.transactionDao().renameCategory(type.name, old.name, newName)
        CategoryChange(newName, moved, budgets = type == TxType.EXPENSE, recurring = recurring > 0, autoRules = rules > 0)
    }

    private suspend fun deleteLimits(category: String) {
        db.budgetDao().deleteByCategory(category)
        db.budgetDao().deleteSubLimits(category + SUB_BUDGET_SEPARATOR)
    }

    /** What a category edit touched besides the category lists, so that only this is written to the cloud. */
    data class CategoryChange(
        val newName: String? = null,
        val transactionIds: List<String> = emptyList(),
        val budgets: Boolean = false,
        val recurring: Boolean = false,
        val autoRules: Boolean = false,
    )

    // Cascades the delete into subcategories, budgets AND categoryIcons —
    // mirrors js/settings-managers.js's deleteCategory() cascade (see
    // CategoryEntity's own doc comment, updated now that this cascade is
    // actually implemented). Deliberately does NOT cascade into recurring —
    // confirmed by reading deleteCategory() itself, which only ever touches
    // budgets/subcategories/categoryIcons, never AppState.recurring (only
    // renameCategory() reaches that far — see RecurringEntities.kt's own
    // doc comment for the same distinction already made there).
    suspend fun deleteCategory(id: String): CategoryChange = db.withTransaction {
        val category = db.categoryDao().getById(id) ?: return@withTransaction CategoryChange()
        db.categoryDao().deleteById(id)
        db.subcategoryDao().deleteAllForCategory(category.type, category.name)
        val isExpense = category.type == TxType.EXPENSE.name
        if (isExpense) deleteLimits(category.name)
        if (db.categoryDao().getAllOnce().none { it.name == category.name }) db.categoryIconDao().deleteForCategory(category.name)
        CategoryChange(budgets = isExpense)
    }

    /** Mirrors addSubcategory()'s duplicate-name guard in js/settings-managers.js. Returns false if the name already exists under that category. */
    suspend fun addSubcategory(type: TxType, categoryName: String, name: String): Boolean {
        require(name.isNotBlank() && name.length <= 120) { "Subcategory name must contain 1..120 characters" }
        if (db.subcategoryDao().countOne(type.name, categoryName, name) > 0) return false
        db.subcategoryDao().insert(SubcategoryEntity(categoryType = type.name, categoryName = categoryName, name = name))
        return true
    }

    /** Its limit goes too, or it would come back with a subcategory of the same name. */
    suspend fun deleteSubcategory(type: TxType, categoryName: String, name: String) = db.withTransaction {
        db.subcategoryDao().deleteOne(type.name, categoryName, name)
        if (type == TxType.EXPENSE) db.budgetDao().deleteByCategory(subBudgetKey(categoryName, name))
    }

    // Mirrors js/settings-managers.js's selectCategoryIcon(): sets a manual
    // icon override for the given category name.
    suspend fun setCategoryIcon(categoryName: String, iconName: String) {
        db.categoryIconDao().insert(ua.rytm.app.data.local.CategoryIconEntity(categoryName, iconName))
    }

    suspend fun categorySnapshot(): List<CategoryEntity> = db.categoryDao().getAllOnce()
    suspend fun subcategorySnapshot(): List<SubcategoryEntity> = db.subcategoryDao().getAllOnce()
    suspend fun categoryIconSnapshot(): List<CategoryIconEntity> = db.categoryIconDao().getAllOnce()
    suspend fun categoryBudgetSnapshot(): List<BudgetEntity> = db.budgetDao().getAllOnce()
    suspend fun categoryRecurringSnapshot(): List<RecurringEntity> = db.recurringDao().getAllOnce()
    suspend fun categoryTransactionSnapshot(): List<TransactionEntity> = db.transactionDao().getAllOnce()

    suspend fun restoreCategoryMutationSnapshot(
        categories: List<CategoryEntity>,
        subcategories: List<SubcategoryEntity>,
        icons: List<CategoryIconEntity>,
        budgets: List<BudgetEntity>,
        recurring: List<RecurringEntity>,
        transactions: List<TransactionEntity>,
    ) = db.withTransaction {
        db.categoryDao().replaceAll(categories)
        db.subcategoryDao().replaceAll(subcategories)
        db.categoryIconDao().replaceAll(icons)
        db.budgetDao().replaceAll(budgets)
        db.recurringDao().replaceAll(recurring)
        db.transactionDao().replaceAll(transactions)
    }

    // Mirrors js/settings-managers.js's updateBudget(): a limit <=0 removes the
    // row entirely rather than being stored as a zero-or-negative value.
    suspend fun setBudget(category: String, amount: Double) {
        requireValidStoredAmount(amount, "budget")
        if (amount <= 0) db.budgetDao().deleteByCategory(category) else db.budgetDao().upsert(BudgetEntity(category, amount))
    }

    suspend fun budgetRollbackSnapshot(): List<BudgetEntity> = db.budgetDao().getAllOnce()
    suspend fun budgetSnapshot(): List<BudgetEntity> = budgetRollbackSnapshot()
    suspend fun replaceBudgets(budgets: List<BudgetEntity>) = db.budgetDao().replaceAll(budgets)

    // Mirrors js/finance.js's addTag() — color picked by rotating PALETTE, same
    // as ShiftTypeDao's own creation convention (no interactive color picker yet).
    suspend fun addTag(name: String, colorHex: Long): String {
        val id = java.util.UUID.randomUUID().toString()
        db.tagDao().insert(TagEntity(id = id, name = name, colorHex = colorHex))
        return id
    }

    suspend fun renameTag(id: String, newName: String, colorHex: Long) {
        db.tagDao().update(TagEntity(id = id, name = newName, colorHex = colorHex))
    }

    // Mirrors js/finance.js's deleteTag(): strips the id from every transaction
    // that referenced it, not just the tags table row itself.
    suspend fun deleteTag(id: String) {
        db.tagDao().deleteById(id)
        db.transactionDao().getAllOnce().forEach { tx ->
            if (tx.tags.split(",").contains(id)) {
                val remaining = tx.tags.split(",").filter { it.isNotBlank() && it != id }
                db.transactionDao().upsert(tx.copy(tags = remaining.joinToString(",")))
            }
        }
    }

    data class TagsRollbackSnapshot(val tags: List<TagEntity>, val transactions: List<TransactionEntity>)

    suspend fun tagsRollbackSnapshot() = TagsRollbackSnapshot(db.tagDao().getAllOnce(), db.transactionDao().getAllOnce())

    suspend fun restoreTagsSnapshot(snapshot: TagsRollbackSnapshot) = db.withTransaction {
        db.tagDao().replaceAll(snapshot.tags)
        db.transactionDao().replaceAll(snapshot.transactions)
    }

    /** Saved only from the filled-in form: no blank draft rule is left behind. */
    suspend fun addAutoRule(type: String, keyword: String, category: String): AutoRuleEntity {
        val current = db.autoRuleDao().getAllOnce()
        return AutoRuleEntity(java.util.UUID.randomUUID().toString(), type, keyword.trim(), category, current.size).also { db.autoRuleDao().upsert(it) }
    }

    suspend fun updateAutoRule(rule: AutoRuleEntity) = db.autoRuleDao().upsert(rule)
    suspend fun deleteAutoRule(id: String) = db.autoRuleDao().deleteById(id)

    suspend fun upsertTransaction(transaction: Transaction) {
        requireValidStoredAmount(transaction.amount)
        transaction.targetAmount?.let { requireValidStoredAmount(it, "targetAmount") }
        db.transactionDao().upsert(transaction.toEntity())
    }

    suspend fun deleteTransaction(id: String) {
        db.transactionDao().deleteById(id)
    }

    suspend fun addWallet(wallet: Wallet) {
        db.walletDao().insert(wallet.toEntity())
    }

    suspend fun updateWallet(wallet: Wallet) {
        db.walletDao().update(wallet.toEntity())
    }

    // Mirrors walletInUse() in js/settings-managers.js: `AppState.transactions.some(t=>
    // t.wallet===id||t.targetWallet===id) || AppState.recurring.some(r=>r.wallet===id)`.
    // Was transactions-only before recurring was ported (step 24's predecessor left this
    // disclosed) — now checks both, same as the PWA.
    suspend fun isWalletInUse(id: String): Boolean = db.transactionDao().countUsingWallet(id) > 0 || db.recurringDao().countUsingWallet(id) > 0

    suspend fun walletCount(): Int = db.walletDao().count()

    suspend fun deleteWallet(id: String) {
        db.walletDao().deleteById(id)
    }

    /** Operations plus recurring payments that still point at [id]. */
    suspend fun walletUseCount(id: String): Int = db.transactionDao().countUsingWallet(id) + db.recurringDao().countUsingWallet(id)

    /** Wallets on the other side of a transfer with [id]: moving there would make a transfer to itself. */
    suspend fun transferCounterparts(id: String): Set<String> = db.transactionDao().usingWallet(id)
        .filter { it.targetWalletId != null }
        .mapNotNull { if (it.walletId == id) it.targetWalletId else it.walletId }
        .toSet()

    /**
     * Moves every operation and recurring payment of [from] to [to] and deletes
     * [from]. Its opening balance and its goals go along (audit 2026-12-22,
     * MON-6): the capital used to change by the opening balance. Returns the
     * changed transactions for the cloud write.
     */
    suspend fun moveWalletAndDelete(from: String, to: String): List<TransactionEntity> = db.withTransaction {
        val moved = db.transactionDao().usingWallet(from).map {
            it.copy(
                walletId = if (it.walletId == from) to else it.walletId,
                targetWalletId = if (it.targetWalletId == from) to else it.targetWalletId,
            )
        }
        if (moved.isNotEmpty()) db.transactionDao().insertAll(moved)
        db.recurringDao().usingWallet(from).forEach { db.recurringDao().update(it.copy(walletId = to)) }
        db.goalDao().getAllOnce().filter { it.walletId == from }.forEach { db.goalDao().update(it.copy(walletId = to)) }
        val wallets = db.walletDao().getAllOnce()
        val opening = wallets.firstOrNull { it.id == from }?.openingBalance ?: 0.0
        wallets.firstOrNull { it.id == to }?.let { db.walletDao().update(it.copy(openingBalance = kotlin.math.round((it.openingBalance + opening) * 100) / 100)) }
        db.walletDao().deleteById(from)
        moved
    }

    suspend fun replaceWallets(wallets: List<Wallet>) {
        db.walletDao().replaceAll(wallets.map { it.toEntity() })
    }

    suspend fun walletSnapshot(): List<Wallet> = db.walletDao().getAllOnce().map { it.toDomain() }

    /**
     * Saved only from the filled-in form, never as a silent draft (a draft used
     * to take the first wallet). A start date in the past moves forward, so
     * nothing is added back-dated.
     */
    suspend fun addRecurring(type: TxType, amount: Double, category: String, walletId: String, frequency: String, startDate: java.time.LocalDate, comment: String) {
        requireValidStoredAmount(amount, "recurring amount")
        val anchor = startDate.dayOfMonth
        val first = firstDueFrom(startDate, frequency, anchor, java.time.LocalDate.now())
        db.recurringDao().insert(
            RecurringEntity(
                id = java.util.UUID.randomUUID().toString(),
                type = type.name,
                amount = amount,
                category = category,
                walletId = walletId,
                frequency = frequency,
                nextDate = first.toString(),
                active = true,
                comment = comment.trim(),
                anchorDay = anchor,
            ),
        )
    }

    /** A detected subscription (SubscriptionDetector) turned into a real recurring payment. */
    suspend fun addRecurringFrom(c: ua.rytm.app.ui.screens.finance.SubscriptionDetector.Candidate) {
        db.recurringDao().insert(
            RecurringEntity(
                id = java.util.UUID.randomUUID().toString(),
                type = TxType.EXPENSE.name,
                amount = c.amount,
                category = c.category,
                walletId = c.walletId,
                frequency = c.frequency,
                nextDate = c.nextDate,
                active = true,
                comment = c.comment,
                anchorDay = runCatching { java.time.LocalDate.parse(c.nextDate).dayOfMonth }.getOrNull(),
            ),
        )
    }

    suspend fun deleteRecurring(id: String) {
        db.recurringDao().deleteById(id)
    }

    suspend fun updateRecurringAmount(recurring: Recurring, amount: Double) {
        requireValidStoredAmount(amount, "recurring amount")
        db.recurringDao().update(recurring.copy(amount = amount).toEntity())
    }

    // Mirrors updateRecurring()'s 'type' branch (js/settings-managers.js): switching
    // type resets category to the first category of the new type, same reasoning as
    // TransactionFormSheet's own type-switch category reset.
    suspend fun updateRecurringType(recurring: Recurring, type: TxType) {
        val newCategory = db.categoryDao().getAllOnce().firstOrNull { it.type == type.name }?.name ?: BuiltinCategories.OTHER
        db.recurringDao().update(recurring.copy(type = type, category = newCategory).toEntity())
    }

    suspend fun updateRecurringCategory(recurring: Recurring, category: String) {
        db.recurringDao().update(recurring.copy(category = category).toEntity())
    }

    suspend fun updateRecurringWallet(recurring: Recurring, walletId: String) {
        db.recurringDao().update(recurring.copy(walletId = walletId).toEntity())
    }

    suspend fun updateRecurringFrequency(recurring: Recurring, frequency: String) {
        db.recurringDao().update(recurring.copy(frequency = frequency).toEntity())
    }

    suspend fun updateRecurringNextDate(recurring: Recurring, nextDate: String) {
        val picked = runCatching { java.time.LocalDate.parse(nextDate) }.getOrNull() ?: return
        val day = picked.dayOfMonth
        val first = firstDueFrom(picked, recurring.frequency, day, java.time.LocalDate.now())
        db.recurringDao().update(recurring.copy(nextDate = first.toString(), anchorDay = day).toEntity())
    }

    suspend fun updateRecurringActive(recurring: Recurring, active: Boolean) {
        db.recurringDao().update(recurring.copy(active = active).toEntity())
    }

    suspend fun recurringSnapshot(): List<RecurringEntity> = db.recurringDao().getAllOnce()
    suspend fun replaceRecurring(recurring: List<RecurringEntity>) = db.recurringDao().replaceAll(recurring)

    /** Saved only from the filled-in form: the user picks the wallet and target. */
    suspend fun addGoal(walletId: String, targetAmount: Double, targetDate: String) {
        requireValidStoredAmount(targetAmount, "goal target")
        db.goalDao().insert(GoalEntity(id = java.util.UUID.randomUUID().toString(), walletId = walletId, targetAmount = targetAmount, targetDate = targetDate.trim()))
    }

    suspend fun deleteGoal(id: String) {
        db.goalDao().deleteById(id)
    }

    suspend fun updateGoalWallet(goal: Goal, walletId: String) {
        db.goalDao().update(GoalEntity(goal.id, walletId, goal.targetAmount, goal.targetDate))
    }

    suspend fun updateGoalTargetAmount(goal: Goal, targetAmount: Double) {
        requireValidStoredAmount(targetAmount, "goal target")
        db.goalDao().update(GoalEntity(goal.id, goal.walletId, targetAmount, goal.targetDate))
    }

    suspend fun updateGoalTargetDate(goal: Goal, targetDate: String) {
        db.goalDao().update(GoalEntity(goal.id, goal.walletId, goal.targetAmount, targetDate))
    }

    suspend fun goalsSnapshot(): List<Goal> = db.goalDao().getAllOnce().map { Goal(it.id, it.walletId, it.targetAmount, it.targetDate) }

    suspend fun replaceGoals(goals: List<Goal>) {
        db.goalDao().replaceAll(goals.map { GoalEntity(it.id, it.walletId, it.targetAmount, it.targetDate) })
    }

    // Mirrors js/core.js's convertCurrency(): cross-rate via UAH as the base,
    // falling back to SEED_RATES when no synced rate exists for a code yet.
    fun convertCurrency(amount: Double, from: String, to: String, rates: Map<String, Double>): Double {
        return convertCurrencyAmount(amount, from, to, rates)
    }

    companion object {
        // Mirrors js/analytics-csv.js's computeWalletBalances() — shared by
        // FinanceViewModel (hero balance/wallet chips) and
        // GoalsManagerViewModel (a goal's "saved" amount is its linked
        // wallet's own current balance, not a separate accumulator).
        fun walletBalance(transactions: List<Transaction>, walletId: String, opening: Double = 0.0): Double {
            var balance = opening
            transactions.forEach { t ->
                when (t.type) {
                    TxType.INCOME -> if (t.walletId == walletId) balance += t.amount
                    TxType.EXPENSE -> if (t.walletId == walletId) balance -= t.amount
                    TxType.TRANSFER -> {
                        if (t.walletId == walletId) balance -= t.amount
                        if (t.targetWalletId == walletId) balance += (t.targetAmount ?: t.amount)
                    }
                }
            }
            return balance
        }

        /**
         * [walletId]'s balance right after [tx], in history order (date, then
         * createdAt — the same order the list shows). [tx] may be unsaved: any
         * stored copy with the same id is replaced by it.
         */
        fun balanceAfter(transactions: List<Transaction>, walletId: String, tx: Transaction, opening: Double = 0.0): Double {
            val upTo = transactions.filter { t ->
                t.id != tx.id && (t.date < tx.date || (t.date == tx.date && t.createdAt <= tx.createdAt))
            }
            return walletBalance(upTo + tx, walletId, opening)
        }

        /** Every transaction's [balanceAfter] for its own (source) wallet, in one pass. */
        fun runningBalances(transactions: List<Transaction>, openings: Map<String, Double> = emptyMap()): Map<String, Double> {
            val balances = HashMap(openings)
            val out = HashMap<String, Double>(transactions.size)
            transactions.sortedWith(compareBy<Transaction> { it.date }.thenBy { it.createdAt }).forEach { t ->
                when (t.type) {
                    TxType.INCOME -> balances.merge(t.walletId, t.amount, Double::plus)
                    TxType.EXPENSE -> balances.merge(t.walletId, -t.amount, Double::plus)
                    TxType.TRANSFER -> {
                        balances.merge(t.walletId, -t.amount, Double::plus)
                        t.targetWalletId?.let { balances.merge(it, t.targetAmount ?: t.amount, Double::plus) }
                    }
                }
                out[t.id] = balances[t.walletId] ?: 0.0
            }
            return out
        }
    }


    // Mirrors js/color-picker.js's processRecurring(): materializes every active
    // recurring entry whose nextDate has fallen due (today or earlier) into a real
    // Transaction, advancing nextDate each time (guarded at 24 iterations/entry —
    // same guard as the PWA, protecting against a long-untouched nextDate spinning
    // through hundreds of daily occurrences in one go). Called once per cold-sync
    // sign-in (see MainActivity), same "runs on load, not continuously" scope as
    // the PWA's own call site inside fbLoadNow(). Local-only, same as every other
    // write in this app — Android has no continuous Firestore push yet (step 19's
    // disclosed scope), so newly materialized transactions stay local until the
    // remote catches up some other way.
    //
    // Two steps, so an occurrence another device already saved, edited or
    // deleted is never written over (audit 2026-12-22, SYN-3): [planRecurring]
    // changes nothing; the caller creates the missing docs in the cloud
    // (TransactionsSyncRepository.createMissingOccurrences) and passes what it
    // confirmed to [applyRecurring].
    /** [created]: due occurrences this device doesn't have. [advances]: the dates that move once they are saved. */
    class RecurringRun(val created: List<TransactionEntity>, val advances: List<RecurringAdvance>)

    /** [hasNew]: some of the dates passed are in [RecurringRun.created], so it waits for the cloud. */
    data class RecurringAdvance(val id: String, val from: String, val to: String, val hasNew: Boolean)

    /**
     * Stores [saved], the occurrences the cloud confirmed, and moves the dates.
     * Null = the cloud could not be asked (offline): payments with something new
     * keep their date and are tried again on the next sync. True if a date moved.
     */
    suspend fun applyRecurring(run: RecurringRun, saved: List<TransactionEntity>?): Boolean = db.withTransaction {
        if (!saved.isNullOrEmpty()) db.transactionDao().insertAll(saved)
        run.advances.filter { saved != null || !it.hasNew }.map { db.recurringDao().advance(it.id, it.from, it.to) }.sum() > 0
    }

    suspend fun planRecurring(): RecurringRun {
        val recurringList = db.recurringDao().getAllOnce()
        if (recurringList.isEmpty()) return RecurringRun(emptyList(), emptyList())
        val walletCurrency = db.walletDao().getAllOnce().associate { it.id to it.currency }
        val todayStr = java.time.LocalDate.now().toString()
        val newTx = mutableListOf<TransactionEntity>()
        val advances = mutableListOf<RecurringAdvance>()
        var added = 0
        // A charge already saved from the bank push stands for its occurrence
        // (RecurringBankMatch): the date is skipped, not recorded twice.
        val allTx = db.transactionDao().getAllOnce()
        val recorded = allTx.map { it.toMatchEntry() }
        val present = allTx.mapTo(HashSet()) { it.id }
        val taken = mutableSetOf<String>()
        // An expected income (ExpectedIncome) is never recorded here: its date
        // only moves past occurrences whose window has closed.
        val today = java.time.LocalDate.now()
        val expected = ExpectedIncome.statuses(
            recurringList.filter { it.active && it.amount > 0 && ExpectedIncome.isExpected(it.type, it.frequency) }
                .mapNotNull { it.toExpectedPlan(walletCurrency[it.walletId] ?: "UAH") },
            allTx.mapNotNull { it.toExpectedEntry() },
            today,
        )
        recurringList.forEach { r ->
            if (!r.active || r.amount <= 0) return@forEach
            if (ExpectedIncome.isExpected(r.type, r.frequency)) {
                val keep = expected[r.id]?.keep?.toString() ?: return@forEach
                if (keep != r.nextDate) advances += RecurringAdvance(r.id, r.nextDate, keep, hasNew = false)
                return@forEach
            }
            var nextDate = r.nextDate
            var guard = 0
            var hasNew = false
            while (nextDate <= todayStr && guard < 24) {
                if (recurringOccurrenceId(r.id, nextDate) in present) {
                    nextDate = nextRecurringDate(java.time.LocalDate.parse(nextDate), r.frequency, r.anchorDay).toString()
                    guard++
                    continue
                }
                val already = RecurringBankMatch.recordedChargeFor(
                    recorded, taken, r.frequency, r.type, r.walletId, r.amount, nextDate,
                    r.category.ifBlank { BuiltinCategories.OTHER }, r.comment,
                )
                if (already != null) {
                    taken += already.id
                    nextDate = nextRecurringDate(java.time.LocalDate.parse(nextDate), r.frequency, r.anchorDay).toString()
                    guard++
                    continue
                }
                newTx += TransactionEntity(
                    // Deterministic: every client (PWA, other phones, a shared
                    // profile's member) materializing the same occurrence writes the
                    // SAME doc instead of each adding its own copy.
                    id = recurringOccurrenceId(r.id, nextDate),
                    type = r.type,
                    amount = r.amount,
                    currency = walletCurrency[r.walletId] ?: "UAH",
                    date = nextDate,
                    walletId = r.walletId,
                    targetWalletId = null,
                    targetAmount = null,
                    targetCurrency = null,
                    category = r.category.ifBlank { BuiltinCategories.OTHER },
                    subcategory = null,
                    // "повторювана" — matches js/state.js's I18N.uk.recurring_comment_tag exactly.
                    comment = (if (r.comment.isNotBlank()) r.comment + " · " else "") + "повторювана",
                    tags = "",
                    createdAt = System.currentTimeMillis() + added,
                )
                nextDate = nextRecurringDate(java.time.LocalDate.parse(nextDate), r.frequency, r.anchorDay).toString()
                hasNew = true
                added++
                guard++
            }
            if (guard > 0) advances += RecurringAdvance(r.id, r.nextDate, nextDate, hasNew)
        }
        return RecurringRun(newTx, advances)
    }
}

internal fun TransactionEntity.toMatchEntry() =
    RecurringBankMatch.Entry(id, type, walletId, amount, date, category, comment)

internal fun RecurringEntity.toExpectedPlan(currency: String): ExpectedIncome.Plan? {
    val next = runCatching { java.time.LocalDate.parse(nextDate) }.getOrNull() ?: return null
    return ExpectedIncome.Plan(id, amount, currency, category.ifBlank { BuiltinCategories.OTHER }, comment, frequency, next, anchorDay)
}

internal fun TransactionEntity.toExpectedEntry(): ExpectedIncome.Entry? {
    val day = runCatching { java.time.LocalDate.parse(date.take(10)) }.getOrNull() ?: return null
    return ExpectedIncome.Entry(id, type, amount, currency, day, category, comment)
}

/** Shared with js/color-picker.js's processRecurring() — keep the format identical. */
internal fun recurringOccurrenceId(recurringId: String, date: String): String = "rec_${recurringId}_$date"

/**
 * An occurrence missing from the cloud although the cloud's schedule is already
 * past its date: another device recorded it and the user deleted it there.
 * [recurring] is the finance doc's `recurring` array.
 */
internal fun occurrenceSettledRemotely(tx: TransactionEntity, recurring: Any?): Boolean {
    val nextDate = (recurring as? List<*>)?.firstNotNullOfOrNull { item ->
        val map = item as? Map<*, *>
        (map?.get("nextDate") as? String)?.takeIf { recurringOccurrenceId("${map["id"]}", tx.date) == tx.id }
    }
    return nextDate != null && nextDate > tx.date
}
