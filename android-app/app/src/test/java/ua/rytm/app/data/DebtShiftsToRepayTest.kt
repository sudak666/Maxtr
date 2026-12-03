package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.debt.Debt
import ua.rytm.app.ui.screens.debt.DebtEntry
import ua.rytm.app.ui.screens.debt.ShiftScale
import ua.rytm.app.ui.screens.debt.shiftsToRepay

class DebtShiftsToRepayTest {
    private fun debt(start: Double, balance: Double? = null, currency: String = "UAH", direction: String = "owe") = Debt(
        id = 1, name = "Loan", note = "", currency = currency, startAmount = start, dueDate = "",
        entries = balance?.let { listOf(DebtEntry(1, "100", it, "01.12.2026")) }.orEmpty(), direction = direction,
    )
    private val scale = ShiftScale(1000.0, mapOf("USD" to 42.0))

    @Test fun roundsUpInUah() {
        assertEquals(5, debt(4500.0).shiftsToRepay(scale))
        assertEquals(4, debt(5000.0, balance = 4000.0).shiftsToRepay(scale))
    }

    @Test fun convertsTheLoanCurrency() {
        assertEquals(42, debt(1000.0, currency = "USD").shiftsToRepay(scale)) // 42 000 UAH
    }

    @Test fun nothingWhenOwedToMeSettledOrNoPay() {
        assertNull(debt(4500.0, direction = "owed").shiftsToRepay(scale))
        assertNull(debt(4500.0, balance = 0.0).shiftsToRepay(scale))
        assertNull(debt(4500.0).shiftsToRepay(null))
        assertNull(debt(4500.0).shiftsToRepay(ShiftScale(0.0, emptyMap())))
    }
}
