package ua.rytm.app.ui

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.data.FinancialMonth
import ua.rytm.app.ui.screens.finance.AnalyticsPeriod
import ua.rytm.app.ui.screens.finance.AnalyticsWindows
import ua.rytm.app.ui.screens.finance.DateWindow

class AnalyticsWindowsTest {
    @After fun reset() { FinancialMonth.startDay = 1 }

    private fun d(s: String) = LocalDate.parse(s)

    @Test fun runningMonthMeetsTheSameDaysOfTheMonthBefore() {
        FinancialMonth.startDay = 1
        val (now, before) = AnalyticsWindows.comparison(AnalyticsPeriod.MONTH, d("2026-12-05"))!!
        assertEquals(DateWindow(d("2026-12-01"), d("2026-12-05")), now)
        assertEquals(DateWindow(d("2026-11-01"), d("2026-11-05")), before)
        // A payment planned for later this month is not spent yet.
        assertFalse(now.contains("2026-12-20"))
        assertTrue(now.contains("2026-12-05T09:30"))
    }

    @Test fun shortMonthCapsTheStretch() {
        FinancialMonth.startDay = 1
        val (_, before) = AnalyticsWindows.comparison(AnalyticsPeriod.MONTH, d("2026-03-31"))!!
        assertEquals(DateWindow(d("2026-02-01"), d("2026-02-28")), before)
    }

    @Test fun threeMonthsMeetTheSameStretchThreeMonthsEarlier() {
        FinancialMonth.startDay = 1
        val (now, before) = AnalyticsWindows.comparison(AnalyticsPeriod.M3, d("2026-12-05"))!!
        assertEquals(DateWindow(d("2026-10-01"), d("2026-12-05")), now)
        // July, August and 1–5 September — not three whole months.
        assertEquals(DateWindow(d("2026-07-01"), d("2026-09-05")), before)
    }

    @Test fun finishedMonthMeetsTheWholeMonthBefore() {
        FinancialMonth.startDay = 1
        val (now, before) = AnalyticsWindows.comparison(AnalyticsPeriod.MONTH, d("2026-12-05"), offset = 1)!!
        assertEquals(DateWindow(d("2026-11-01"), d("2026-11-30")), now)
        assertEquals(DateWindow(d("2026-10-01"), d("2026-10-31")), before)
    }

    @Test fun financialMonthFromPayday() {
        FinancialMonth.startDay = 10
        val (now, before) = AnalyticsWindows.comparison(AnalyticsPeriod.MONTH, d("2026-12-14"))!!
        assertEquals(DateWindow(d("2026-12-10"), d("2026-12-14")), now)
        assertEquals(DateWindow(d("2026-11-10"), d("2026-11-14")), before)
    }

    @Test fun runningYearMeetsTheSameStretchOfLastYear() {
        FinancialMonth.startDay = 1
        val (now, before) = AnalyticsWindows.comparison(AnalyticsPeriod.YEAR, d("2026-12-05"))!!
        assertEquals(DateWindow(d("2026-01-01"), d("2026-12-05")), now)
        assertEquals(DateWindow(d("2025-01-01"), d("2025-12-05")), before)
    }

    @Test fun finishedYearMeetsTheWholeYearBefore() {
        FinancialMonth.startDay = 1
        val (now, before) = AnalyticsWindows.comparison(AnalyticsPeriod.YEAR, d("2026-12-05"), offset = 1)!!
        assertEquals(DateWindow(d("2025-01-01"), d("2025-12-31")), now)
        assertEquals(DateWindow(d("2024-01-01"), d("2024-12-31")), before)
        assertEquals(now, AnalyticsWindows.range(AnalyticsPeriod.YEAR, d("2026-12-05"), 1))
    }

    @Test fun monthMeetsTheSameMonthAYearAgo() {
        FinancialMonth.startDay = 1
        val (now, ago) = AnalyticsWindows.yearAgo(AnalyticsPeriod.MONTH, d("2026-12-05"))!!
        assertEquals(DateWindow(d("2026-12-01"), d("2026-12-05")), now)
        assertEquals(DateWindow(d("2025-12-01"), d("2025-12-05")), ago)
        val (old, oldAgo) = AnalyticsWindows.yearAgo(AnalyticsPeriod.MONTH, d("2026-12-05"), offset = 14)!!
        assertEquals(DateWindow(d("2025-10-01"), d("2025-10-31")), old)
        assertEquals(DateWindow(d("2024-10-01"), d("2024-10-31")), oldAgo)
        assertNull(AnalyticsWindows.yearAgo(AnalyticsPeriod.YEAR, d("2026-12-05")))
    }

    @Test fun trendShowsSixMonthsToTheChosenOneOrTheYearSoFar() {
        FinancialMonth.startDay = 1
        val six = AnalyticsWindows.trendMonths(AnalyticsPeriod.MONTH, d("2026-12-05"), offset = 12)
        assertEquals(java.time.YearMonth.of(2025, 7), six.first())
        assertEquals(java.time.YearMonth.of(2025, 12), six.last())
        assertEquals(12, AnalyticsWindows.trendMonths(AnalyticsPeriod.YEAR, d("2026-12-05"), offset = 1).size)
        assertEquals(3, AnalyticsWindows.trendMonths(AnalyticsPeriod.YEAR, d("2027-03-02")).size)
    }

    @Test fun allTimeHasNothingToCompare() {
        assertNull(AnalyticsWindows.comparison(AnalyticsPeriod.ALL, d("2026-12-05")))
    }
}
