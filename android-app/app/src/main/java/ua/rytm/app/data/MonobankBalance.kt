package ua.rytm.app.data

import ua.rytm.app.data.local.TransactionEntity
import ua.rytm.app.ui.screens.finance.Transaction
import kotlin.math.round

/**
 * Pending card payments (`hold` in the statement) during a Monobank sync.
 * The bank's balance already has them, the history gets them only once they
 * are final, so the two are compared without them. Pure, so it is unit-tested.
 */
object MonobankBalance {
    /** A payment can settle a little after the time it was made at. */
    private const val HOLD_LEAD_SEC = 60L

    /**
     * Pending payments Rytm doesn't hold yet: one already saved from the
     * bank's push counts on both sides, so only the rest are taken out of
     * the bank's figure.
     */
    fun pending(holds: List<MonobankMerge.Row>, stored: List<TransactionEntity>): List<Transaction> =
        if (holds.isEmpty()) emptyList() else MonobankMerge.merge(holds, stored).added.map { it.toDomain() }

    /** The bank's balance of [walletId] as if the [pending] payments had not happened. */
    fun settled(bank: Double, pending: List<Transaction>, walletId: String): Double =
        round((bank - FinanceRepository.walletBalance(pending, walletId)) * 100) / 100

    /**
     * Where the next sync starts. A pending payment keeps its time when it
     * settles, so the next statement has to reach back to it, or the final
     * operation is never fetched and the wallet drifts from the bank.
     */
    fun nextFrom(nowSec: Long, holds: List<MonobankMerge.Row>): Long =
        holds.minOfOrNull { it.timeSec }?.let { minOf(nowSec, it - HOLD_LEAD_SEC) } ?: nowSec
}
