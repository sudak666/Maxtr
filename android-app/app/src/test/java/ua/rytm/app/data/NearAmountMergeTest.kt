package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.data.local.TransactionEntity
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import ua.rytm.app.ui.screens.finance.Wallet

/** A purchase pushed at an estimate, then settled by the bank at another amount (ПУМБ 329 → 333.88, 2026-12-03). */
class NearAmountMergeTest {
    private val card = Wallet("pumb", "ПУМБ 7343", 0xFF000000, "UAH")
    private val cash = Wallet("cash", "Готівка", 0xFF000000, "UAH")
    private fun pushed(amount: Double, comment: String? = "GOOGLE *Brawl Stars", wallet: String = "pumb", id: String = "push1") =
        Transaction(id = id, type = TxType.EXPENSE, amount = amount, date = "2026-12-03", walletId = wallet, category = "Ігри", comment = comment)
    private fun statement(vararg rows: StatementRow) = Statement("7343", rows.toList(), PUMB_PACKAGE)
    private val brawl = StatementRow("2026-12-03", "13:43", "GOOGLE *Brawl Stars g.co/helppay#GB", -333.88)

    @Test fun statementCorrectsThePushedAmountInsteadOfAddingATwin() {
        val plan = statement(brawl).toTransactions(listOf(card, cash), listOf(pushed(329.0)), emptyMap(), null, null)
        assertTrue(plan.added.isEmpty())
        val fixed = plan.corrected.single()
        assertEquals("push1", fixed.id)
        assertEquals(333.88, fixed.amount, 0.001)
        assertEquals("Ігри", fixed.category) // the user's category stays
    }

    @Test fun otherMerchantOtherWalletOrBigGapIsANewOperation() {
        fun added(existing: Transaction) = statement(brawl).toTransactions(listOf(card, cash), listOf(existing), emptyMap(), null, null).added.size
        assertEquals(1, added(pushed(329.0, comment = "Сільпо")))
        assertEquals(1, added(pushed(329.0, wallet = "cash")))
        assertEquals(1, added(pushed(250.0)))
    }

    @Test fun exactAmountStillCountsAsAlreadyThere() {
        val plan = statement(brawl).toTransactions(listOf(card), listOf(pushed(333.88)), emptyMap(), null, null)
        assertTrue(plan.isEmpty)
    }

    @Test fun oneStoredOperationIsCorrectedOnce() {
        val plan = statement(brawl, brawl.copy(time = "13:44")).toTransactions(listOf(card), listOf(pushed(329.0)), emptyMap(), null, null)
        assertEquals(1, plan.corrected.size)
        assertEquals(1, plan.added.size)
    }

    @Test fun heldRowOfAnEarlierStatementTakesThePostedAmount() {
        // November's file listed a purchase still held at 299.00; December's posts it at 302.99.
        val held = StatementRow("2026-11-29", "05:13:08", "Google YouTube London GB", -299.0)
        val first = statement(held).toTransactions(listOf(card), emptyList(), emptyMap(), null, null).added.map { it.toDomain() }
        val plan = statement(held.copy(amount = -302.99)).toTransactions(listOf(card), first, emptyMap(), null, null)
        assertTrue(plan.added.isEmpty())
        assertEquals(first.single().id, plan.corrected.single().id)
        assertEquals(302.99, plan.corrected.single().amount, 0.001)
        val again = statement(held.copy(amount = -302.99)).toTransactions(listOf(card), plan.corrected.map { it.toDomain() }, emptyMap(), null, null)
        assertTrue(again.isEmpty)
    }

    private fun entity(id: String, amount: Double, comment: String?, mono: String? = null) = TransactionEntity(
        id = id, type = "EXPENSE", amount = amount, currency = "UAH", date = "2026-12-03", walletId = "mono",
        targetWalletId = null, targetAmount = null, targetCurrency = null, category = "Ігри", subcategory = null,
        comment = comment, tags = "", createdAt = 1, monobankId = mono,
    )

    @Test fun monobankSyncTakesTheBankAmountForAPushedEstimate() {
        val r = MonobankMerge.merge(listOf(MonobankMerge.Row(entity("m", 333.88, "Steam", mono = "b1"), 1000)), listOf(entity("push", 329.0, "Steam")))
        assertTrue(r.added.isEmpty())
        val c = r.claimed.single()
        assertEquals("push", c.id)
        assertEquals(333.88, c.amount, 0.001)
        assertEquals("b1", c.monobankId)
    }

    @Test fun monobankSyncKeepsDifferentPurchasesApart() {
        val r = MonobankMerge.merge(listOf(MonobankMerge.Row(entity("m", 333.88, "Steam", mono = "b1"), 1000)), listOf(entity("push", 329.0, "Сільпо")))
        assertEquals(1, r.added.size)
        assertTrue(r.claimed.isEmpty())
    }
}
