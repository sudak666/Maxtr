package ua.rytm.app.ui.screens.finance

import ua.rytm.app.data.nextRecurringDate
import ua.rytm.app.ui.screens.debt.currentBalance
import ua.rytm.app.ui.screens.debt.isPayment
import ua.rytm.app.ui.screens.debt.nextDueDate
import ua.rytm.app.ui.screens.debt.owedToMe
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * A planned recurring payment or income. [amountUah] is negative for an
 * expense. [late]: an expected income past its date, still awaited
 * (ExpectedIncomes.forForecast places it on its window's last day).
 */
data class CashEvent(val date: LocalDate, val label: String, val amountUah: Double, val balanceAfter: Double, val late: Boolean = false)

/** One day of the path: the balance at its end, after usual spending and that day's [events]. */
data class ForecastDay(val date: LocalDate, val balance: Double, val events: List<CashEvent> = emptyList())

/**
 * Usual unplanned spending, as the sheet explains it: [perDay] is the average
 * over [windowDays] days with the single biggest day cut down to the next
 * biggest one ([cappedFrom] → [cappedTo], equal when nothing was cut);
 * [topCategories] are the categories behind it, biggest first, in UAH.
 * [recentPerDay] is the same spending over the last [RECENT_DAYS] days before
 * today, or null when fewer than two of them had any (nothing logged reads as
 * no spending, and a flat line from it would promise money that is not there).
 */
data class SpendingHabit(
    val perDay: Double,
    val windowDays: Int,
    val cappedFrom: Double = 0.0,
    val cappedTo: Double = 0.0,
    val topCategories: List<Pair<String, Double>> = emptyList(),
    val recentPerDay: Double? = null,
) {
    /**
     * The week's pace when it is clearly below the usual: the user is saving.
     * Backtest on the owner's data, 2026-12-18 (Sep–Dec, every start day, the
     * spending until the next payday): in the 45 starts where the last week ran
     * under 75 % of the usual, the week's pace was off by 1 077 ₴/day on
     * average (bias +4), the usual by 1 801 (bias +1 168: it saw spending the
     * user had already cut). A week above the usual predicts nothing: it is
     * mostly the week after payday, and the days after it are quiet.
     */
    val savingPace: Double? get() = recentPerDay?.takeIf { it < perDay * SAVING_SHARE }

    companion object {
        const val RECENT_DAYS = 7L
        const val SAVING_SHARE = 0.75
    }
}

/**
 * The balance day by day until the month's last day [end], built so the sheet
 * can show it as a sum: [startBalance] + [plannedIn] − [plannedOut] −
 * [unplannedSpend] = [endBalance]. [habit] is null with too little history;
 * then only planned events count. [shortfallDate] is the first day below zero,
 * [shortfall] the deepest gap, reached on [lowestDate].
 * Shift pay stays out on purpose: it arrives as the salary, which the user
 * enters as a recurring income, so counting both would count it twice.
 */
data class CashForecast(
    val end: LocalDate,
    val startBalance: Double,
    val habit: SpendingHabit?,
    val plannedIn: Double,
    val plannedOut: Double,
    /** [spendOn] summed over [unplannedDays], the days left after today, plus [todayRest]. */
    val unplannedSpend: Double,
    val unplannedDays: Int,
    /**
     * The usual spending still expected today: the part of the day left, less
     * what already went out today. The «Пульс» allowance counts today as a day
     * to spend; before this the forecast skipped it, so the two screens split
     * the same money over different days (outside review, 2026-12-06).
     */
    val todayRest: Double = 0.0,
    val events: List<CashEvent>,
    val endBalance: Double,
    val shortfallDate: LocalDate?,
    val shortfall: Double,
    val lowestDate: LocalDate?,
    /** Every day from today to [end], so the screen can draw the path and pick the days that matter. */
    val path: List<ForecastDay> = emptyList(),
    /**
     * [SpendingHabit.savingPace] while it counts: the days before [paceUntil]
     * (the next planned income, or past [end] without one) spend at it, the
     * rest at the usual. Null when the week is not below the usual.
     */
    val pace: Double? = null,
    val paceUntil: LocalDate? = null,
    /** The last income big enough to matter (a week of usual spending or more), for the «Пульс» hint. */
    val lastIncomeDate: LocalDate? = null,
) {
    val dailySpend: Double? get() = habit?.perDay

    /** The usual spending expected on [day] after today: the saving pace before [paceUntil], the habit after. */
    fun spendOn(day: LocalDate): Double {
        val until = paceUntil
        return if (pace != null && until != null && day.isBefore(until)) pace else habit?.perDay ?: 0.0
    }

    /** Days after today spent at [pace]; the rest of [unplannedDays] go at the usual. */
    val paceDays: Int get() = if (pace == null || paceUntil == null) 0 else path.count { it.date != path.firstOrNull()?.date && it.date.isBefore(paceUntil) }

    /**
     * The days worth a row: planned events, the day the money runs out, the
     * deepest day and the day it is back above zero (outside review,
     * 2026-11-27: the list held only the salary, while the gap it explained
     * happened on two days not in it).
     */
    val keyDays: List<ForecastDay>
        get() {
            val c = crossings
            return path.filter { it.events.isNotEmpty() || it.date == shortfallDate || it.date == lowestDate || it.date in c }
        }

    /**
     * Every day the balance crosses zero: true going below, false coming back.
     * A month-long horizon can dip twice (before one salary and the next).
     */
    val crossings: Map<LocalDate, Boolean>
        get() {
            val out = LinkedHashMap<LocalDate, Boolean>()
            var previous = startBalance
            path.forEach { d ->
                if (previous >= 0 && d.balance < 0) out[d.date] = true
                else if (previous < 0 && d.balance >= 0) out[d.date] = false
                previous = d.balance
            }
            return out
        }

    /** The first day back at or above zero after [shortfallDate]; null without a gap or a way back. */
    val recoveredDate: LocalDate?
        get() = shortfallDate?.let { gap -> path.firstOrNull { it.date.isAfter(gap) && it.balance >= 0 }?.date }

    companion object {
        private const val WINDOW_DAYS = 60L
        private const val MIN_HISTORY_DAYS = 14L
        /** Days with spending the last week needs before its pace counts. */
        private const val MIN_RECENT_DAYS = 2
        private const val GUARD = 62
        private const val TOP_CATEGORIES = 3
        private const val RECURRING_MARK = "повторювана"
        /** Fewer days left than this and the forecast reaches to the next month's end. */
        private const val MIN_HORIZON_DAYS = 14L
        /** In-memory only, never stored: a planned entry that happens once (a late income still awaited). */
        const val ONE_OFF = "once"

        /**
         * The last day of the forecast: this financial month's end, or the next
         * one's once fewer than two weeks are left. On the 27th a month-end
         * forecast covered three days and could not say what comes after the
         * salary (Copilot and Monarch look a month ahead for the same reason).
         */
        fun horizonEnd(today: LocalDate): LocalDate {
            val month = ua.rytm.app.data.FinancialMonth.of(today)
            val end = ua.rytm.app.data.FinancialMonth.lastDay(month)
            return if (ChronoUnit.DAYS.between(today, end) < MIN_HORIZON_DAYS) ua.rytm.app.data.FinancialMonth.lastDay(month.plusMonths(1)) else end
        }

        /**
         * The forecast for spendable wallets (in capital, not deposit,
         * credit or money owed to you) — one entry point, so Finance and the home-screen widget can
         * never show two different numbers.
         */
        fun forProfile(
            wallets: List<Wallet>,
            transactions: List<Transaction>,
            recurring: List<Recurring>,
            today: LocalDate,
            end: LocalDate,
            toUah: (Double, String) -> Double,
            dayLeft: Double = dayLeft(java.time.LocalTime.now()),
            debts: List<ua.rytm.app.ui.screens.debt.Debt> = emptyList(),
        ): CashForecast {
            val spendableWallets = wallets.filter { it.isSpendable }
            val spendable = spendableWallets.map { it.id }.toSet()
            val balance = spendableWallets.sumOf { w -> toUah(ua.rytm.app.data.FinanceRepository.walletBalance(transactions, w.id, w.openingBalance), w.currency) }
            val expenses = transactions.forStats(wallets).filter { it.type == TxType.EXPENSE && it.walletId in spendable }
            // An expected income counts from its first occurrence not yet received (ExpectedIncome).
            val currencyOf = { id: String -> wallets.firstOrNull { it.id == id }?.currency }
            val expected = ExpectedIncomes.statuses(recurring, transactions, currencyOf, today)
            val regular = ExpectedIncomes.forForecast(recurring.filter { it.walletId in spendable }, expected, today)
            val loans = loanPlans(debts, today, toUah)
            // A loan kept both in «Позики» and as a recurring payment leaves the
            // wallet once: the recurring one stays, with the amount the user set.
            val planned = regular + loans.filterNot { l -> recurring.any { paysLoan(it, l, toUah(it.amount, currencyOf(it.walletId) ?: "UAH")) } }
            val habitPlans = regular + loans
            val habit = habit(expenses, today, toUah, habitPlans)
            val spentToday = habitSpending(expenses, habitPlans).filter { it.date.take(10) == today.toString() }.sumOf { toUah(it.amount, it.currency) }
            val todayPace = habit?.let { it.savingPace ?: it.perDay } ?: 0.0
            val lastIncome = habit?.let { h ->
                transactions.forStats(wallets)
                    .filter { it.type == TxType.INCOME && it.walletId in spendable && toUah(it.amount, it.currency) >= h.perDay * SpendingHabit.RECENT_DAYS }
                    .mapNotNull { runCatching { LocalDate.parse(it.date.take(10)) }.getOrNull() }
                    .filter { !it.isAfter(today) }
                    .maxOrNull()
            }
            return compute(
                balance, planned, { id -> wallets.firstOrNull { it.id == id }?.currency }, today, end, habit, toUah,
                todayRest = todayRest(todayPace, spentToday, dayLeft),
            ).copy(lastIncomeDate = lastIncome)
        }

        /** The share of the day still ahead at [now]: 1 at midnight, near 0 late at night. */
        fun dayLeft(now: java.time.LocalTime): Double = 1.0 - now.toSecondOfDay() / 86_400.0

        /**
         * The usual spending still to come today: the day's average for the
         * part of the day left, but never more than the average less what was
         * already spent. At 23:00 with nothing spent that is a few hryvnias,
         * not a whole day that would put the balance below zero tonight.
         */
        fun todayRest(perDay: Double, spentToday: Double, dayLeft: Double): Double =
            kotlin.math.round(minOf(perDay * dayLeft.coerceIn(0.0, 1.0), (perDay - spentToday).coerceAtLeast(0.0)) * 100) / 100

        fun compute(
            balanceUah: Double,
            recurring: List<Recurring>,
            currency: (String) -> String?,
            today: LocalDate,
            end: LocalDate,
            habit: SpendingHabit?,
            toUah: (Double, String) -> Double,
            todayRest: Double = 0.0,
        ): CashForecast {
            val planned = recurring.filter { it.active && it.amount > 0 && it.type != TxType.TRANSFER }.flatMap { r ->
                val signed = toUah(r.amount, currency(r.walletId) ?: "UAH").let { if (r.type == TxType.EXPENSE) -it else it }
                val label = eventLabel(r)
                val once = r.frequency == ONE_OFF
                buildList {
                    var date = runCatching { LocalDate.parse(r.nextDate) }.getOrNull() ?: return@buildList
                    var guard = 0
                    while (!date.isAfter(end) && guard < GUARD) {
                        if (!date.isBefore(today)) add(PlannedEvent(date, label, signed, once))
                        if (once) break
                        date = nextRecurringDate(date, r.frequency, r.anchorDay)
                        guard++
                    }
                }
            }.groupBy { it.date }

            val pace = habit?.savingPace
            // The saving pace holds until the next money comes in: after payday
            // the usual spending is back (the backtest above, KDoc of savingPace).
            val paceUntil = pace?.let { planned.keys.filter { d -> planned.getValue(d).any { it.amount > 0 } && d.isAfter(today) }.minOrNull() ?: end.plusDays(1) }
            val dailyOn = { d: LocalDate -> if (pace != null && paceUntil != null && d.isBefore(paceUntil)) pace else habit?.perDay ?: 0.0 }
            var unplanned = todayRest
            val events = mutableListOf<CashEvent>()
            val path = mutableListOf<ForecastDay>()
            var balance = balanceUah
            var lowest = 0.0
            var lowestDate: LocalDate? = null
            var shortfallDate: LocalDate? = null
            var day = today
            while (!day.isAfter(end)) {
                // What went out today is in the balance already; only the rest of the day is to come.
                if (day != today) unplanned += dailyOn(day)
                balance -= if (day == today) todayRest else dailyOn(day)
                val dayEvents = planned[day].orEmpty().map { p ->
                    balance += p.amount
                    CashEvent(p.date, p.label, p.amount, balance, p.late)
                }
                events += dayEvents
                path += ForecastDay(day, balance, dayEvents)
                if (balance < 0 && shortfallDate == null) shortfallDate = day
                if (balance < lowest) { lowest = balance; lowestDate = day }
                day = day.plusDays(1)
            }
            val days = ChronoUnit.DAYS.between(today, end).coerceAtLeast(0).toInt()
            return CashForecast(
                end = end,
                startBalance = balanceUah,
                habit = habit,
                plannedIn = events.filter { it.amountUah > 0 }.sumOf { it.amountUah },
                plannedOut = -events.filter { it.amountUah < 0 }.sumOf { it.amountUah },
                unplannedSpend = unplanned,
                unplannedDays = days,
                todayRest = todayRest,
                events = events,
                endBalance = balance,
                shortfallDate = shortfallDate,
                shortfall = -lowest,
                lowestDate = lowestDate,
                path = path,
                pace = pace,
                paceUntil = paceUntil,
            )
        }

        private data class PlannedEvent(val date: LocalDate, val label: String, val amount: Double, val late: Boolean)

        /** The category, as in the history list, plus the user's own note. */
        internal fun eventLabel(r: Recurring): String {
            val note = r.comment.split(" · ").map(String::trim).filter { it.isNotEmpty() && it != RECURRING_MARK }.joinToString(" · ")
            return if (note.isEmpty() || note.equals(r.category, ignoreCase = true)) r.category else "${r.category} · $note"
        }

        /** An expense that repeats a planned payment (rent paid by hand, say) is not a habit. */
        private fun repeatsPlanned(t: Transaction, planned: List<Recurring>) = planned.any {
            it.type == TxType.EXPENSE && it.category == t.category && abs(t.amount - it.amount) <= it.amount * 0.1
        }

        /** Expenses that make the habit: not a recurring occurrence, not a repeat of a planned payment or loan payment. */
        internal fun habitSpending(expenses: List<Transaction>, planned: List<Recurring>): List<Transaction> {
            val active = planned.filter { it.active && it.amount > 0 }
            val loans = active.filter { it.id.startsWith(LOAN_PREFIX) }
            return expenses.filter { !it.id.startsWith("rec_") && !repeatsPlanned(it, active) && !repeatsLoan(it, loans) }
        }

        private const val LOAN_PREFIX = "loan_"
        /** Days before a due date a payment counts as already made for it. */
        private const val LOAN_PAID_EARLY_DAYS = 7L

        /**
         * Monthly payments on loans the user owes («Позики»), as planned
         * expenses in UAH: the last payment's amount, never more than is left,
         * on the loan's due day. Without them the payment was smeared over the
         * month as usual spending, so the forecast showed no dip on the 10th
         * (owner, 2026-12-07). A loan with no plain-number payment yet has no
         * amount to plan and stays out; so does one paid within a week before
         * its due date, until the next month.
         */
        internal fun loanPlans(debts: List<ua.rytm.app.ui.screens.debt.Debt>, today: LocalDate, toUah: (Double, String) -> Double): List<Recurring> =
            debts.mapNotNull { d ->
                if (d.owedToMe || !d.dueMonthly) return@mapNotNull null
                val left = d.currentBalance().takeIf { it > 0 } ?: return@mapNotNull null
                val last = d.entries.lastOrNull { it.isPayment && ua.rytm.app.ui.screens.debt.parsePlainDebtAmount(it.amount) != null } ?: return@mapNotNull null
                val amount = minOf(ua.rytm.app.ui.screens.debt.parsePlainDebtAmount(last.amount)!!, left).takeIf { it > 0 } ?: return@mapNotNull null
                val anchor = runCatching { LocalDate.parse(d.dueDate) }.getOrNull()?.dayOfMonth ?: return@mapNotNull null
                var due = runCatching { LocalDate.parse(d.nextDueDate(today)) }.getOrNull() ?: return@mapNotNull null
                val paid = ua.rytm.app.ui.screens.debt.parseDebtEntryDate(last.date)
                if (paid != null && !paid.isBefore(due.minusDays(LOAN_PAID_EARLY_DAYS))) due = nextRecurringDate(due, "monthly", anchor)
                Recurring("$LOAN_PREFIX${d.id}", TxType.EXPENSE, toUah(amount, d.currency), d.name, "", "monthly", due.toString(), true, "", anchor)
            }

        /** A monthly recurring expense that is this loan's payment: the same sum and day, by [repeatsLoan]'s measure. */
        private fun paysLoan(r: Recurring, loan: Recurring, amountUah: Double): Boolean {
            if (!r.active || r.type != TxType.EXPENSE || r.frequency != "monthly") return false
            val due = loan.anchorDay ?: return false
            val day = r.anchorDay ?: runCatching { LocalDate.parse(r.nextDate).dayOfMonth }.getOrNull() ?: return false
            // The 31st and the 1st are a day apart.
            val apart = abs(day - due).let { minOf(it, 31 - it) }
            return abs(amountUah - loan.amount) <= loan.amount * 0.2 && apart <= 3
        }

        /**
         * An expense that looks like a loan payment: within a fifth of the
         * planned amount (the rate moves, people round) and within three days
         * of the due day. The owner's payments to one loan were 6 500–7 500 ₴
         * on the 10th–11th, filed under different categories.
         */
        private fun repeatsLoan(t: Transaction, loans: List<Recurring>) = loans.any { l ->
            val date = runCatching { LocalDate.parse(t.date.take(10)) }.getOrNull() ?: return@any false
            val due = date.withDayOfMonth(minOf(l.anchorDay ?: return@any false, date.lengthOfMonth()))
            abs(t.amount - l.amount) <= l.amount * 0.2 && abs(ChronoUnit.DAYS.between(due, date)) <= 3
        }

        /**
         * Usual unplanned spending per day over the last 60 days before [today],
         * in UAH: the plain average, except that the biggest day counts only
         * as much as the next biggest, so one laptop does not read as a habit.
         * [expenses] holds expenses only; recurring occurrences and expenses
         * that repeat one of [planned] are left out, since they are already
         * planned events.
         *
         * Backtest on the owner's data, 2026-12-07 (14 weekly starts, Aug–Nov,
         * the habit vs the next 30 days' real spending): dropping the top tenth
         * of days (the rule until then) came out 43 % low — those days were
         * the big grocery runs and money for family, not one-offs; capping the
         * top tenth −20 %, capping the top twentieth −5 %, the plain mean +4 %
         * (mean abs error 20 %), capping the one biggest day +1 % (19 %).
         */
        fun habit(expenses: List<Transaction>, today: LocalDate, toUah: (Double, String) -> Double, planned: List<Recurring> = emptyList()): SpendingHabit? {
            val parsed = expenses.mapNotNull { t -> runCatching { LocalDate.parse(t.date.take(10)) }.getOrNull()?.let { it to t } }
            val first = parsed.minOfOrNull { it.first } ?: return null
            val days = minOf(WINDOW_DAYS, ChronoUnit.DAYS.between(first, today))
            if (days < MIN_HISTORY_DAYS) return null
            val from = today.minusDays(days)
            val inWindow = parsed.filter { !it.first.isBefore(from) && it.first.isBefore(today) }.map { it.second }
            val byDay = habitSpending(inWindow, planned).groupBy { LocalDate.parse(it.date.take(10)) }
            val totals = byDay.mapValues { (_, txs) -> txs.sumOf { toUah(it.amount, it.currency) } }
            val ranked = totals.entries.sortedByDescending { it.value }
            val biggest = ranked.getOrNull(0)
            // Quiet days are zero, so with one spending day the next biggest is 0.
            val cap = ranked.getOrNull(1)?.value ?: 0.0
            val cappedFrom = biggest?.value ?: 0.0
            val cappedTo = minOf(cappedFrom, cap)
            // The cut day keeps its smallest operations up to the cap, so the
            // big purchase is what leaves the categories, not a slice of each.
            val counted = byDay.flatMap { (day, txs) ->
                if (day != biggest?.key) txs.map { it.category to toUah(it.amount, it.currency) }
                else {
                    var room = cappedTo
                    txs.map { it.category to toUah(it.amount, it.currency) }.sortedBy { it.second }.map { (c, a) ->
                        val kept = minOf(a, room).coerceAtLeast(0.0); room -= kept; c to kept
                    }
                }
            }
            val top = counted.groupBy({ it.first }, { it.second })
                .mapValues { it.value.sum() }
                .filterValues { it > 0 }
                .entries.sortedByDescending { it.value }.take(TOP_CATEGORIES).map { it.key to it.value }
            val sum = totals.values.sum() - cappedFrom + cappedTo
            // Whole kopecks, so the sheet's sum adds up to the last digit.
            val perDay = kotlin.math.round(sum / days * 100) / 100
            val recentFrom = today.minusDays(SpendingHabit.RECENT_DAYS)
            val recent = totals.filterKeys { !it.isBefore(recentFrom) }.filterValues { it > 0 }
            val recentPerDay = if (recent.size < MIN_RECENT_DAYS) null else kotlin.math.round(recent.values.sum() / SpendingHabit.RECENT_DAYS * 100) / 100
            return SpendingHabit(perDay, days.toInt(), cappedFrom, cappedTo, top, recentPerDay)
        }

        fun dailySpend(expenses: List<Transaction>, today: LocalDate, toUah: (Double, String) -> Double, planned: List<Recurring> = emptyList()): Double? =
            habit(expenses, today, toUah, planned)?.perDay
    }
}
