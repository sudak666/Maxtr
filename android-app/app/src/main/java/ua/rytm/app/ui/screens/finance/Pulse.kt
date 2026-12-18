package ua.rytm.app.ui.screens.finance

import androidx.compose.runtime.Immutable
import ua.rytm.app.ui.screens.shifts.AutoFillSchedule
import ua.rytm.app.ui.screens.shifts.ShiftType
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the «Пульс» card says about the last week's pace ([Pulse.paceHint]). */
enum class PaceHint { FAST, SAVING }

/** How a day stands in the shift calendar, for the «Пульс» card. */
enum class ShiftMarkKind { WORKED, PLANNED, SCHEDULE, LEAVE }

@Immutable
data class ShiftMark(val code: String, val name: String, val colorHex: Long, val kind: ShiftMarkKind)

@Immutable
data class PulseWeekDay(val date: LocalDate, val shift: ShiftMark?, val income: Boolean, val payment: Boolean)

/**
 * The «Пульс» card on Finance (Rytm 3.0, owner-approved 2026-12-05): the
 * spendable balance over the whole financial month as one line — what was
 * ([past], end of each day up to today) and what the forecast expects
 * ([future], [CashForecast.path]) — with the shift days under it on the same
 * axis, the next seven days spelled out and the allowance per day.
 *
 * [perDay] is what can go out each day until the next planned income (or the
 * forecast's end without one) once the payments due before it are set aside.
 * Spending it all lands at zero on the day before [perDayUntil]: income that
 * arrives on the 9th cannot pay for the 5th, so it is not counted in.
 */
@Immutable
data class Pulse(
    val from: LocalDate,
    val today: LocalDate,
    val end: LocalDate,
    val past: List<CapitalHistory.Point>,
    val future: List<ForecastDay>,
    val nextIncome: CashEvent?,
    val perDay: Double,
    /** The first day not covered by [perDay]: the next income's date, or the day after [end]. */
    val perDayUntil: LocalDate,
    val endBalance: Double,
    val shortfallDate: LocalDate?,
    val week: List<PulseWeekDay>,
    val marks: Map<LocalDate, ShiftMark>,
    /** Usual spending per day, or null with under two weeks of history: what the card says it counts. */
    val habitPerDay: Double? = null,
    /** Planned payments from today to [end]. */
    val payments: Int = 0,
    /** An expected income near or past its date: the card asks whether it came. */
    val due: DueIncome? = null,
    /** False without any recurring income: the card asks for the next payday. */
    val incomePlanned: Boolean = true,
    /** The last week's spending per day ([SpendingHabit.recentPerDay]). */
    val recentPerDay: Double? = null,
    /** The saving pace the line uses until [paceUntil] ([CashForecast.pace]). */
    val pace: Double? = null,
    val paceUntil: LocalDate? = null,
    /** [CashForecast.lastIncomeDate]. */
    val lastIncomeDate: LocalDate? = null,
) {
    val daysToIncome: Int? get() = nextIncome?.let { ChronoUnit.DAYS.between(today, it.date).toInt() }

    /**
     * The usual spending runs out before [perDayUntil]: then [perDay] is the
     * pace that avoids it, and the card says so instead of «можна» next to a
     * «мінус» warning (owner, 2026-12-05: the two read as a contradiction).
     */
    val shortBeforeIncome: Boolean get() = shortfallDate != null && shortfallDate.isBefore(perDayUntil)

    /**
     * One line on the week's pace (owner, 2026-12-18: «ти розігнався, пора
     * економити» — and the other way, a forecast that sees the saving).
     * [PaceHint.FAST]: the last week ran over [perDay] by more than a margin,
     * so at that pace the money ends before [perDayUntil] — true by how
     * [perDay] is built. Not in the week after a big income ([lastIncomeDate]
     * inside the week): that week is the payday shopping, and the backtest
     * showed it says nothing about the days after. [PaceHint.SAVING]: the line
     * counts the lower pace ([pace]).
     */
    val paceHint: PaceHint? get() {
        val recent = recentPerDay ?: return null
        val afterPayday = lastIncomeDate != null && !lastIncomeDate.isBefore(today.minusDays(SpendingHabit.RECENT_DAYS))
        return when {
            !afterPayday && recent > perDay * FAST_MARGIN && recent - perDay >= FAST_MIN_UAH -> PaceHint.FAST
            pace != null -> PaceHint.SAVING
            else -> null
        }
    }

    /**
     * Whether the shift band under the line tells anything: not when every
     * day from [from] to [end] carries the same shift (a daily schedule draws
     * one solid stripe), nor without shifts at all.
     */
    val showShiftBand: Boolean get() {
        val inRange = marks.filterKeys { !it.isBefore(from) && !it.isAfter(end) }
        if (inRange.isEmpty()) return false
        val days = ChronoUnit.DAYS.between(from, end).toInt() + 1
        return inRange.size < days || inRange.values.map { it.code }.distinct().size > 1
    }

    companion object {
        /** The week's pace must beat the allowance by this share and [FAST_MIN_UAH] to say «розігнався». */
        const val FAST_MARGIN = 1.15
        const val FAST_MIN_UAH = 50.0
        const val WEEK_DAYS = 7L
        /** How far back the line starts: a week, or the month's first day if later. */
        const val PAST_DAYS = 7L

        /** The line's first day: a week ago, but never before this financial month. */
        fun lineStart(today: LocalDate, monthStart: LocalDate): LocalDate = maxOf(monthStart, today.minusDays(PAST_DAYS))

        fun build(
            forecast: CashForecast,
            past: List<CapitalHistory.Point>,
            marks: Map<LocalDate, ShiftMark>,
            today: LocalDate,
            from: LocalDate,
            due: DueIncome? = null,
            incomePlanned: Boolean = true,
        ): Pulse {
            val (perDay, until) = allowance(forecast.startBalance, forecast.events, today, forecast.end)
            val incomeDays = forecast.events.filter { it.amountUah > 0 }.map { it.date }.toSet()
            val paymentDays = forecast.events.filter { it.amountUah < 0 }.map { it.date }.toSet()
            val week = (0 until WEEK_DAYS).map { i ->
                val d = today.plusDays(i)
                PulseWeekDay(d, marks[d], income = d in incomeDays, payment = d in paymentDays)
            }
            return Pulse(
                from = from,
                today = today,
                end = forecast.end,
                past = past.filter { !it.date.isBefore(from) && !it.date.isAfter(today) },
                future = forecast.path,
                // An expected income due today counts: «Виплата сьогодні», not next month's.
                nextIncome = forecast.events.firstOrNull { it.amountUah > 0 && !it.date.isBefore(today) },
                perDay = perDay,
                perDayUntil = until,
                endBalance = forecast.endBalance,
                shortfallDate = forecast.shortfallDate,
                week = week,
                marks = marks,
                habitPerDay = forecast.habit?.perDay,
                payments = forecast.events.count { it.amountUah < 0 },
                due = due,
                incomePlanned = incomePlanned,
                recentPerDay = forecast.habit?.recentPerDay,
                pace = forecast.pace,
                paceUntil = forecast.paceUntil,
                lastIncomeDate = forecast.lastIncomeDate,
            )
        }

        /**
         * Per day until the next income after [today] (exclusive), or to [end]
         * inclusive without one: the balance less the payments due before
         * then, split over those days, never below zero. Returns the amount and
         * the first day it no longer covers.
         */
        fun allowance(balance: Double, events: List<CashEvent>, today: LocalDate, end: LocalDate): Pair<Double, LocalDate> {
            val until = events.firstOrNull { it.amountUah > 0 && it.date.isAfter(today) }?.date ?: end.plusDays(1)
            val days = ChronoUnit.DAYS.between(today, until).coerceAtLeast(1)
            val due = events.filter { it.amountUah < 0 && !it.date.isBefore(today) && it.date.isBefore(until) }.sumOf { -it.amountUah }
            // A payday today, not recorded yet, is money of today: the figure
            // is the same before and after the user records it.
            val arriving = events.filter { it.amountUah > 0 && it.date == today }.sumOf { it.amountUah }
            return ((balance + arriving - due) / days).coerceAtLeast(0.0) to until
        }

        /**
         * Each day from [from] to [to] with a shift: a paid shift placed in the
         * calendar is worked (today and before) or planned (after); a leave
         * day (an off type with a yearly allowance) is leave; an empty day from
         * today on that the autofill schedule covers is a schedule day — the
         * same reading as EarningsForecast, so the card and Shifts agree.
         */
        fun shiftMarks(
            from: LocalDate,
            to: LocalDate,
            today: LocalDate,
            shiftsByDate: Map<String, List<String>>,
            types: List<ShiftType>,
            schedule: AutoFillSchedule,
        ): Map<LocalDate, ShiftMark> {
            val byId = types.associateBy { it.id }
            val scheduleType = byId[schedule.typeId]?.takeIf { schedule.enabled && !it.isOff }
            val out = LinkedHashMap<LocalDate, ShiftMark>()
            var d = from
            while (!d.isAfter(to)) {
                val placed = shiftsByDate[d.toString()].orEmpty().mapNotNull { byId[it] }
                val work = placed.firstOrNull { !it.isOff }
                val leave = placed.firstOrNull { it.isOff && it.yearDays > 0 }
                when {
                    work != null -> out[d] = ShiftMark(work.displayCode, work.name, work.colorHex, if (d.isAfter(today)) ShiftMarkKind.PLANNED else ShiftMarkKind.WORKED)
                    leave != null -> out[d] = ShiftMark(leave.displayCode, leave.name, leave.colorHex, ShiftMarkKind.LEAVE)
                    placed.isEmpty() && !d.isBefore(today) && scheduleType != null && schedule.coversDay(d) ->
                        out[d] = ShiftMark(scheduleType.displayCode, scheduleType.name, scheduleType.colorHex, ShiftMarkKind.SCHEDULE)
                }
                d = d.plusDays(1)
            }
            return out
        }
    }
}
