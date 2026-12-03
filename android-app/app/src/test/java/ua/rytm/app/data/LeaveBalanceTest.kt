package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.ui.screens.shifts.AutoFillSchedule
import ua.rytm.app.ui.screens.shifts.EarningsForecast
import ua.rytm.app.ui.screens.shifts.LeaveBalance
import ua.rytm.app.ui.screens.shifts.ShiftType
import java.time.LocalDate
import java.time.YearMonth

class LeaveBalanceTest {
    private val day = ShiftType("d", "Day", "Д", "Д", 0, 1000.0, 12.0, false)
    private val vacation = ShiftType("v", "Відпустка", "Відп", "Відп", 0, 0.0, 0.0, true, yearDays = 24)
    private val off = ShiftType("o", "Off", "В", "В", 0, 0.0, 0.0, true)

    @Test fun countsThisYearsDaysOfTrackedTypesOnly() {
        val shifts = mapOf(
            "2025-12-30" to listOf("v"),
            "2026-07-01" to listOf("v"),
            "2026-07-02" to listOf("v"),
            "2026-12-28" to listOf("v"), // placed ahead counts
            "2026-07-03" to listOf("o"),
        )
        val uses = LeaveBalance.forYear(2026, shifts, listOf(day, vacation, off))
        assertEquals(1, uses.size)
        assertEquals(3, uses[0].used)
        assertEquals(21, uses[0].left)
        assertTrue(LeaveBalance.forYear(2026, shifts, listOf(day, off)).isEmpty())
    }

    @Test fun normIsEightHoursPerWeekday() {
        assertEquals(23 * 8.0, EarningsForecast.normHours(YearMonth.of(2026, 12)), 0.0) // Dec 2026: 23 weekdays
        assertEquals(20 * 8.0, EarningsForecast.normHours(YearMonth.of(2026, 2)), 0.0)
    }

    @Test fun monthHoursIncludeScheduleDays() {
        val schedule = AutoFillSchedule(enabled = true, typeId = "d", pattern = "every", anchorDate = "2026-06-01")
        val f = EarningsForecast.forMonth(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 2), mapOf("2026-12-01" to listOf("d"), "2026-12-03" to listOf("o")), listOf(day, off), schedule)
        assertEquals(30 * 12.0, f.hours, 0.0) // 31 days minus the day off by hand
    }
}
