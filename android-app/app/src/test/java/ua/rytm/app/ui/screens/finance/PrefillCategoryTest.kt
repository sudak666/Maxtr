package ua.rytm.app.ui.screens.finance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrefillCategoryTest {
    private val owner = listOf("Продукти", "Син", "Підписки", "Борг", "Кафе")

    @Test fun exactNameWinsInAnyCase() {
        assertEquals("Кафе", PrefillCategory.pick("кафе", owner))
        assertEquals("Повернення боргу", PrefillCategory.pick("Повернення боргу", owner + "Повернення боргу"))
    }

    @Test fun loanRepaymentFallsToTheOwnersDebtCategory() {
        assertEquals("Борг", PrefillCategory.pick("Повернення боргу", owner))
    }

    @Test fun nothingAlikeMeansNoPick() {
        assertNull(PrefillCategory.pick("Повернення боргу", listOf("Продукти", "Кафе")))
        assertNull(PrefillCategory.pick(null, owner))
        assertNull(PrefillCategory.pick("  ", owner))
        // Short words never match on their own: «Син» is not «Сину».
        assertNull(PrefillCategory.pick("Сину", listOf("Син")))
    }
}
