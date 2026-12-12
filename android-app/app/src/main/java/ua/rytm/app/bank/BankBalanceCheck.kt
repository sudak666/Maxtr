package ua.rytm.app.bank

import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import kotlin.math.abs
import kotlin.math.round

/**
 * The balance a bank reported for one wallet, and when: a push's «Доступно: 460.13UAH»,
 * or ([complete]) a Monobank sync's figure, which covers everything saved before [at].
 */
data class BankBalance(val walletId: String, val amount: Double, val at: Long, val complete: Boolean = false)

/**
 * Rytm's balance of a wallet disagrees with what the bank last reported.
 * [diff] > 0: Rytm shows more money than the bank has.
 */
data class BalanceMismatch(
    val walletId: String,
    val bank: Double,
    val rytm: Double,
    /** The operation saved from that push; null for a Monobank sync's figure. */
    val anchor: Transaction?,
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
 * Nothing is compared until that operation exists, and nothing is shown once
 * Rytm's balance equals the bank's figure.
 */
object BankBalanceCheck {
    /** A push and the save from it can be seconds apart in either order. */
    private const val LEAD_MS = 2 * 60 * 1000L
    /** An old figure says nothing about today's balance. */
    private const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
    /** Up to this share of the operation, the gap reads as a rate or fee on it. */
    private const val FIX_SHARE = 0.05

    fun mismatch(
        snapshot: BankBalance,
        transactions: List<Transaction>,
        opening: Double,
        now: Long,
        pending: List<PendingBankOp> = emptyList(),
    ): BalanceMismatch? {
        if (now - snapshot.at > MAX_AGE_MS) return null
        val w = snapshot.walletId
        if (snapshot.complete) {
            // A sync's figure: only what was saved after it is missing from the bank's side.
            val later = transactions.filter { (it.walletId == w || it.targetWalletId == w) && it.createdAt > snapshot.at }
            val atSync = round2(FinanceRepository.walletBalance(transactions, w, opening) - FinanceRepository.walletBalance(later, w))
            if (abs(atSync - snapshot.amount) < 0.01) return null
            return BalanceMismatch(w, snapshot.amount, atSync, null, null, snapshot.at)
        }
        val since = transactions
            .filter { (it.walletId == w || it.targetWalletId == w) && it.createdAt >= snapshot.at - LEAD_MS }
            .sortedBy { it.createdAt }
        // Saved from this very push: it carries the push's time exactly
        // (BankNotificationListener.createdAtFor). Then an operation from an
        // earlier push a minute before is not "later", whenever it was tapped.
        val exact = since.firstOrNull { it.createdAt == snapshot.at }
        val anchor = exact ?: since.firstOrNull() ?: return null
        val later = if (exact != null) since.filter { it !== exact && it.createdAt > snapshot.at } else since.drop(1)
        // Suggestions pushed before this figure and still in the shade: the
        // bank counts them, Rytm will once they are tapped. Counted as saved,
        // so «Додати різницю» never adds one a second time.
        val waiting = pending.filter { it.walletId == w && it.at <= snapshot.at + LEAD_MS }.sumOf { it.signed }
        val rytmNow = FinanceRepository.walletBalance(transactions, w, opening) + waiting
        // Everything adds up now: whatever was saved after the push (an income
        // tapped late, a.k.a. 2026-12-09's ПУМБ +388) was already in the bank's figure.
        if (abs(rytmNow - snapshot.amount) < 0.01) return null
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
