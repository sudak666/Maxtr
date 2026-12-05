package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.data.local.TransactionEntity

class MonobankBalanceTest {
    private var seq = 0
    private fun tx(type: String, amount: Double, wallet: String, mono: String? = null) =
        TransactionEntity(
            id = "t${seq++}", type = type, amount = amount, currency = "UAH", date = "2026-12-05", walletId = wallet,
            targetWalletId = null, targetAmount = null, targetCurrency = null, category = "Інше", subcategory = null,
            comment = null, tags = "", createdAt = seq.toLong(), monobankId = mono,
        )

    private fun hold(amount: Double, time: Long, id: String) = MonobankMerge.Row(tx("EXPENSE", amount, "card", mono = id), time)

    @Test fun pendingPaymentIsTakenOutOfTheBankFigure() {
        // The bank says 900 with a 100 ₴ purchase still pending; settled, the card held 1000.
        val pending = MonobankBalance.pending(listOf(hold(100.0, 5_000, "h")), emptyList())
        assertEquals(1000.0, MonobankBalance.settled(900.0, pending, "card"), 0.001)
        assertEquals(900.0, MonobankBalance.settled(900.0, pending, "other"), 0.001)
    }

    @Test fun pendingPaymentAlreadySavedFromThePushCountsOnBothSides() {
        val pending = MonobankBalance.pending(listOf(hold(100.0, 5_000, "h")), listOf(tx("EXPENSE", 100.0, "card")))
        assertEquals(900.0, MonobankBalance.settled(900.0, pending, "card"), 0.001)
    }

    @Test fun nextSyncReachesBackToTheOldestPendingPayment() {
        assertEquals(10_000L, MonobankBalance.nextFrom(10_000, emptyList()))
        assertEquals(4_940L, MonobankBalance.nextFrom(10_000, listOf(hold(1.0, 7_000, "a"), hold(2.0, 5_000, "b"))))
    }
}
