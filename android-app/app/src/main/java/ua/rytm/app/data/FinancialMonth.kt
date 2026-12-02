package ua.rytm.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * The user's month: it starts on [startDay] (say, payday) and is labelled by the
 * calendar month it starts in. [startDay] is snapshot state, so derived totals
 * recompute when it changes. Capped at 28, so every month has that day.
 */
object FinancialMonth {
    const val MAX_START_DAY = 28
    var startDay by mutableIntStateOf(1)

    fun of(date: LocalDate): YearMonth =
        YearMonth.from(date).let { if (date.dayOfMonth < startDay) it.minusMonths(1) else it }

    fun firstDay(month: YearMonth): LocalDate = month.atDay(startDay)
    fun lastDay(month: YearMonth): LocalDate = month.plusMonths(1).atDay(startDay).minusDays(1)

    /** [date] is "yyyy-MM-dd…"; plain string order is date order. */
    fun contains(month: YearMonth, date: String): Boolean {
        val b = bounds(month)
        return comparePrefix(date, b.first) >= 0 && comparePrefix(date, b.last) <= 0
    }

    // contains() runs for every transaction in every month filter. It used to
    // build two LocalDates and four strings per call, enough garbage to cost
    // tens of ms on a tab switch (A51 profile, 2026-12-01). Callers filter one
    // month at a time, so a single remembered month is enough.
    private class Bounds(val month: YearMonth, val startDay: Int, val first: String, val last: String)
    @Volatile private var lastBounds: Bounds? = null

    private fun bounds(month: YearMonth): Bounds {
        val start = startDay
        lastBounds?.let { if (it.month == month && it.startDay == start) return it }
        return Bounds(month, start, firstDay(month).toString(), lastDay(month).toString()).also { lastBounds = it }
    }

    /** `date.take(10).compareTo(bound)` without the substring. */
    private fun comparePrefix(date: String, bound: String): Int {
        val n = minOf(10, date.length)
        val m = minOf(n, bound.length)
        for (i in 0 until m) {
            val d = date[i] - bound[i]
            if (d != 0) return d
        }
        return n - bound.length
    }

    /** 1 on the month's first day. */
    fun dayNumber(date: LocalDate): Int = ChronoUnit.DAYS.between(firstDay(of(date)), date).toInt() + 1

    /** The last date of [month] for a comparison over its first [days] days. */
    fun cutoff(month: YearMonth, days: Int): LocalDate =
        minOf(firstDay(month).plusDays(days - 1L), lastDay(month))
}
