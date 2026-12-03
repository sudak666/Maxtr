package ua.rytm.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.shifts.AutoFillSchedule
import ua.rytm.app.ui.screens.shifts.ShiftType
import java.time.LocalDateTime

class ShiftAlarmPlannerTest {
    private val day = ShiftType("d", "Денна", "Д", "Д", 0, 1500.0, 8.0, false)
    private val night = ShiftType("n", "Нічна", "Н", "Н", 0, 2000.0, 12.0, false)
    private val off = ShiftType("o", "Вихідний", "В", "В", 0, 0.0, 0.0, true)
    private val types = listOf(day, night, off)
    private val noSchedule = AutoFillSchedule()
    private val now = LocalDateTime.of(2026, 12, 3, 7, 0)

    @Test fun skipsTodaysPassedAlarmAndTakesNextShiftDay() {
        val shifts = mapOf("2026-12-03" to listOf("d"), "2026-12-05" to listOf("n"))
        val next = ShiftAlarmPlanner.next(now, shifts, types, noSchedule, mapOf("d" to 6 * 60, "n" to 17 * 60))
        assertEquals(LocalDateTime.of(2026, 12, 5, 17, 0), next!!.at)
        assertEquals("n", next.typeId)
    }

    @Test fun laterTodayStillRings() {
        val shifts = mapOf("2026-12-03" to listOf("n"))
        assertEquals(LocalDateTime.of(2026, 12, 3, 17, 30), ShiftAlarmPlanner.next(now, shifts, types, noSchedule, mapOf("n" to 17 * 60 + 30))!!.at)
    }

    @Test fun typesWithoutAlarmAndDaysOffNeverRing() {
        val shifts = mapOf("2026-12-04" to listOf("o"), "2026-12-05" to listOf("d"))
        assertNull(ShiftAlarmPlanner.next(now, shifts, types, noSchedule, mapOf("n" to 600)))
        assertNull(ShiftAlarmPlanner.next(now, mapOf("2026-12-04" to listOf("o")), types, noSchedule, mapOf("o" to 600)))
        assertNull(ShiftAlarmPlanner.next(now, shifts, types, noSchedule, emptyMap()))
    }

    @Test fun emptyDaysFollowTheAutofillSchedule() {
        // 2/2 from Dec 1: on 1-2, 5-6 — tomorrow (4th) is off, the 5th rings.
        val schedule = AutoFillSchedule(enabled = true, typeId = "d", pattern = "2_2", anchorDate = "2026-12-01")
        val next = ShiftAlarmPlanner.next(now, emptyMap(), types, schedule, mapOf("d" to 6 * 60 + 15))
        assertEquals(LocalDateTime.of(2026, 12, 5, 6, 15), next!!.at)
    }

    @Test fun aPlacedDayWinsOverTheSchedule() {
        val schedule = AutoFillSchedule(enabled = true, typeId = "d", pattern = "every", anchorDate = "2026-12-01")
        val shifts = mapOf("2026-12-04" to listOf("o"), "2026-12-05" to listOf("n"))
        val next = ShiftAlarmPlanner.next(now, shifts, types, schedule, mapOf("d" to 6 * 60, "n" to 18 * 60))
        assertEquals(LocalDateTime.of(2026, 12, 5, 18, 0), next!!.at) // the 4th is a day off by hand
    }
}
