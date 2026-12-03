package ua.rytm.app.ui.screens.shifts
import androidx.compose.runtime.Immutable

@Immutable
data class ShiftType(
    val id: String,
    val name: String,
    val short: String,
    val code: String,
    val colorHex: Long,
    val amount: Double,
    val hours: Double,
    val isOff: Boolean,
    /** Leave allowance per calendar year (vacation); 0 = not tracked. */
    val yearDays: Int = 0,
) {
    /** Calendar token: the explicit code, else the name's first letter (PWA shiftCode()). */
    val displayCode: String get() = code.ifBlank { name.take(1) }.take(2).uppercase()
}

// Mirrors js/state.js's AppState.autoFillSchedule.
@Immutable
data class AutoFillSchedule(
    val enabled: Boolean = false,
    val typeId: String = "",
    val pattern: String = "every",
    val anchorDate: String = "",
) {
    /**
     * Whether the schedule's on/off cycle puts a shift on [day] (same rule as
     * processAutoFillShifts). Ignores [enabled]; callers check it and the type.
     */
    fun coversDay(day: java.time.LocalDate): Boolean {
        val anchor = runCatching { java.time.LocalDate.parse(anchorDate) }.getOrNull() ?: return false
        val cycle = SHIFT_PATTERN_CYCLES[pattern] ?: SHIFT_PATTERN_CYCLES.getValue("every")
        val period = cycle.first + cycle.second
        if (period <= 0) return false
        val diff = java.time.temporal.ChronoUnit.DAYS.between(anchor, day)
        return diff >= 0 && diff % period < cycle.first
    }
}

// Mirrors js/calendar.js's SHIFT_PATTERN_CYCLES — [onDays, offDays] per cycle,
// shared by both the quick-fill template and autofill's day-by-day check.
val SHIFT_PATTERN_CYCLES: Map<String, Pair<Int, Int>> = mapOf(
    "every" to (1 to 0),
    "alt" to (1 to 1),
    "2_2" to (2 to 2),
    "3_3" to (3 to 3),
)

