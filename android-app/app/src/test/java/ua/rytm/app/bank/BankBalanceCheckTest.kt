package ua.rytm.app.bank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType

class BankBalanceCheckTest {
    private val push = 1_000_000L
    private fun tx(amount: Double, at: Long, type: TxType = TxType.EXPENSE, wallet: String = "pumb") =
        Transaction(id = "t$at$amount", type = type, amount = amount, date = "2026-12-03", walletId = wallet, category = "Інше", createdAt = at)

    // Before the purchase: 793.01 on the card (opening), Rytm in step with the bank.
    private val opening = 793.01

    @Test fun foreignPurchaseAtAnEstimateOffersTheRealAmount() {
        // Pushed as 329, the bank took 333.88 and says 460.13 is left.
        val m = BankBalanceCheck.mismatch(BankBalance("pumb", 460.13, push), listOf(tx(329.0, push + 5_000)), opening, push + 60_000)!!
        assertEquals(464.01, m.rytm, 0.001)
        assertEquals(3.88, m.diff, 0.001)
        assertEquals(332.88, m.fixedAmount!!, 0.001)
    }

    @Test fun inStepIsNoMismatch() {
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", 464.01, push), listOf(tx(329.0, push + 5_000)), opening, push + 60_000))
    }

    @Test fun nothingUntilThePushOperationIsSaved() {
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", 460.13, push), listOf(tx(50.0, push - 3_600_000)), opening + 50, push + 60_000))
    }

    @Test fun laterPaymentsAreTakenBackOut() {
        // A later 100 ₴ purchase is not in the bank's figure yet; still in step.
        val txs = listOf(tx(329.0, push + 5_000), tx(100.0, push + 600_000))
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", 464.01, push), txs, opening, push + 700_000))
    }

    @Test fun bigGapIsADifferenceNotAFix() {
        // 200 ₴ off on a 329 ₴ payment: a missed operation, not a rate.
        val m = BankBalanceCheck.mismatch(BankBalance("pumb", 264.01, push), listOf(tx(329.0, push + 5_000)), opening, push + 60_000)!!
        assertEquals(200.0, m.diff, 0.001)
        assertNull(m.fixedAmount)
    }

    @Test fun incomeFixGoesTheOtherWay() {
        // 100 $ pushed as 4 100 ₴, the bank credited 4 080.
        val m = BankBalanceCheck.mismatch(BankBalance("pumb", 4080.0, push), listOf(tx(4100.0, push + 5_000, TxType.INCOME)), 0.0, push + 60_000)!!
        assertEquals(4080.0, m.fixedAmount!!, 0.001)
    }

    @Test fun monobankSyncFigureNeedsNoAnchorAndShowsTheGap() {
        // Synced at `push`: everything before counts, the later 100 ₴ is not in the bank's figure yet.
        val txs = listOf(tx(50.0, push - 3_600_000), tx(100.0, push + 600_000))
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", opening - 50, push, complete = true), txs, opening, push + 700_000))
        // A missed 30 ₴ fee: shown as a difference, never folded into the opening balance.
        val m = BankBalanceCheck.mismatch(BankBalance("pumb", opening - 80, push, complete = true), txs, opening, push + 700_000)!!
        assertEquals(30.0, m.diff, 0.001)
        assertNull(m.anchor)
        assertNull(m.fixedAmount)
    }

    @Test fun oldFigureIsIgnored() {
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", 1.0, push), listOf(tx(329.0, push + 5_000)), opening, push + 15L * 86_400_000))
    }

    @Test fun incomeTappedAfterALaterPurchaseIsNoMismatch() {
        // 2026-12-09, ПУМБ: +388 pushed first and left in the shade, −260.50
        // auto-saved with «Доступно 173.35», then the income was tapped.
        val open = 45.85
        val purchase = tx(260.50, push)
        // Before the fix the income got the tap's time and read as "later".
        val lateTap = tx(388.0, push + 600_000, TxType.INCOME)
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", 173.35, push), listOf(purchase, lateTap), open, push + 700_000))
        // Now it carries its own push's time, a minute before the purchase's.
        val ownTime = tx(388.0, push - 60_000, TxType.INCOME)
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", 173.35, push), listOf(purchase, ownTime), open, push + 700_000))
        // And a real gap on top of it is still shown, anchored on the purchase.
        val m = BankBalanceCheck.mismatch(BankBalance("pumb", 170.0, push), listOf(purchase, ownTime), open, push + 700_000)!!
        assertEquals(purchase.id, m.anchor!!.id)
        assertEquals(3.35, m.diff, 0.001)
    }

    @Test fun pushTimeIsUsedOnlyWhenPlausible() {
        val now = 10_000_000_000L
        assertEquals(now - 60_000, BankNotificationListener.createdAtFor(now - 60_000, now))
        assertEquals(now, BankNotificationListener.createdAtFor(null, now))
        assertEquals(now, BankNotificationListener.createdAtFor(now + 5_000, now))
        assertEquals(now, BankNotificationListener.createdAtFor(now - 4L * 24 * 3600 * 1000, now))
    }

    @Test fun incomeWaitingInTheShadeIsNotADifference() {
        // A51, 2026-12-12: +4 850 pushed 18:40 and not tapped yet, KOLO −206,50
        // saved from the 18:43 push whose «Доступно» (4 687,19) counts both.
        val purchase = tx(206.50, push)
        val open = 43.69
        val m = BankBalanceCheck.mismatch(BankBalance("pumb", 4687.19, push), listOf(purchase), open, push + 60_000)!!
        assertEquals(-4850.0, m.diff, 0.001)
        val income = PendingBankOp("pumb", 4850.0, push - 162_000)
        assertNull(BankBalanceCheck.mismatch(BankBalance("pumb", 4687.19, push), listOf(purchase), open, push + 60_000, listOf(income)))
        // Another wallet's suggestion, or one pushed after this figure, changes nothing.
        val elsewhere = listOf(income.copy(walletId = "mono"), income.copy(at = push + 600_000))
        assertEquals(-4850.0, BankBalanceCheck.mismatch(BankBalance("pumb", 4687.19, push), listOf(purchase), open, push + 700_000, elsewhere)!!.diff, 0.001)
        // A real gap beside it is still shown, without the waiting income.
        val rest = BankBalanceCheck.mismatch(BankBalance("pumb", 4680.0, push), listOf(purchase), open, push + 60_000, listOf(income))!!
        assertEquals(7.19, rest.diff, 0.001)
    }

    @Test fun pendingSuggestionFindsItsWallet() {
        val pumb = ua.rytm.app.ui.screens.finance.Wallet("pumb", "ПУМБ", 0L)
        val cash = ua.rytm.app.ui.screens.finance.Wallet("cash", "Готівка", 0L)
        val usd = ua.rytm.app.ui.screens.finance.Wallet("usd", "ПУМБ USD", 0L, currency = "USD")
        val fuib = "com.fuib.android.spot.online"
        val wallets = listOf(cash, pumb, usd)
        assertEquals(listOf(PendingBankOp("pumb", 4850.0, push)), PendingBankSuggestions.ops(4850.0, true, false, "UAH", "*5536", fuib, null, null, push, wallets))
        assertEquals(listOf(PendingBankOp("pumb", -206.5, push)), PendingBankSuggestions.ops(206.5, false, false, "UAH", "*7343", fuib, null, null, push, wallets))
        // No confident match: nothing is assumed.
        assertEquals(emptyList<PendingBankOp>(), PendingBankSuggestions.ops(100.0, false, false, "UAH", "*1111", "com.unknown", null, null, push, wallets))
        // A transfer takes from one wallet and adds to the other.
        val mono = ua.rytm.app.ui.screens.finance.Wallet("mono", "monobank", 0L)
        assertEquals(
            listOf(PendingBankOp("pumb", -500.0, push), PendingBankOp("mono", 500.0, push)),
            PendingBankSuggestions.ops(500.0, false, true, "UAH", "*5536", fuib, "*0001", "com.ftband.mono", push, wallets + mono),
        )
    }
}
