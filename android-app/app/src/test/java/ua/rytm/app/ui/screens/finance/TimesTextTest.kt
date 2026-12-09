package ua.rytm.app.ui.screens.finance

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class TimesTextTest {
    private val uk = Locale.forLanguageTag("uk-UA")

    @Test
    fun ukrainianSaysItInWords() {
        assertEquals("у 8,1 раза", timesText(8.1, uk))
        assertEquals("у 3,9 раза", timesText(3.93, uk))
        assertEquals("у 2 рази", timesText(2.0, uk))
        assertEquals("у 5 разів", timesText(4.98, uk))
        assertEquals("у 12 разів", timesText(12.0, uk))
        assertEquals("у 21 раз", timesText(21.0, uk))
        assertEquals("у 22 рази", timesText(22.0, uk))
    }

    @Test
    fun englishKeepsTheSign() {
        assertEquals("8.1×", timesText(8.1, Locale.ENGLISH))
        assertEquals("3×", timesText(3.0, Locale.ENGLISH))
    }
}
