package ua.rytm.app.ui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.SettingsSummary
import ua.rytm.app.ui.screens.finance.Recurring
import ua.rytm.app.ui.screens.finance.TxType

class SettingsSummaryTest {
    @Test
    fun previewNamesUpToThreeThenCountsTheRest() {
        assertNull(SettingsSummary.preview(emptyList()))
        assertNull(SettingsSummary.preview(listOf(" ")))
        assertEquals("Картка", SettingsSummary.preview(listOf("Картка")))
        assertEquals("Картка, Готівка, Скарбничка", SettingsSummary.preview(listOf("Картка", "Готівка", "Скарбничка")))
        assertEquals("Картка, Готівка, Скарбничка +2", SettingsSummary.preview(listOf("Картка", "Готівка", "Скарбничка", "ПУМБ", "Депозит")))
    }

    @Test
    fun onlyPositiveLimitsCount() {
        assertEquals(2, SettingsSummary.limitCount(mapOf("Їжа" to 5000.0, "Їжа › Кафе" to 800.0, "Транспорт" to 0.0)))
    }

    @Test
    fun nextRecurringIsTheEarliestActiveDate() {
        fun r(id: String, date: String, active: Boolean = true) =
            Recurring(id, TxType.EXPENSE, 100.0, "Підписки", "w", "monthly", date, active, "")
        assertEquals(0 to null, SettingsSummary.nextRecurring(emptyList()))
        assertEquals(0 to null, SettingsSummary.nextRecurring(listOf(r("a", "2026-12-12", active = false))))
        assertEquals(
            2 to LocalDate.of(2026, 12, 12),
            SettingsSummary.nextRecurring(listOf(r("a", "2026-12-20"), r("b", "2026-12-12"), r("c", "2026-12-01", active = false))),
        )
        // A broken date never hides the others.
        assertEquals(2 to LocalDate.of(2026, 12, 20), SettingsSummary.nextRecurring(listOf(r("a", "2026-12-20"), r("b", "oops"))))
    }
}
