package ua.rytm.app.alarm

import ua.rytm.app.ui.screens.shifts.AutoFillSchedule
import ua.rytm.app.ui.screens.shifts.ShiftType
import java.time.LocalDate
import java.time.LocalDateTime

/** The next shift alarm: when it rings and for which shift type. */
data class PlannedShiftAlarm(val at: LocalDateTime, val typeId: String, val typeName: String)

object ShiftAlarmPlanner {
    /** How far ahead to look; a gap longer than this (a holiday) just waits for the next reschedule. */
    const val HORIZON_DAYS = 62L

    /**
     * The earliest alarm after [now]: each day's placed shifts, or, on an empty
     * day from today on, the autofill schedule's type (autofill only places a
     * day once the app opens on it). [alarms] is typeId -> minute of day; days
     * off never ring.
     */
    fun next(
        now: LocalDateTime,
        shiftsByDate: Map<String, List<String>>,
        types: List<ShiftType>,
        schedule: AutoFillSchedule,
        alarms: Map<String, Int>,
    ): PlannedShiftAlarm? {
        if (alarms.isEmpty()) return null
        val byId = types.associateBy { it.id }
        val scheduleTypeId = schedule.typeId.takeIf { schedule.enabled && byId[it]?.isOff == false }
        val today = now.toLocalDate()
        var day: LocalDate = today
        val last = today.plusDays(HORIZON_DAYS)
        while (!day.isAfter(last)) {
            val placed = shiftsByDate[day.toString()].orEmpty()
            val ids = placed.ifEmpty { if (scheduleTypeId != null && schedule.coversDay(day)) listOf(scheduleTypeId) else emptyList() }
            val best = ids.mapNotNull { id ->
                val type = byId[id]?.takeIf { !it.isOff } ?: return@mapNotNull null
                val minute = alarms[id] ?: return@mapNotNull null
                val at = day.atTime(minute / 60, minute % 60)
                if (at.isAfter(now)) PlannedShiftAlarm(at, id, type.name) else null
            }.minByOrNull { it.at }
            if (best != null) return best
            day = day.plusDays(1)
        }
        return null
    }
}
