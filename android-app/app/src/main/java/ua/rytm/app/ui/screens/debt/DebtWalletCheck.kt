package ua.rytm.app.ui.screens.debt

import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import java.time.LocalDate
import kotlin.math.abs

/**
 * A loan payment is also money leaving (or, for a loan given, reaching) a
 * wallet. The payment sheet opens Finance's form for it, but that form can be
 * closed unsaved, and then the loan and the wallets disagree with nothing to
 * show it. This finds the recent payments with no matching wallet operation:
 * an expense (income for a loan given) of the same amount and currency within
 * a few days. Each operation answers one payment. Pure, so it is unit-tested.
 */
object DebtWalletCheck {
    /** A payment can be booked by the bank a few days apart from the loan's own date. */
    const val WINDOW_DAYS = 3L
    /** Older payments predate keeping the wallets here, more often than not. */
    const val LOOKBACK_DAYS = 60L

    fun unmatchedPayments(debt: Debt, transactions: List<Transaction>, today: LocalDate): Set<Long> {
        // Payments from before the first operation in Finance were never in a wallet here.
        val firstTx = transactions.mapNotNull { runCatching { LocalDate.parse(it.date.take(10)) }.getOrNull() }.minOrNull() ?: return emptySet()
        val from = maxOf(firstTx, today.minusDays(LOOKBACK_DAYS))
        val type = if (debt.owedToMe) TxType.INCOME else TxType.EXPENSE
        val free = transactions
            .filter { it.type == type && it.currency == debt.currency }
            .mapNotNull { t -> runCatching { LocalDate.parse(t.date.take(10)) }.getOrNull()?.let { t to it } }
            .toMutableList()
        val unmatched = mutableSetOf<Long>()
        debt.entries.filter { it.isPayment }.mapNotNull { e ->
            val date = parseDebtEntryDate(e.date) ?: return@mapNotNull null
            val amount = parsePlainDebtAmount(e.amount)?.takeIf { it > 0 } ?: return@mapNotNull null
            Triple(e.id, date, amount)
        }.filter { (_, date, _) -> !date.isBefore(from) && !date.isAfter(today) }
            .sortedBy { it.second }
            .forEach { (id, date, amount) ->
                val match = free
                    .filter { (t, d) -> abs(t.amount - amount) < 0.005 && abs(d.toEpochDay() - date.toEpochDay()) <= WINDOW_DAYS }
                    .minByOrNull { (_, d) -> abs(d.toEpochDay() - date.toEpochDay()) }
                if (match != null) free.remove(match) else unmatched += id
            }
        return unmatched
    }
}
