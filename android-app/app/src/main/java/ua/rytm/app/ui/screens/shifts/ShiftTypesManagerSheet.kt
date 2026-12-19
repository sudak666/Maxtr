package ua.rytm.app.ui.screens.shifts
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.RytmModalBottomSheet
import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.res.stringResource
import ua.rytm.app.R
import ua.rytm.app.ui.localizedDomainText
import androidx.lifecycle.viewmodel.compose.viewModel
import ua.rytm.app.data.ShiftsRepository
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import ua.rytm.app.ui.icons.ExpandLess
import ua.rytm.app.ui.icons.ExpandMore
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.AlarmClock
import ua.rytm.app.ui.icons.Close
import ua.rytm.app.ui.icons.Delete
import ua.rytm.app.ui.icons.Edit

// Mirrors js/settings-managers.js's shift-types-modal (openShiftTypesManager()/
// renderShiftTypesList()) — same collapsed-summary-row-with-pencil-toggle-to-expand
// shape the PWA uses for auto-rules/recurring managers. Color starts from the
// PALETTE rotation and is picked in the expanded row, like WalletsManagerSheet's swatch.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftTypesManagerSheet(
    repository: ShiftsRepository,
    uid: String,
    profileId: String,
    onDismiss: () -> Unit,
    viewModel: ShiftTypesManagerViewModel = viewModel(key = "$uid|$profileId", factory = ShiftTypesManagerViewModel.factory(repository, uid, profileId, ua.rytm.app.ui.rytmApp().settingsStore)),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        // The scroll/inset/padding container lives here, not inside
        // ShiftTypesManagerContent -- see that composable's own doc
        // comment for why (nested verticalScroll crash when embedded in
        // Quick Fill's already-scrollable sheet).
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
            ShiftTypesManagerContent(viewModel, showTitle = true)
        }
    }
}

// Extracted so Quick Fill (ShiftsScreen.kt) can swap this in as CONTENT
// inside its own single ModalBottomSheet instead of opening a second,
// independently-dismissible sheet stacked on top of it. Two stacked
// ModalBottomSheets sharing the same bottom-of-screen swipe-to-dismiss
// gesture area turned out to be unsafe regardless of which layer is a
// Dialog vs a Sheet (PR #475 fixed the Dialog-under-Sheet ghost-click
// variant of this, but the account owner reported it was STILL happening
// afterward): a swipe-down drag that crosses the top sheet's dismiss
// threshold removes that sheet from composition while the finger is still
// moving, and the still-in-progress pointer events land on whatever sheet
// is now underneath -- which, since it's also swipe-to-dismiss, keeps
// interpreting the same continued downward motion as ITS OWN dismiss drag,
// closing Quick Fill a beat after Shift Types with the reported "стрибає"
// jump. Never nesting two independently-dismissible sheets in the first
// place removes the entire bug class rather than chasing its next shape.
// `showTitle` is true for the standalone Settings/Quick-Fill-launcher
// entry point above; ShiftsScreen.kt passes false and renders its own
// back-affordance instead, since a nested "screen" inside Quick Fill's
// sheet reads better as a sub-view than a second title block.
//
// Deliberately has NO verticalScroll()/navigationBarsPadding()/imePadding()
// of its own -- a real crash, not just style: ShiftsScreen.kt embeds this
// directly inside Quick Fill's own ModalBottomSheet Column, which already
// has its own verticalScroll() for the whole sheet. Two nested
// same-axis-scrollable Columns crash Compose at runtime with "Vertically
// scrollable component was measured with an infinity maximum height
// constraints" the moment "Типи змін" is tapped and this content mounts
// (reported live: app crashes on tap). The standalone ShiftTypesManagerSheet
// wrapper above supplies its own single scrollable container instead.
@Composable
fun ShiftTypesManagerContent(viewModel: ShiftTypesManagerViewModel, showTitle: Boolean = true) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
        viewModel.errorMessageRes?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (showTitle) RytmSheetTitle(stringResource(R.string.shift_types_title), subtitle = stringResource(R.string.shift_types_body))

        if (viewModel.shiftTypes.isEmpty()) {
            Text(stringResource(R.string.shift_types_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (viewModel.shiftTypes.isNotEmpty()) ua.rytm.app.ui.components.RytmListGroup { viewModel.shiftTypes.forEachIndexed { __i, type -> if (__i > 0) ua.rytm.app.ui.components.RytmListDivider(inset = 56.dp)

            ShiftTypeRow(
                type = type,
                expanded = viewModel.expandedId == type.id,
                onToggleEdit = { viewModel.toggleEdit(type.id) },
                onNameChange = { viewModel.updateName(type, it) },
                onCodeChange = { viewModel.updateCode(type, it) },
                onColorChange = { viewModel.updateColor(type, it) },
                onAmountChange = { viewModel.updateAmount(type, it) },
                onHoursChange = { viewModel.updateHours(type, it) },
                onIsOffChange = { viewModel.updateIsOff(type, it) },
                onYearDaysChange = { viewModel.updateYearDays(type, it) },
                onDelete = { viewModel.requestDelete(type.id) },
                alarmMinute = viewModel.alarms[type.id],
                onAlarmChange = if (viewModel.alarmsAvailable) ({ viewModel.setAlarm(type.id, it) }) else null,
            )
        } }

        var createOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        ua.rytm.app.ui.components.RytmAddButton(stringResource(R.string.shift_type_add)) { createOpen = true }
        if (createOpen) {
            var name by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
            var payText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
            var hoursText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("8") }
            var isOff by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            val pay = if (payText.isBlank()) 0.0 else ua.rytm.app.ui.screens.finance.parseMoneyInput(payText)
            val hours = ua.rytm.app.ui.screens.finance.parseMoneyInput(hoursText)
            val canCreate = name.isNotBlank() && (isOff || (pay != null && hours != null && hours > 0))
            ua.rytm.app.ui.components.RytmCreateDialog(
                title = stringResource(R.string.shift_type_add),
                canCreate = canCreate,
                onCreate = { if (canCreate) { viewModel.addShiftType(name, pay ?: 0.0, hours ?: 0.0, isOff); createOpen = false } },
                onDismiss = { createOpen = false },
            ) {
                androidx.compose.material3.OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.field_name)) }, modifier = Modifier.fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth().toggleable(value = isOff, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { isOff = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.shift_day_off), modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(checked = isOff, onCheckedChange = null, colors = ua.rytm.app.ui.theme.rytmSwitchColors())
                }
                if (!isOff) {
                    androidx.compose.material3.OutlinedTextField(payText, { payText = it }, singleLine = true, isError = pay == null, label = { Text(stringResource(R.string.shift_pay)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    androidx.compose.material3.OutlinedTextField(hoursText, { hoursText = it }, singleLine = true, isError = hours == null, label = { Text(stringResource(R.string.shift_hours)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    // A Dialog (AlertDialog/RytmDestructiveConfirm) layered on top of a
    // ModalBottomSheet is the proven-safe nesting direction elsewhere in
    // this app (unlike sheet-on-sheet above) -- unaffected by this change,
    // works identically whether this content sits in its own sheet or is
    // embedded inside Quick Fill's.
    viewModel.pendingDeleteId?.let {
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.shift_type_delete_title),
            body = stringResource(R.string.shift_type_delete_body),
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ShiftTypeRow(
    type: ShiftType,
    expanded: Boolean,
    onToggleEdit: () -> Unit,
    onNameChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onColorChange: (Long) -> Unit,
    onAmountChange: (Double) -> Unit,
    onHoursChange: (Double) -> Unit,
    onIsOffChange: (Boolean) -> Unit,
    onYearDaysChange: (Int) -> Unit,
    onDelete: () -> Unit,
    alarmMinute: Int? = null,
    onAlarmChange: ((Int?) -> Unit)? = null,
) {
    // «Вихідний / Вихідний» repeated the name; say what the type means instead.
    val summary = if (type.isOff) stringResource(R.string.shift_type_unpaid) else stringResource(R.string.shift_type_summary, ua.rytm.app.ui.screens.finance.formatMoney(type.amount), ua.rytm.app.ui.screens.finance.formatMoney(type.hours))

    run {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        Row(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.action_edit), role = androidx.compose.ui.semantics.Role.Button, onClick = onToggleEdit), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            Box(Modifier.size(28.dp).background(Color(type.colorHex), CircleShape))
            Column(Modifier.weight(1f)) {
                Text(localizedDomainText(type.name), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (expanded) RytmIcons.ExpandLess else RytmIcons.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (expanded) {
            var nameText by remember(type.id) { mutableStateOf(type.name) }
            var amountText by remember(type.id) { mutableStateOf(ua.rytm.app.ui.screens.finance.moneyInputText(type.amount)) }
            var amountTextEdited by remember(type.id) { mutableStateOf(false) }
            var hoursText by remember(type.id) { mutableStateOf(ua.rytm.app.ui.screens.finance.moneyInputText(type.hours)) }
            var hoursTextEdited by remember(type.id) { mutableStateOf(false) }

            // The calendar token. Blank falls back to the name's first letter,
            // so «Денна зміна» and «Денна (підвищена)» both read «Д» until one
            // gets its own code (UI audit 2026-12-06).
            var codeText by remember(type.id) { mutableStateOf(type.code) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = nameText.isBlank(),
                    supportingText = if (nameText.isBlank()) ({ Text(stringResource(R.string.validation_name_required)) }) else null,
                    label = { Text(stringResource(R.string.field_name)) },
                )
                OutlinedTextField(
                    value = codeText,
                    onValueChange = { codeText = it.filterNot(Char::isWhitespace).take(2).uppercase() },
                    modifier = Modifier.width(88.dp),
                    singleLine = true,
                    placeholder = { Text(nameText.trim().take(1).uppercase()) },
                    label = { Text(stringResource(R.string.shift_code)) },
                )
            }
            androidx.compose.runtime.LaunchedEffect(nameText) {
                kotlinx.coroutines.delay(400)
                if (nameText != type.name) onNameChange(nameText)
            }
            androidx.compose.runtime.LaunchedEffect(codeText) {
                kotlinx.coroutines.delay(400)
                if (codeText != type.code) onCodeChange(codeText)
            }

            // The calendar token's color (owner, 2026-12-19: the default pink was unwanted).
            Text(stringResource(R.string.shift_type_color), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs), verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                ua.rytm.app.ui.screens.finance.PALETTE.forEach { color ->
                    val selected = color == type.colorHex
                    Box(
                        Modifier
                            .size(RytmDimens.TouchTarget)
                            .clip(CircleShape)
                            .clickable(role = Role.RadioButton) { if (!selected) onColorChange(color) }
                            .semantics { this.selected = selected },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(28.dp).background(Color(color), CircleShape).then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier))
                    }
                }
            }

            // Same Switch as the create form; a day off has no pay or hours to edit.
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = type.isOff, role = Role.Switch, onValueChange = onIsOffChange)
                    .heightIn(min = RytmDimens.TouchTarget),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.shift_day_off_unpaid), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = type.isOff, onCheckedChange = null, colors = ua.rytm.app.ui.theme.rytmSwitchColors())
            }

            if (!type.isOff) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        amountTextEdited = true
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = amountText.isNotBlank() && ua.rytm.app.ui.screens.finance.parseMoneyEdit(amountText)?.let { it >= 0 } != true,
                    supportingText = if (amountText.isNotBlank() && ua.rytm.app.ui.screens.finance.parseMoneyEdit(amountText)?.let { it >= 0 } != true) ({ Text(stringResource(R.string.validation_invalid_amount)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.shift_pay)) },
                )
                androidx.compose.runtime.LaunchedEffect(amountText, amountTextEdited) {
                    if (!amountTextEdited) return@LaunchedEffect
                    kotlinx.coroutines.delay(400)
                    val parsed = ua.rytm.app.ui.screens.finance.parseMoneyEdit(amountText) ?: return@LaunchedEffect
                    if (parsed >= 0 && parsed != type.amount) onAmountChange(parsed)
                }

                OutlinedTextField(
                    value = hoursText,
                    onValueChange = {
                        hoursText = it
                        hoursTextEdited = true
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    isError = hoursText.isNotBlank() && ua.rytm.app.ui.screens.finance.parseMoneyEdit(hoursText)?.let { it >= 0 } != true,
                    supportingText = if (hoursText.isNotBlank() && ua.rytm.app.ui.screens.finance.parseMoneyEdit(hoursText)?.let { it >= 0 } != true) ({ Text(stringResource(R.string.validation_invalid_amount)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.shift_hours)) },
                )
                androidx.compose.runtime.LaunchedEffect(hoursText, hoursTextEdited) {
                    if (!hoursTextEdited) return@LaunchedEffect
                    kotlinx.coroutines.delay(400)
                    val parsed = ua.rytm.app.ui.screens.finance.parseMoneyEdit(hoursText) ?: return@LaunchedEffect
                    if (parsed >= 0 && parsed != type.hours) onHoursChange(parsed)
                }
            }

            // A vacation type with its yearly allowance: the Shifts screen then counts what is left.
            var yearDaysText by remember(type.id) { mutableStateOf(if (type.yearDays > 0) type.yearDays.toString() else "") }
            val yearDays = if (yearDaysText.isBlank()) 0 else yearDaysText.trim().toIntOrNull()?.takeIf { it in 0..366 }
            OutlinedTextField(
                value = yearDaysText,
                onValueChange = { yearDaysText = it.filter(Char::isDigit).take(3) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = yearDays == null,
                label = { Text(stringResource(R.string.shift_type_year_days)) },
                supportingText = { Text(stringResource(R.string.shift_type_year_days_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            androidx.compose.runtime.LaunchedEffect(yearDaysText) {
                kotlinx.coroutines.delay(400)
                if (yearDays != null && yearDays != type.yearDays) onYearDaysChange(yearDays)
            }

            if (!type.isOff && onAlarmChange != null) ShiftAlarmRow(alarmMinute, onAlarmChange)

            ua.rytm.app.ui.components.RytmCardDeleteButton(onClick = onDelete)
        }
    }
    }
}

private fun formatMinuteOfDay(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

/**
 * «Будильник» for one shift type: rings on days with this shift, on this phone
 * only. Says plainly when exact alarms or notifications are off, since then it
 * would not ring.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShiftAlarmRow(minute: Int?, onChange: (Int?) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var pickerOpen by remember { mutableStateOf(false) }
    var canExact by remember { mutableStateOf(ua.rytm.app.alarm.ShiftAlarms.canScheduleExact(context)) }
    var notifOk by remember { mutableStateOf(ua.rytm.app.alarm.ShiftAlarms.notificationsAllowed(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        canExact = ua.rytm.app.alarm.ShiftAlarms.canScheduleExact(context)
        notifOk = ua.rytm.app.alarm.ShiftAlarms.notificationsAllowed(context)
        onPauseOrDispose { }
    }
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        notifOk = ua.rytm.app.alarm.ShiftAlarms.notificationsAllowed(context)
        if (!notifOk) runCatching {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = { pickerOpen = true })
            .heightIn(min = RytmDimens.TouchTarget),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RytmSpacing.md),
    ) {
        Icon(RytmIcons.AlarmClock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.shift_alarm_label), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.shift_alarm_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            minute?.let(::formatMinuteOfDay) ?: stringResource(R.string.shift_alarm_off),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (minute != null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (minute != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (minute != null && (!canExact || !notifOk)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            Text(
                stringResource(if (!canExact) R.string.shift_alarm_needs_exact else R.string.shift_alarm_needs_notifications),
                style = MaterialTheme.typography.bodySmall,
                color = ua.rytm.app.ui.theme.RytmSemantic.warning,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = {
                if (!canExact && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    runCatching {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName)))
                    }
                } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                } else runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }) { Text(stringResource(R.string.shift_alarm_allow)) }
        }
    }

    if (pickerOpen) {
        val state = androidx.compose.material3.rememberTimePickerState(
            initialHour = (minute ?: 6 * 60) / 60,
            initialMinute = (minute ?: 6 * 60) % 60,
            is24Hour = true,
        )
        // Own layout rather than AlertDialog: «Вимкнути» sits apart on the left,
        // away from «Скасувати / Готово», so a quick tap does not turn the alarm off.
        androidx.compose.material3.BasicAlertDialog(onDismissRequest = { pickerOpen = false }) {
            androidx.compose.material3.Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(top = RytmSpacing.xl, start = RytmSpacing.xl, end = RytmSpacing.md, bottom = RytmSpacing.md)) {
                    Text(stringResource(R.string.shift_alarm_label), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = RytmSpacing.lg))
                    // The theme pins surfaceContainerHighest to the dialog's own tone, so the
                    // stock dial and the unselected minutes box vanished into it (owner, 2026-12-03).
                    androidx.compose.material3.TimePicker(
                        state = state,
                        colors = androidx.compose.material3.TimePickerDefaults.colors(
                            clockDialColor = MaterialTheme.colorScheme.surfaceContainer,
                            timeSelectorContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(end = RytmSpacing.sm))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (minute != null) androidx.compose.material3.TextButton(onClick = { onChange(null); pickerOpen = false }) {
                            Text(stringResource(R.string.shift_alarm_turn_off), color = MaterialTheme.colorScheme.error)
                        }
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = { pickerOpen = false }) { Text(stringResource(R.string.action_cancel)) }
                        androidx.compose.material3.TextButton(onClick = {
                            onChange(state.hour * 60 + state.minute)
                            pickerOpen = false
                            // Ask right away: an alarm that cannot ring is worse than none.
                            if (!notifOk && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }) { Text(stringResource(R.string.action_done)) }
                    }
                }
            }
        }
    }
}
