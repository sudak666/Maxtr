package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.data.local.ShiftDayEntity

class ChangedShiftDaysTest {
    private fun d(key: String, vararg ids: String) = ids.map { ShiftDayEntity(key, it) }

    // Only this device's edits are written, so another device's days survive.
    @Test fun onlyChangedDaysAreReturned() {
        val before = d("2026-12-01", "st_day") + d("2026-12-02", "st_night") + d("2026-12-03", "st_off")
        val after = d("2026-12-01", "st_day") + d("2026-12-02", "st_day", "st_night") + d("2026-12-04", "st_day")
        assertEquals(
            mapOf("2026-12-02" to listOf("st_day", "st_night"), "2026-12-04" to listOf("st_day"), "2026-12-03" to null),
            changedShiftDays(before, after),
        )
    }

    @Test fun noEditMeansNoWrite() {
        val days = d("2026-12-01", "st_day")
        assertEquals(emptyMap<String, List<String>?>(), changedShiftDays(days, days))
    }
}
