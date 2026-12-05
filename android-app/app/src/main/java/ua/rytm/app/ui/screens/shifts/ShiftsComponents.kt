package ua.rytm.app.ui.screens.shifts
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.rememberRytmHaptics
import ua.rytm.app.ui.components.fadingEdges
import ua.rytm.app.ui.icons.Payments
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import ua.rytm.app.ui.icons.TipsAndUpdates
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ua.rytm.app.ui.ReducedMotionVisibility
import ua.rytm.app.ui.motionProgress
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.auth.FirebaseAuth
import ua.rytm.app.data.DEFAULT_PROFILE_ID
import ua.rytm.app.RytmApplication
import ua.rytm.app.R
import androidx.compose.ui.semantics.contentDescription
import ua.rytm.app.ui.theme.RytmSemantic
import ua.rytm.app.ui.theme.onColorFor
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.LocalCanEditProfile
import ua.rytm.app.ui.LocalSnackbarHost
import ua.rytm.app.ui.components.RytmDestructiveConfirm
import ua.rytm.app.ui.components.formatLongDate
import ua.rytm.app.ui.components.RytmStatChip
import ua.rytm.app.ui.components.RytmStatChipRow
import ua.rytm.app.ui.components.RytmEmptyState
import ua.rytm.app.ui.maskedAmount
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.components.DatePickerField
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.RealtimeStateBanner
import ua.rytm.app.ui.ScreenLoadErrorState
import ua.rytm.app.ui.ScreenLoadingState
import ua.rytm.app.ui.screens.finance.formatMoney
import java.time.YearMonth
import java.time.format.TextStyle
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.ArrowBack
import ua.rytm.app.ui.icons.BeachAccess
import ua.rytm.app.ui.icons.Bolt
import ua.rytm.app.ui.icons.CalendarExport
import ua.rytm.app.ui.icons.ChevronLeft
import ua.rytm.app.ui.icons.ChevronRight
import ua.rytm.app.ui.icons.EventAvailable
import ua.rytm.app.ui.icons.Schedule
import ua.rytm.app.ui.icons.Style
import ua.rytm.app.ui.icons.TrendingUp
import ua.rytm.app.ui.theme.tabularNums
import kotlinx.coroutines.launch

// Building blocks of ShiftsScreen, split out so the screen file holds only the screen itself.

// Matches the PWA's .hero-metric: a subtle bg1->bg2 diagonal gradient plus a
// soft brand-purple glow shadow, and a green-gradient progress fill
// (.salary-bar-fill) rather than the theme's purple — same treatment
// FinanceScreen's HeroBalanceCard got in step 38.
@Composable
internal fun HeroMetric(earned: Double, ahead: Double, goal: Double, canEdit: Boolean, stats: ShiftsViewModel.MonthStats, onEditGoal: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // Borderless tonal surface, same level as the Finance/Debt heroes
            // (P5 #6): grey-on-grey with a hairline read as muddy in light.
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, shape),
    ) {
        // The goal line is a 48dp touch target; the bottom padding is
        // trimmed by the same amount it adds, so the card doesn't end in an
        // empty band (audit 2026-11-18).
        Column(Modifier.padding(start = RytmSpacing.xl, end = RytmSpacing.xl, top = RytmSpacing.xl, bottom = if (canEdit) RytmSpacing.xs else RytmSpacing.xl)) {
            // The big number is only what is already worked (audit A-04: it
            // used to add the shifts still ahead, while the forecast card on
            // the same screen called a smaller sum «зароблено»). A month with
            // nothing worked yet but shifts ahead (a future month) shows those
            // as planned instead.
            val onlyAhead = earned <= 0.0 && ahead > 0.0
            Text(stringResource(if (onlyAhead) R.string.shifts_planned_month else R.string.shifts_earned_month), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(ua.rytm.app.ui.screens.finance.heroAmountText(maskedAmount(stringResource(R.string.money_uah, formatMoney(if (onlyAhead) ahead else earned)))), style = MaterialTheme.typography.displayMedium.tabularNums(), fontWeight = FontWeight.Black)
            if (!onlyAhead && ahead > 0.0) {
                Text(stringResource(R.string.shifts_hero_ahead, maskedAmount(formatMoney(ahead))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Hours, shifts and days off used to be three separate chips below
            // the calendar; one line here keeps them next to the money.
            Text(
                stringResource(
                    R.string.shifts_hero_stats,
                    stats.hours.toInt().toString(),
                    pluralStringResource(R.plurals.shifts_count_plural, stats.shiftsCount, stats.shiftsCount),
                    pluralStringResource(R.plurals.shifts_off_plural, stats.offCount, stats.offCount),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = RytmSpacing.xs),
            )
            val goalSafe = goal.coerceAtLeast(1.0)
            // Bar is clamped to full width; the label shows the real share so
            // overachieving (e.g. 163%) isn't hidden behind a flat "100%".
            val rawPct = (earned / goalSafe).coerceAtLeast(0.0)
            val pct = rawPct.coerceAtMost(1.0)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = RytmSpacing.md)
                    // 6% onSurface left the unfilled part of the bar at ~1.1:1
                    // (WCAG 1.4.11 wants 3:1 for meaningful non-text content).
                    .height(6.dp)
                    .clip(RoundedCornerShape(RytmRadii.Pill))
                    .background(MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(pct.toFloat())
                        .fillMaxSize()
                        .clip(RoundedCornerShape(RytmRadii.Pill))
                        .background(ua.rytm.app.ui.theme.GreenDark),
                )
            }
            // The goal text itself opens the editor; a pencil beside it was removed at the owner's request.
            val editGoalLabel = stringResource(R.string.shifts_goal_edit_title)
            Text(
                stringResource(R.string.shifts_goal_progress, (rawPct * 100).toInt(), maskedAmount(formatMoney(goal))),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .then(
                        if (canEdit) Modifier
                            .clip(RoundedCornerShape(RytmRadii.Control))
                            .clickable(
                                onClickLabel = editGoalLabel,
                                role = androidx.compose.ui.semantics.Role.Button,
                                onClick = onEditGoal,
                            )
                            .heightIn(min = RytmDimens.TouchTarget)
                            .wrapContentHeight(Alignment.CenterVertically)
                        else Modifier.padding(top = RytmSpacing.xs),
                    ),
            )
        }
    }
}


@Composable
internal fun ShiftSelectionRow(type: ShiftType, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RytmRadii.Control))
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics(mergeDescendants = true) {}
            .heightIn(min = RytmDimens.TouchTarget)
            .padding(horizontal = RytmSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val accent = Color(type.colorHex)
        ua.rytm.app.ui.components.RoundCheckbox(checked = checked, accent = accent, modifier = Modifier.padding(end = RytmSpacing.md))
        Text(localizedDomainText(type.name), modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun localizedPatternOptions(): List<Pair<String, String>> = listOf(
    "every" to stringResource(R.string.shift_pattern_daily),
    "alt" to stringResource(R.string.shift_pattern_alternate),
    "2_2" to stringResource(R.string.shift_pattern_2_2),
    "3_3" to stringResource(R.string.shift_pattern_3_3),
)

// Matches the PWA's .chart-section card + .chart-bars single-series bar
// chart (js/calendar.js's renderIncomeChart()) — current month solid purple,
// the other 5 faded purple, mirroring var(--purple)/rgba(139,92,246,.35).
// Earnings forecast for the real current month (+ next month): what's
// earned, what's already on the calendar ahead, and what the autofill
// schedule will add — against the salary goal.
@Composable
internal fun ForecastCard(current: MonthForecast, next: MonthForecast, goal: Double, typicalPay: Double?) {
    val locale = LocalConfiguration.current.locales[0]
    fun monthName(f: MonthForecast) = f.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
        .replaceFirstChar { it.titlecase(locale) }
    Card(shape = RoundedCornerShape(RytmRadii.AuthCard)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RytmIcons.TrendingUp, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Text(
                    stringResource(R.string.forecast_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 7.dp),
                )
            }
            if (current.total <= 0.0 && next.total <= 0.0) {
                Text(stringResource(R.string.forecast_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            Row(verticalAlignment = Alignment.Bottom) {
                ua.rytm.app.ui.components.FitText(monthName(current), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(end = RytmSpacing.sm))
                Text(
                    maskedAmount(stringResource(R.string.forecast_month_total, formatMoney(current.total))),
                    style = MaterialTheme.typography.headlineSmall.tabularNums(),
                    fontWeight = FontWeight.Black,
                )
            }
            val parts = buildList {
                if (current.earned > 0) add(stringResource(R.string.forecast_earned, formatMoney(current.earned)))
                if (current.planned > 0) add(stringResource(R.string.forecast_planned, formatMoney(current.planned)))
                if (current.fromSchedule > 0) add(stringResource(R.string.forecast_schedule, formatMoney(current.fromSchedule)))
            }
            if (parts.isNotEmpty()) {
                Text(maskedAmount(parts.joinToString(" · ")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Hours against a 40-hour week: overtime is what shift workers argue about.
            if (current.hours > 0) {
                val norm = EarningsForecast.normHours(current.month)
                val over = current.hours - norm
                Text(
                    if (over > 0.5) stringResource(R.string.forecast_hours_over, formatMoney(current.hours), formatMoney(norm), formatMoney(over))
                    else stringResource(R.string.forecast_hours, formatMoney(current.hours), formatMoney(norm)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (goal > 0) {
                val (text, color) = when (val o = EarningsForecast.outlook(current.total, goal, typicalPay, current.hours, EarningsForecast.normHours(current.month))) {
                    GoalOutlook.Reached -> stringResource(R.string.forecast_goal_reached, formatMoney(goal)) to ua.rytm.app.ui.theme.RytmSemantic.income
                    is GoalOutlook.ReachedWithOvertime -> stringResource(R.string.forecast_goal_reached_overtime, formatMoney(goal), formatMoney(o.overHours)) to ua.rytm.app.ui.theme.RytmSemantic.warning
                    is GoalOutlook.Short -> (o.shiftsNeeded?.let { pluralStringResource(R.plurals.forecast_goal_shifts, it, formatMoney(o.missing), it) }
                        ?: stringResource(R.string.forecast_goal_short, formatMoney(o.missing))) to MaterialTheme.colorScheme.onSurface
                }
                Text(maskedAmount(text), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color)
            }
            if (next.total > 0) {
                Text(
                    stringResource(R.string.forecast_next_month, monthName(next), maskedAmount(formatMoney(next.total))),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun IncomeChartSection(months: List<ShiftsViewModel.MonthEarning>) {
    val locale = LocalConfiguration.current.locales[0]
    val progress = motionProgress(months, 500)
    Card(shape = RoundedCornerShape(RytmRadii.AuthCard)) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 14.dp)) {
                Icon(RytmIcons.TrendingUp, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Text(
                    stringResource(R.string.shifts_income_chart),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 7.dp),
                )
            }
            val maxVal = (months.maxOfOrNull { it.earned } ?: 0.0).coerceAtLeast(1.0)
            val curYm = YearMonth.now()
            val purple = MaterialTheme.colorScheme.primary
            // Heights alone gave no sums (outside review, 2026-11-27): the
            // chosen month's sum sits above the bars, the current one first;
            // a tap on another bar shows its own.
            var selected by remember(months) { mutableStateOf(months.indexOfFirst { it.yearMonth == curYm }.takeIf { it >= 0 } ?: months.lastIndex) }
            months.getOrNull(selected)?.let { m ->
                Text(
                    m.yearMonth.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) } + " · " +
                        maskedAmount(stringResource(R.string.money_uah, formatMoney(m.earned))),
                    style = MaterialTheme.typography.titleSmall.tabularNums(),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = RytmSpacing.sm).clearAndSetSemantics {},
                )
            }
            // The chart was invisible to TalkBack: a bare Row of colored
            // Boxes with no semantics at all. One spoken summary carries the
            // same information the sighted reading does.
            val monthAmounts = months.map { m ->
                m.yearMonth.month.getDisplayName(TextStyle.FULL_STANDALONE, locale) + " " +
                    stringResource(R.string.money_uah, formatMoney(m.earned))
            }
            val chartSummary = stringResource(R.string.shifts_income_chart) + ": " + monthAmounts.joinToString(", ")
            Row(
                Modifier.fillMaxWidth().height(80.dp)
                    .semantics(mergeDescendants = true) { contentDescription = chartSummary }
                    .pointerInput(months) {
                        detectTapGestures { o -> if (months.isNotEmpty()) selected = (o.x / size.width * months.size).toInt().coerceIn(0, months.lastIndex) }
                    },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                months.forEachIndexed { i, m ->
                    val isCur = i == selected
                    val heightFraction = ((m.earned / maxVal).coerceIn(0.0, 1.0).toFloat().coerceAtLeast(0.02f) * progress)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(heightFraction)
                                .background(if (isCur) purple else purple.copy(alpha = 0.35f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp)),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 3.dp).clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                months.forEachIndexed { i, m ->
                    val isCur = i == selected
                    ua.rytm.app.ui.components.FitText(
                        m.yearMonth.month.getDisplayName(TextStyle.SHORT, locale).trimEnd('.'),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                        fontWeight = if (isCur) FontWeight.Black else FontWeight.Bold,
                        color = if (isCur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        minSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp),
                    )
                }
            }
        }
    }
}


// Full editor opens in a modal sheet so expanding it never pushes the calendar
// far down the screen or causes a large in-place layout jump.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickFillPanel(vm: ShiftsViewModel, onOpenShiftTypes: () -> Unit) {
    var clearMonthConfirmVisible by rememberSaveable { mutableStateOf(false) }
    // No own Card/border/elevation here — this composable's only caller is
    // the ModalBottomSheet above, which already provides one rounded
    // surface. A second nested Card with
    // its own shape+background+border+shadow read as a literal "window
    // inside a window" (reported live via screenshot: a sliver of the
    // sheet's own rounded top edge peeking above this card's rounded top
    // edge) — this Card is a leftover from before the panel was moved into
    // its own Dialog, when it used to sit inline among other cards in the
    // main scrolling list and genuinely needed its own chrome.
    var replaceMonthConfirmVisible by rememberSaveable { mutableStateOf(false) }
    // A plain sheet title (2026-12-02): the header used to be the old inline
    // card's collapsible row, and its "^" chevron closed the whole sheet —
    // read as "collapse", not "close". Swipe, scrim and Back close it, as
    // every other sheet in the app.
    Column(Modifier.fillMaxWidth()) {
        ua.rytm.app.ui.components.RytmSheetTitle(
            stringResource(R.string.shifts_quick_fill),
            subtitle = stringResource(R.string.shifts_quick_fill_hint),
            modifier = Modifier.padding(horizontal = RytmSpacing.sm),
        )
        run {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.sm, vertical = RytmSpacing.md),
                verticalArrangement = Arrangement.spacedBy(RytmSpacing.md),
            ) {
                // One template, two uses: fill the month on screen now, and/or
                // let autofill continue it day by day. The cycle's first day
                // matters only for patterns with days off.
                LabeledDropdown(
                    label = stringResource(R.string.shift_type),
                    options = vm.shiftTypes.filter { !it.isOff }.map { it.id to it.name },
                    selected = vm.templateTypeId,
                    onSelect = vm::setTemplateType,
                )
                LabeledDropdown(
                    label = stringResource(R.string.shift_pattern),
                    options = localizedPatternOptions(),
                    selected = vm.templatePattern,
                    onSelect = vm::onTemplatePatternChanged,
                )
                ReducedMotionVisibility(visible = vm.templatePattern != "every") {
                    DatePickerField(
                        value = vm.templateAnchorDate,
                        onValueChange = vm::onTemplateAnchorDateChanged,
                        label = stringResource(R.string.shifts_anchor_date),
                        modifier = Modifier.fillMaxWidth(),
                        allowEmpty = false,
                    )
                }
                val monthName = vm.visibleMonth.month.getDisplayName(TextStyle.FULL_STANDALONE, LocalConfiguration.current.locales[0])
                // Filling replaces the whole month, hand-marked days included —
                // it used to do that with no warning.
                androidx.compose.material3.Button(
                    onClick = {
                        if (vm.visibleMonthHasShifts) replaceMonthConfirmVisible = true
                        else {
                            vm.applyTemplate()
                            vm.toggleQuickFillExpanded()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(RytmRadii.Row),
                ) {
                    Text(stringResource(R.string.shifts_fill_month, monthName))
                }
                if (replaceMonthConfirmVisible) {
                    RytmDestructiveConfirm(
                        title = stringResource(R.string.shifts_fill_month, monthName),
                        body = stringResource(R.string.shifts_fill_month_confirm),
                        confirmLabel = stringResource(R.string.shifts_fill_month_replace),
                        onConfirm = {
                            replaceMonthConfirmVisible = false
                            vm.applyTemplate()
                            vm.toggleQuickFillExpanded()
                        },
                        onDismiss = { replaceMonthConfirmVisible = false },
                    )
                }

                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(RytmRadii.Control))
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = RytmSpacing.md, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = RytmSpacing.md)) {
                        Text(stringResource(R.string.shifts_autofill_future), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.shifts_autofill_body),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val autofillTitle = stringResource(R.string.shifts_autofill_future)
                    val autofillHaptics = rememberRytmHaptics()
                    Switch(modifier = Modifier.semantics { contentDescription = autofillTitle }, checked = vm.autoFillSchedule.enabled, onCheckedChange = { on -> autofillHaptics.toggle(on); vm.setAutoFillEnabled(on) }, colors = ua.rytm.app.ui.theme.rytmSwitchColors())
                }

                // FlowRow, not Row: at large font scale the two labels can
                // exceed the row's width and need to wrap.
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs),
                ) {
                    ua.rytm.app.ui.components.RytmOutlinedButton(onClick = onOpenShiftTypes, shape = RoundedCornerShape(RytmRadii.Row)) {
                        Icon(RytmIcons.Style, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.shift_types_title), modifier = Modifier.padding(start = 6.dp))
                    }
                    ua.rytm.app.ui.components.RytmTextButton(
                        onClick = { clearMonthConfirmVisible = true },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text(stringResource(R.string.shifts_clear_month))
                    }
                }
                // A mis-tap used to wipe the whole month instantly, with no
                // confirmation and no undo.
                if (clearMonthConfirmVisible) {
                    RytmDestructiveConfirm(
                        title = stringResource(R.string.shifts_clear_month),
                        body = stringResource(R.string.shifts_clear_month_confirm),
                        onConfirm = {
                            clearMonthConfirmVisible = false
                            vm.clearCurrentMonth()
                        },
                        onDismiss = { clearMonthConfirmVisible = false },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LabeledDropdown(label: String, options: List<Pair<String, String>>, selected: String?, onSelect: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selectedLabel = localizedDomainText(options.firstOrNull { it.first == selected }?.second.orEmpty())
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
            OutlinedTextField(
                value = selectedLabel,
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (id, name) ->
                    DropdownMenuItem(text = { Text(localizedDomainText(name)) }, onClick = { onSelect(id); expanded = false })
                }
            }
        }
    }
}

// A compact row: the calendar is the main action here, and the full empty
// state pushed it almost under the bottom bar on a new account.
@Composable
internal fun CalendarEmptyBanner(onQuickFill: () -> Unit) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(RytmRadii.Input),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = RytmSpacing.lg, end = RytmSpacing.xs, top = RytmSpacing.sm, bottom = RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Icon(RytmIcons.Bolt, contentDescription = null, tint = ua.rytm.app.ui.theme.RytmSemantic.link, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(horizontal = RytmSpacing.md)) {
                // No second line: "tap a day" repeated the brush tip right above.
                Text(stringResource(R.string.shifts_empty_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            ua.rytm.app.ui.components.RytmTextButton(onClick = onQuickFill) { Text(stringResource(R.string.shifts_quick_fill_short)) }
        }
    }
}

@Composable
internal fun PayRateHintBanner(onSet: () -> Unit) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(RytmRadii.Input),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = RytmSpacing.lg, end = RytmSpacing.xs, top = RytmSpacing.sm, bottom = RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Icon(RytmIcons.Payments, contentDescription = null, tint = ua.rytm.app.ui.theme.RytmSemantic.link, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(horizontal = RytmSpacing.md)) {
                Text(stringResource(R.string.shifts_pay_hint_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.shifts_pay_hint_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ua.rytm.app.ui.components.RytmTextButton(onClick = onSet) { Text(stringResource(R.string.shifts_pay_hint_action)) }
        }
    }
}

@Composable
internal fun LegendRow(types: List<ShiftType>, brushTypeId: String?, onSelect: ((String) -> Unit)?, onQuickFill: (() -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val fadeState = androidx.compose.foundation.lazy.rememberLazyListState()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        LazyRow(state = fadeState, modifier = Modifier.weight(1f).fadingEdges(fadeState), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            items(types, key = { it.id }) { type ->
                val accent = Color(type.colorHex)
                val selected = type.id == brushTypeId
                val shape = RoundedCornerShape(RytmRadii.Pill)
                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(shape)
                        .background(if (selected) accent else accent.copy(alpha = 0.12f))
                        .border(1.dp, accent.copy(alpha = if (selected) 1f else 0.28f), shape)
                        .then(
                            if (onSelect != null) Modifier.selectable(selected = selected, role = Role.RadioButton) { onSelect(type.id) }
                            else Modifier,
                        )
                        .padding(horizontal = RytmSpacing.md, vertical = RytmSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        ua.rytm.app.ui.localizedShiftCode(type.name, type.displayCode),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Black,
                        color = if (selected) onColorFor(accent) else accent,
                    )
                    Text(
                        localizedDomainText(type.name),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) onColorFor(accent) else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        // Icon + word, not a bare bolt: the lone icon didn't say what it did
        // (owner, 2026-12-02).
        if (onQuickFill != null) {
            val shape = RoundedCornerShape(RytmRadii.Pill)
            Row(
                Modifier
                    .heightIn(min = 40.dp)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(role = Role.Button, onClick = onQuickFill)
                    .padding(horizontal = RytmSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(RytmIcons.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.shifts_quick_fill_short),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        }
        // P5 #9: the idle "pick a type above" tip permanently took two lines.
        // Show it only until the brush has been used once on this device.
        val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("rytm_ui_hints", android.content.Context.MODE_PRIVATE)
        var brushHintSeen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(prefs.getBoolean("shifts_brush_used", false)) }
        androidx.compose.runtime.LaunchedEffect(brushTypeId) {
            if (brushTypeId != null && !brushHintSeen) {
                prefs.edit().putBoolean("shifts_brush_used", true).apply()
                brushHintSeen = true
            }
        }
        if (onSelect != null && (brushTypeId != null || !brushHintSeen)) {
            Text(
                stringResource(if (brushTypeId != null) R.string.shifts_brush_active_hint else R.string.shifts_brush_hint),
                style = MaterialTheme.typography.labelSmall,
                color = if (brushTypeId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun WeekdayHeaderRow() {
    val weekdays = listOf(R.string.weekday_mon, R.string.weekday_tue, R.string.weekday_wed, R.string.weekday_thu, R.string.weekday_fri, R.string.weekday_sat, R.string.weekday_sun)
    Row(Modifier.fillMaxWidth()) {
        weekdays.forEachIndexed { i, d ->
            Text(
                stringResource(d),
                modifier = Modifier.weight(1f).padding(vertical = RytmSpacing.sm),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Black,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun MonthNav(viewModel: ShiftsViewModel) {
    // One row: the separate "Сьогодні" row cost ~70dp above the calendar.
    // The shortcut only appears when it would actually move somewhere.
    val locale = LocalConfiguration.current.locales[0]
    val label = viewModel.visibleMonth.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
        .replaceFirstChar { it.titlecase(locale) } + " " + viewModel.visibleMonth.year
    val onCurrentMonth = viewModel.visibleMonth == java.time.YearMonth.now()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = viewModel::goToPreviousMonth) {
            Icon(RytmIcons.ChevronLeft, contentDescription = stringResource(R.string.action_previous_month))
        }
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.animation.AnimatedVisibility(visible = !onCurrentMonth) {
            ua.rytm.app.ui.components.RytmTextButton(
                onClick = viewModel::goToToday,
                shape = RoundedCornerShape(RytmRadii.Pill),
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) { Text(stringResource(R.string.action_today), fontWeight = FontWeight.Bold) }
        }
        IconButton(onClick = viewModel::goToNextMonth) {
            Icon(RytmIcons.ChevronRight, contentDescription = stringResource(R.string.action_next_month))
        }
        // Export the month to any calendar app via the system share sheet.
        // A calendar glyph, not the generic share one: it sends an .ics file,
        // and "share" didn't say what would be shared (2026-12-02).
        // Opens «Поділитися графіком»: this month as a file, or a live link for family.
        var shareOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        IconButton(onClick = { shareOpen = true }) {
            Icon(RytmIcons.CalendarExport, contentDescription = stringResource(R.string.schedule_share_title))
        }
        if (shareOpen) ScheduleShareSheet(viewModel) { shareOpen = false }
    }
}

internal fun shareMonthIcs(context: android.content.Context, viewModel: ShiftsViewModel, title: String) {
    val dir = java.io.File(context.cacheDir, "exports").apply { mkdirs() }
    val file = java.io.File(dir, "rytm-shifts-${viewModel.visibleMonth}.ics")
    file.writeText(viewModel.visibleMonthIcs())
    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/calendar"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(android.content.Intent.createChooser(send, title))
}

@Composable
internal fun CalendarGrid(viewModel: ShiftsViewModel, canEdit: Boolean) {
    val dayHaptics = rememberRytmHaptics()
    val month = viewModel.visibleMonth
    val cells = monthCalendarCells(month)
    val todayKey = viewModel.today.toString()

    // Plain Rows, not a LazyVerticalGrid nested inside the screen's own
    // LazyColumn: same-axis nested lazy containers can't measure themselves,
    // which is why the grid used to carry a hardcoded `height(rows * 80.dp)`.
    // At 360dp that wasted ~27dp per row; at >=600dp it clipped the cells.
    // Height now follows the cell's own aspect ratio at any width.
    // Collapsed by default to the week with today in it, so the current day is
    // visible without scrolling through the whole month. Other months (no
    // today in them) always show in full.
    val weeks = cells.chunked(7)
    val todayWeek = weeks.indexOfFirst { w -> w.any { it.date?.toString() == todayKey && it.isCurrentMonth } }
    var expanded by rememberSaveable(month.toString()) { mutableStateOf(false) }
    val collapsible = todayWeek >= 0
    val shownWeeks = if (collapsible && !expanded) listOf(weeks[todayWeek]) else weeks
    // Horizontal swipe flips months, like every calendar app; vertical
    // scrolling of the screen is untouched (horizontal-only detector).
    val swipeThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    Column(
        Modifier.fillMaxWidth().pointerInput(Unit) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = {
                    when {
                        total <= -swipeThresholdPx -> viewModel.goToNextMonth()
                        total >= swipeThresholdPx -> viewModel.goToPreviousMonth()
                    }
                },
            ) { _, dx -> total += dx }
        },
        verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs),
    ) {
        shownWeeks.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                week.forEach { cell ->
                    val date = cell.date
                    if (date == null) {
                        Box(Modifier.weight(1f))
                    } else {
                        val dateKey = date.toString()
                        DayCell(
                            date = date,
                            assigned = viewModel.shiftsFor(dateKey),
                            scheduled = viewModel.scheduledFor(date, java.time.LocalDate.now()),
                            isToday = dateKey == todayKey,
                            isOutsideMonth = !cell.isCurrentMonth,
                            enabled = canEdit,
                            onClick = {
                                if (viewModel.brushTypeId != null) dayHaptics.tick()
                                viewModel.onDayTapped(dateKey)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                // A short final week still has to keep the 7-column rhythm.
                repeat(7 - week.size) { Box(Modifier.weight(1f)) }
            }
        }
        if (collapsible) {
            ua.rytm.app.ui.components.RytmTextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(if (expanded) R.string.action_collapse else R.string.shifts_show_month))
            }
        }
    }
}

@Composable
internal fun DayCell(
    date: java.time.LocalDate,
    assigned: List<ShiftType>,
    isToday: Boolean,
    isOutsideMonth: Boolean,
    enabled: Boolean,
    scheduled: ShiftType? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Design audit 2026-11-26: a filled tile under every one of ~35 days made
    // the grid heavy. Only days with a shift keep a quiet fill; empty days
    // are flat, and the shift tokens carry the month.
    val bg = when {
        isOutsideMonth -> Color.Transparent
        assigned.isNotEmpty() -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> Color.Transparent
    }
    val shown = assigned.take(2)
    val overflow = assigned.size - shown.size

    // TalkBack used to read "25", "Д", "Н" as three unrelated fragments. One
    // merged, labelled, Role.Button node instead.
    val locale = LocalConfiguration.current.locales[0]
    val dayLabel = date.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM, EEEE", locale))
    val parts = buildList {
        add(dayLabel)
        if (isToday) add(stringResource(R.string.action_today))
        if (isOutsideMonth) add(stringResource(R.string.shifts_other_month_a11y))
        assigned.forEach { add(localizedDomainText(it.name)) }
        scheduled?.let { add(stringResource(R.string.shifts_scheduled_a11y, localizedDomainText(it.name))) }
    }
    val cellDescription = parts.joinToString(", ")
    val editLabel = stringResource(R.string.shifts_edit_day_a11y)

    Column(
        modifier = modifier
            .aspectRatio(0.82f)
            .heightIn(min = RytmDimens.TouchTarget)
            .clip(RoundedCornerShape(RytmRadii.Control))
            .background(bg)
            // No border here on purpose -- 35 stroked cells drawn at once
            // read as a busy gridline overlay, the single "sharpest" thing
            // on this screen (flagged live: "мені здається треба щоб вони
            // були трішки не такі різкі"). Top-tier calendar UIs (Google
            // Calendar, Apple Calendar) differentiate day cells by fill and
            // spacing alone, not a stroke around every cell -- `bg` above
            // already carries that (assigned/weekend/outside-month), so the
            // border was pure redundant decoration.
            .clickable(enabled = enabled, onClickLabel = editLabel, role = Role.Button, onClick = onClick)
            // clear, not merge: merging kept the number and shift codes too,
            // so TalkBack read "1 грудня, Денна зміна, 1, Д".
            .clearAndSetSemantics { contentDescription = cellDescription }
            .padding(RytmSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            // History: a 12x3dp dash beside the number was disliked live
            // ("не подобається"), a plain ring replacing it was ALSO
            // disliked live ("обводка не вдала") — a thin 1.5dp outline
            // tightly hugging 2-digit days like "27" reads as cramped/thin
            // rather than a clear marker. A fully filled circle was tried
            // even earlier and dropped for overpowering shift-token color
            // underneath. Settled on a soft low-alpha FILL (a "chip"), not
            // an outline — but a FIXED 20dp CircleShape had the exact same
            // bug the ring did: verified live on a real device (Pixel
            // emulator screenshot, zoomed) that "27"'s two digits actually
            // overflow past the circle's left/right edges, since a circle
            // forces width==height but 2-digit text is wider than tall.
            // Switched to a pill that wraps its own content (with a 20dp
            // minimum so single digits still render as a clean circle)
            // instead of a fixed circle — the chip now always fully
            // contains the number regardless of digit count.
            if (isToday) {
                // 13sp bold isn't large text, so the marker needs 4.5:1 on
                // this cell: dark theme uses `secondary` (the petrol link
                // tone, 6:1+ on the cell), light theme `primary` (6:1+).
                val markerColor = if (RytmSemantic.isDark) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                Box(
                    Modifier
                        .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                        .background(markerColor.copy(alpha = 0.16f), RoundedCornerShape(RytmRadii.Pill))
                        .padding(horizontal = RytmSpacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = markerColor,
                    )
                }
            } else {
                Text(
                    date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isOutsideMonth) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            // No weekend marker (2026-12-02): the СБ/НД column headers already
            // say it, and the unexplained dots read as noise. TalkBack still
            // hears "вихідний" from the cell description.
        }
        // Other-month days fade their tokens with the number: a bright «Д» on
        // 30 Nov read as counted in December's total (it isn't).
        Row(Modifier.alpha(if (isOutsideMonth) 0.45f else 1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEach { type ->
                val accent = Color(type.colorHex)
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        // Solid fill + computed on-color: the old 22%-alpha
                        // wash put the token letter at 2.26-2.49:1.
                        .background(accent)
                        .padding(horizontal = RytmSpacing.xs, vertical = 1.dp),
                ) {
                    Text(ua.rytm.app.ui.localizedShiftCode(type.name, type.displayCode), style = MaterialTheme.typography.labelSmall, color = onColorFor(accent), fontWeight = FontWeight.Black)
                }
            }
            // A day the schedule will fill: the same token, outlined instead of
            // filled, so «Пульс» and the calendar show the same week.
            scheduled?.let { type ->
                val accent = Color(type.colorHex)
                Box(
                    Modifier
                        .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                        .padding(horizontal = RytmSpacing.xs, vertical = 1.dp),
                ) {
                    Text(ua.rytm.app.ui.localizedShiftCode(type.name, type.displayCode), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                }
            }
            // The model allows any number of shifts per day; the cell silently
            // showed the first two, so a third one read as "didn't save".
            if (overflow > 0) {
                Text(
                    "+$overflow",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** «Відпустка: 10 з 24 днів» per type with a yearly allowance; days placed ahead count too. */
@Composable
internal fun LeaveCard(uses: List<LeaveUse>, year: Int) {
    Card(
        shape = RoundedCornerShape(RytmRadii.Card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Column(Modifier.fillMaxWidth().padding(RytmSpacing.lg), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RytmIcons.BeachAccess, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(RytmSpacing.sm))
                Text(stringResource(R.string.leave_title, year), style = MaterialTheme.typography.titleSmall)
            }
            uses.forEach { u ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(Color(u.type.colorHex), androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(RytmSpacing.sm))
                    Text(ua.rytm.app.ui.localizedDomainText(u.type.name), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(R.string.leave_used, u.used, u.type.yearDays),
                        style = MaterialTheme.typography.bodyMedium.tabularNums(),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    if (u.left >= 0) pluralStringResource(R.plurals.leave_left, u.left, u.left)
                    else pluralStringResource(R.plurals.leave_over, -u.left, -u.left),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (u.left >= 0) MaterialTheme.colorScheme.onSurfaceVariant else ua.rytm.app.ui.theme.RytmSemantic.warning,
                    modifier = Modifier.padding(start = 18.dp),
                )
            }
        }
    }
}

@Composable
internal fun SpendingInsightCard(insight: ShiftSpendingInsight) {
    val more = insight.diffPercent > 0
    Card(
        shape = RoundedCornerShape(RytmRadii.Card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Column(Modifier.fillMaxWidth().padding(RytmSpacing.lg), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RytmIcons.TipsAndUpdates, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(RytmSpacing.sm))
                Text(stringResource(R.string.shifts_insight_title), style = MaterialTheme.typography.titleSmall)
            }
            Text(
                stringResource(
                    if (more) R.string.shifts_insight_more else R.string.shifts_insight_less,
                    kotlin.math.abs(insight.diffPercent),
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                maskedAmount(
                    stringResource(
                        R.string.shifts_insight_detail,
                        ua.rytm.app.ui.screens.finance.formatMoney(insight.avgOnShiftDays),
                        ua.rytm.app.ui.screens.finance.formatMoney(insight.avgOnOffDays),
                    ),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
