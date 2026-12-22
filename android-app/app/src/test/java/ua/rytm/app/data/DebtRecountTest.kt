package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.debt.Debt
import ua.rytm.app.ui.screens.debt.DebtEntry
import ua.rytm.app.ui.screens.debt.DebtEntryKind
import ua.rytm.app.ui.screens.debt.recountedByAmount
import ua.rytm.app.ui.screens.debt.shiftedByDeleting

/** Deleting or correcting a payment moves the balances counted from it (audit 2026-12-22, MON-8). Same cases in tests/debt-pace.mjs. */
class DebtRecountTest {
    private fun e(id: Long, amount: String, balance: Double, kind: String = DebtEntryKind.PAYMENT) = DebtEntry(id, amount, balance, "02.12.2026", kind)
    private fun loan(vararg entries: DebtEntry) = Debt(1, "Борг", "", "UAH", 1000.0, "", entries.toList())
    private fun List<DebtEntry>.balances() = map { it.id to it.balance }

    @Test fun deletingAPaymentReturnsItsMoneyToTheLoan() {
        assertEquals(listOf(2L to 800.0), loan(e(1, "100", 900.0), e(2, "200", 700.0)).shiftedByDeleting(1).balances())
        assertEquals(emptyList<Pair<Long, Double>>(), loan(e(1, "100", 900.0), e(2, "200", 700.0)).shiftedByDeleting(2).balances())
    }

    @Test fun aHandTypedBalanceAndWhatFollowsItStay() {
        val cd = loan(e(1, "100", 900.0), e(2, "200", 700.0), e(3, "50", 640.0), e(4, "40", 600.0))
        assertEquals(listOf(2L to 800.0), cd.shiftedByDeleting(1).balances())
        assertEquals(emptyList<Pair<Long, Double>>(), loan(e(1, "100", 900.0), e(2, "за грудень", 700.0)).shiftedByDeleting(1).balances())
    }

    @Test fun interestAndAdjustmentsMoveToo() {
        val cd = loan(e(1, "100", 900.0), e(2, "20", 920.0, DebtEntryKind.INTEREST), e(3, "-120", 800.0, DebtEntryKind.ADJUST))
        assertEquals(listOf(2L to 1020.0, 3L to 900.0), cd.shiftedByDeleting(1).balances())
        assertEquals(listOf(3L to 780.0), cd.shiftedByDeleting(2).balances())
    }

    @Test fun aNewAmountRecountsItsBalanceAndTheLaterOnes() {
        val cd = loan(e(1, "100", 900.0), e(2, "200", 700.0))
        assertEquals(listOf(1L to 850.0, 2L to 650.0), cd.recountedByAmount(1, "150")!!.balances())
        // Half-typed text puts everything back, not to the last number typed.
        assertEquals(listOf(1L to 900.0, 2L to 700.0), cd.recountedByAmount(1, "")!!.balances())
        assertNull(loan(e(1, "100", 777.0)).recountedByAmount(1, "150"))
    }
}
