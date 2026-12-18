package ua.rytm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.ui.screens.finance.CapitalHistory
import ua.rytm.app.ui.screens.finance.CashEvent
import ua.rytm.app.ui.screens.finance.CashForecast
import ua.rytm.app.ui.screens.finance.ForecastDay
import ua.rytm.app.ui.screens.finance.Pulse
import ua.rytm.app.ui.screens.finance.ShiftMarkKind
import ua.rytm.app.ui.screens.shifts.AutoFillSchedule
import ua.rytm.app.ui.screens.shifts.ShiftType
import java.time.LocalDate

class PulseTest {
    private val today = LocalDate.parse("2026-12-05")
    private fun d(day: Int) = LocalDate.of(2026, 12, day)
    private fun ev(day: Int, amount: Double) = CashEvent(d(day), "x", amount, 0.0)

    @Test fun allowanceSplitsWhatIsLeftAfterPaymentsUntilPayday() {
        // 1 000 now, rent 300 on the 7th, salary on the 10th: 700 over the 5th…9th.
        val (perDay, until) = Pulse.allowance(1000.0, listOf(ev(7, -300.0), ev(10, 5000.0), ev(12, -200.0)), today, d(31))
        assertEquals(140.0, perDay, 0.001)
        assertEquals(d(10), until)
    }

    @Test fun allowanceIgnoresIncomeThatArrivesLater() {
        // The salary on the 10th cannot pay for the 6th: no income today or before.
        val (perDay, _) = Pulse.allowance(100.0, listOf(ev(10, 50_000.0)), today, d(31))
        assertEquals(20.0, perDay, 0.001)
    }

    @Test fun allowanceWithoutIncomeRunsToTheEndAndNeverGoesNegative() {
        val (perDay, until) = Pulse.allowance(270.0, emptyList(), today, d(31))
        assertEquals(10.0, perDay, 0.001)
        assertEquals(LocalDate.parse("2027-01-01"), until)
        assertEquals(0.0, Pulse.allowance(100.0, listOf(ev(6, -500.0)), today, d(31)).first, 0.0)
    }

    @Test fun paydayTodayNotRecordedYetCountsAsToday() {
        // 300 now and 1 000 expected today, the next one on the 15th: 1 300 over ten days.
        val (perDay, until) = Pulse.allowance(300.0, listOf(ev(5, 1000.0), ev(15, 1000.0)), today, d(31))
        assertEquals(130.0, perDay, 0.001)
        assertEquals(d(15), until)
    }

    @Test fun paydayTomorrowLeavesOneDay() {
        val (perDay, until) = Pulse.allowance(300.0, listOf(ev(6, 1000.0)), today, d(31))
        assertEquals(300.0, perDay, 0.001)
        assertEquals(d(6), until)
    }

    private val day = ShiftType("day", "Денна", "Д", "Д", 0xFF3AA7BF, 1200.0, 12.0, false)
    private val off = ShiftType("off", "Вихідний", "В", "В", 0xFF888888, 0.0, 0.0, true)
    private val vacation = ShiftType("vac", "Відпустка", "Вд", "Вд", 0xFF44AA44, 0.0, 0.0, true, yearDays = 24)

    @Test fun shiftMarksReadWorkedPlannedScheduleAndLeave() {
        val placed = mapOf(
            "2026-12-04" to listOf("day"),
            "2026-12-05" to listOf("day"),
            "2026-12-06" to listOf("day"),
            "2026-12-07" to listOf("vac"),
            "2026-12-08" to listOf("off"),
        )
        val schedule = AutoFillSchedule(enabled = true, typeId = "day", pattern = "every", anchorDate = "2026-12-01")
        val marks = Pulse.shiftMarks(d(3), d(10), today, placed, listOf(day, off, vacation), schedule)
        assertNull("before today nothing placed: the schedule says nothing about the past", marks[d(3)])
        assertEquals(ShiftMarkKind.WORKED, marks[d(4)]?.kind)
        assertEquals(ShiftMarkKind.WORKED, marks[d(5)]?.kind)
        assertEquals(ShiftMarkKind.PLANNED, marks[d(6)]?.kind)
        assertEquals(ShiftMarkKind.LEAVE, marks[d(7)]?.kind)
        assertNull("a plain day off is not a mark", marks[d(8)])
        assertEquals(ShiftMarkKind.SCHEDULE, marks[d(9)]?.kind)
        assertEquals("Д", marks[d(9)]?.code)
    }

    @Test fun buildKeepsThisMonthsPastAndSpellsOutTheWeek() {
        val path = (5..31).map { ForecastDay(d(it), 1000.0 - it, if (it == 10) listOf(ev(10, 5000.0)) else emptyList()) }
        val forecast = CashForecast(
            end = d(31), startBalance = 1000.0, habit = null, plannedIn = 5000.0, plannedOut = 0.0,
            unplannedSpend = 0.0, unplannedDays = 26, events = listOf(ev(10, 5000.0), ev(8, -100.0)),
            endBalance = 900.0, shortfallDate = null, shortfall = 0.0, lowestDate = null, path = path,
        )
        val past = (1..5).map { CapitalHistory.Point(d(it).minusDays(5), 0.0) } + (1..5).map { CapitalHistory.Point(d(it), 0.0) }
        val pulse = Pulse.build(forecast, past, emptyMap(), today, d(1))
        assertEquals((1..5).map { d(it) }, pulse.past.map { it.date })
        assertEquals(5, pulse.daysToIncome)
        assertEquals(7, pulse.week.size)
        assertTrue(pulse.week.first { it.date == d(8) }.payment)
        assertFalse(pulse.week.first { it.date == d(9) }.income)
    }

    private fun pulse(shortfall: LocalDate?, until: LocalDate, marks: Map<LocalDate, ua.rytm.app.ui.screens.finance.ShiftMark>) =
        Pulse(d(1), today, d(10), emptyList(), emptyList(), null, 0.0, until, 0.0, shortfall, emptyList(), marks)

    @Test fun shortBeforeIncomeOnlyWhenTheGapComesFirst() {
        assertTrue(pulse(d(8), d(9), emptyMap()).shortBeforeIncome)
        assertFalse(pulse(d(20), d(9), emptyMap()).shortBeforeIncome)
        assertFalse(pulse(null, d(9), emptyMap()).shortBeforeIncome)
    }

    @Test fun shiftBandHiddenWhenEveryDayIsTheSameShift() {
        val d1 = ua.rytm.app.ui.screens.finance.ShiftMark("Д", "Денна", 0, ShiftMarkKind.WORKED)
        val n = ua.rytm.app.ui.screens.finance.ShiftMark("Н", "Нічна", 0, ShiftMarkKind.WORKED)
        val every = (1..10).associate { d(it) to d1 }
        assertFalse(pulse(null, d(9), every).showShiftBand)
        assertFalse(pulse(null, d(9), emptyMap()).showShiftBand)
        assertTrue(pulse(null, d(9), every - d(4)).showShiftBand)
        assertTrue(pulse(null, d(9), every + (d(4) to n)).showShiftBand)
    }

    @Test fun lineStartsAWeekBackWithinTheMonth() {
        assertEquals(d(1), Pulse.lineStart(today, d(1)))
        assertEquals(d(13), Pulse.lineStart(d(20), d(1)))
    }

    private fun paced(perDay: Double, recent: Double?, pace: Double? = null, lastIncome: LocalDate? = null) =
        Pulse(d(1), today, d(31), emptyList(), emptyList(), null, perDay, d(10), 0.0, null, emptyList(), emptyMap(),
            habitPerDay = 900.0, recentPerDay = recent, pace = pace, paceUntil = pace?.let { d(10) }, lastIncomeDate = lastIncome)

    // Owner, 2026-12-18: «ти розігнався, пора економити».
    @Test fun aWeekOverTheAllowanceWarns() {
        assertEquals(ua.rytm.app.ui.screens.finance.PaceHint.FAST, paced(500.0, 1_300.0).paceHint)
        assertNull(paced(500.0, 560.0).paceHint)
    }

    @Test fun thePaydayWeekIsNotAWarning() {
        assertNull(paced(500.0, 1_300.0, lastIncome = today.minusDays(3)).paceHint)
        assertEquals(ua.rytm.app.ui.screens.finance.PaceHint.FAST, paced(500.0, 1_300.0, lastIncome = today.minusDays(8)).paceHint)
    }

    @Test fun aSavingPaceIsSaid() {
        assertEquals(ua.rytm.app.ui.screens.finance.PaceHint.SAVING, paced(500.0, 300.0, pace = 300.0).paceHint)
        assertNull(paced(500.0, null).paceHint)
    }
}
