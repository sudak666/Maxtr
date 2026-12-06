package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.ui.compactCardNumber
import ua.rytm.app.ui.screens.finance.StatementText

/** Statement lines and card numbers as the history row and pickers show them (2026-11-28). */
class StatementTextTest {
    @Test fun dropsCityCountryAndGateway() {
        assertEquals("Kolo", StatementText.clean("KOLO KIYEV UA"))
        assertEquals("Vodafone", StatementText.clean("RPAY *VODAFONE KYIV"))
        assertEquals("Daineko Yuliia", StatementText.clean("Daineko Yuliia DNIPRO UA"))
        assertEquals("Avrora Multimarket", StatementText.clean("Avrora Multimarket KIYEV UA"))
    }

    @Test fun dropsReferencesAndForeignCities() {
        assertEquals("NovaPay", StatementText.clean("NovaPay 380444962757"))
        assertEquals("Google Play Pass", StatementText.clean("Google Play Pass London GB"))
    }

    // UI audit 2026-12-05: the row showed «GOOGLE *GOOGLE*ONE 18M g.co/helppay#GB».
    @Test fun googleChargesShowTheService() {
        assertEquals("Google One", StatementText.clean("GOOGLE *GOOGLE*ONE 18M g.co/helppay#GB"))
        assertEquals("YouTube", StatementText.clean("GOOGLE *YouTube g.co/helppay#GB"))
        assertEquals("ATB", StatementText.clean("ATB KYIV UA"))
        assertEquals("Таксі 2", StatementText.clean("Таксі 2"))
    }

    // «Продукти · Коло» over «KOLO» said it twice; the check crosses alphabets.
    @Test fun mentionsAcrossAlphabets() {
        assertEquals(true, StatementText.mentions("Продукти · Коло", "KOLO"))
        assertEquals(true, StatementText.mentions("Мобільний зв'язок · Vodafone", "VODAFONE"))
        assertEquals(true, StatementText.mentions("Сільпо", "SILPO"))
        assertEquals(false, StatementText.mentions("Продукти", "KOLO"))
    }

    @Test fun leavesOwnCommentsAlone() {
        assertEquals("Сергій ключі", StatementText.clean("Сергій ключі"))
        assertEquals("UA", StatementText.clean("UA"))
    }

    @Test fun compactsMaskedCardNumbers() {
        assertEquals("Monobank ••5129", compactCardNumber("Monobank 444111******5129"))
        assertEquals("Кредитка Пумб 3151", compactCardNumber("Кредитка Пумб 3151"))
        assertEquals("ПУМБ", compactCardNumber("ПУМБ"))
    }
}
