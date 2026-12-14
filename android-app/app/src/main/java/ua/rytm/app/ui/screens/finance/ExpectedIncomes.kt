package ua.rytm.app.ui.screens.finance

import androidx.compose.runtime.Immutable
import ua.rytm.app.data.ExpectedIncome
import ua.rytm.app.data.nextRecurringDate
import java.time.LocalDate

/** An expected income whose date is near or past: «Пульс» asks whether it came. */
@Immutable
data class DueIncome(
    val recurringId: String,
    val label: String,
    val amount: Double,
    val currency: String,
    val walletId: String,
    val category: String,
    val comment: String,
    val date: LocalDate,
    val late: Boolean,
)

/** The profile's recurring incomes read through [ExpectedIncome]: for the forecast, «Пульс» and the recurring list. */
internal object ExpectedIncomes {
    fun statuses(recurring: List<Recurring>, transactions: List<Transaction>, currencyOf: (String) -> String?, today: LocalDate): Map<String, ExpectedIncome.Status> {
        val plans = recurring.filter { it.active && it.amount > 0 && ExpectedIncome.isExpected(it.type.name, it.frequency) }.mapNotNull { r ->
            val next = runCatching { LocalDate.parse(r.nextDate) }.getOrNull() ?: return@mapNotNull null
            ExpectedIncome.Plan(r.id, r.amount, currencyOf(r.walletId) ?: "UAH", r.category, r.comment, r.frequency, next, r.anchorDay)
        }
        if (plans.isEmpty()) return emptyMap()
        val entries = transactions.mapNotNull { t ->
            if (t.type != TxType.INCOME) return@mapNotNull null
            val day = runCatching { LocalDate.parse(t.date.take(10)) }.getOrNull() ?: return@mapNotNull null
            ExpectedIncome.Entry(t.id, t.type.name, t.amount, t.currency, day, t.category, t.comment)
        }
        return ExpectedIncome.statuses(plans, entries, today)
    }

    /**
     * Recurring payments as the forecast reads them: an expected income starts
     * at its first occurrence not yet received, and a late one is awaited once
     * more on the last day of its window (at the latest), so the allowance
     * neither counts on it tomorrow nor forgets it.
     */
    fun forForecast(recurring: List<Recurring>, statuses: Map<String, ExpectedIncome.Status>, today: LocalDate): List<Recurring> =
        recurring.flatMap { r ->
            val s = statuses[r.id] ?: return@flatMap listOf(r)
            val anchor = r.anchorDay ?: runCatching { LocalDate.parse(r.nextDate).dayOfMonth }.getOrNull()
            if (!s.late) return@flatMap listOf(r.copy(nextDate = s.date.toString(), anchorDay = anchor))
            val awaited = maxOf(s.date.plusDays(ExpectedIncome.lateDays(r.frequency)), today.plusDays(1))
            listOf(
                r.copy(id = r.id + LATE_SUFFIX, frequency = CashForecast.ONE_OFF, nextDate = awaited.toString(), anchorDay = null),
                r.copy(nextDate = nextRecurringDate(s.date, r.frequency, anchor).toString(), anchorDay = anchor),
            )
        }

    /** The expected income to ask about: due within [ExpectedIncome.ASK_DAYS] or late, the earliest first. */
    fun due(recurring: List<Recurring>, statuses: Map<String, ExpectedIncome.Status>, currencyOf: (String) -> String?, today: LocalDate): DueIncome? =
        recurring.mapNotNull { r ->
            val s = statuses[r.id] ?: return@mapNotNull null
            if (today.isBefore(s.date.minusDays(ExpectedIncome.ASK_DAYS))) return@mapNotNull null
            val note = r.comment.split(" · ").map(String::trim).filter { it.isNotEmpty() && it != ua.rytm.app.data.RecurringBankMatch.RECURRING_TAG }.joinToString(" · ")
            DueIncome(r.id, CashForecast.eventLabel(r), r.amount, currencyOf(r.walletId) ?: "UAH", r.walletId, r.category, note, s.date, s.late)
        }.minByOrNull { it.date }

    /** Whether any income is planned at all: without one «Пульс» asks for the next payday. */
    fun anyPlanned(recurring: List<Recurring>): Boolean = recurring.any { it.active && it.amount > 0 && it.type == TxType.INCOME }

    private const val LATE_SUFFIX = "#late"
}
