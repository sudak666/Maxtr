package ua.rytm.app.ui.screens.finance

import ua.rytm.app.ui.screens.debt.openTotals
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import ua.rytm.app.RytmApplication
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.toMatchEntry
import ua.rytm.app.data.BuiltinCategories
import ua.rytm.app.data.TransactionsSyncRepository
import ua.rytm.app.data.local.ActiveProfileStore
import ua.rytm.app.data.toEntity
import com.google.firebase.auth.FirebaseAuth
import ua.rytm.app.data.subKey
import ua.rytm.app.data.local.AutoRuleEntity
import java.time.LocalDate
import java.time.YearMonth
import androidx.annotation.StringRes
import ua.rytm.app.R

data class TransferHint(val sourceText: String = "", val targetText: String = "", val isWarning: Boolean = false)
/** Balance(s) right after the form's transaction; [target] is set only for a transfer. */
data class FormBalanceAfter(val source: Double, val sourceCurrency: String, val target: Double?, val targetCurrency: String?)
/** One extra category of a split entry; the form's own category takes the rest. */
data class SplitPart(val category: String, val amountText: String)
data class FinanceMessage(@StringRes val resource: Int, val arguments: List<Any> = emptyList())

// Backed by Room via FinanceRepository (ANDROID_MIGRATION.md §2,
// FINANCE_SCREEN_SPEC.md §8) — data is real and persisted, though still
// bootstrapped from the PWA's exact empty-profile defaults.
// Filtering logic mirrors renderFinance() in js/analytics-csv.js
// line-for-line (see FINANCE_SCREEN_SPEC.md §5) so behavior parity is
// checkable against the real PWA, not guessed.
class FinanceViewModel(
    private val repository: FinanceRepository,
    private val syncRepository: TransactionsSyncRepository,
    private val auth: FirebaseAuth,
    private val activeProfileStore: ActiveProfileStore,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    shiftOutlookFlow: kotlinx.coroutines.flow.Flow<ShiftOutlook> = kotlinx.coroutines.flow.flowOf(ShiftOutlook()),
    private val recurringSync: ua.rytm.app.data.RecurringSyncRepository? = null,
    private val settingsStore: ua.rytm.app.data.local.SettingsStore? = null,
    private val categoriesSync: ua.rytm.app.data.CategoriesSyncRepository? = null,
    private val tagsSync: ua.rytm.app.data.TagsSyncRepository? = null,
    private val walletsSync: ua.rytm.app.data.FinanceSyncRepository? = null,
    private val insights: ua.rytm.app.data.InsightsRepository? = null,
    debtsFlow: kotlinx.coroutines.flow.Flow<List<ua.rytm.app.ui.screens.debt.Debt>> = kotlinx.coroutines.flow.emptyFlow(),
    /** Bank suggestions still unanswered in the shade (PendingBankSuggestions). */
    private val pendingBankOps: (List<Wallet>, Map<String, String>) -> List<ua.rytm.app.bank.PendingBankOp> = { _, _ -> emptyList() },
) : ViewModel() {

    companion object {
        /** Shift days the «Пульс» card can show either side of today: two financial months at most. */
        private const val SHIFT_MARK_DAYS = 62L
        /** Stored with the dismissed subscription suggestions: the closed payday question. */
        private const val INCOME_ASK_KEY = "pulse:income-ask"
        /** Stored data (a category name), not UI text. */
        private const val SALARY_CATEGORY = "Зарплата"

        fun factory(app: RytmApplication) = viewModelFactory {
            initializer {
                FinanceViewModel(
                    app.financeRepository,
                    app.transactionsSyncRepository,
                    FirebaseAuth.getInstance(),
                    app.activeProfileStore,
                    createSavedStateHandle(),
                    kotlinx.coroutines.flow.combine(
                        app.shiftsRepository.shiftTypes,
                        app.shiftsRepository.shiftsByDate,
                        app.shiftsRepository.autoFillSchedule,
                    ) { types, days, schedule ->
                        val month = ua.rytm.app.ui.screens.shifts.EarningsForecast.forMonth(
                            java.time.YearMonth.now(), LocalDate.now(), days, types, schedule,
                        )
                        ShiftOutlook(
                            typicalPay = ua.rytm.app.ui.screens.shifts.EarningsForecast.typicalShiftPay(days, types, schedule),
                            remainingThisMonth = month.planned + month.fromSchedule,
                            lastMonthEarned = ua.rytm.app.ui.screens.shifts.EarningsForecast.forMonth(
                                java.time.YearMonth.now().minusMonths(1), LocalDate.now(), days, types, schedule,
                            ).earned,
                            marks = LocalDate.now().let { now ->
                                Pulse.shiftMarks(now.minusDays(SHIFT_MARK_DAYS), now.plusDays(SHIFT_MARK_DAYS), now, days, types, schedule)
                            },
                        )
                    },
                    app.recurringSyncRepository,
                    app.settingsStore,
                    app.categoriesSyncRepository,
                    app.tagsSyncRepository,
                    app.financeSyncRepository,
                    app.insightsRepository,
                    app.debtRepository.debts,
                    { wallets, learned -> ua.rytm.app.bank.PendingBankSuggestions.read(app, wallets, learned) },
                )
            }
        }

    }

    var wallets by mutableStateOf<List<Wallet>>(emptyList())
        private set
    var categoriesByType by mutableStateOf<Map<TxType, List<String>>>(emptyMap())
        private set
    private var subcategoriesByKey by mutableStateOf<Map<String, List<String>>>(emptyMap())
    var tags by mutableStateOf<List<Tag>>(emptyList())
        private set
    var categoryIcons by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var autoRules by mutableStateOf<List<AutoRuleEntity>>(emptyList())
    private var transactions by mutableStateOf<List<Transaction>>(emptyList())
    private var currencyRates by mutableStateOf<Map<String, Double>>(emptyMap())
    @androidx.annotation.VisibleForTesting internal val ratesForTest: Map<String, Double> get() = currencyRates
    private var budgets by mutableStateOf<Map<String, Double>>(emptyMap())
    private var walletsLoaded = false
    private var transactionsLoaded = false
    var loading by mutableStateOf(true)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    private fun markLoaded() { loading = !(walletsLoaded && transactionsLoaded); loadFailed = false }
    private fun markLoadFailed() { loading = false; loadFailed = true }

    // Declared before init: the flows below can emit synchronously while init
    // runs, and a property initialised later would reset what they wrote.
    private var shiftOutlook by mutableStateOf(ShiftOutlook())
    private val typicalShiftPay: Double? get() = shiftOutlook.typicalPay
    private var recurring by mutableStateOf<List<Recurring>>(emptyList())
    /** Loans from «Позики»: their monthly payments are planned events in [cashForecast]. */
    private var debts by mutableStateOf<List<ua.rytm.app.ui.screens.debt.Debt>>(emptyList())
    private var dismissedSubscriptions by mutableStateOf<Set<String>>(emptySet())
    private var monthSummarySeen by mutableStateOf<String?>(null)

    /** Today, as observable state so cached month totals roll over at midnight. */
    var today by mutableStateOf(LocalDate.now())
        private set
    private val currentMonth: YearMonth get() = ua.rytm.app.data.FinancialMonth.of(today)
    private val monthDay: Int get() = ua.rytm.app.data.FinancialMonth.dayNumber(today)

    /** Last month's recap (MonthSummary). */
    val lastMonthSummary: MonthSummary by derivedStateOf {
        MonthSummary.compute(transactions.forStats(wallets), currentMonth.minusMonths(1), planned = recurring) { toUah(it.amount, it.currency) }
    }
    var monthSummaryOpen by mutableStateOf(false)

    /** Capital at the end of each day of the last [days] days (null = since the first entry). */
    fun capitalSeries(days: Long?): List<CapitalHistory.Point> {
        val first = transactions.minOfOrNull { it.date }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
        val from = days?.let { today.minusDays(it - 1) } ?: first
        return CapitalHistory.series(wallets, transactions, minOf(from, today), today, ::toUah)
    }

    /**
     * The same number of days right before [capitalSeries]'s period, to compare
     * averages; null for «all time» or when that stretch reaches before the
     * first entry (only opening balances there, not a real past).
     */
    fun capitalPreviousSeries(days: Long?): List<CapitalHistory.Point>? {
        days ?: return null
        val first = transactions.minOfOrNull { it.date }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val to = today.minusDays(days)
        val from = to.minusDays(days - 1)
        if (from < first) return null
        return CapitalHistory.series(wallets, transactions, from, to, ::toUah)
    }

    /** Open loans in UAH: what others owe the user, and what the user owes. */
    fun loansUah(debts: List<ua.rytm.app.ui.screens.debt.Debt>): Pair<Double, Double> {
        fun sum(owedToMe: Boolean) = debts.openTotals(owedToMe).entries.sumOf { (currency, amount) -> toUah(amount, currency) }
        return sum(true) to sum(false)
    }

    /** Wallet name -> share of today's capital. */
    val capitalByWallet: List<CapitalHistory.Share> by derivedStateOf {
        CapitalHistory.shares(wallets.filter { it.inCapital }.map { w -> w.name to toUah(walletBalance(w.id), w.currency) })
    }

    /** Currency code -> share of today's capital. */
    val capitalByCurrency: List<CapitalHistory.Share> by derivedStateOf {
        CapitalHistory.shares(wallets.filter { it.inCapital }.map { w -> w.currency to toUah(walletBalance(w.id), w.currency) })
    }

    /** Month shown in the recap sheet: last month in a month's first week
     * (matches the recap card), the month so far after that; the sheet's
     * arrows move it. */
    var summaryMonth by mutableStateOf(YearMonth.now())
        private set
    val shownMonthSummary: MonthSummary by derivedStateOf {
        if (summaryMonth == currentMonth.minusMonths(1)) lastMonthSummary
        else MonthSummary.compute(transactions.forStats(wallets), summaryMonth, upToDay = monthDay.takeIf { summaryMonth == currentMonth }, planned = recurring) { toUah(it.amount, it.currency) }
    }
    val canShowNextSummaryMonth: Boolean get() = summaryMonth < currentMonth
    fun shiftSummaryMonth(by: Long) {
        summaryMonth = summaryMonth.plusMonths(by).coerceAtMost(currentMonth)
    }

    /** The recap card shows in a month's first week until it is opened or closed. */
    val showMonthSummaryCard: Boolean
        get() = monthDay <= 7 && !lastMonthSummary.isEmpty && monthSummarySeen != lastMonthSummary.month.toString()

    private var yearSummarySeen by mutableStateOf<String?>(null)

    /** The year the Finance card offers: this one from 15 December, last one through January. */
    private val seasonYear: Int?
        get() = when {
            today.monthValue == 12 && today.dayOfMonth >= 15 -> today.year
            today.monthValue == 1 -> today.year - 1
            else -> null
        }

    var yearSummaryOpen by mutableStateOf(false)
    var summaryYear by mutableStateOf(LocalDate.now().year)
        private set
    val shownYearSummary: YearSummary by derivedStateOf {
        YearSummary.compute(transactions.forStats(wallets), summaryYear, today, recurring) { toUah(it.amount, it.currency) }
    }
    private val seasonYearSummary: YearSummary? by derivedStateOf {
        seasonYear?.let { y -> if (y == summaryYear) shownYearSummary else YearSummary.compute(transactions.forStats(wallets), y, today, recurring) { toUah(it.amount, it.currency) } }
    }
    val canShowNextSummaryYear: Boolean get() = summaryYear < YearSummary.yearOf(today)
    fun shiftSummaryYear(by: Int) {
        summaryYear = (summaryYear + by).coerceAtMost(YearSummary.yearOf(today))
    }

    val showYearSummaryCard: Boolean
        get() = seasonYear?.let { y -> yearSummarySeen != y.toString() && seasonYearSummary?.isEmpty == false } ?: false
    val yearSummaryForCard: YearSummary? get() = seasonYearSummary

    /** Opens the year recap: the season's year around New Year, otherwise the running one. */
    fun openYearSummary(year: Int = seasonYear ?: YearSummary.yearOf(today)) {
        summaryYear = year
        yearSummaryOpen = true
        if (year == seasonYear) markYearSummarySeen()
    }

    fun markYearSummarySeen() {
        val year = seasonYear?.toString() ?: return
        yearSummarySeen = year
        val uid = auth.currentUser?.uid ?: return
        viewModelScope.launch { runCatching { settingsStore?.setYearSummarySeen(uid, year) } }
    }

    /** Everything the month's PDF report needs (MonthReport). */
    fun monthReport(month: YearMonth): MonthReport = MonthReport.build(transactions.forStats(wallets), month) { toUah(it.amount, it.currency) }

    fun walletDisplayName(id: String?): String = wallets.firstOrNull { it.id == id }?.name.orEmpty()

    fun reportExportFailed() { pendingMessage = FinanceMessage(R.string.common_save_failed) }

    /** The month picked in Analytics (A51 audit 2026-12-10: the button opened the current one). */
    fun openMonthSummaryFor(month: YearMonth) {
        summaryMonth = if (month > currentMonth) currentMonth else month
        monthSummaryOpen = true
        if (summaryMonth == currentMonth.minusMonths(1)) markMonthSummarySeen()
    }

    fun openMonthSummary(lastMonth: Boolean = monthDay <= 7) {
        summaryMonth = if (lastMonth) currentMonth.minusMonths(1) else currentMonth
        monthSummaryOpen = true
        if (lastMonth) markMonthSummarySeen()
    }

    /** AI month summary (InsightsRepository): text per month+figures, so changed figures ask again. */
    data class AiInsight(val key: String, val text: String? = null, val loading: Boolean = false, @StringRes val error: Int? = null)
    var aiInsight by mutableStateOf<AiInsight?>(null)
        private set
    val aiInsightsAvailable: Boolean get() = insights != null

    private fun aiRequest(summary: MonthSummary, lang: String, label: (String) -> String) = ua.rytm.app.data.InsightsRepository.Request(
        month = summary.month.toString(),
        lang = lang,
        partial = summary.partial,
        income = summary.income,
        expense = summary.expense,
        previousExpense = summary.previousExpense,
        txCount = summary.transactionCount,
        categories = summary.allCategories.map { ua.rytm.app.data.InsightsRepository.Category(label(it.category), it.amount, it.previousAmount) },
    )

    /** Key of the summary as it is now; the sheet shows [aiInsight] only while it matches. */
    fun aiKey(summary: MonthSummary, lang: String): String =
        "$lang|${summary.month}|${Math.round(summary.income)}|${Math.round(summary.expense)}|${summary.transactionCount}|${summary.allCategories.joinToString(",") { "${it.category}:${Math.round(it.amount)}" }}"

    fun askAiInsight(summary: MonthSummary, lang: String, label: (String) -> String) {
        val repo = insights ?: return
        if (summary.isEmpty || aiInsight?.loading == true) return
        val key = aiKey(summary, lang)
        aiInsight = AiInsight(key, loading = true)
        viewModelScope.launch {
            aiInsight = try {
                AiInsight(key, text = repo.monthInsight(aiRequest(summary, lang, label)))
            } catch (e: ua.rytm.app.data.InsightsRepository.InsightException) {
                AiInsight(key, error = e.messageRes)
            }
        }
    }

    fun markMonthSummarySeen() {
        val month = lastMonthSummary.month.toString()
        monthSummarySeen = month
        val uid = auth.currentUser?.uid ?: return
        viewModelScope.launch { runCatching { settingsStore?.setMonthSummarySeen(uid, month) } }
    }

    /** Repeating expenses that look like subscriptions, not yet recurring payments (SubscriptionDetector). */
    val subscriptionCandidates: List<SubscriptionDetector.Candidate> by derivedStateOf {
        SubscriptionDetector.detect(transactions, recurring, today, dismissedSubscriptions)
    }

    fun acceptSubscription(c: SubscriptionDetector.Candidate) {
        dismissedSubscriptions = dismissedSubscriptions + c.key // hide at once; the new recurring also covers it
        viewModelScope.launch {
            runCatching {
                repository.addRecurringFrom(c)
                val (ownerUid, profileId) = activeProfilePath()
                recurringSync?.saveRecurringSnapshot(ownerUid, profileId)
                pendingMessage = FinanceMessage(R.string.subscription_added, listOf(c.comment))
            }.onFailure { pendingMessage = FinanceMessage(R.string.common_save_failed) }
        }
    }

    /** The last balance each wallet's bank push reported (this profile, this device). */
    private var bankBalances by mutableStateOf<List<ua.rytm.app.bank.BankBalance>>(emptyList())
    /** Bank card -> wallet the user saved its operations to (WalletMatcher); declared before init reads it. */
    private var bankCards by mutableStateOf<Map<String, String>>(emptyMap())

    /** «Баланс не збігається з банком»: wallets whose Rytm balance drifted from the bank's own figure. */
    val balanceMismatches: List<ua.rytm.app.bank.BalanceMismatch> by derivedStateOf {
        val now = System.currentTimeMillis()
        bankBalances.mapNotNull { b ->
            // A figure kept on a cash wallet by an older build is a card's, not this wallet's.
            if (wallets.none { it.id == b.walletId && ua.rytm.app.bank.WalletMatcher.canHoldCard(it) }) return@mapNotNull null
            ua.rytm.app.bank.BankBalanceCheck.mismatch(b, transactions, openingOf(b.walletId), now, pendingBank)
        }
    }

    /**
     * Read again when the operations change (a tapped suggestion leaves the
     * shade as it is saved) and every few seconds while Finance is alive (a
     * suggestion swiped away, or a new one).
     */
    private var pendingBank by mutableStateOf<List<ua.rytm.app.bank.PendingBankOp>>(emptyList())

    fun refreshPendingBank() {
        val now = runCatching { pendingBankOps(wallets, bankCards) }.getOrDefault(emptyList())
        if (now != pendingBank) pendingBank = now
    }

    private fun forgetBankBalance(walletId: String) {
        bankBalances = bankBalances.filterNot { it.walletId == walletId }
        viewModelScope.launch {
            runCatching {
                val (ownerUid, profileId) = activeProfilePath()
                settingsStore?.setBankBalance(ownerUid, profileId, walletId, null)
            }
        }
    }

    fun dismissBalanceMismatch(m: ua.rytm.app.bank.BalanceMismatch) = forgetBankBalance(m.walletId)

    /** The push's estimate was off by a rate or fee: give that operation the bank's real amount. */
    fun fixBalanceMismatch(m: ua.rytm.app.bank.BalanceMismatch) {
        val amount = m.fixedAmount ?: return
        val anchor = m.anchor ?: return
        saveReconciliation(m.walletId, anchor.copy(amount = amount), R.string.bank_mismatch_fixed)
    }

    /** Anything else (a missed payment, a fee): one operation of the gap, so Rytm reads what the bank does. */
    fun addBalanceDifference(m: ua.rytm.app.bank.BalanceMismatch, comment: String) {
        val wallet = wallets.firstOrNull { it.id == m.walletId } ?: return
        val me = auth.currentUser
        val tx = Transaction(
            id = java.util.UUID.randomUUID().toString(),
            type = if (m.diff > 0) TxType.EXPENSE else TxType.INCOME,
            amount = kotlin.math.abs(m.diff), currency = wallet.currency, date = LocalDate.now().toString(),
            walletId = wallet.id, category = BuiltinCategories.OTHER, comment = comment,
            createdBy = me?.uid, createdByName = me?.displayName?.takeIf { it.isNotBlank() } ?: me?.email?.substringBefore('@'),
        )
        saveReconciliation(m.walletId, tx, R.string.bank_mismatch_added)
    }

    private fun saveReconciliation(walletId: String, tx: Transaction, @androidx.annotation.StringRes done: Int) {
        forgetBankBalance(walletId)
        viewModelScope.launch {
            runCatching {
                val (ownerUid, profileId) = activeProfilePath()
                syncRepository.saveTransaction(ownerUid, profileId, tx.toEntity())
                repository.upsertTransaction(tx)
            }.onSuccess { pendingMessage = FinanceMessage(done) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; pendingMessage = FinanceMessage(R.string.transaction_save_failed) }
        }
    }

    fun dismissSubscription(c: SubscriptionDetector.Candidate) {
        dismissedSubscriptions = dismissedSubscriptions + c.key
        val uid = auth.currentUser?.uid ?: return
        viewModelScope.launch { runCatching { settingsStore?.dismissSubscription(uid, c.key) } }
    }

    init {
        viewModelScope.launch { runCatching { repository.seedIfEmpty() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; markLoadFailed() } }
        repository.wallets.onEach { wallets = it; walletsLoaded = true; markLoaded() }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.transactions.onEach { transactions = it; transactionsLoaded = true; markLoaded() }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.categoriesByType.onEach { categoriesByType = it }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.subcategoriesByKey.onEach { subcategoriesByKey = it }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.tags.onEach { tags = it }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.categoryIcons.onEach { categoryIcons = it }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.autoRules.onEach { autoRules = it }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.currencyRates.onEach { currencyRates = it }.catch { markLoadFailed() }.launchIn(viewModelScope)
        repository.budgets.onEach { budgets = it }.catch { markLoadFailed() }.launchIn(viewModelScope)
        shiftOutlookFlow.onEach { shiftOutlook = it }.catch { }.launchIn(viewModelScope)
        repository.recurring.onEach { recurring = it }.catch { }.launchIn(viewModelScope)
        debtsFlow.onEach { debts = it }.catch { }.launchIn(viewModelScope)
        repository.goals.onEach { goals = it }.catch { }.launchIn(viewModelScope)
        // Only while some bank figure is there to compare with.
        androidx.compose.runtime.snapshotFlow { listOf(transactions, wallets, bankBalances, bankCards) }
            .onEach { refreshPendingBank() }.catch { }.launchIn(viewModelScope)
        viewModelScope.launch {
            while (true) {
                delay(5_000)
                if (bankBalances.isNotEmpty()) refreshPendingBank()
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(60_000)
                LocalDate.now().let { if (it != today) today = it }
            }
        }
        auth.currentUser?.uid?.let { uid ->
            settingsStore?.dismissedSubscriptions(uid)?.onEach { dismissedSubscriptions = it }?.catch { }?.launchIn(viewModelScope)
            settingsStore?.monthSummarySeen(uid)?.onEach { monthSummarySeen = it }?.catch { }?.launchIn(viewModelScope)
            settingsStore?.yearSummarySeen(uid)?.onEach { yearSummarySeen = it }?.catch { }?.launchIn(viewModelScope)
            settingsStore?.passthroughLast?.onEach { passthroughLast = it }?.catch { }?.launchIn(viewModelScope)
            if (settingsStore != null) viewModelScope.launch {
                val (ownerUid, profileId) = runCatching { activeProfilePath() }.getOrNull() ?: return@launch
                settingsStore.bankBalances(ownerUid, profileId).catch { }.collect { bankBalances = it }
            }
            if (settingsStore != null) viewModelScope.launch {
                val (ownerUid, profileId) = runCatching { activeProfilePath() }.getOrNull() ?: return@launch
                settingsStore.bankCardWallets(ownerUid, profileId).catch { }.collect { bankCards = it }
            }
        }
    }

    var search by mutableStateOf("")
        private set
    var typeFilter by mutableStateOf(TxTypeFilter.ALL)
        private set
    var periodFilter by mutableStateOf(PeriodFilter.ALL)
        private set
    var categoryFilter by mutableStateOf<String?>(null)
        private set
    var listExpanded by mutableStateOf(false)
        private set

    fun onSearchChange(value: String) { search = value }
    fun clearSearch() { search = "" }
    fun onTypeFilterChange(value: TxTypeFilter) { typeFilter = value }
    fun onPeriodFilterChange(value: PeriodFilter) {
        periodFilter = value
        // A period chip replaces a custom range from the filters sheet.
        if (historyFilter.hasRange) historyFilter = historyFilter.copy(from = null, to = null)
    }
    fun clearCategoryFilter() { categoryFilter = null }
    var historyFilter by mutableStateOf(HistoryFilter())
        private set
    /** Type, category and extras together, from the «Фільтри» sheet. */
    fun applyFilters(type: TxTypeFilter, category: String?, extra: HistoryFilter) {
        typeFilter = type
        categoryFilter = category
        historyFilter = extra
        if (extra.hasRange) periodFilter = PeriodFilter.ALL
    }
    /** Tap on a wallet chip: its operations only (both sides of a transfer); the same chip again shows all. */
    fun toggleWalletFilter(walletId: String) {
        historyFilter = historyFilter.copy(walletId = if (historyFilter.walletId == walletId) null else walletId)
    }

    /**
     * A profile with no operations and every wallet at zero: asking for the
     * money already there keeps the first expense from going negative
     * (owner, 2026-11-03). Opening balances, not an «income» row, so the
     * month's income stays true.
     */
    val needsStartingBalance: Boolean by derivedStateOf {
        !loading && transactions.isEmpty() && wallets.isNotEmpty() && wallets.all { it.openingBalance == 0.0 }
    }
    var startingBalanceOpen by mutableStateOf(false)
    /** Opens the expense form once the balances are in (the onboarding's «Почати»). */
    var expenseAfterStartingBalance by mutableStateOf(false)

    fun saveStartingBalances(amounts: Map<String, Double>) {
        val changed = wallets.filter { w -> amounts[w.id]?.let { it != w.openingBalance } == true }
        if (changed.isEmpty()) return
        viewModelScope.launch {
            val before = repository.walletSnapshot()
            try {
                changed.forEach { w -> repository.updateWallet(w.copy(openingBalance = amounts.getValue(w.id))) }
                val (ownerUid, profileId) = activeProfilePath()
                walletsSync?.saveWalletsSnapshot(ownerUid, profileId)
            } catch (_: Exception) {
                repository.replaceWallets(before)
                pendingMessage = FinanceMessage(R.string.common_save_failed)
            }
        }
    }

    /** Drops the wallet and amount filters, keeping the rest. */
    fun clearWalletAmountFilters() { historyFilter = historyFilter.copy(walletId = null, minAmount = null, maxAmount = null) }
    fun resetFilters() {
        typeFilter = TxTypeFilter.ALL
        categoryFilter = null
        historyFilter = HistoryFilter()
    }
    /** Badge on the filters button: everything set beyond the defaults. */
    val activeFilterCount: Int get() = (if (typeFilter != TxTypeFilter.ALL) 1 else 0) + (if (categoryFilter != null) 1 else 0) + historyFilter.activeCount
    fun toggleListExpanded() { listExpanded = !listExpanded }

    /** The transaction open in the edit sheet, if any. */
    fun editingTransaction(): Transaction? = form.editingTxId?.let { id -> transactions.firstOrNull { it.id == id } }

    fun deleteTransaction(id: String, animationDelayMs: Long = 0L, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            ua.rytm.app.data.suspendRunCatching {
                if (animationDelayMs > 0) delay(animationDelayMs)
                val (ownerUid, profileId) = activeProfilePath()
                syncRepository.deleteTransaction(ownerUid, profileId, id)
                repository.deleteTransaction(id)
            }.onSuccess {
                onComplete(true)
            }.onFailure {
                pendingMessage = FinanceMessage(R.string.transaction_delete_failed)
                onComplete(false)
            }
        }
    }

    fun restoreTransaction(transaction: Transaction, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            runCatching {
                val (ownerUid, profileId) = activeProfilePath()
                val entity = transaction.toEntity()
                syncRepository.saveTransaction(ownerUid, profileId, entity)
                repository.upsertTransaction(transaction)
            }.onSuccess {
                onComplete(true)
            }.onFailure {
                pendingMessage = FinanceMessage(R.string.transaction_save_failed)
                onComplete(false)
            }
        }
    }


    /**
     * What is still coming before the month ends — the link between the two
     * halves of this app no tracker makes: shifts placed (or scheduled by
     * autofill) after today, and active recurring payments due by month end.
     * Shown as two separate facts, not folded into a projected balance: shift
     * pay often lands next month, so a single number would mislead.
     */
    // A plain getter on purpose: recurring is a short list, and derivedStateOf
    // here went stale-forever when read off-composition in unit tests.
    val monthOutlook: MonthOutlook get() = run {
        FinanceInsights.monthOutlook(ExpectedIncomes.forForecast(recurring, expectedIncomes, today), { id -> wallets.firstOrNull { it.id == id }?.currency }, today, shiftOutlook.remainingThisMonth, ::toUah)
    }

    /**
     * An expense priced in shifts of work ("≈ 1,4 зміни"), from the pay of
     * the shift type the user actually works most (EarningsForecast). Null
     * when there is no paid shift type or nothing typed yet.
     */
    private var goals by mutableStateOf<List<Goal>>(emptyList())

    /** A new income close to what last month's shifts earned: (expected, received − expected) in UAH. */
    val formSalaryMatch: Pair<Double, Double>?
        get() {
            if (form.type != TxType.INCOME || form.editingTxId != null) return null
            val amount = form.amountValue?.takeIf { it > 0 } ?: return null
            val expected = shiftOutlook.lastMonthEarned
            val uah = toUah(amount, formWalletCurrency)
            return if (SalaryAutopilot.matchesExpectedPay(uah, expected)) expected to (uah - expected) else null
        }

    /** After a payday income is saved: suggested transfers to goal wallets (SalaryAllocationSheet). */
    var salaryAllocation by mutableStateOf<SalaryAllocation?>(null)

    fun applySalaryAllocation(shares: List<SalaryAutopilot.GoalShare>) {
        val plan = salaryAllocation ?: return
        salaryAllocation = null
        if (shares.isEmpty()) return
        val me = auth.currentUser
        viewModelScope.launch {
            runCatching {
                val (ownerUid, profileId) = activeProfilePath()
                shares.forEach { share ->
                    val tx = Transaction(
                        id = java.util.UUID.randomUUID().toString(), type = TxType.TRANSFER, amount = share.amount,
                        currency = plan.currency, date = LocalDate.now().toString(), walletId = plan.sourceWalletId,
                        targetWalletId = share.walletId, targetAmount = share.amount, targetCurrency = plan.currency,
                        category = BuiltinCategories.TRANSFER, comment = null,
                        createdBy = me?.uid, createdByName = me?.displayName?.takeIf { it.isNotBlank() } ?: me?.email?.substringBefore('@'),
                    )
                    syncRepository.saveTransaction(ownerUid, profileId, tx.toEntity())
                    repository.upsertTransaction(tx)
                }
                pendingMessage = FinanceMessage(R.string.salary_allocated, listOf(formatMoney(shares.sumOf { it.amount })))
            }.onFailure { pendingMessage = FinanceMessage(R.string.common_save_failed) }
        }
    }

    val formShiftCost: Double?
        get() {
            if (form.type != TxType.EXPENSE) return null
            val pay = typicalShiftPay?.takeIf { it > 0 } ?: return null
            val amount = form.amountValue?.takeIf { it > 0 } ?: return null
            return toUah(amount, formWalletCurrency) / pay
        }

    /** Most used categories of the form's type over the last 90 days — one-tap picks above the dropdown. */
    val formFrequentCategories: List<String> by derivedStateOf { frequentCategoriesOf(form.type) }

    /** How many entries each category has, all time: orders the history filter's chips. */
    val categoryUsage: Map<String, Int> by derivedStateOf { transactions.groupingBy { it.category }.eachCount() }

    /** Most used first, then the common ready-made ones, so a new profile starts on «Продукти». */
    private fun frequentCategoriesOf(type: TxType): List<String> {
        if (type == TxType.TRANSFER) return emptyList()
        val known = categoriesByType[type].orEmpty()
        val used = FinanceInsights.frequentCategories(transactions, type, known.toSet(), today.minusDays(90))
        return (used + ua.rytm.app.data.PresetCategories.starterOrder(type.name, known)).distinct().take(CATEGORY_GRID_TILES)
    }

    /**
     * Shared profile, this month: income/expense per person who added the
     * entries. Shown only once at least two people have added something —
     * a solo profile never sees it.
     */
    val monthContributions: List<Contribution> by derivedStateOf {
        FinanceInsights.contributions(transactions.forStats(wallets), currentMonth, auth.currentUser?.uid, ::toUah)
    }

    /** Income minus expense in UAH (transfers excluded) — the per-day header total. */
    fun netUah(txs: List<Transaction>): Double = txs.sumOf {
        when (it.type) {
            TxType.INCOME -> toUah(it.amount, it.currency)
            TxType.EXPENSE -> -toUah(it.amount, it.currency)
            TxType.TRANSFER -> 0.0
        }
    }

    /** Expense and income sums in UAH, transfers left out: the total under a search or filter. */
    fun totalsUah(txs: List<Transaction>): Pair<Double, Double> =
        txs.filter { it.type == TxType.EXPENSE }.sumOf { toUah(it.amount, it.currency) } to
            txs.filter { it.type == TxType.INCOME }.sumOf { toUah(it.amount, it.currency) }

    private fun toUah(amount: Double, currency: String): Double =
        repository.convertCurrency(amount, currency, "UAH", currencyRates)

    /** Cross-rate via UAH as the base, matching convertCurrency() in js/core.js. */
    /** The typed received sum between currencies, else today's rate. */
    private fun formTargetAmount(amount: Double, from: String, to: String): Double =
        form.receivedValue?.takeIf { from != to } ?: convertSample(amount, from, to)

    val formTargetCurrency: String
        get() = wallets.firstOrNull { it.id == form.targetWalletId }?.currency ?: "UAH"

    /** The received field's placeholder (what today's rate gives); null hides the field. */
    val formReceivedSuggestion: String?
        get() {
            if (form.type != TxType.TRANSFER || form.targetWalletId.isBlank() || form.targetWalletId == form.walletId) return null
            if (formTargetCurrency == formWalletCurrency) return null
            val amount = form.amountValue?.takeIf { it > 0 } ?: return "0"
            return "%.2f".format(convertSample(amount, formWalletCurrency, formTargetCurrency))
        }

    private fun convertSample(amount: Double, from: String, to: String): Double {
        if (from == to) return amount
        return repository.convertCurrency(amount, from, to, currencyRates)
    }

    // ---- New/edit transaction sheet — mirrors setFinanceType()/
    // readTransactionForm()/addTransaction()/editTransaction() in
    // js/finance.js (FINANCE_SCREEN_SPEC.md §9). ----

    /** The new/edit sheet's draft (TransactionFormState). */
    val form = TransactionFormState(
        savedState,
        categoriesOf = { categoriesByType[it].orEmpty() },
        frequentOf = { frequentCategoriesOf(it) },
        autoRules = { autoRules },
        onMessage = { pendingMessage = it },
        passthroughLast = { passthroughLast },
    )

    /** «percent|walletId» of the last pass-through income. */
    private var passthroughLast = ""

    /** Credit wallets in the form wallet's currency: where someone else's money is held until it goes on. */
    val formHoldWallets: List<Wallet> get() = wallets.filter { it.kind == "credit" && it.currency == formWalletCurrency && it.id != form.walletId }

    /**
     * The wallet used last time, else one named «До віддачі»; null = it is
     * created on save. Never just any credit wallet: on the A51's test account
     * that picked a real credit card and would have parked the debt there.
     */
    val formHoldWallet: Wallet? get() = formHoldWallets.let { list -> list.firstOrNull { it.id == form.holdWalletId } ?: list.firstOrNull { it.name.equals(holdWalletName, ignoreCase = true) } }

    /** (mine, to give back) for the pass-through line under the percent. */
    val formPassthroughSplit: Pair<Double, Double>? get() {
        val amount = form.amountValue?.takeIf { it > 0 } ?: return null
        val percent = form.passthroughPercent ?: return null
        return Passthrough.split(amount, percent)
    }

    var isSaving by mutableStateOf(false)
        private set

    var pendingMessage by mutableStateOf<FinanceMessage?>(null)
        private set
    fun consumeMessage() { pendingMessage = null }

    /** One-line / voice entry dialog (QuickEntryDialog); it only pre-fills the form. */
    var quickEntryOpen by mutableStateOf(false)

    private fun lastUsedWallet(): Wallet? =
        transactions.maxWithOrNull(compareBy({ it.date }, { it.createdAt }))?.let { tx -> wallets.firstOrNull { it.id == tx.walletId } }

    /** A new operation opened from a bank push keeps the push's time (BankBalanceCheck orders by it). */
    private var newTxPushAt: Long? = null
    /** The push behind the open form: saving it teaches Rytm the card's wallet. */
    private var newTxPrefill: ua.rytm.app.bank.TxPrefill? = null


    private fun rememberBankCards(prefill: ua.rytm.app.bank.TxPrefill, tx: Transaction) {
        val learned = listOfNotNull(
            ua.rytm.app.bank.WalletMatcher.cardKey(prefill.bank, prefill.account)?.let { it to tx.walletId },
            tx.targetWalletId?.let { target -> ua.rytm.app.bank.WalletMatcher.cardKey(prefill.targetBank, prefill.targetAccount)?.let { it to target } },
        ).filter { (key, id) -> bankCards[key] != id && wallets.any { it.id == id && ua.rytm.app.bank.WalletMatcher.canHoldCard(it) } }
        if (learned.isEmpty() || settingsStore == null) return
        viewModelScope.launch {
            runCatching {
                val (ownerUid, profileId) = activeProfilePath()
                learned.forEach { (key, id) -> settingsStore.rememberBankCard(ownerUid, profileId, key, id) }
            }
        }
    }

    /**
     * A pre-filled sum in another currency than the chosen wallet (a 160 $ loan
     * payment from a hryvnia card): the amount stays blank for what the bank
     * really charged, and this says why under it, with today's rate as a guide.
     */
    data class ForeignPrefill(val amount: Double, val currency: String)

    var formForeignPrefill by mutableStateOf<ForeignPrefill?>(null)
        private set

    /** The foreign sum and its estimate in the wallet's currency, while the amount is still empty. */
    val formForeignHint: Pair<ForeignPrefill, Double>?
        get() {
            val f = formForeignPrefill ?: return null
            if (form.editingTxId != null || form.amountText.isNotBlank() || f.currency == formWalletCurrency) return null
            return f to convertSample(f.amount, f.currency, formWalletCurrency)
        }

    fun openNewTransactionSheet(prefill: ua.rytm.app.bank.TxPrefill? = null, type: TxType? = null) {
        newTxPushAt = prefill?.at
        formForeignPrefill = null
        newTxPrefill = prefill?.takeIf { it.bank != null }
        val txType = type ?: when { prefill?.isTransfer == true -> TxType.TRANSFER; prefill?.isIncome == true -> TxType.INCOME; else -> TxType.EXPENSE }
        // A bank suggestion lands in a wallet of the same currency when there is one.
        // A wallet named with the card's last digits ("ПУМБ 5536") wins; then same currency; then the first.
        val walletId = (prefill?.walletId?.let { id -> wallets.firstOrNull { it.id == id } }
            ?: walletForCard(prefill?.account, prefill?.bank)
            ?: prefill?.let { p -> wallets.firstOrNull { it.currency == p.currency } }
            ?: lastUsedWallet() ?: wallets.firstOrNull())?.id.orEmpty()
        val targetId = (walletForCard(prefill?.targetAccount, prefill?.targetBank)?.takeIf { it.id != walletId }
            ?: wallets.firstOrNull { it.id != walletId } ?: wallets.getOrNull(1))?.id.orEmpty()
        // An amount in another currency than the wallet (a debt in USD paid
        // from a UAH card) is left blank: the user types what really left the card.
        val walletCurrency = wallets.firstOrNull { it.id == walletId }?.currency
        val amount = prefill?.takeIf { it.currency == walletCurrency }?.let { java.math.BigDecimal.valueOf(it.amount).stripTrailingZeros().toPlainString() }.orEmpty()
        // A bank push for a charge a recurring payment already recorded opens
        // that entry with the real amount and date (RecurringBankMatch), so
        // saving confirms it instead of adding a second one.
        if (prefill != null && prefill.bank != null && !prefill.isTransfer && amount.isNotEmpty()) {
            val today = java.time.LocalDate.now().toString()
            val category = prefill.category ?: ""
            val hit = ua.rytm.app.data.RecurringBankMatch.occurrenceFor(
                transactions.map { it.toMatchEntry() }, txType.name, walletId, prefill.amount, today, category, prefill.comment,
            )?.let { h -> transactions.firstOrNull { it.id == h.id } }
            if (hit != null) {
                openEditTransactionSheet(hit)
                form.onAmountChange(amount)
                form.onDateChange(today)
                return
            }
        }
        form.openNew(txType, walletId, targetId, amount)
        formForeignPrefill = prefill?.takeIf { amount.isEmpty() && it.amount > 0 && it.currency != walletCurrency }?.let { ForeignPrefill(it.amount, it.currency) }
        // Through the normal setter so keyword auto-rules pick the category.
        prefill?.comment?.let { form.onCommentChange(it) }
        PrefillCategory.pick(prefill?.category, categoriesByType[txType].orEmpty())?.let { c ->
            form.onCategoryChange(c)
            prefill?.subcategory?.takeIf { c == prefill.category && it in subcategoriesOf(txType, c) }?.let(form::onSubcategoryChange)
        }
    }

    /** Quick entry: a keyword rule wins (the form applies it); otherwise the category used before for this word. */
    fun guessQuickEntryCategory(comment: String, isIncome: Boolean): String? {
        val type = if (isIncome) TxType.INCOME else TxType.EXPENSE
        val text = comment.lowercase()
        if (autoRules.any { it.type.equals(type.name, true) && it.keyword.isNotEmpty() && text.contains(it.keyword.lowercase()) }) return null
        return QuickEntryParser.guessCategory(comment, type, transactions, categoriesByType[type].orEmpty())
    }

    private fun walletForCard(mask: String?, bankPackage: String? = null): Wallet? =
        ua.rytm.app.bank.WalletMatcher.forCard(wallets, mask, bankPackage, bankCards)

    fun openEditTransactionSheet(tx: Transaction) {
        formForeignPrefill = null
        form.openEdit(tx, wallets.getOrNull(1)?.id.orEmpty())
    }

    val formWalletCurrency: String
        get() = wallets.firstOrNull { it.id == form.walletId }?.currency ?: "UAH"

    val formSubcategoryOptions: List<String>
        get() = subcategoriesByKey[subKey(form.type.name, form.category.orEmpty())].orEmpty()

    fun subcategoriesOf(type: TxType, category: String): List<String> = subcategoriesByKey[subKey(type.name, category)].orEmpty()

    /**
     * Adds a category (or, with [parent], a subcategory) from the picker and
     * puts it straight into the form. An existing name is just selected.
     */
    fun createCategoryFromForm(name: String, parent: String? = null) {
        val clean = name.trim()
        when (validateCategoryName(clean)) {
            CategoryNameValidation.EMPTY -> return
            CategoryNameValidation.TOO_LONG -> { pendingMessage = FinanceMessage(if (parent == null) R.string.category_too_long else R.string.subcategory_too_long); return }
            CategoryNameValidation.VALID -> Unit
        }
        val type = form.type.takeIf { it != TxType.TRANSFER } ?: return
        if (parent == null) {
            categoriesByType[type].orEmpty().firstOrNull { it.equals(clean, ignoreCase = true) }?.let { form.onCategoryChange(it); return }
        } else {
            subcategoriesOf(type, parent).firstOrNull { it.equals(clean, ignoreCase = true) }?.let { form.onCategoryChange(parent); form.onSubcategoryChange(it); return }
        }
        viewModelScope.launch {
            runCatching {
                if (parent == null) repository.addCategory(type, clean) else repository.addSubcategory(type, parent, clean)
                if (parent == null) form.onCategoryChange(clean) else { form.onCategoryChange(parent); form.onSubcategoryChange(clean) }
                val (ownerUid, profileId) = activeProfilePath()
                categoriesSync?.saveCategoriesAndSubcategoriesSnapshot(ownerUid, profileId)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; pendingMessage = FinanceMessage(R.string.categories_sync_failed) }
        }
    }

    /** A tag typed in the form: an existing one (any case) is selected, a new one is created and selected. */
    fun createTagFromForm(name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty()) return
        tags.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { if (it.id !in form.selectedTagIds) form.toggleTag(it.id); return }
        viewModelScope.launch {
            runCatching {
                val id = repository.addTag(clean, PALETTE[tags.size % PALETTE.size])
                form.toggleTag(id)
                val (ownerUid, profileId) = activeProfilePath()
                tagsSync?.saveTagsSnapshot(ownerUid, profileId)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; pendingMessage = FinanceMessage(R.string.tags_save_failed) }
        }
    }

    val formTransferHint: TransferHint?
        get() {
            if (form.type != TxType.TRANSFER) return null
            if (form.walletId.isBlank() || form.targetWalletId.isBlank()) return null
            if (form.walletId == form.targetWalletId) return TransferHint(isWarning = true)
            val srcCur = formWalletCurrency
            val targetCur = wallets.firstOrNull { it.id == form.targetWalletId }?.currency ?: "UAH"
            // Same currency: "1,00 UAH -> 1,00 UAH" says nothing.
            if (srcCur == targetCur) return null
            val amount = form.amountValue?.takeIf { it > 0 } ?: 1.0
            val converted = convertSample(amount, srcCur, targetCur)
            val sourceText = "${"%.2f".format(amount)} $srcCur"
            val targetText = "${"%.2f".format(converted)} $targetCur"
            return TransferHint(sourceText, targetText)
        }

    /**
     * The wallet balance(s) right after the transaction being edited/entered, live
     * from the form — like a bank's "balance after". An unparsable amount counts as 0;
     * a new entry sorts last on its date.
     */
    val formBalanceAfter: FormBalanceAfter? by derivedStateOf { computeFormBalanceAfter() }

    private fun computeFormBalanceAfter(): FormBalanceAfter? {
            if (form.walletId.isBlank()) return null
            val isTransfer = form.type == TxType.TRANSFER
            if (isTransfer && (form.targetWalletId.isBlank() || form.targetWalletId == form.walletId)) return null
            val amount = form.amountValue?.takeIf { it.isFinite() && it >= 0 } ?: 0.0
            val srcCur = formWalletCurrency
            val targetCur = if (isTransfer) wallets.firstOrNull { it.id == form.targetWalletId }?.currency ?: "UAH" else null
            val existing = form.editingTxId?.let { id -> transactions.firstOrNull { it.id == id } }
            val draft = Transaction(
                id = existing?.id ?: "__draft__", type = form.type, amount = amount, currency = srcCur,
                date = form.date, walletId = form.walletId, category = "",
                targetWalletId = if (isTransfer) form.targetWalletId else null,
                targetAmount = targetCur?.let { formTargetAmount(amount, srcCur, it) }, targetCurrency = targetCur,
                createdAt = existing?.createdAt ?: Long.MAX_VALUE,
            )
            return FormBalanceAfter(
                source = FinanceRepository.balanceAfter(transactions, form.walletId, draft, openingOf(form.walletId)),
                sourceCurrency = srcCur,
                target = targetCur?.let { FinanceRepository.balanceAfter(transactions, form.targetWalletId, draft, openingOf(form.targetWalletId)) },
                targetCurrency = targetCur,
            )
    }

    fun submitForm() {
        if (isSaving) return
        val amount = form.amountValue ?: Double.NaN
        val isTransfer = form.type == TxType.TRANSFER
        val draft = TransactionDraft(
            amount = amount,
            date = form.date,
            walletId = form.walletId,
            targetWalletId = if (isTransfer) form.targetWalletId else null,
            category = if (isTransfer) BuiltinCategories.TRANSFER else form.category,
            subcategory = if (isTransfer) null else form.subcategory,
            comment = form.comment.trim(),
        )
        val error = validateTransactionDraft(draft, isTransfer)
        if (error != null) { form.showError(error.field, when (error) {
            TxValidationError.INVALID_AMOUNT -> R.string.validation_invalid_amount
            TxValidationError.AMOUNT_TOO_LARGE -> R.string.validation_amount_too_large
            TxValidationError.DATE_REQUIRED -> R.string.validation_date_required
            TxValidationError.INVALID_DATE -> R.string.validation_invalid_date
            TxValidationError.WALLET_REQUIRED -> R.string.validation_wallet_required
            TxValidationError.COMMENT_TOO_LONG -> R.string.validation_comment_too_long
            TxValidationError.CATEGORY_TOO_LONG -> R.string.validation_category_too_long
            TxValidationError.SAME_WALLETS -> R.string.validation_same_wallets
        }); return }

        val splitParts = if (form.canSplit) form.splits else emptyList()
        val splitAmounts = splitParts.map { parseMoneyInput(it.amountText) ?: Double.NaN }
        if (splitParts.isNotEmpty() && (splitAmounts.any { !(it > 0) } || !(amount - splitAmounts.sum() > 0))) {
            form.showError(TxFormField.AMOUNT, R.string.split_invalid)
            return
        }
        val passthrough = form.passthroughOn && form.canPassthrough
        if (passthrough) {
            val percent = form.passthroughPercent
            if (percent == null) { form.showError(null, R.string.passthrough_invalid_percent); return }
            savePassthrough(amount, percent, draft)
            return
        }

        val srcCur = formWalletCurrency
        var targetAmount: Double? = null
        var targetCurrency: String? = null
        if (isTransfer) {
            targetCurrency = wallets.firstOrNull { it.id == form.targetWalletId }?.currency ?: "UAH"
            targetAmount = formTargetAmount(amount, srcCur, targetCurrency)
        }

        val editingId = form.editingTxId
        val existing = editingId?.let { id -> transactions.firstOrNull { it.id == id } }
        val me = auth.currentUser
        val toSave = (existing ?: Transaction(
            id = java.util.UUID.randomUUID().toString(), type = form.type, amount = amount, date = form.date, walletId = form.walletId, category = draft.category ?: BuiltinCategories.OTHER,
            createdAt = ua.rytm.app.bank.BankNotificationListener.createdAtFor(newTxPushAt),
            createdBy = me?.uid,
            createdByName = me?.displayName?.takeIf { it.isNotBlank() } ?: me?.email?.substringBefore('@'),
        )).copy(
            type = form.type, amount = amount - splitAmounts.sum(), currency = srcCur,
            category = draft.category ?: BuiltinCategories.OTHER, subcategory = draft.subcategory,
            walletId = form.walletId,
            targetWalletId = if (isTransfer) form.targetWalletId else null,
            targetAmount = targetAmount, targetCurrency = targetCurrency,
            date = form.date, comment = draft.comment.ifBlank { null },
            tags = form.selectedTagIds,
        )
        isSaving = true
        viewModelScope.launch {
            runCatching {
                val (ownerUid, profileId) = activeProfilePath()
                syncRepository.saveTransaction(ownerUid, profileId, toSave.toEntity())
                repository.upsertTransaction(toSave)
                splitParts.forEachIndexed { i, part ->
                    val extra = toSave.copy(
                        id = java.util.UUID.randomUUID().toString(), amount = splitAmounts[i],
                        category = part.category, subcategory = null, createdAt = toSave.createdAt + i + 1,
                    )
                    syncRepository.saveTransaction(ownerUid, profileId, extra.toEntity())
                    repository.upsertTransaction(extra)
                }
            }.onSuccess {
                if (existing == null) newTxPrefill?.let { rememberBankCards(it, toSave) }
                newTxPrefill = null
                val budgetFeedback = if (toSave.type == TxType.EXPENSE) {
                    budgetExceededFeedback(
                        category = toSave.category,
                        limit = budgets[toSave.category].takeIf { wallets.none { w -> w.id == toSave.walletId && !w.inStats } },
                        existingMonthAmountsUah = transactions.forStats(wallets).asSequence()
                            .filter { it.id != toSave.id && it.type == TxType.EXPENSE && it.category == toSave.category && ua.rytm.app.data.FinancialMonth.contains(currentMonth, it.date) }
                            .map { toUah(it.amount, it.currency) }
                            .toList(),
                        savedAmountUah = toUah(toSave.amount, toSave.currency),
                    )
                } else null
                    ?: toSave.subcategory?.takeIf { toSave.type == TxType.EXPENSE }?.let { sub ->
                        budgetExceededFeedback(
                            category = "${toSave.category}: $sub",
                            limit = budgets[ua.rytm.app.data.subBudgetKey(toSave.category, sub)].takeIf { wallets.none { w -> w.id == toSave.walletId && !w.inStats } },
                            existingMonthAmountsUah = transactions.forStats(wallets).asSequence()
                                .filter { it.id != toSave.id && it.type == TxType.EXPENSE && it.category == toSave.category && it.subcategory == sub && ua.rytm.app.data.FinancialMonth.contains(currentMonth, it.date) }
                                .map { toUah(it.amount, it.currency) }
                                .toList(),
                            savedAmountUah = toUah(toSave.amount, toSave.currency),
                        )
                    }
                pendingMessage = budgetFeedback?.let {
                    FinanceMessage(R.string.transaction_budget_exceeded, listOf(it.category, formatMoney(it.spent), formatMoney(it.limit)))
                } ?: when {
                    splitParts.isNotEmpty() -> FinanceMessage(R.string.split_saved, listOf(splitParts.size + 1))
                    existing != null -> FinanceMessage(R.string.transaction_updated)
                    isTransfer -> FinanceMessage(R.string.transaction_transfer_done)
                    else -> FinanceMessage(R.string.transaction_added)
                }
                if (existing == null && toSave.type == TxType.INCOME &&
                    SalaryAutopilot.matchesExpectedPay(toUah(toSave.amount, toSave.currency), shiftOutlook.lastMonthEarned)
                ) {
                    val shares = SalaryAutopilot.suggest(
                        toSave.amount, toSave.walletId, toSave.currency, goals,
                        walletCurrency = { id -> wallets.firstOrNull { it.id == id }?.currency },
                        walletBalance = { id -> FinanceRepository.walletBalance(transactions + toSave, id, openingOf(id)) },
                        today = LocalDate.now(),
                    )
                    if (shares.isNotEmpty()) salaryAllocation = SalaryAllocation(toSave.walletId, toSave.currency, shares, toSave.comment)
                }
                form.finishSaved()
            }.onFailure {
                form.showError(null, R.string.transaction_save_failed)
            }
            isSaving = false
        }
    }

    /**
     * Income of the user's share plus a transfer of the rest from the «до
     * віддачі» credit wallet (created here on first use) into the receiving
     * wallet. See [Passthrough].
     */
    private fun savePassthrough(amount: Double, percent: Double, draft: TransactionDraft) {
        val (mine, rest) = Passthrough.split(amount, percent)
        val currency = formWalletCurrency
        val receiving = form.walletId
        val me = auth.currentUser
        val by = me?.uid
        val byName = me?.displayName?.takeIf { it.isNotBlank() } ?: me?.email?.substringBefore('@')
        val now = System.currentTimeMillis()
        val existingHold = formHoldWallet
        val percentText = form.passthroughPercentText.trim()
        isSaving = true
        viewModelScope.launch {
            runCatching {
                val (ownerUid, profileId) = activeProfilePath()
                val hold = existingHold ?: Wallet(
                    id = java.util.UUID.randomUUID().toString(),
                    name = holdWalletName,
                    colorHex = PALETTE[wallets.size % PALETTE.size],
                    currency = currency,
                    icon = "card",
                    kind = "credit",
                ).also { w ->
                    val before = repository.walletSnapshot()
                    try {
                        repository.addWallet(w)
                        walletsSync?.saveWalletsSnapshot(ownerUid, profileId)
                    } catch (e: Exception) {
                        repository.replaceWallets(before)
                        throw e
                    }
                }
                if (mine > 0) {
                    val income = Transaction(
                        id = java.util.UUID.randomUUID().toString(), type = TxType.INCOME, amount = mine, currency = currency,
                        date = form.date, walletId = receiving, category = draft.category ?: BuiltinCategories.OTHER,
                        subcategory = draft.subcategory, comment = draft.comment.ifBlank { null }, tags = form.selectedTagIds,
                        createdAt = now, createdBy = by, createdByName = byName,
                    )
                    syncRepository.saveTransaction(ownerUid, profileId, income.toEntity())
                    repository.upsertTransaction(income)
                }
                if (rest > 0) {
                    val transfer = Transaction(
                        id = java.util.UUID.randomUUID().toString(), type = TxType.TRANSFER, amount = rest, currency = currency,
                        date = form.date, walletId = hold.id, targetWalletId = receiving, targetAmount = rest, targetCurrency = currency,
                        category = BuiltinCategories.TRANSFER, comment = draft.comment.ifBlank { null }, tags = form.selectedTagIds,
                        createdAt = now + 1, createdBy = by, createdByName = byName,
                    )
                    syncRepository.saveTransaction(ownerUid, profileId, transfer.toEntity())
                    repository.upsertTransaction(transfer)
                }
                runCatching { settingsStore?.setPassthroughLast(percentText, hold.id) }
                passthroughLast = "$percentText|${hold.id}"
                hold.name
            }.onSuccess { name ->
                pendingMessage = FinanceMessage(R.string.passthrough_saved, listOf(formatMoney(mine), formatMoney(rest), name))
                form.finishSaved()
            }.onFailure {
                form.showError(null, R.string.transaction_save_failed)
            }
            isSaving = false
        }
    }

    /** Name of the credit wallet made on the first pass-through income; set by the screen in the app's language. */
    var holdWalletName = "До віддачі"

    private suspend fun activeProfilePath(): Pair<String, String> {
        val accountUid = checkNotNull(auth.currentUser?.uid) { "Потрібна авторизація" }
        val profileId = activeProfileStore.getActiveProfileId(accountUid)
        val ownerUid = activeProfileStore.getActiveProfileOwnerUid(accountUid) ?: accountUid
        return ownerUid to profileId
    }

    /** Per-wallet balance in the wallet's own currency - mirrors computeWalletBalances(). */
    private fun openingOf(walletId: String?): Double = wallets.firstOrNull { it.id == walletId }?.openingBalance ?: 0.0
    fun walletBalance(walletId: String): Double = FinanceRepository.walletBalance(transactions, walletId, openingOf(walletId))

    /** Total balance across all wallets, converted to UAH — mirrors renderFinance()'s `bal`. */
    val totalBalanceUah: Double by derivedStateOf { wallets.filter { it.inCapital }.sumOf { w -> toUah(walletBalance(w.id), w.currency) } }
    /** Money for everyday spending: a deposit is set aside, a credit line is not yours and a debt owed to you has not come back, so none feeds the daily allowance. */
    val spendableBalanceUah: Double by derivedStateOf { wallets.filter { it.isSpendable }.sumOf { w -> toUah(walletBalance(w.id), w.currency) } }


    val cashForecast: CashForecast by derivedStateOf {
        CashForecast.forProfile(wallets, transactions, recurring, today, CashForecast.horizonEnd(today), ::toUah, debts = debts)
    }

    /** The «Пульс» card: the spendable balance from a week ago (within this financial month), the forecast after today and the shifts under it. */
    val pulse: Pulse by derivedStateOf {
        val from = Pulse.lineStart(today, ua.rytm.app.data.FinancialMonth.firstDay(ua.rytm.app.data.FinancialMonth.of(today)))
        val past = CapitalHistory.series(wallets.filter { it.isSpendable }, transactions, from, today, ::toUah)
        Pulse.build(
            cashForecast, past, shiftOutlook.marks, today, from,
            due = ExpectedIncomes.due(recurring, expectedIncomes, { id -> wallets.firstOrNull { it.id == id }?.currency }, today),
            incomePlanned = ExpectedIncomes.anyPlanned(recurring),
        )
    }

    /** Where each recurring income stands (ExpectedIncome): received, awaited or late. */
    private val expectedIncomes by derivedStateOf {
        ExpectedIncomes.statuses(recurring, transactions, { id -> wallets.firstOrNull { it.id == id }?.currency }, today)
    }

    /** «Пульс» asks for the next payday until there is a recurring income or the user closes the question. */
    val showIncomeAsk: Boolean get() = !pulse.incomePlanned && INCOME_ASK_KEY !in dismissedSubscriptions

    fun dismissIncomeAsk() {
        dismissedSubscriptions = dismissedSubscriptions + INCOME_ASK_KEY
        val uid = auth.currentUser?.uid ?: return
        viewModelScope.launch { runCatching { settingsStore?.dismissSubscription(uid, INCOME_ASK_KEY) } }
    }

    /** «Записати» on «Пульс»: the income form, filled from the expected income; saving it covers the occurrence. */
    fun receiveIncome(d: DueIncome) {
        openNewTransactionSheet(
            ua.rytm.app.bank.TxPrefill(
                isIncome = true, amount = d.amount, currency = d.currency, comment = d.comment.ifBlank { null },
                walletId = d.walletId, category = d.category,
            ),
        )
    }

    /** «Коли наступна виплата?»: a recurring income the forecast waits for (never recorded by itself). */
    fun addExpectedIncome(amount: Double, category: String, walletId: String, frequency: String, date: LocalDate) {
        viewModelScope.launch {
            runCatching {
                repository.addRecurring(TxType.INCOME, amount, category, walletId, frequency, date, "")
                val (ownerUid, profileId) = activeProfilePath()
                recurringSync?.saveRecurringSnapshot(ownerUid, profileId)
                pendingMessage = FinanceMessage(R.string.pulse_income_added)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; pendingMessage = FinanceMessage(R.string.common_save_failed) }
        }
    }

    /** Income categories for the payday question, «Зарплата» first when the profile has it. */
    val payCategories: List<String> get() {
        val income = categoriesByType[TxType.INCOME].orEmpty()
        return income.filter { it == SALARY_CATEGORY } + income.filter { it != SALARY_CATEGORY }
    }

    /** Finance's «План на місяць»: category limits against this financial month's spending (counted wallets only). */
    val monthPlan: List<BudgetLine> by derivedStateOf {
        val month = ua.rytm.app.data.FinancialMonth.of(today)
        val spent = HashMap<String, Double>()
        transactions.forStats(wallets).forEach { tx ->
            if (tx.type == TxType.EXPENSE && ua.rytm.app.data.FinancialMonth.contains(month, tx.date)) spent.merge(tx.category, toUah(tx.amount, tx.currency), Double::plus)
        }
        MonthPlan.lines(budgets, spent)
    }

    /** Shown once there is something to draw ahead: a spending habit or a planned event. */
    // Shown from the first operation on (owner, 2026-12-14): a new profile is
    // told what the card counts and asked for the payday, instead of meeting
    // «Пульс» only after two weeks of history.
    val showPulse: Boolean by derivedStateOf { wallets.isNotEmpty() && (cashForecast.habit != null || cashForecast.events.isNotEmpty() || transactions.isNotEmpty()) }

    val isMultiCurrency: Boolean by derivedStateOf { wallets.map { it.currency }.distinct().size > 1 }


    val monthIncomeUah: Double by derivedStateOf { FinanceInsights.monthTotalUah(transactions.forStats(wallets), TxType.INCOME, currentMonth, ::toUah) }

    val monthExpenseUah: Double by derivedStateOf { FinanceInsights.monthTotalUah(transactions.forStats(wallets), TxType.EXPENSE, currentMonth, ::toUah) }

    /** This month's spending so far vs. last month at the same point; null with no last month to compare. */
    val monthPaceUah: Pair<Double, Double>? by derivedStateOf { FinanceInsights.monthPaceUah(transactions.forStats(wallets), today, ::toUah) }

    val isSearchOrFilterActive: Boolean
        get() = search.isNotBlank() || typeFilter != TxTypeFilter.ALL || categoryFilter != null || historyFilter.activeCount > 0

    /** Mirrors renderFinance()'s filter chain: type -> period -> category -> search -> sort newest-first.
     *  Cached: it used to be a plain getter, re-filtering and re-sorting every row on each read. */
    val filteredTransactions: List<Transaction> by derivedStateOf { computeFilteredTransactions() }

    /** Source-wallet balance right after each transaction (the history rows' optional "balance after"). */
    val balancesAfter: Map<String, Double> by derivedStateOf { FinanceRepository.runningBalances(transactions, wallets.associate { it.id to it.openingBalance }) }

    /** Net in UAH per date (transfers excluded) — the day headers' sums, one pass instead of one filter per day. */
    fun dayNetsUah(txs: List<Transaction>): Map<String, Double> =
        txs.groupBy { it.date }.mapValues { (_, day) -> netUah(day) }

    private fun computeFilteredTransactions(): List<Transaction> =
        FinanceInsights.filter(
            transactions, typeFilter, periodFilter, categoryFilter, search, today,
            walletName = { id -> wallets.firstOrNull { it.id == id }?.name?.lowercase() ?: "" },
            tagNames = tags.associate { it.id to it.name },
            extra = historyFilter,
        )
}

/** Payday suggestion: move these amounts from [sourceWalletId] to goal wallets. */
data class SalaryAllocation(val sourceWalletId: String, val currency: String, val shares: List<SalaryAutopilot.GoalShare>, val comment: String?)

data class ShiftOutlook(
    val typicalPay: Double? = null,
    val remainingThisMonth: Double = 0.0,
    val lastMonthEarned: Double = 0.0,
    val marks: Map<LocalDate, ShiftMark> = emptyMap(),
)

data class MonthOutlook(val shiftsEarnings: Double, val recurringOut: Double, val recurringIn: Double) {
    val isEmpty: Boolean get() = shiftsEarnings <= 0 && recurringOut <= 0 && recurringIn <= 0
}

data class Contribution(val name: String, val isMe: Boolean, val income: Double, val expense: Double)

/** "A pays B" so the month's expenses end up split equally between members. */
data class Settlement(val from: String, val to: String, val amount: Double)

/**
 * Equal split of everyone's expenses: whoever paid less than the average owes
 * the difference to whoever paid more. Greedy largest-debtor → largest-creditor,
 * at most n-1 payments; amounts under 1 ₴ are rounding noise and dropped.
 */
fun settleEqually(contributions: List<Contribution>): List<Settlement> {
    if (contributions.size < 2) return emptyList()
    val share = contributions.sumOf { it.expense } / contributions.size
    val debtors = contributions.map { it.name to share - it.expense }.filter { it.second >= 1 }.sortedByDescending { it.second }.toMutableList()
    val creditors = contributions.map { it.name to it.expense - share }.filter { it.second >= 1 }.sortedByDescending { it.second }.toMutableList()
    val out = mutableListOf<Settlement>()
    while (debtors.isNotEmpty() && creditors.isNotEmpty()) {
        val (d, owe) = debtors.first()
        val (c, due) = creditors.first()
        val pay = minOf(owe, due)
        if (pay >= 1) out += Settlement(d, c, Math.round(pay * 100) / 100.0)
        if (owe - pay < 1) debtors.removeAt(0) else debtors[0] = d to owe - pay
        if (due - pay < 1) creditors.removeAt(0) else creditors[0] = c to due - pay
    }
    return out
}
