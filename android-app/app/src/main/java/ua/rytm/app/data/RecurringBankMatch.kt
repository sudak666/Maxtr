package ua.rytm.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max

/**
 * One charge recorded twice: a recurring payment (subscription) makes its own
 * operation on its date, and the bank push for the same charge offers another
 * (owner, 2026-12-06: six subscriptions paid from ПУМБ). These rules decide
 * that two entries are the same charge, in both orders:
 *  - the push comes after the occurrence → the push updates the occurrence's
 *    amount and date instead of adding an entry ([occurrenceFor]);
 *  - the push was saved first → the recurring payment skips that date
 *    ([recordedChargeFor]).
 *
 * Same charge = same type and wallet, dates at most [DAY_WINDOW] days apart,
 * amounts close ([amountClose]: a card charged in another currency drifts a
 * little), and related: the same category, or a shared word between the
 * entry's text and the recurring payment's name. Amount alone is not enough:
 * a 229 ₴ grocery run must not swallow a 229 ₴ subscription.
 *
 * Mirrored in js/tx-validation.js (findRecordedCharge); keep them in step.
 */
object RecurringBankMatch {
    const val DAY_WINDOW = 2L

    /** A minimal view of an operation, so Room entities and domain objects share one rule. */
    data class Entry(
        val id: String,
        val type: String,
        val walletId: String,
        val amount: Double,
        val date: String,
        val category: String,
        val comment: String?,
    )

    fun amountClose(a: Double, b: Double): Boolean = abs(a - b) <= max(3.0, abs(b) * 0.05)

    /** Words of three or more letters, without the «повторювана» tag every occurrence carries. */
    fun words(text: String?): Set<String> =
        text.orEmpty().lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it != RECURRING_TAG }
            .toSet()

    fun related(aCategory: String, aText: String?, bCategory: String, bText: String?): Boolean =
        aCategory == bCategory || words(aText).intersect(words(bText)).isNotEmpty()

    private fun daysApart(a: String, b: String): Long? = runCatching {
        abs(ChronoUnit.DAYS.between(LocalDate.parse(a), LocalDate.parse(b)))
    }.getOrNull()

    fun isOccurrence(id: String) = id.startsWith("rec_")

    /**
     * The recurring occurrence a bank charge confirms, or null. [entries] is the
     * profile's operations; only materialized occurrences (`rec_` ids) count.
     */
    fun occurrenceFor(entries: List<Entry>, type: String, walletId: String, amount: Double, date: String, category: String, text: String?): Entry? =
        entries.asSequence()
            .filter { isOccurrence(it.id) && it.type == type && it.walletId == walletId }
            .mapNotNull { e -> daysApart(e.date, date)?.takeIf { it <= DAY_WINDOW }?.let { e to it } }
            .filter { (e, _) -> amountClose(amount, e.amount) && related(e.category, e.comment, category, text) }
            .minWithOrNull(compareBy<Pair<Entry, Long>> { it.second }.thenBy { abs(it.first.amount - amount) })
            ?.first

    /**
     * An operation already recorded for this occurrence of a recurring payment
     * (a bank push saved before the occurrence came due), or null. [taken] holds
     * ids already matched in this run. Daily payments never match: their
     * window would cover the neighbouring days' own charges.
     */
    fun recordedChargeFor(
        entries: List<Entry>, taken: Set<String>, frequency: String,
        type: String, walletId: String, amount: Double, date: String, category: String, name: String,
    ): Entry? {
        if (frequency == "daily") return null
        return entries.asSequence()
            .filter { !isOccurrence(it.id) && it.id !in taken && it.type == type && it.walletId == walletId }
            .mapNotNull { e -> daysApart(e.date, date)?.takeIf { it <= DAY_WINDOW }?.let { e to it } }
            .filter { (e, _) -> amountClose(e.amount, amount) && related(category, name, e.category, e.comment) }
            .minWithOrNull(compareBy<Pair<Entry, Long>> { it.second }.thenBy { abs(it.first.amount - amount) })
            ?.first
    }

    /** Stored data, not UI text: the tag both clients append to an occurrence's comment. */
    const val RECURRING_TAG = "повторювана"
}

fun ua.rytm.app.ui.screens.finance.Transaction.toMatchEntry() =
    RecurringBankMatch.Entry(id, type.name, walletId, amount, date, category, comment)
