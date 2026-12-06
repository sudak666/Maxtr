package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.data.RecurringBankMatch.Entry

class RecurringBankMatchTest {
    private fun e(id: String, amount: Double, date: String, category: String = "Підписки", comment: String? = null, wallet: String = "pumb", type: String = "EXPENSE") =
        Entry(id, type, wallet, amount, date, category, comment)

    private val googleOne = e("rec_g1_2027-01-05", 229.0, "2027-01-05", comment = "Google One · повторювана")
    private val chatGpt = e("rec_gpt_2026-12-29", 889.99, "2026-12-29", comment = "ChatGPT · повторювана")

    @Test fun pushConfirmsOccurrenceWithDriftedAmount() {
        val hit = RecurringBankMatch.occurrenceFor(listOf(googleOne, chatGpt), "EXPENSE", "pumb", 230.79, "2027-01-05", "Підписки", "Google One")
        assertEquals(googleOne.id, hit?.id)
    }

    @Test fun pushMatchesByNameWhenCategoryDiffers() {
        val hit = RecurringBankMatch.occurrenceFor(listOf(chatGpt), "EXPENSE", "pumb", 889.99, "2026-12-30", "Розваги", "Google ChatGPT")
        assertEquals(chatGpt.id, hit?.id)
    }

    @Test fun groceryOfTheSameAmountIsNotTheSubscription() {
        assertNull(RecurringBankMatch.occurrenceFor(listOf(googleOne), "EXPENSE", "pumb", 229.0, "2027-01-05", "Продукти", "АТБ"))
    }

    @Test fun otherWalletOrFarDateOrFarAmountDoNotMatch() {
        assertNull(RecurringBankMatch.occurrenceFor(listOf(googleOne), "EXPENSE", "mono", 229.0, "2027-01-05", "Підписки", "Google One"))
        assertNull(RecurringBankMatch.occurrenceFor(listOf(googleOne), "EXPENSE", "pumb", 229.0, "2027-01-08", "Підписки", "Google One"))
        assertNull(RecurringBankMatch.occurrenceFor(listOf(googleOne), "EXPENSE", "pumb", 299.0, "2027-01-05", "Підписки", "Google One"))
    }

    @Test fun ordinaryOperationsAreNeverTreatedAsOccurrences() {
        val plain = e("abc", 229.0, "2027-01-05", comment = "Google One")
        assertNull(RecurringBankMatch.occurrenceFor(listOf(plain), "EXPENSE", "pumb", 229.0, "2027-01-05", "Підписки", "Google One"))
    }

    @Test fun recurringSkipsAChargeAlreadySavedFromThePush() {
        val pushed = e("p1", 49.99, "2026-12-16", comment = "Google Play Pass")
        val hit = RecurringBankMatch.recordedChargeFor(listOf(pushed), emptySet(), "monthly", "EXPENSE", "pumb", 49.99, "2026-12-17", "Підписки", "Google Play Pass")
        assertEquals("p1", hit?.id)
    }

    @Test fun recurringDoesNotReuseATakenChargeOrMatchDaily() {
        val pushed = e("p1", 49.99, "2026-12-17", comment = "Google Play Pass")
        assertNull(RecurringBankMatch.recordedChargeFor(listOf(pushed), setOf("p1"), "monthly", "EXPENSE", "pumb", 49.99, "2026-12-17", "Підписки", "Google Play Pass"))
        assertNull(RecurringBankMatch.recordedChargeFor(listOf(pushed), emptySet(), "daily", "EXPENSE", "pumb", 49.99, "2026-12-17", "Підписки", "Google Play Pass"))
    }

    @Test fun recurringIgnoresUnrelatedSameAmount() {
        val coffee = e("c1", 145.0, "2027-01-06", category = "Кафе", comment = "Aroma Kava")
        assertNull(RecurringBankMatch.recordedChargeFor(listOf(coffee), emptySet(), "monthly", "EXPENSE", "pumb", 144.99, "2027-01-06", "Підписки", "Telegram Premium"))
    }

    @Test fun tagAloneIsNotASharedWord() {
        assertEquals(emptySet<String>(), RecurringBankMatch.words("· повторювана"))
    }
}
