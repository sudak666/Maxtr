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

/** «Місяць» and «Рік» step back through history with ‹ › (ToolsViewModel.offset). */
enum class AnalyticsPeriod { MONTH, M3, YEAR, ALL }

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

    /** Steps back from the current month («Місяць») or year («Рік»); 0 = now. */
    var offset by mutableStateOf(0)
        private set

    fun onPeriodChange(value: AnalyticsPeriod) {
        if (value != period) { period = value; offset = 0 }
    }

    fun stepBack() { if (canStepBack) offset++ }
    fun stepForward() { if (offset > 0) offset-- }

    /** The month of the oldest operation: history does not go back past it. */
    private val earliestMonth: YearMonth? by derivedStateOf {
        statsTransactions.minOfOrNull { it.date.take(10) }?.let { runCatching { FinancialMonth.of(LocalDate.parse(it)) }.getOrNull() }
    }

    val selectedMonth: YearMonth get() = FinancialMonth.of(LocalDate.now()).minusMonths(offset.toLong())
    val selectedYear: Int get() = FinancialMonth.of(LocalDate.now()).year - offset

    val canStepBack: Boolean
        get() {
            val earliest = earliestMonth ?: return false
            return when (period) {
                AnalyticsPeriod.MONTH -> selectedMonth > earliest
                AnalyticsPeriod.YEAR -> selectedYear > earliest.year
                else -> false
            }
        }

    /** The chosen month or year has not ended: its totals are a part, not a result. */
    val periodRunning: Boolean get() = offset == 0 && (period == AnalyticsPeriod.MONTH || period == AnalyticsPeriod.YEAR)

    // Mirrors analyticsPredicates(): a "yyyy-MM" date prefix (or `>=` window
    // for 3m/all) selecting which transactions count for the current period.
    // Every total below used to re-filter the whole history on each read, and
    // Analytics reads a dozen of them per composition (A51 profile, 2026-12-01).
    // Both lists are cached until the inputs or the day change.
    private val statsTransactions: List<Transaction> by derivedStateOf { transactions.forStats(wallets) }

    private class PeriodCache(val source: List<Transaction>, val period: AnalyticsPeriod, val offset: Int, val startDay: Int, val today: LocalDate, val result: List<Transaction>)
    private var periodCache: PeriodCache? = null

    private fun periodTransactions(): List<Transaction> {
        val source = statsTransactions
        val p = period
        val o = offset
        val start = FinancialMonth.startDay
        val today = LocalDate.now()
        periodCache?.let { if (it.source === source && it.period == p && it.offset == o && it.startDay == start && it.today == today) return it.result }
        val window = AnalyticsWindows.range(p, today, o)
        val result = if (window == null) source else source.filter { window.contains(it.date) }
        return result.also { periodCache = PeriodCache(source, p, o, start, today, it) }
    }

    // The two sides of the «на X% менші» comparison (AnalyticsWindows): a
    // running period counts up to today and meets the same stretch before it.
    private fun comparedTransactions(previous: Boolean): List<Transaction>? {
        val (current, before) = AnalyticsWindows.comparison(period, LocalDate.now(), offset) ?: return null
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

    /**
     * The chosen month against the same month a year earlier: what came in
     * and went out then, and how this month's spending compares. Null when
     * that month has no operations.
     */
    data class YearAgo(val month: YearMonth, val income: Double, val expense: Double, val expenseChangePercent: Int?, val partial: Boolean)

    val yearAgo: YearAgo?
        get() {
            val (current, ago) = AnalyticsWindows.yearAgo(period, LocalDate.now(), offset) ?: return null
            val then = statsTransactions.filter { ago.contains(it.date) }
            if (then.isEmpty()) return null
            val expenseThen = then.filter { it.type == TxType.EXPENSE }.sumOf { it.inBase() }
            val expenseNow = statsTransactions.filter { it.type == TxType.EXPENSE && current.contains(it.date) }.sumOf { it.inBase() }
            return YearAgo(
                month = selectedMonth.minusYears(1),
                income = then.filter { it.type == TxType.INCOME }.sumOf { it.inBase() },
                expense = expenseThen,
                expenseChangePercent = if (expenseThen > 0) kotlin.math.round((expenseNow - expenseThen) / expenseThen * 100).toInt() else null,
                partial = offset == 0,
            )
        }

    /** The chosen period as an inclusive ISO date range for the history filter; nulls = all time. */
    fun periodRange(): Pair<String?, String?> =
        AnalyticsWindows.range(period, LocalDate.now(), offset)?.let { it.from.toString() to it.to.toString() } ?: (null to null)

    // category -> amount, sorted descending — mirrors byCatAmount()/renderCatList().
    val expenseByCategory: List<Pair<String, Double>>
        get() = periodTransactions().filter { it.type == TxType.EXPENSE }
            .groupBy { it.category }.mapValues { (_, txs) -> txs.sumOf { it.inBase() } }
            .toList().sortedByDescending { it.second }

    val incomeByCategory: List<Pair<String, Double>>
        get() = periodTransactions().filter { it.type == TxType.INCOME }
            .groupBy { it.category }.mapValues { (_, txs) -> txs.sumOf { it.inBase() } }
            .toList().sortedByDescending { it.second }

    // The trend chart's months (oldest first): six up to the chosen month, or
    // the chosen year's months (AnalyticsWindows.trendMonths). Cached like
    // periodTransactions(): the chart re-filtered the whole history once per
    // month on every read (~10% of an Analytics tab switch on the A51).
    private class TrendCache(val source: List<Transaction>, val rates: Map<String, Double>, val startDay: Int, val today: LocalDate, val months: List<YearMonth>, val result: List<MonthTotal>)
    private var trendCache: TrendCache? = null

    /** The chart's last month is the current one and still running: its point is drawn apart and left out of the average. */
    val currentMonthRunning: Boolean
        get() {
            val now = FinancialMonth.of(LocalDate.now())
            return trendTotals.lastOrNull()?.yearMonth == now && LocalDate.now() < FinancialMonth.lastDay(now)
        }

    val trendTotals: List<MonthTotal>
        get() {
            val transactions = statsTransactions
            val rates = currencyRates
            val start = FinancialMonth.startDay
            val today = LocalDate.now()
            // Months before the oldest operation are not zeros: they would pull
            // the average down (A51 check 2026-12-06: «Рік» 2026 began with six
            // empty months, the average read 377 ₴ instead of 831 ₴).
            val earliest = earliestMonth
            val months = AnalyticsWindows.trendMonths(period, today, offset).let { all ->
                if (earliest == null) all else all.filter { it >= earliest }.ifEmpty { all.takeLast(1) }
            }
            trendCache?.let { if (it.source === transactions && it.rates === rates && it.startDay == start && it.today == today && it.months == months) return it.result }
            return months.map { ym ->
                val monthTxs = transactions.filter { FinancialMonth.contains(ym, it.date) }
                MonthTotal(
                    yearMonth = ym,
                    income = monthTxs.filter { it.type == TxType.INCOME }.sumOf { it.inBase() },
                    expense = monthTxs.filter { it.type == TxType.EXPENSE }.sumOf { it.inBase() },
                )
            }.also { trendCache = TrendCache(transactions, rates, start, today, months, it) }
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

    /** Null for input that is not a number: a «0» read as the conversion's answer (A51 audit 2026-12-10). */
    val converterResult: Double?
        get() = parseMoneyInput(converterAmount)?.let { repository.convertCurrency(it, converterFrom, converterTo, currencyRates) }

    val converterInvalid: Boolean get() = converterAmount.isNotBlank() && parseMoneyInput(converterAmount) == null

    // Real synced rates take priority; SEED_RATES-backed currencies are
    // offered too so the converter/FX list aren't empty on a fresh account
    // that never opened Settings → FX rates.
    // The everyday ones first, the rest by code (it followed the rates map's own order).
    val availableCurrencies: List<String>
        get() {
            val all = (listOf("UAH") + currencyRates.keys + SEED_RATES.keys).distinct()
            val common = COMMON_CURRENCIES.filter { it in all }
            return common + (all - common.toSet()).sorted()
        }
}

/** Shown first in the currency pickers, in this order. */
internal val COMMON_CURRENCIES = listOf("UAH", "USD", "EUR", "PLN", "GBP")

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
