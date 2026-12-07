package ua.rytm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.ui.screens.finance.donutTop

class DonutTopTest {
    // Owner's December, 2026-12-07: seven categories put their own «Інше»
    // among the top five next to a grey «Інше» of the two smallest.
    @Test fun ownOtherGoesIntoTheRest() {
        val cats = listOf("Продукти" to 3626.0, "Борг" to 1000.0, "Підписки" to 533.0, "Син" to 291.0, "Інше" to 146.0, "Покупки" to 103.0, "Комісії" to 63.0)
        assertEquals(listOf("Продукти", "Борг", "Підписки", "Син", "Покупки"), donutTop(cats).map { it.first })
    }

    @Test fun sixOrFewerAllShow() {
        val cats = listOf("Продукти" to 3.0, "Інше" to 2.0, "Кафе" to 1.0)
        assertEquals(cats, donutTop(cats))
    }
}
