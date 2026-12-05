package ua.rytm.app.ui.screens.shifts

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil

/**
 * Earnings forecast for one calendar month from the shift calendar.
 *
 * - [earned]: shifts on days up to and including today.
 * - [planned]: shifts already placed on days after today.
 * - [fromSchedule]: days from today on with nothing placed yet that the
 *   autofill schedule will fill (same on/off cycle as processAutoFillShifts).
 */
data class MonthForecast(
    val month: YearMonth,
    val earned: Double,
    val planned: Double,
    val fromSchedule: Double,
    val plannedShifts: Int,
    val scheduleShifts: Int,
    /** Hours of every shift counted above (worked, placed and from the schedule). */
    val hours: Double = 0.0,
) {
    val total: Double get() = earned + planned + fromSchedule
}

/** How far a forecast is from the salary goal. */
sealed interface GoalOutlook {
    data object Reached : GoalOutlook
    /**
     * Reached only by working past the month's norm: at the norm's hours the
     * month would earn less than the goal. Not green — the goal leans on
     * [overHours] of overtime.
     */
    data class ReachedWithOvertime(val overHours: Double) : GoalOutlook
    /** [shiftsNeeded] is null when there's no paid shift type to estimate with. */
    data class Short(val missing: Double, val shiftsNeeded: Int?) : GoalOutlook
}

object EarningsForecast {
    fun forMonth(
        month: YearMonth,
        today: LocalDate,
        shiftsByDate: Map<String, List<String>>,
        types: List<ShiftType>,
        schedule: AutoFillSchedule,
    ): MonthForecast {
        val byId = types.associateBy { it.id }
        var earned = 0.0; var planned = 0.0; var fromSchedule = 0.0
        var plannedShifts = 0; var scheduleShifts = 0; var hours = 0.0
        val scheduleType = byId[schedule.typeId]?.takeIf { schedule.enabled && !it.isOff }

        var day = month.atDay(1)
        val last = month.atEndOfMonth()
        while (!day.isAfter(last)) {
            val ids = shiftsByDate[day.toString()].orEmpty()
            if (ids.isNotEmpty()) {
                val sum = ids.sumOf { byId[it]?.amount ?: 0.0 }
                hours += ids.sumOf { byId[it]?.takeIf { t -> !t.isOff }?.hours ?: 0.0 }
                if (day.isAfter(today)) {
                    planned += sum
                    plannedShifts += ids.count { byId[it]?.isOff == false }
                } else earned += sum
            } else if (!day.isBefore(today) && scheduleType != null && schedule.coversDay(day)) {
                // Today counts too: autofill only runs on load, so an app left
                // open past midnight hasn't placed today's shift yet.
                fromSchedule += scheduleType.amount
                hours += scheduleType.hours
                scheduleShifts++
            }
            day = day.plusDays(1)
        }
        return MonthForecast(month, earned, planned, fromSchedule, plannedShifts, scheduleShifts, hours)
    }

    /** Working-time norm of a 40-hour week: 8 h per weekday (no holidays under martial law). */
    fun normHours(month: YearMonth): Double =
        (1..month.lengthOfMonth()).count { month.atDay(it).dayOfWeek.value <= 5 } * 8.0

    /**
     * Pay of a typical shift for the "≈ N more shifts" hint: the autofill
     * type when set, otherwise the most used paid type in the calendar.
     */
    fun typicalShiftPay(shiftsByDate: Map<String, List<String>>, types: List<ShiftType>, schedule: AutoFillSchedule): Double? {
        val paid = types.filter { !it.isOff && it.amount > 0 }
        paid.firstOrNull { it.id == schedule.typeId }?.let { return it.amount }
        val counts = shiftsByDate.values.flatten().groupingBy { it }.eachCount()
        return paid.maxByOrNull { counts[it.id] ?: 0 }?.amount
    }

    /**
     * [hours] and [normHours] (both for the month) tell a goal met within the
     * norm from one met only through overtime: the month's pay scaled down to
     * the norm's hours (pay per hour × norm) must still reach the goal.
     */
    fun outlook(total: Double, goal: Double, typicalPay: Double?, hours: Double = 0.0, normHours: Double = 0.0): GoalOutlook {
        if (goal <= 0) return GoalOutlook.Reached
        if (total >= goal) {
            val over = hours - normHours
            return if (normHours > 0 && over > 0.5 && total * normHours / hours < goal) GoalOutlook.ReachedWithOvertime(over)
            else GoalOutlook.Reached
        }
        val missing = goal - total
        val shifts = typicalPay?.takeIf { it > 0 }?.let { ceil(missing / it).toInt() }
        return GoalOutlook.Short(missing, shifts)
    }
}

/** One leave type's use in a calendar year against its allowance. */
data class LeaveUse(val type: ShiftType, val used: Int) {
    val left: Int get() = type.yearDays - used
}

object LeaveBalance {
    /** Types with a yearly allowance and how many days of [year] carry them (placed ahead included). */
    fun forYear(year: Int, shiftsByDate: Map<String, List<String>>, types: List<ShiftType>): List<LeaveUse> {
        val tracked = types.filter { it.yearDays > 0 }
        if (tracked.isEmpty()) return emptyList()
        val prefix = "$year-"
        return tracked.map { t -> LeaveUse(t, shiftsByDate.count { (day, ids) -> day.startsWith(prefix) && t.id in ids }) }
    }
}
