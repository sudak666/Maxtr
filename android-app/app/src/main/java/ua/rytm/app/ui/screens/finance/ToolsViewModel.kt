package ua.rytm.app.ui.screens.finance

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.SEED_RATES
import ua.rytm.app.data.FinancialMonth
import java.time.LocalDate
import java.time.YearMonth
import androidx.compose.runtime.Immutable

enum class AnalyticsPeriod { MONTH, PREV, M3, ALL }

@Immutable
data class MonthTotal(val yearMonth: YearMonth, val income: Double, val expense: Double)

// Mirrors js/finance.js/analytics-csv.js's Tools bottom sheet
// (analyticsPredicates()/renderCatList()/computeWalletBalances()) — the
// donut/6-month chart/FX-widget/converter all read off the same
// already-synced FinanceRepository flows already used by the Finance tab,
// plus the currencyRates flow (step 36 supplement) for real FX math instead
// of a hardcoded sample rate.
class ToolsViewModel(private val repository: FinanceRepository) : ViewModel() {

    companion object {
        fun factory(repository: FinanceRepository) = viewModelFactory {
            initializer { ToolsViewModel(repository) }
        }
    }

    private var transactions by mutableStateOf<List<Transaction>>(emptyList())
    var wallets by mutableStateOf<List<Wallet>>(emptyList())
        private set
    var currencyRates by mutableStateOf<Map<String, Double>>(emptyMap())
        private set

    var period by mutableStateOf(AnalyticsPeriod.MONTH)
        private set

    init {
        repository.transactions.onEach { transactions = it }.launchIn(viewModelScope)
        repository.wallets.onEach { wallets = it }.launchIn(viewModelScope)
        repository.currencyRates.onEach { currencyRates = it }.launchIn(viewModelScope)
    }

    fun onPeriodChange(value: AnalyticsPeriod) { period = value }

    // Mirrors analyticsPredicates(): a "yyyy-MM" date prefix (or `>=` window
    // for 3m/all) selecting which transactions count for the current period.
    // Every total below used to re-filter the whole history on each read, and
    // Analytics reads a dozen of them per composition (A51 profile, 2026-12-01).
    // Both lists are cached until the inputs or the day change.
    private val statsTransactions: List<Transaction> by derivedStateOf { transactions.forStats(wallets) }

    private class PeriodCache(val source: List<Transaction>, val period: AnalyticsPeriod, val startDay: Int, val today: LocalDate, val result: List<Transaction>)
    private var periodCache: PeriodCache? = null

    private fun periodTransactions(): List<Transaction> {
        val source = statsTransactions
        val p = period
        val start = FinancialMonth.startDay
        val today = LocalDate.now()
        periodCache?.let { if (it.source === source && it.period == p && it.startDay == start && it.today == today) return it.result }
        return computePeriodTransactions(source, p, today).also { periodCache = PeriodCache(source, p, start, today, it) }
    }

    private fun computePeriodTransactions(transactions: List<Transaction>, period: AnalyticsPeriod, today: LocalDate): List<Transaction> {
        val now = FinancialMonth.of(today)
        return when (period) {
            AnalyticsPeriod.MONTH -> transactions.filter { FinancialMonth.contains(now, it.date) }
            AnalyticsPeriod.PREV -> transactions.filter { FinancialMonth.contains(now.minusMonths(1), it.date) }
            AnalyticsPeriod.M3 -> {
                val from = FinancialMonth.firstDay(now.minusMonths(2)).toString()
                transactions.filter { it.date >= from }
            }
            AnalyticsPeriod.ALL -> transactions
        }
    }

    // The two sides of the «на X% менші» comparison (AnalyticsWindows): a
    // running period counts up to today and meets the same stretch before it.
    private fun comparedTransactions(previous: Boolean): List<Transaction>? {
        val (current, before) = AnalyticsWindows.comparison(period, LocalDate.now()) ?: return null
        val window = if (previous) before else current
        return statsTransactions.filter { window.contains(it.date) }
    }

    private fun previousPeriodTransactions(): List<Transaction>? = comparedTransactions(previous = true)

    // Analytics totals are in UAH; a EUR/USD wallet's amounts used to be summed
    // raw ("57 грн" for 57 €, seen live), unlike the converted Finance balance.
    private fun Transaction.inBase(): Double = ua.rytm.app.data.convertCurrencyAmount(amount, currency, "UAH", currencyRates)

    val totalIncome: Double get() = periodTransactions().filter { it.type == TxType.INCOME }.sumOf { it.inBase() }
    val totalExpense: Double get() = periodTransactions().filter { it.type == TxType.EXPENSE }.sumOf { it.inBase() }
    val difference: Double get() = totalIncome - totalExpense
    val savingsRate: Int get() = if (totalIncome > 0) kotlin.math.round((difference / totalIncome) * 100).toInt() else 0 // rounded like the PWA (−1,92 → −2)

    val expenseChangePercent: Int?
        get() {
            val previous = previousPeriodTransactions()?.filter { it.type == TxType.EXPENSE }?.sumOf { it.inBase() } ?: return null
            if (previous <= 0) return null
            val current = comparedTransactions(previous = false).orEmpty().filter { it.type == TxType.EXPENSE }.sumOf { it.inBase() }
            return kotlin.math.round(((current - previous) / previous) * 100).toInt()
        }

    val topExpenseGrowth: CategoryGrowth?
        get() {
            val previous = previousPeriodTransactions() ?: return null
            val currentByCategory = comparedTransactions(previous = false).orEmpty().filter { it.type == TxType.EXPENSE }.groupBy { it.category }.mapValues { it.value.sumOf { it.inBase() } }
            val previousByCategory = previous.filter { it.type == TxType.EXPENSE }.groupBy { it.category }.mapValues { it.value.sumOf { it.inBase() } }
            return topCategoryGrowth(currentByCategory, previousByCategory)
        }

    /** One category in the chosen period: its total, the previous period's, and the split by subcategory (null = none). */
    data class CategoryDetail(val total: Double, val previous: Double?, val count: Int, val bySubcategory: List<Pair<String?, Double>>, val compared: Double = total)

    fun categoryDetail(type: TxType, category: String): CategoryDetail {
        val own = periodTransactions().filter { it.type == type && it.category == category }
        val previous = previousPeriodTransactions()?.filter { it.type == type && it.category == category }?.sumOf { it.inBase() }
        return CategoryDetail(
            total = own.sumOf { it.inBase() },
            previous = previous,
            count = own.size,
            bySubcategory = own.groupBy { it.subcategory }.mapValues { (_, txs) -> txs.sumOf { it.inBase() } }.toList().sortedByDescending { it.second },
            // Up to today, like the stretch it is compared with (a payment dated later is not spent yet).
            compared = comparedTransactions(previous = false)?.filter { it.type == type && it.category == category }?.sumOf { it.inBase() } ?: own.sumOf { it.inBase() },
        )
    }

    /** The chosen period as an inclusive ISO date range for the history filter; nulls = all time. */
    fun periodRange(): Pair<String?, String?> {
        val now = FinancialMonth.of(LocalDate.now())
        return when (period) {
            AnalyticsPeriod.MONTH -> FinancialMonth.firstDay(now).toString() to FinancialMonth.lastDay(now).toString()
            AnalyticsPeriod.PREV -> FinancialMonth.firstDay(now.minusMonths(1)).toString() to FinancialMonth.lastDay(now.minusMonths(1)).toString()
            AnalyticsPeriod.M3 -> FinancialMonth.firstDay(now.minusMonths(2)).toString() to FinancialMonth.lastDay(now).toString()
            AnalyticsPeriod.ALL -> null to null
        }
    }

    // category -> amount, sorted descending — mirrors byCatAmount()/renderCatList().
    val expenseByCategory: List<Pair<String, Double>>
        get() = periodTransactions().filter { it.type == TxType.EXPENSE }
            .groupBy { it.category }.mapValues { (_, txs) -> txs.sumOf { it.inBase() } }
            .toList().sortedByDescending { it.second }

    val incomeByCategory: List<Pair<String, Double>>
        get() = periodTransactions().filter { it.type == TxType.INCOME }
            .groupBy { it.category }.mapValues { (_, txs) -> txs.sumOf { it.inBase() } }
            .toList().sortedByDescending { it.second }

    // Last 6 calendar months (oldest first) — mirrors the PWA's 6-month chart.
    // Cached like periodTransactions(): the chart re-filtered the whole history
    // six times per read (~10% of an Analytics tab switch on the A51).
    private class SixMonthCache(val source: List<Transaction>, val rates: Map<String, Double>, val startDay: Int, val today: LocalDate, val result: List<MonthTotal>)
    private var sixMonthCache: SixMonthCache? = null

    /** The current financial month is still running: its point is drawn apart and left out of the average. */
    val currentMonthRunning: Boolean get() = LocalDate.now() < FinancialMonth.lastDay(FinancialMonth.of(LocalDate.now()))

    val sixMonthTotals: List<MonthTotal>
        get() {
            val transactions = statsTransactions
            val rates = currencyRates
            val start = FinancialMonth.startDay
            val today = LocalDate.now()
            sixMonthCache?.let { if (it.source === transactions && it.rates === rates && it.startDay == start && it.today == today) return it.result }
            val now = FinancialMonth.of(today)
            return (5 downTo 0).map { offset ->
                val ym = now.minusMonths(offset.toLong())
                val monthTxs = transactions.filter { FinancialMonth.contains(ym, it.date) }
                MonthTotal(
                    yearMonth = ym,
                    income = monthTxs.filter { it.type == TxType.INCOME }.sumOf { it.inBase() },
                    expense = monthTxs.filter { it.type == TxType.EXPENSE }.sumOf { it.inBase() },
                )
            }.also { sixMonthCache = SixMonthCache(transactions, rates, start, today, it) }
        }

    // ---- Currency converter ----
    var converterAmount by mutableStateOf("1")
        private set
    var converterFrom by mutableStateOf("USD")
        private set
    var converterTo by mutableStateOf("UAH")
        private set

    fun onConverterAmountChange(value: String) { converterAmount = value }
    fun onConverterFromChange(value: String) { converterFrom = value }
    fun onConverterToChange(value: String) { converterTo = value }
    fun swapConverter() { val f = converterFrom; converterFrom = converterTo; converterTo = f }

    val converterResult: Double
        get() = repository.convertCurrency(parseMoneyInput(converterAmount) ?: 0.0, converterFrom, converterTo, currencyRates)

    // Real synced rates take priority; SEED_RATES-backed currencies are
    // offered too so the converter/FX list aren't empty on a fresh account
    // that never opened Settings → FX rates.
    val availableCurrencies: List<String>
        get() = (listOf("UAH") + currencyRates.keys + SEED_RATES.keys).distinct()
}

/** The category whose spending grew the most: [increase] in hryvnias, [percent] against the previous period. */
data class CategoryGrowth(val category: String, val increase: Double, val percent: Int)

/**
 * Ranked by the hryvnias added, not by the percent: by percent a 50 ₴
 * subscription that became 310 ₴ (+521 %) beat rent that grew by 3 000 ₴
 * (outside review, 2026-11-27). Same ±5 % floor as the total, so a
 * 985,62 vs 985,00 month never says «зросли +0%».
 */
internal fun topCategoryGrowth(current: Map<String, Double>, previous: Map<String, Double>): CategoryGrowth? =
    current.mapNotNull { (category, amount) ->
        val before = previous[category] ?: return@mapNotNull null
        if (before <= 0 || amount <= before) return@mapNotNull null
        // Rounded like the month summary (1346 vs 1347 seen live).
        val percent = Math.round((amount - before) / before * 100).toInt()
        if (percent < 5) null else CategoryGrowth(category, amount - before, percent)
    }.maxByOrNull { it.increase }
