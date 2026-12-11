package ua.rytm.app.bank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType

class PhonePayDedupeTest {
    private val at = 1_000_000_000L
    private val kolo = BankSuggestion(false, 260.50, "UAH", "KOLO", "*5536")

    @Test fun bankPushOfTheSameSumDropsGooglePay() {
        assertTrue(PhonePayDedupe.isDuplicate(kolo, at, listOf(PhonePayDedupe.Push(260.50, "UAH", at + 4_000)), emptyList()))
        assertFalse(PhonePayDedupe.isDuplicate(kolo, at, listOf(PhonePayDedupe.Push(201.0, "UAH", at + 4_000)), emptyList()))
        assertFalse(PhonePayDedupe.isDuplicate(kolo, at, listOf(PhonePayDedupe.Push(260.50, "UAH", at - 3_600_000)), emptyList()))
        // Google Wallet 7.6 min after the bank, as seen live on the A51.
        assertTrue(PhonePayDedupe.isDuplicate(kolo, at, listOf(PhonePayDedupe.Push(260.50, "UAH", at - 454_000)), emptyList()))
    }

    @Test fun savedOperationDropsGooglePay() {
        val tx = Transaction(id = "t", type = TxType.EXPENSE, amount = 260.50, date = "2026-12-09", walletId = "pumb", category = "Продукти", createdAt = at + 2_000)
        assertTrue(PhonePayDedupe.isDuplicate(kolo, at, emptyList(), listOf(tx)))
        assertFalse(PhonePayDedupe.isDuplicate(kolo, at, emptyList(), listOf(tx.copy(type = TxType.INCOME))))
    }

    @Test fun lateBankPushFindsTheShownGooglePay() {
        val shown = listOf(PhonePayDedupe.Push(260.50, "UAH", at, id = 7))
        assertEquals(7, PhonePayDedupe.shownFor(kolo, at + 120_000, shown)!!.id)
        assertNull(PhonePayDedupe.shownFor(kolo.copy(isIncome = true), at + 120_000, shown))
    }
}
