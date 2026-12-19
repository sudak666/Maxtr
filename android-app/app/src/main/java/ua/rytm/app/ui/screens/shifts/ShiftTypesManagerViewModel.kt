package ua.rytm.app.ui.screens.shifts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import ua.rytm.app.data.ShiftsRepository
import ua.rytm.app.ui.screens.finance.PALETTE
import java.util.UUID
import androidx.annotation.StringRes
import ua.rytm.app.R

// Mirrors js/settings-managers.js's openShiftTypesManager()/renderShiftTypesList()/
// updateShiftType()/addShiftType()/deleteShiftType() — collapsed-summary-row-with-
// pencil-toggle-to-expand, same shape as CLAUDE.md's "Compact manager row" convention.
class ShiftTypesManagerViewModel(
    private val repository: ShiftsRepository,
    private val uid: String,
    private val profileId: String,
    private val settingsStore: ua.rytm.app.data.local.SettingsStore? = null,
) : ViewModel() {

    companion object {
        fun factory(repository: ShiftsRepository, uid: String, profileId: String, settingsStore: ua.rytm.app.data.local.SettingsStore? = null) = viewModelFactory {
            initializer { ShiftTypesManagerViewModel(repository, uid, profileId, settingsStore) }
        }
    }

    /** typeId -> minute of day; this phone only (see SettingsStore.shiftAlarms). */
    var alarms by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    val alarmsAvailable: Boolean get() = settingsStore != null

    fun setAlarm(typeId: String, minuteOfDay: Int?) {
        val store = settingsStore ?: return
        persist { store.setShiftAlarm(uid, profileId, typeId, minuteOfDay) }
    }

    var shiftTypes by mutableStateOf<List<ShiftType>>(emptyList())
        private set

    var expandedId by mutableStateOf<String?>(null)
        private set

    var pendingDeleteId by mutableStateOf<String?>(null)
        private set
    @get:StringRes
    var errorMessageRes by mutableStateOf<Int?>(null)
        private set
    private fun persist(block: suspend () -> Unit) = viewModelScope.launch {
        runCatching { block() }.onFailure { errorMessageRes = R.string.common_save_failed }
    }

    init {
        repository.shiftTypes.onEach { shiftTypes = it }.launchIn(viewModelScope)
        settingsStore?.shiftAlarms(uid, profileId)?.onEach { alarms = it }?.launchIn(viewModelScope)
    }

    fun toggleEdit(id: String) {
        expandedId = if (expandedId == id) null else id
    }

    /** Saved only from the filled-in form, not as a silent "Нова зміна" with no pay. */
    fun addShiftType(name: String, amount: Double, hours: Double, isOff: Boolean) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val color = PALETTE[shiftTypes.size % PALETTE.size]
        persist {
            repository.addShiftType(uid, profileId,
                ShiftType(id = UUID.randomUUID().toString(), name = clean, short = clean.take(4), code = "", colorHex = color, amount = if (isOff) 0.0 else amount, hours = if (isOff) 0.0 else hours, isOff = isOff)
            )
        }
    }

    fun updateName(type: ShiftType, name: String) {
        val clean = name.trim().ifBlank { type.name }
        persist { repository.updateShiftType(uid, profileId, type.copy(name = clean, short = clean.take(4))) }
    }

    /** Up to two characters for the calendar token; blank = the name's first letter. */
    fun updateCode(type: ShiftType, code: String) {
        val clean = code.filterNot(Char::isWhitespace).take(2).uppercase()
        if (clean == type.code) return
        persist { repository.updateShiftType(uid, profileId, type.copy(code = clean)) }
    }

    fun updateColor(type: ShiftType, colorHex: Long) {
        if (colorHex == type.colorHex) return
        persist { repository.updateShiftType(uid, profileId, type.copy(colorHex = colorHex)) }
    }

    fun updateAmount(type: ShiftType, amount: Double) {
        persist { repository.updateShiftType(uid, profileId, type.copy(amount = amount)) }
    }

    fun updateHours(type: ShiftType, hours: Double) {
        persist { repository.updateShiftType(uid, profileId, type.copy(hours = hours)) }
    }

    fun updateYearDays(type: ShiftType, days: Int) {
        persist { repository.updateShiftType(uid, profileId, type.copy(yearDays = days.coerceIn(0, 366))) }
    }

    fun updateIsOff(type: ShiftType, isOff: Boolean) {
        persist { repository.updateShiftType(uid, profileId, type.copy(isOff = isOff)) }
    }

    fun requestDelete(id: String) {
        pendingDeleteId = id
    }

    fun confirmDelete() {
        val id = pendingDeleteId ?: return
        persist { repository.deleteShiftType(uid, profileId, id) }
        if (id in alarms) setAlarm(id, null)
        pendingDeleteId = null
        if (expandedId == id) expandedId = null
    }

    fun cancelDelete() {
        pendingDeleteId = null
    }
}
