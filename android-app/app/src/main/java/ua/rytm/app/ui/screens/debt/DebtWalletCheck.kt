package ua.rytm.app.ui.screens.debt

import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import java.time.LocalDate
import kotlin.math.abs

/**
 * A loan payment is also money leaving (or, for a loan given, reaching) a
 * wallet. The payment sheet opens Finance's form for it, but that form can be
 * closed unsaved, and then the loan and the wallets disagree with nothing to
 * show it. This finds the recent payments with no matching wallet operation
 * within a few days: an expense (income for a loan given) of the same amount
 * and currency, or one that names the loan: its category is
 * [repaymentCategories], or a word of the loan's name is in its category,
 * subcategory or comment («Борг Роману» ↔ «Борг › Роман»). The second is how a
 * loan in another currency is matched: a 160 $ payment leaves a hryvnia card
 * as whatever the bank charged, which the form leaves to the user to type.
 * Each operation answers one payment. Pure, so it is unit-tested.
 */
object DebtWalletCheck {
    /** A payment can be booked by the bank a few days apart from the loan's own date. */
    const val WINDOW_DAYS = 3L
    /** Older payments predate keeping the wallets here, more often than not. */
    const val LOOKBACK_DAYS = 60L

    fun unmatchedPayments(debt: Debt, transactions: List<Transaction>, today: LocalDate, repaymentCategories: Set<String> = emptySet()): Set<Long> {
        // Payments from before the first operation in Finance were never in a wallet here.
        val firstTx = transactions.mapNotNull { runCatching { LocalDate.parse(it.date.take(10)) }.getOrNull() }.minOrNull() ?: return emptySet()
        val from = maxOf(firstTx, today.minusDays(LOOKBACK_DAYS))
        val type = if (debt.owedToMe) TxType.INCOME else TxType.EXPENSE
        val free = transactions
            .filter { it.type == type }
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
                val near = free.filter { (_, d) -> abs(d.toEpochDay() - date.toEpochDay()) <= WINDOW_DAYS }
                val match = (near.filter { (t, _) -> t.currency == debt.currency && abs(t.amount - amount) < 0.005 }.ifEmpty { near.filter { (t, _) -> namesLoan(t, debt, repaymentCategories) } })
                    .minByOrNull { (_, d) -> abs(d.toEpochDay() - date.toEpochDay()) }
                if (match != null) free.remove(match) else unmatched += id
            }
        return unmatched
    }

    private fun namesLoan(t: Transaction, debt: Debt, repaymentCategories: Set<String>): Boolean {
        if (t.category in repaymentCategories) return true
        val loanWords = words(debt.name)
        val txWords = words(listOfNotNull(t.category, t.subcategory, t.comment).joinToString(" "))
        return loanWords.any { a -> txWords.any { b -> sameWord(a, b) } }
    }

    private fun words(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 4 }

    /** One word in another case: «роману» / «роман», «боргу» / «борг». */
    private fun sameWord(a: String, b: String): Boolean {
        val common = a.zip(b).takeWhile { (x, y) -> x == y }.size
        return common >= maxOf(4, minOf(a.length, b.length) - 2)
    }
}
