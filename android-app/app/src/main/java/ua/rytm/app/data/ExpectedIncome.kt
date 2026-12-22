package ua.rytm.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * A recurring income is expected, not recorded (owner, 2026-12-14). A salary
 * moves with weekends and is sometimes paid two weeks early (before New
 * Year), so adding it on its date made a second entry whenever it came early
 * or late, and the forecast then counted the money twice. Now the app waits
 * for it: the forecast and «Пульс» count each occurrence until an income the
 * user saved covers it, whenever within the occurrence's window that came.
 *
 * Window: [MONTHLY_EARLY_DAYS] before the date to [MONTHLY_LATE_DAYS] after
 * for a monthly income, [WEEKLY_DAYS] either way for a weekly one. An
 * occurrence whose window closed without money is dropped. Covering: an
 * income in the same currency, within a quarter of the amount (a month of
 * shifts pays 30 or 31 thousand) and related by category or a word of the
 * name, or within 5 % whatever its category (a bank push saved as «Інше»).
 * Each operation covers one occurrence, the earliest occurrence first, so two
 * salaries a month never share one payment, not even after the first one's
 * date has moved on to the next month. Daily incomes are still recorded
 * on their date ([isExpected]).
 *
 * The PWA (js/color-picker.js processRecurring) skips these incomes too and
 * moves a closed window's date on the same way.
 */
object ExpectedIncome {
    const val MONTHLY_EARLY_DAYS = 20L
    const val MONTHLY_LATE_DAYS = 9L
    const val WEEKLY_DAYS = 3L
    private const val AMOUNT_SHARE = 0.25
    private const val CLOSE_SHARE = 0.05
    /** Days before its date «Пульс» starts asking whether the money came. */
    const val ASK_DAYS = 3L
    private const val GUARD = 120

    fun isExpected(type: String, frequency: String): Boolean = type.equals("INCOME", ignoreCase = true) && frequency != "daily"

    fun earlyDays(frequency: String): Long = if (frequency == "weekly") WEEKLY_DAYS else MONTHLY_EARLY_DAYS
    fun lateDays(frequency: String): Long = if (frequency == "weekly") WEEKLY_DAYS else MONTHLY_LATE_DAYS

    data class Plan(
        val id: String,
        val amount: Double,
        val currency: String,
        val category: String,
        val name: String,
        val frequency: String,
        val nextDate: LocalDate,
        val anchorDay: Int?,
    )

    data class Entry(
        val id: String,
        val type: String,
        val amount: Double,
        val currency: String,
        val date: LocalDate,
        val category: String,
        val comment: String?,
    )

    /**
     * Where one expected income stands. [date]: its first occurrence not
     * covered and still awaited, [late] once that date has passed. [keep]: the
     * first occurrence whose window is still open, the date to store, since
     * every earlier one is settled for good. [received]: occurrences from the
     * stored date on that an operation covered, with that operation's date.
     */
    data class Status(
        val date: LocalDate,
        val late: Boolean,
        val keep: LocalDate,
        val received: List<Pair<LocalDate, LocalDate>>,
    )

    fun statuses(plans: List<Plan>, entries: List<Entry>, today: LocalDate): Map<String, Status> {
        if (plans.isEmpty()) return emptyMap()
        val incomes = entries.filter { it.type.equals("INCOME", ignoreCase = true) }
        val taken = HashSet<String>()
        // Occurrences before the stored date are settled, but their payments may
        // still lie inside another plan's window: an advance paid on the 15th
        // would pass for the salary of the 30th once its own date moved on to
        // the next month. So each plan starts from the earliest occurrence that
        // could have been paid within anyone's window, and only claims money there.
        val horizon = plans.minOf { it.nextDate.minusDays(earlyDays(it.frequency)) }
        val cursor = plans.associate { it.id to firstClaim(it, horizon) }.toMutableMap()
        val steps = HashMap<String, Int>()
        val keep = HashMap<String, LocalDate>()
        val received = plans.associate { it.id to mutableListOf<Pair<LocalDate, LocalDate>>() }
        val out = HashMap<String, Status>()
        while (true) {
            // The earliest occurrence of all plans goes first: it takes its money before a later one can.
            val plan = plans.filter { it.id !in out }.minByOrNull { cursor.getValue(it.id) } ?: break
            val d = cursor.getValue(plan.id)
            if (d.isBefore(plan.nextDate)) {
                cover(plan, d, incomes, taken)?.let { taken += it.id }
                val next = nextRecurringDate(d, plan.frequency, plan.anchor)
                cursor[plan.id] = minOf(next, plan.nextDate)
                continue
            }
            val closed = d.plusDays(lateDays(plan.frequency)).isBefore(today)
            if (!closed && plan.id !in keep) keep[plan.id] = d
            val hit = cover(plan, d, incomes, taken)
            val step = (steps[plan.id] ?: 0) + 1
            steps[plan.id] = step
            if ((hit == null && !closed) || step > GUARD) {
                out[plan.id] = Status(d, d.isBefore(today), keep[plan.id] ?: d, received.getValue(plan.id).toList())
                continue
            }
            if (hit != null) {
                taken += hit.id
                received.getValue(plan.id) += d to hit.date
            }
            cursor[plan.id] = nextRecurringDate(d, plan.frequency, plan.anchor)
        }
        return out
    }

    private val Plan.anchor: Int get() = anchorDay ?: nextDate.dayOfMonth

    private fun firstClaim(plan: Plan, horizon: LocalDate): LocalDate {
        var d = plan.nextDate
        var steps = 0
        while (steps++ < GUARD) {
            val before = previousRecurringDate(d, plan.frequency, plan.anchor)
            if (before.plusDays(lateDays(plan.frequency)).isBefore(horizon)) break
            d = before
        }
        return d
    }

    private fun cover(plan: Plan, d: LocalDate, incomes: List<Entry>, taken: Set<String>): Entry? {
        val from = d.minusDays(earlyDays(plan.frequency))
        val to = d.plusDays(lateDays(plan.frequency))
        return incomes.asSequence()
            .filter { it.id !in taken && !it.date.isBefore(from) && !it.date.isAfter(to) && it.currency == plan.currency }
            // Another recurring payment's own occurrence is that one's, not this one's.
            .filter { !RecurringBankMatch.isOccurrence(it.id) || it.id.startsWith("rec_${plan.id}_") }
            .filter { e ->
                val gap = abs(e.amount - plan.amount)
                gap <= plan.amount * CLOSE_SHARE ||
                    (gap <= plan.amount * AMOUNT_SHARE && RecurringBankMatch.related(plan.category, plan.name, e.category, e.comment))
            }
            .minWithOrNull(compareBy<Entry> { abs(ChronoUnit.DAYS.between(d, it.date)) }.thenBy { abs(it.amount - plan.amount) })
    }
}
