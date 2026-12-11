package ua.rytm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.R
import ua.rytm.app.ui.screens.finance.greetingRes
import ua.rytm.app.ui.screens.finance.ukrainianVocative

class GreetingTest {
    @Test fun hoursMapToPartsOfDay() {
        assertEquals(R.string.finance_greeting_night, greetingRes(4))
        assertEquals(R.string.finance_greeting_morning, greetingRes(5))
        assertEquals(R.string.finance_greeting_morning, greetingRes(11))
        assertEquals(R.string.finance_greeting_day, greetingRes(12))
        assertEquals(R.string.finance_greeting_day, greetingRes(17))
        assertEquals(R.string.finance_greeting_evening, greetingRes(18))
        assertEquals(R.string.finance_greeting_evening, greetingRes(22))
        assertEquals(R.string.finance_greeting_night, greetingRes(23))
        assertEquals(R.string.finance_greeting_night, greetingRes(0))
    }

    @Test fun regularNamesTakeTheVocative() {
        mapOf(
            "Максим" to "Максиме", "Іван" to "Іване", "Олександр" to "Олександре", "Влад" to "Владе",
            "Ярослав" to "Ярославе", "Андрій" to "Андрію", "Віталій" to "Віталію", "Марія" to "Маріє",
            "Олена" to "Олено", "Микола" to "Миколо", "Павло" to "Павле", "Петро" to "Петре",
        ).forEach { (name, vocative) -> assertEquals(name, vocative, ukrainianVocative(name)) }
    }

    @Test fun irregularOrForeignNamesStayAsTyped() {
        listOf("Ігор", "Олег", "Даша", "Max", "Laky", "Я", "Максим Петренко", "Наталя").forEach {
            assertEquals(it, it, ukrainianVocative(it))
        }
    }
}
