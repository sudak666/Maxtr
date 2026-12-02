package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.data.local.DebtEntity
import ua.rytm.app.data.local.DebtEntryEntity

class DebtChangesTest {
    private val loan = DebtEntity(1, "Банк", "", "UAH", 1000.0, "")
    private val other = DebtEntity(2, "Роман", "", "USD", 500.0, "")
    private fun pay(id: Long, debtId: Long, balance: Double) = DebtEntryEntity(id, debtId, "100", balance, "2026-12-0$id")

    // A new payment and a renamed loan are written as their own leaves; the
    // other loan and the older payment are not touched, so another device's
    // edits to them survive.
    @Test fun onlyChangedLeavesAreWritten() {
        val base = debtLeaves(listOf(loan, other), listOf(pay(1, 1, 900.0)))
        val now = debtLeaves(listOf(loan.copy(name = "Банк ПУМБ"), other), listOf(pay(1, 1, 900.0), pay(2, 1, 800.0)))
        assertEquals(
            mapOf(
                listOf("debts", "1", "name") to "Банк ПУМБ",
                listOf("debts", "1", "entries", "2") to mapOf("id" to 2L, "amount" to "100", "balance" to 800.0, "date" to "2026-12-02"),
            ),
            debtChanges(base, now),
        )
    }

    @Test fun removedPaymentAndLoanAreDeleted() {
        val base = debtLeaves(listOf(loan, other), listOf(pay(1, 1, 900.0), pay(2, 2, 400.0)))
        val now = debtLeaves(listOf(loan), emptyList())
        assertEquals(
            mapOf(listOf("debts", "2") to DebtDelete, listOf("debts", "1", "entries", "1") to DebtDelete),
            debtChanges(base, now),
        )
    }

    // Before the first sync of this process nothing may be deleted.
    @Test fun noBaselineWritesEverythingDeletesNothing() {
        val now = debtLeaves(listOf(loan), listOf(pay(1, 1, 900.0)))
        assertEquals(now, debtChanges(null, now))
    }
}
