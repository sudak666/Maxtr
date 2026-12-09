package ua.rytm.app.ui.screens.finance

import ua.rytm.app.data.FinancialMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * A year in money, the yearly "Wrapped": the twelve financial months of
 * [year] (FinancialMonth, so a payday-based month counts the same here),
 * compared with the year before. A year still running is compared with the
 * same stretch of the previous one, or December would always look cheaper.
 */
data class YearSummary(
    val year: Int,
    val income: Double,
    val expense: Double,
    val previousIncome: Double,
    val previousExpense: Double,
    val months: List<MonthTotal>,
    /** Every expense category of the year, biggest first. */
    val categories: List<MonthSummary.CategoryShare>,
    val biggestExpense: Transaction?,
    /** The place (comment) the user paid most often, habit spending only. */
    val favouritePlace: Place?,
    val transactionCount: Int,
    val expenseCount: Int,
    val days: Int,
    val noSpendDays: Int,
    val partial: Boolean,
) {
    /** [finished]: the month is over (a running one would always look thrifty). */
    data class MonthTotal(val month: YearMonth, val income: Double, val expense: Double, val finished: Boolean = true)
    data class Place(val name: String, val count: Int, val amount: Double)

    val net: Double get() = income - expense
    val isEmpty: Boolean get() = transactionCount == 0
    val topCategories: List<MonthSummary.CategoryShare> get() = categories.take(5)

    /** The month with the most spending, among months that have any. */
    val priciestMonth: MonthTotal? get() = months.filter { it.expense > 0 }.maxByOrNull { it.expense }

    /** The month with the least spending, among those with any (a month not started yet has none). */
    val cheapestMonth: MonthTotal? get() = months.filter { it.expense > 0 && it.finished }.takeIf { it.size >= 2 }?.minByOrNull { it.expense }

    /** Share of income kept, 0–100; null without income or when nothing was kept. */
    val savedPercent: Int? get() = if (income <= 0 || net <= 0) null else Math.round(net / income * 100).toInt()

    val expenseChangePercent: Int? get() = if (previousExpense <= 0) null else Math.round((expense - previousExpense) / previousExpense * 100).toInt()

    companion object {
        fun firstDay(year: Int): LocalDate = FinancialMonth.firstDay(YearMonth.of(year, 1))
        fun lastDay(year: Int): LocalDate = FinancialMonth.lastDay(YearMonth.of(year, 12))

        /** The year whose financial month [date] falls in. */
        fun yearOf(date: LocalDate): Int = FinancialMonth.of(date).year

        /** All sums in UAH via [toUah]; transfers are left out. [today] cuts a running year. */
        fun compute(
            transactions: List<Transaction>,
            year: Int,
            today: LocalDate,
            planned: List<Recurring> = emptyList(),
            toUah: (Transaction) -> Double,
        ): YearSummary {
            val first = firstDay(year)
            val fullLast = lastDay(year)
            val partial = today in first..fullLast.minusDays(1)
            val last = if (partial) today else fullLast
            val prevFirst = firstDay(year - 1)
            val prevLast = if (partial) minOf(lastDay(year - 1), today.minusYears(1)) else lastDay(year - 1)
            val from = first.toString()
            val to = last.toString()
            val current = transactions.filter { it.type != TxType.TRANSFER && it.date.take(10) in from..to }
            val previous = transactions.filter { it.type != TxType.TRANSFER && it.date.take(10) in prevFirst.toString()..prevLast.toString() }
            val expenses = current.filter { it.type == TxType.EXPENSE }
            val previousExpenses = previous.filter { it.type == TxType.EXPENSE }
            val previousByCategory = previousExpenses.groupBy { it.category }.mapValues { (_, l) -> l.sumOf(toUah) }
            val categories = expenses.groupBy { it.category }
                .map { (c, l) -> MonthSummary.CategoryShare(c, l.sumOf(toUah), previousByCategory[c] ?: 0.0) }
                .sortedByDescending { it.amount }
            val months = (1..12).map { m ->
                val ym = YearMonth.of(year, m)
                val inMonth = current.filter { FinancialMonth.contains(ym, it.date) }
                MonthTotal(ym, inMonth.filter { it.type == TxType.INCOME }.sumOf(toUah), inMonth.filter { it.type == TxType.EXPENSE }.sumOf(toUah), FinancialMonth.lastDay(ym) <= last && (!partial || FinancialMonth.lastDay(ym) < today))
            }
            val habit = CashForecast.habitSpending(expenses, planned)
            // «Коло» and «коло » are one place; a place needs a few visits to be a habit.
            val place = habit.filter { !it.comment.isNullOrBlank() }
                .groupBy { it.comment!!.trim().lowercase() }
                .filterValues { it.size >= 3 }
                .maxWithOrNull(compareBy({ it.value.size }, { it.value.sumOf(toUah) }))
                ?.let { (_, l) -> Place(l.groupingBy { it.comment!!.trim() }.eachCount().maxBy { it.value }.key, l.size, l.sumOf(toUah)) }
            // Days are counted from the first entry ever: months before the user
            // started with Rytm are not «days without spending» (owner's 2026: 201 of 343).
            val firstEntry = transactions.minOfOrNull { it.date.take(10) }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val countFrom = maxOf(first, firstEntry ?: first)
            val days = (ChronoUnit.DAYS.between(countFrom, last) + 1).toInt().coerceAtLeast(0)
            val spendDays = expenses.mapTo(HashSet()) { it.date.take(10) }.count { it >= countFrom.toString() }
            return YearSummary(
                year = year,
                income = current.filter { it.type == TxType.INCOME }.sumOf(toUah),
                expense = expenses.sumOf(toUah),
                previousIncome = previous.filter { it.type == TxType.INCOME }.sumOf(toUah),
                previousExpense = previousExpenses.sumOf(toUah),
                months = months,
                categories = categories,
                biggestExpense = habit.maxByOrNull(toUah),
                favouritePlace = place,
                transactionCount = current.size,
                expenseCount = expenses.size,
                days = days,
                noSpendDays = (days - spendDays).coerceAtLeast(0),
                partial = partial,
            )
        }
    }
}
