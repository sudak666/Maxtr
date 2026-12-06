package ua.rytm.app.ui.screens.finance

import java.time.LocalDate
import java.time.YearMonth
import ua.rytm.app.data.FinancialMonth

/** An inclusive date range; ISO strings compare in date order. */
data class DateWindow(val from: LocalDate, val to: LocalDate) {
    private val fromIso = from.toString()
    private val toIso = to.toString()
    fun contains(date: String): Boolean = date.take(10).let { it >= fromIso && it <= toIso }
}

/**
 * What Analytics shows and compares. [offset] steps back from the current
 * month («Місяць») or year («Рік»): the owner wants to see, years on, what a
 * month or a year earned and spent (2026-12-06).
 *
 * A period that is still running is compared up to today with the same
 * stretch of the period before it, so 1–5 December meets 1–5 November, and
 * «3 місяці» (October to today) meets July, August and 1–5 September. Against
 * whole periods a fresh one always looked cheaper. A finished period meets
 * the whole one before it.
 */
object AnalyticsWindows {
    fun yearWindow(year: Int): DateWindow =
        DateWindow(FinancialMonth.firstDay(YearMonth.of(year, 1)), FinancialMonth.lastDay(YearMonth.of(year, 12)))

    /** The whole chosen period; null for «Весь час». */
    fun range(period: AnalyticsPeriod, today: LocalDate, offset: Int = 0): DateWindow? {
        val now = FinancialMonth.of(today)
        return when (period) {
            AnalyticsPeriod.MONTH -> now.minusMonths(offset.toLong()).let { DateWindow(FinancialMonth.firstDay(it), FinancialMonth.lastDay(it)) }
            AnalyticsPeriod.M3 -> DateWindow(FinancialMonth.firstDay(now.minusMonths(2)), FinancialMonth.lastDay(now))
            AnalyticsPeriod.YEAR -> yearWindow(now.year - offset)
            AnalyticsPeriod.ALL -> null
        }
    }

    /** (this period, the one it is compared with); null for «Весь час». */
    fun comparison(period: AnalyticsPeriod, today: LocalDate, offset: Int = 0): Pair<DateWindow, DateWindow>? {
        val now = FinancialMonth.of(today)
        val day = FinancialMonth.dayNumber(today)
        return when (period) {
            AnalyticsPeriod.MONTH -> {
                val month = now.minusMonths(offset.toLong())
                val prev = month.minusMonths(1)
                if (offset == 0) DateWindow(FinancialMonth.firstDay(month), today) to DateWindow(FinancialMonth.firstDay(prev), FinancialMonth.cutoff(prev, day))
                else DateWindow(FinancialMonth.firstDay(month), FinancialMonth.lastDay(month)) to DateWindow(FinancialMonth.firstDay(prev), FinancialMonth.lastDay(prev))
            }
            AnalyticsPeriod.M3 -> DateWindow(FinancialMonth.firstDay(now.minusMonths(2)), today) to
                DateWindow(FinancialMonth.firstDay(now.minusMonths(5)), FinancialMonth.cutoff(now.minusMonths(3), day))
            AnalyticsPeriod.YEAR -> {
                val year = now.year - offset
                if (offset == 0) {
                    DateWindow(FinancialMonth.firstDay(YearMonth.of(year, 1)), today) to
                        DateWindow(FinancialMonth.firstDay(YearMonth.of(year - 1, 1)), FinancialMonth.cutoff(now.minusYears(1), day))
                } else {
                    yearWindow(year) to yearWindow(year - 1)
                }
            }
            AnalyticsPeriod.ALL -> null
        }
    }

    /**
     * The chosen month against the same month a year earlier (only for
     * «Місяць»): the running month up to today meets the same days then.
     */
    fun yearAgo(period: AnalyticsPeriod, today: LocalDate, offset: Int = 0): Pair<DateWindow, DateWindow>? {
        if (period != AnalyticsPeriod.MONTH) return null
        val month = FinancialMonth.of(today).minusMonths(offset.toLong())
        val ago = month.minusYears(1)
        return if (offset == 0) {
            DateWindow(FinancialMonth.firstDay(month), today) to DateWindow(FinancialMonth.firstDay(ago), FinancialMonth.cutoff(ago, FinancialMonth.dayNumber(today)))
        } else {
            DateWindow(FinancialMonth.firstDay(month), FinancialMonth.lastDay(month)) to DateWindow(FinancialMonth.firstDay(ago), FinancialMonth.lastDay(ago))
        }
    }

    /** The months the trend chart shows: six up to the chosen month, or the chosen year's months so far. */
    fun trendMonths(period: AnalyticsPeriod, today: LocalDate, offset: Int = 0): List<YearMonth> {
        val now = FinancialMonth.of(today)
        return when (period) {
            AnalyticsPeriod.YEAR -> (1..12).map { YearMonth.of(now.year - offset, it) }.filter { it <= now }
            AnalyticsPeriod.MONTH -> (5 downTo 0).map { now.minusMonths(offset.toLong() + it) }
            else -> (5 downTo 0).map { now.minusMonths(it.toLong()) }
        }
    }
}
