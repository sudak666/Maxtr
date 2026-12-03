package ua.rytm.app.bank

import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import kotlin.math.abs
import kotlin.math.round

/** The balance a bank push reported for one wallet («Доступно: 460.13UAH»), and when. */
data class BankBalance(val walletId: String, val amount: Double, val at: Long)

/**
 * Rytm's balance of a wallet disagrees with what the bank last reported.
 * [diff] > 0: Rytm shows more money than the bank has.
 */
data class BalanceMismatch(
    val walletId: String,
    val bank: Double,
    val rytm: Double,
    /** The operation saved from that push. */
    val anchor: Transaction,
    /** A new amount for [anchor] that makes both agree, when the gap is small enough to be a rate or fee. */
    val fixedAmount: Double?,
    val at: Long,
) {
    val diff: Double get() = round2(rytm - bank)
}

/**
 * Compares a wallet with the balance its bank's push reported. A foreign
 * purchase is pushed at an estimate (329 ₴) while the bank's balance already
 * has the real charge after double conversion (333.88 ₴), so the two drift.
 *
 * The push's own operation is the first one saved on the wallet from a little
 * before the push on; anything saved after it is a later payment the bank's
 * figure does not include yet, so it is taken back out before comparing.
 * Nothing is compared until that operation exists.
 */
object BankBalanceCheck {
    /** A push and the save from it can be seconds apart in either order. */
    private const val LEAD_MS = 2 * 60 * 1000L
    /** An old figure says nothing about today's balance. */
    private const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
    /** Up to this share of the operation, the gap reads as a rate or fee on it. */
    private const val FIX_SHARE = 0.05

    fun mismatch(snapshot: BankBalance, transactions: List<Transaction>, opening: Double, now: Long): BalanceMismatch? {
        if (now - snapshot.at > MAX_AGE_MS) return null
        val w = snapshot.walletId
        val since = transactions
            .filter { (it.walletId == w || it.targetWalletId == w) && it.createdAt >= snapshot.at - LEAD_MS }
            .sortedBy { it.createdAt }
        val anchor = since.firstOrNull() ?: return null
        val later = since.drop(1)
        val rytmNow = FinanceRepository.walletBalance(transactions, w, opening)
        val atPush = round2(rytmNow - FinanceRepository.walletBalance(later, w))
        val diff = round2(atPush - snapshot.amount)
        if (abs(diff) < 0.01) return null
        val fixed = when {
            anchor.walletId != w -> null
            anchor.type == TxType.EXPENSE -> anchor.amount + diff
            anchor.type == TxType.INCOME -> anchor.amount - diff
            else -> null
        }?.let(::round2)?.takeIf { it > 0 && abs(diff) <= anchor.amount * FIX_SHARE }
        return BalanceMismatch(w, snapshot.amount, atPush, anchor, fixed, snapshot.at)
    }
}

private fun round2(v: Double): Double = round(v * 100) / 100
