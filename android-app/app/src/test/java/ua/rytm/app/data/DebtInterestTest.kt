package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.debt.DebtEntry
import ua.rytm.app.ui.screens.debt.DebtInterest

class DebtInterestTest {
    @Test fun monthlyInterestOnBalance() {
        assertEquals(100.0, DebtInterest.monthly(10_000.0, 12.0), 1e-9)
        assertEquals(0.0, DebtInterest.monthly(10_000.0, 0.0), 0.0)
    }

    @Test fun payoffMatchesAnnuityMath() {
        // 10 000 at 12 %/yr, 12 equal payments of 888.49 clear it with ≈ 661.85 interest.
        val p = DebtInterest.payoff(10_000.0, 12.0, 888.49)!!
        assertEquals(12, p.months)
        assertEquals(661.85, p.interest, 0.5)
    }

    @Test fun zeroRateIsJustDivision() {
        val p = DebtInterest.payoff(1000.0, 0.0, 300.0)!!
        assertEquals(4, p.months)
        assertEquals(0.0, p.interest, 0.0)
    }

    @Test fun paymentBelowInterestNeverEnds() {
        assertNull(DebtInterest.payoff(10_000.0, 12.0, 100.0))
        assertNull(DebtInterest.payoff(10_000.0, 12.0, 0.0))
    }

    @Test fun typicalMonthlyPaymentUsesPlainAmountsAndGap() {
        val entries = listOf("500", "кредитка", "600", "700").mapIndexed { i, a -> DebtEntry(i.toLong(), a, 0.0, "") }
        assertEquals(600.0, DebtInterest.typicalMonthlyPayment(entries, 30)!! * 30 / DebtInterest.DAYS_PER_MONTH, 1e-9)
        assertEquals(1200.0 * DebtInterest.DAYS_PER_MONTH / 30, DebtInterest.typicalMonthlyPayment(entries, 15)!!, 1e-6)
        assertNull(DebtInterest.typicalMonthlyPayment(emptyList(), 30))
    }
}
