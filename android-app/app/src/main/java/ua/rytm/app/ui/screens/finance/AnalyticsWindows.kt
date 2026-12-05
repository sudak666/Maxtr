package ua.rytm.app.ui.screens.finance

import java.time.LocalDate
import ua.rytm.app.data.FinancialMonth

/** An inclusive date range; ISO strings compare in date order. */
data class DateWindow(val from: LocalDate, val to: LocalDate) {
    private val fromIso = from.toString()
    private val toIso = to.toString()
    fun contains(date: String): Boolean = date.take(10).let { it >= fromIso && it <= toIso }
}

/**
 * Rytm 3.0 step 5: what Analytics compares. A period that is still running
 * is compared up to today with the same stretch of the period before it, so
 * 1–5 December meets 1–5 November, and «3 місяці» (October to today) meets
 * July, August and 1–5 September. Against whole months a fresh period always
 * looked cheaper. A finished period («Минулий») meets the whole month before.
 */
object AnalyticsWindows {
    /** (this period, the one it is compared with); null for «Усе». */
    fun comparison(period: AnalyticsPeriod, today: LocalDate): Pair<DateWindow, DateWindow>? {
        val now = FinancialMonth.of(today)
        val day = FinancialMonth.dayNumber(today)
        return when (period) {
            AnalyticsPeriod.MONTH -> {
                val prev = now.minusMonths(1)
                DateWindow(FinancialMonth.firstDay(now), today) to DateWindow(FinancialMonth.firstDay(prev), FinancialMonth.cutoff(prev, day))
            }
            AnalyticsPeriod.PREV -> {
                val last = now.minusMonths(1)
                val before = now.minusMonths(2)
                DateWindow(FinancialMonth.firstDay(last), FinancialMonth.lastDay(last)) to
                    DateWindow(FinancialMonth.firstDay(before), FinancialMonth.lastDay(before))
            }
            AnalyticsPeriod.M3 -> DateWindow(FinancialMonth.firstDay(now.minusMonths(2)), today) to
                DateWindow(FinancialMonth.firstDay(now.minusMonths(5)), FinancialMonth.cutoff(now.minusMonths(3), day))
            AnalyticsPeriod.ALL -> null
        }
    }
}
