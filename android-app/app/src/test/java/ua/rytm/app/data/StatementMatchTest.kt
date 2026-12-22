package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import ua.rytm.app.ui.screens.finance.Wallet

/** What a statement row counts as already recorded (audit 2026-12-22, BNK-6). */
class StatementMatchTest {
    private val card = Wallet("pumb", "ПУМБ 7343", 0L, "UAH")
    private val cash = Wallet("cash", "Готівка", 0L, "UAH")

    private fun row(amount: Double, time: String = "", details: String = "Кава") = StatementRow("2026-12-03", time, details, amount)
    private fun plan(rows: List<StatementRow>, existing: List<Transaction> = emptyList()) =
        Statement("7343", rows, PUMB_PACKAGE).toTransactions(listOf(card, cash), existing, emptyMap(), null, null)
    private fun saved(amount: Double, type: TxType = TxType.EXPENSE, wallet: String = "pumb", target: String? = null, comment: String? = null, id: String = "own") =
        Transaction(id = id, type = type, amount = amount, date = "2026-12-03", walletId = wallet, targetWalletId = target, targetAmount = target?.let { amount }, category = "Інше", comment = comment)

    @Test fun twoPurchasesInOneShopWithoutTimesAreBothAdded() {
        for (time in listOf("", "00:00:00")) {
            val first = plan(listOf(row(-50.0, time))).added.map { it.toDomain() }
            val next = plan(listOf(row(-50.0, time), row(-80.0, time)), first)
            assertEquals(listOf(80.0), next.added.map { it.amount })
            assertTrue(next.corrected.isEmpty())
        }
    }

    @Test fun identicalRowsAreSeparateAndImportOnce() {
        val rows = listOf(row(-50.0), row(-50.0), row(-50.0))
        val first = plan(rows)
        assertEquals(3, first.added.size)
        assertEquals(3, first.added.map { it.id }.toSet().size)
        assertTrue(plan(rows, first.added.map { it.toDomain() }).isEmpty)
        // A file from before the change had only the first of them.
        assertEquals(2, plan(rows, listOf(first.added.first().toDomain())).added.size)
    }

    @Test fun aTransferAlreadyExplainsItsRow() {
        val out = saved(500.0, TxType.TRANSFER, wallet = "pumb", target = "cash")
        assertTrue(plan(listOf(row(-500.0, "10:00:00")), listOf(out)).isEmpty)
        val into = saved(500.0, TxType.TRANSFER, wallet = "cash", target = "pumb")
        assertTrue(plan(listOf(row(500.0, "10:00:00")), listOf(into)).isEmpty)
        // The other direction is another operation.
        assertEquals(1, plan(listOf(row(500.0, "10:00:00")), listOf(out)).added.size)
    }

    @Test fun aCashPurchaseOfTheSameSumDoesNotHideACardOne() {
        assertEquals(1, plan(listOf(row(-50.0, "10:00:00")), listOf(saved(50.0, wallet = "cash"))).added.size)
        assertTrue(plan(listOf(row(-50.0, "10:00:00")), listOf(saved(50.0))).isEmpty)
    }
}
