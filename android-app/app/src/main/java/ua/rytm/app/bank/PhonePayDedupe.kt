package ua.rytm.app.bank

import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import kotlin.math.abs

/**
 * A tap-to-pay purchase is pushed twice: by Google Pay («KOLO 260,50 грн»)
 * and, seconds later, by the card's bank («−260,50 ₴ Коло, Доступно …»).
 * The bank's push wins (it names the card and carries the balance); Google
 * Pay's only covers banks Rytm does not read. So a Google Pay push waits
 * [HOLD_MS] and is dropped when the bank pushed, or an operation was saved,
 * for the same sum around the same time.
 */
object PhonePayDedupe {
    const val HOLD_MS = 90_000L
    // Was 5 min: on the owner's A51 (2026-12-11) Google Wallet pushed a
    // purchase 7.6 min after ПУМБ did. Two real purchases of the exact same
    // sum to the kopeck within 15 min are rare enough to accept.
    const val WINDOW_MS = 15 * 60_000L

    data class Push(val amount: Double, val currency: String, val at: Long, val id: Int = 0)

    private fun same(amount: Double, currency: String, otherAmount: Double, otherCurrency: String) =
        abs(amount - otherAmount) < 0.005 && currency == otherCurrency

    fun isDuplicate(s: BankSuggestion, at: Long, bankPushes: List<Push>, saved: List<Transaction>): Boolean =
        bankPushes.any { same(s.amount, s.currency, it.amount, it.currency) && abs(it.at - at) <= WINDOW_MS } ||
            saved.any { it.type == TxType.EXPENSE && same(s.amount, s.currency, it.amount, it.currency) && abs(it.createdAt - at) <= WINDOW_MS }

    /** The Google Pay push already shown for this bank push, if any. */
    fun shownFor(s: BankSuggestion, at: Long, shown: List<Push>): Push? =
        if (s.isIncome) null else shown.firstOrNull { same(s.amount, s.currency, it.amount, it.currency) && abs(it.at - at) <= WINDOW_MS }
}
