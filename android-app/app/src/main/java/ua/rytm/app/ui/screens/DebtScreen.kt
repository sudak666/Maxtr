package ua.rytm.app.ui.screens

import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.derivedStateOf
import ua.rytm.app.ui.components.pressScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.selection.toggleable
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.RytmModalBottomSheet
import ua.rytm.app.ui.components.fadingEdges
import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import ua.rytm.app.ui.components.SwipeOpenThreshold
import ua.rytm.app.ui.components.SwipeRevealWidth
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import kotlinx.coroutines.launch
import ua.rytm.app.R
import androidx.lifecycle.viewmodel.compose.viewModel
import ua.rytm.app.ui.theme.onColorFor
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.components.RytmStatChip
import ua.rytm.app.ui.components.RytmStatChipRow
import ua.rytm.app.ui.components.RytmEmptyState
import ua.rytm.app.ui.LocalCanEditProfile
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.ReducedMotionVisibility
import ua.rytm.app.ui.RealtimeStateBanner
import ua.rytm.app.ui.ScreenLoadErrorState
import ua.rytm.app.ui.ScreenLoadingState
import ua.rytm.app.ui.maskedAmount
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.components.DatePickerField
import ua.rytm.app.ui.components.CurrencyPickerField
import ua.rytm.app.ui.components.RytmCreateDialog
import ua.rytm.app.ui.screens.debt.DEBT_COLORS
import ua.rytm.app.ui.screens.debt.Debt
import ua.rytm.app.ui.screens.debt.DebtEntry
import ua.rytm.app.ui.screens.debt.DebtForecastCard
import ua.rytm.app.ui.screens.debt.shiftsToRepay
import ua.rytm.app.ui.screens.debt.DebtViewModel
import ua.rytm.app.ui.screens.debt.currentBalance
import ua.rytm.app.ui.screens.debt.nextDueDate
import ua.rytm.app.ui.screens.debt.openTotals
import ua.rytm.app.ui.screens.debt.owedToMe
import ua.rytm.app.ui.screens.debt.paid
import ua.rytm.app.ui.screens.debt.totalOwed
import ua.rytm.app.ui.screens.debt.interestTotal
import ua.rytm.app.ui.screens.debt.paymentCount
import ua.rytm.app.ui.screens.debt.isPayment
import ua.rytm.app.ui.screens.debt.signedChange
import ua.rytm.app.ui.screens.debt.DebtEntryKind
import ua.rytm.app.ui.screens.debt.DebtInterest
import ua.rytm.app.ui.screens.debt.formatDebtNumber
import ua.rytm.app.ui.icons.TrendingUp
import ua.rytm.app.ui.icons.Tune
import ua.rytm.app.ui.screens.debt.todayLabel
import ua.rytm.app.ui.screens.finance.formatMoney
import ua.rytm.app.ui.screens.finance.currencySymbol
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.components.RytmDestructiveConfirm
import ua.rytm.app.ui.components.showUndo
import androidx.compose.runtime.LaunchedEffect
import ua.rytm.app.ui.LocalSnackbarHost
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import ua.rytm.app.ui.screens.debt.parsePlainDebtAmount
import ua.rytm.app.ui.screens.debt.normalizeDebtEntryDate
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.AccountBalanceWallet
import ua.rytm.app.ui.icons.CheckCircle
import ua.rytm.app.ui.icons.Work
import ua.rytm.app.ui.icons.Delete
import ua.rytm.app.ui.icons.ExpandMore
import ua.rytm.app.ui.icons.Event
import ua.rytm.app.ui.icons.ExpandLess
import ua.rytm.app.ui.icons.Receipt
import ua.rytm.app.ui.theme.tabularNums

// Implements the in-scope subset of CLAUDE.md §1.4: debt chips, hero balance,
// progress bar, chip stats, due chip, payoff-forecast burndown chart,
// collapsible info/history, payment CRUD with swipe-to-delete, FAB → new-
// payment sheet.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtScreen(
    viewModel: DebtViewModel = viewModel(
        factory = DebtViewModel.factory(ua.rytm.app.ui.rytmApp()),
    ),
) {
    val cd = viewModel.currentDebt
    val canEdit = LocalCanEditProfile.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val historyHeaderIndex = 7 + (if (viewModel.loading) 1 else 0) + (if (viewModel.loadFailed) 1 else 0)
    // Mirrors FinanceScreen.kt's identical fix: the floating "Згорнути
    // список" FAB exists so a user scrolled deep into a long expanded
    // history doesn't have to scroll back to the inline OutlinedButton
    // (key "collapse-list-button") that does the same thing. Showing both
    // at once when that inline button is still on screen duplicated the
    // same action twice in one viewport (flagged live, screenshot).
    val collapseButtonVisible by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.any { it.key == "collapse-list-button" }
        }
    }

    val swipedEntries = remember { androidx.compose.runtime.mutableStateSetOf<String>() }

    fun collapseHistory() {
        if (!viewModel.historyExpanded) return
        viewModel.toggleHistoryPanel()
        scope.launch { listState.animateScrollToItem(historyHeaderIndex) }
    }

    // The bar's "+" is a payment on the open loan, or a new loan when there
    // is none yet; «Нова позика» beside the chips only shows once loans exist.
    var newDebtOpen by rememberSaveable { mutableStateOf(false) }
    ua.rytm.app.ui.components.ProvidePrimaryAction(
        stringResource(if (cd == null) R.string.debt_new_default else if (cd.owedToMe) R.string.debt_repayment else R.string.debt_payment),
        enabled = canEdit && !viewModel.loading,
    ) {
        if (cd != null) viewModel.openNewEntrySheet() else newDebtOpen = true
    }
    val defaultDebtName = stringResource(R.string.debt_new_default)
    if (canEdit && newDebtOpen) NewDebtDialog(
        onCreate = { name, direction, amount, currency, dueDate ->
            viewModel.addDebt(name, defaultDebtName, direction, amount, currency, dueDate)
        },
        onDismiss = { newDebtOpen = false },
    )
    Scaffold(
        containerColor = Color.Transparent, // background comes from MainActivity's Surface (overdraw)
        // The same small centred pill as Finance, shown while scrolling back up
        // (the wide accent pill sat on the payments; owner, 2026-12-01).
        floatingActionButtonPosition = androidx.compose.material3.FabPosition.Center,
        floatingActionButton = {
            // Only "Згорнути список" floats; "+ Платіж" is the bottom bar's "+" (PrimaryAction).
            ua.rytm.app.ui.components.CollapseListPill(
                visible = cd != null && swipedEntries.isEmpty() && viewModel.historyExpanded && !collapseButtonVisible && listState.lastScrolledBackward,
                onClick = ::collapseHistory,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = innerPadding.calculateBottomPadding() + RytmDimens.FabScreenBottomClearance),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.lg),
        ) {
            item { RealtimeStateBanner() }
            if (viewModel.loading) item { ScreenLoadingState() }
            if (viewModel.loadFailed) item { ScreenLoadErrorState() }
            item { ua.rytm.app.ui.components.RytmScreenTitle(stringResource(R.string.nav_debt)) }
            if (viewModel.debts.isNotEmpty()) item { DebtChipsRow(viewModel, canEdit) { newDebtOpen = true } }
            if (viewModel.debts.size > 1) item { DebtTotals(viewModel.debts) }

            if (!viewModel.loading && !viewModel.loadFailed && cd == null) {
                item { EmptyDebtState() }
            } else if (cd != null) {
                item { HeroBalance(cd) }
                item { ChipStatsRow(cd, cd.shiftsToRepay(viewModel.shiftScale)) }
                item { DebtForecastCard(cd) }
                item { InfoPanel(viewModel, cd, canEdit) }
                val newestEntries = cd.entries.reversed()
                val visibleEntries = if (viewModel.historyExpanded) newestEntries else newestEntries.take(3)
                if (visibleEntries.isEmpty()) {
                    item { EmptyEntriesState() }
                } else {
                    // One segmented group like Finance's day groups (2dp seams,
                    // outer corners round) instead of a card per payment with a
                    // 16dp gap — about 1.5x more history per screen.
                    item(key = "debt-history", contentType = "debt-history") {
                        Column(verticalArrangement = Arrangement.spacedBy(ua.rytm.app.ui.screens.finance.GroupedRowGap)) {
                            visibleEntries.forEachIndexed { index, entry ->
                                androidx.compose.runtime.key(entry.id) {
                                    DebtEntryRow(viewModel, entry, currencySymbol(cd.currency), canEdit, cd.owedToMe, ua.rytm.app.ui.screens.finance.groupedRowShape(index, visibleEntries.size)) { open -> if (open) swipedEntries.add(entry.id.toString()) else swipedEntries.remove(entry.id.toString()) }
                                }
                            }
                        }
                    }
                }
                if (newestEntries.size > 3) {
                    item(key = "collapse-list-button") {
                        ua.rytm.app.ui.components.RytmOutlinedButton(
                            onClick = { if (viewModel.historyExpanded) collapseHistory() else viewModel.toggleHistoryPanel() },
                            // Was `padding(end = 178.dp)` — an eyeballed offset
                            // to dodge the FAB horizontally, leaving ~110dp for
                            // the label on a 320dp screen; fragile against any
                            // FAB-width/translation change. The follow-up that
                            // dropped it to a bare fillMaxWidth() assumed the
                            // list's own bottom contentPadding already cleared
                            // the FAB too — it doesn't, that padding only clears
                            // the bottom NAV bar (see RytmDimens.FabRowClearance's
                            // own comment) — so this button ended up sitting
                            // directly behind "+ Платіж" (reported live via
                            // screenshot). Real fix: extra bottom margin so this
                            // button stacks fully above the FAB instead of
                            // narrowing to dodge it sideways.
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(RytmRadii.Row),
                        ) {
                            Text(stringResource(if (viewModel.historyExpanded) R.string.action_collapse_list else R.string.action_view_all))
                        }
                    }
                }
            }
        }
    }

    if (canEdit && viewModel.newEntrySheetOpen && cd != null) {
        NewEntrySheet(viewModel, cd)
    }

    if (viewModel.pendingDeleteDebt) {
        RytmDestructiveConfirm(
            title = stringResource(R.string.debt_delete_title),
            body = stringResource(R.string.debt_delete_body),
            onConfirm = viewModel::confirmDeleteDebt,
            onDismiss = viewModel::cancelDeleteDebt,
        )
    }

    // One payment: gone at once, undo for 5 s (owner 2026-12-13). The bar is
    // launched in this screen's scope: the deleted row's own scope ends with it.
    val undoHost = LocalSnackbarHost.current
    val undoScope = rememberCoroutineScope()
    val paymentDeleted = stringResource(R.string.debt_payment_deleted)
    val undoLabel = stringResource(R.string.action_undo)
    val deleted = viewModel.deletedEntry
    LaunchedEffect(deleted) {
        if (deleted == null) return@LaunchedEffect
        viewModel.consumeDeletedEntry()
        undoScope.launch {
            if (undoHost?.showUndo(paymentDeleted, undoLabel) == true) viewModel.restoreEntry(deleted)
        }
    }

    // Transient save failures are a notification, not a decision — snackbar,
    // like Finance/Shifts/Settings, not a modal AlertDialog.
    viewModel.errorMessageRes?.let { messageRes ->
        val message = stringResource(messageRes)
        val host = LocalSnackbarHost.current
        LaunchedEffect(messageRes) {
            host?.showSnackbar(message)
            viewModel.consumeError()
        }
    }
}

@Composable
private fun DebtChipsRow(viewModel: DebtViewModel, canEdit: Boolean, onNewDebt: () -> Unit) {
    val fadeState = androidx.compose.foundation.lazy.rememberLazyListState()
    // «Нова позика» sits outside the scrolling chips: as the last chip it
    // scrolled out of view once there were three or more debts.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
    LazyRow(state = fadeState, modifier = Modifier.weight(1f).fadingEdges(fadeState), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        items(viewModel.debts, key = { it.id }) { debt ->
            val index = viewModel.debts.indexOf(debt)
            val active = debt.id == viewModel.currentDebt?.id
            // The loan's own color is a dot now; the selected chip takes the
            // app's accent container instead of a full saturated fill, which
            // shouted over the graphite screen (owner's screenshot 2026-11-18).
            Card(
                onClick = { viewModel.switchDebt(debt.id) },
                // The active loan was only a color; TalkBack said nothing.
                modifier = Modifier.semantics { selected = active },
                colors = androidx.compose.material3.CardDefaults.cardColors(
                    containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                ),
                shape = RoundedCornerShape(RytmRadii.Pill),
            ) {
                Row(Modifier.padding(horizontal = RytmSpacing.lg, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(Color(DEBT_COLORS[index % DEBT_COLORS.size]), CircleShape))
                    Text(localizedDomainText(debt.name), modifier = Modifier.padding(start = RytmSpacing.sm), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
        if (canEdit) {
            // No "+" glyph: the bar's round "+" adds a payment here, and two
            // pluses with different meanings on one screen read as the same
            // action (design review, 2026-12-01).
            Card(onClick = onNewDebt, shape = RoundedCornerShape(RytmRadii.Pill)) {
                Row(Modifier.padding(horizontal = RytmSpacing.lg, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.debt_new_default), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun NewDebtDialog(
    onCreate: (name: String, direction: String, amount: Double, currency: String, dueDate: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var direction by rememberSaveable { mutableStateOf("owe") }
    var total by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf("UAH") }
    var dueDate by rememberSaveable { mutableStateOf("") }
    val amount = ua.rytm.app.ui.screens.finance.parseMoneyEdit(total)?.takeIf { it > 0 }
    val invalidAmount = total.isNotBlank() && amount == null

    RytmCreateDialog(
        title = stringResource(R.string.debt_new_default),
        canCreate = amount != null,
        onCreate = { amount?.let { onCreate(name, direction, it, currency, dueDate); onDismiss() } },
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = name, onValueChange = { name = it }, singleLine = true,
            label = { Text(stringResource(R.string.field_name)) },
            modifier = Modifier.fillMaxWidth(),
        )
        DebtDirectionChips(direction) { direction = it }
        OutlinedTextField(
            value = total,
            onValueChange = { total = it },
            singleLine = true,
            isError = invalidAmount,
            supportingText = if (invalidAmount) ({ Text(stringResource(R.string.validation_invalid_amount)) }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text(stringResource(if (direction == "owed") R.string.debt_total_owed else R.string.debt_total_owe)) },
            suffix = { Text(currencySymbol(currency)) },
            modifier = Modifier.fillMaxWidth(),
        )
        CurrencyPickerField(value = currency, onValueChange = { currency = it }, modifier = Modifier.fillMaxWidth())
        DatePickerField(
            value = dueDate, onValueChange = { dueDate = it },
            label = stringResource(R.string.debt_due_date), modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DebtTotals(debts: List<Debt>) {
    // Only the sums hide, not the sentence around them.
    val hidden = maskedAmount("0") != "0"
    fun line(totals: Map<String, Double>) = totals.entries.joinToString(" + ") { "${if (hidden) "••••" else formatMoney(it.value)} ${it.key}" }.ifEmpty { "0" }
    val text = stringResource(R.string.debt_totals, line(debts.openTotals(false)), line(debts.openTotals(true)))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DebtDirectionChips(direction: String, onChange: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
        androidx.compose.material3.FilterChip(selected = direction == "owe", onClick = { onChange("owe") }, label = { Text(stringResource(R.string.debt_direction_owe), maxLines = 1) })
        androidx.compose.material3.FilterChip(selected = direction == "owed", onClick = { onChange("owed") }, label = { Text(stringResource(R.string.debt_direction_owed), maxLines = 1) })
    }
}

@Composable
private fun EmptyDebtState() {
    // Was the only empty state in the app with no icon at all.
    RytmEmptyState(
        icon = RytmIcons.AccountBalanceWallet,
        title = stringResource(R.string.debt_empty_title),
        body = stringResource(R.string.debt_empty_body),
    )
}

// Matches the PWA's .hero-metric: a subtle bg1->bg2 diagonal gradient plus a
// soft brand-purple glow shadow, not a flat Card — same treatment
// FinanceScreen's HeroBalanceCard (step 38) and Shifts' HeroMetric (step 39) got.
@Composable
private fun HeroBalance(cd: Debt) {
    val shape = MaterialTheme.shapes.large
    val paidOff = cd.startAmount > 0 && cd.currentBalance() <= 0
    // Fires exactly once, the moment this debt's balance crosses to zero
    // during a live session (e.g. right after logging the payment that
    // clears it) -- not on every later visit to an already-cleared debt.
    // `previousPaidOff` seeds from the CURRENT state so a debt that was
    // already paid off before this composable ever ran doesn't celebrate.
    var previousPaidOff by remember(cd.id) { mutableStateOf(paidOff) }
    var celebrateTrigger by remember(cd.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(paidOff) {
        if (paidOff && !previousPaidOff) celebrateTrigger = (celebrateTrigger ?: 0) + 1
        previousPaidOff = paidOff
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // Borderless tonal surface, same level as the Finance hero (P5):
            // grey-on-grey with a hairline read as muddy in light theme.
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, shape),
    ) {
        Column(Modifier.padding(RytmSpacing.xl)) {
            Text(stringResource(if (cd.owedToMe) R.string.debt_owed_balance else R.string.debt_current_balance), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(maskedAmount("${formatMoney(cd.currentBalance())}\u00A0${currencySymbol(cd.currency)}"), style = MaterialTheme.typography.displayMedium.tabularNums(), fontWeight = FontWeight.Black)
            if (cd.startAmount <= 0 && cd.entries.isNotEmpty()) {
                Text(stringResource(R.string.debt_start_missing), style = MaterialTheme.typography.bodySmall, color = ua.rytm.app.ui.theme.RytmSemantic.warning, modifier = Modifier.padding(top = RytmSpacing.xs))
            }
            // "How much is left" and "how far along" are one fact; the bar sat
            // under the card as a separate block (outside review, 2026-12-01).
            ProgressBarSection(cd, Modifier.padding(top = RytmSpacing.lg))
            // People forget who owes them; asking is awkward. One tap hands a
            // polite text to any messenger — the app sends nothing itself.
            if (cd.owedToMe && cd.currentBalance() > 0) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val message = stringResource(R.string.debt_remind_message, formatMoney(cd.currentBalance()), currencySymbol(cd.currency))
                val chooserTitle = stringResource(R.string.debt_remind)
                ua.rytm.app.ui.components.RytmOutlinedButton(
                    onClick = {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, message)
                        context.startActivity(android.content.Intent.createChooser(send, chooserTitle))
                    },
                    shape = RoundedCornerShape(RytmRadii.Row),
                    modifier = Modifier.padding(top = RytmSpacing.md),
                ) { Text(chooserTitle) }
            }
        }
        ua.rytm.app.ui.components.CelebrationBurst(trigger = celebrateTrigger, modifier = Modifier.matchParentSize())
    }
}

// Flat income-green fill inside the hero card (no accent gradients). The
// fill is the income text tone, so it clears 3:1 against both the card and
// the empty track in either theme; the exact sums sit in the label above.
@Composable
private fun ProgressBarSection(cd: Debt, modifier: Modifier = Modifier) {
    // Interest and a raised amount grow what is to be paid; the bar fills towards that.
    val target = cd.totalOwed()
    if (cd.startAmount <= 0 || target <= 0) return
    val paid = cd.paid()
    val pct = (paid / target).coerceIn(0.0, 1.0)
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(if (cd.owedToMe) R.string.debt_received else R.string.debt_paid), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Start and paid sums live here now, not in two chips that pushed
            // the rest of the row off screen (design audit 2026-11-26).
            Text(
                stringResource(R.string.debt_progress_of, maskedAmount(formatMoney(paid)), maskedAmount("${formatMoney(target)}\u00A0${currencySymbol(cd.currency)}"), (pct * 100).toInt()),
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontWeight = FontWeight.Bold,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 5.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(RytmRadii.Pill))
                .background(MaterialTheme.colorScheme.outlineVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(pct.toFloat())
                    .fillMaxSize()
                    .clip(RoundedCornerShape(RytmRadii.Pill))
                    .background(ua.rytm.app.ui.theme.RytmSemantic.income),
            )
        }
        val interest = cd.interestTotal()
        if (interest > 0.005) Text(
            stringResource(R.string.debt_interest_charged, maskedAmount("${formatMoney(interest)} ${currencySymbol(cd.currency)}")),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = RytmSpacing.xs),
        )
    }
}

// Matches the PWA's .chip-stat-row: due date folded in as a 4th chip
// (#debt-due-chip lives inside the same row, not a separate banner card).
@Composable
private fun ChipStatsRow(cd: Debt, shiftsLeft: Int?) {
    val due = dueChipInfo(cd)
    // Every figure in sight, not a scrolling row cut mid-chip (UI audit 2026-12-05).
    val tiles = buildList {
        // What the rest costs in work: only an app with both a shift calendar
        // and loans can say it (typical shift pay, loan currency to UAH).
        if (shiftsLeft != null) add(ua.rytm.app.ui.components.RytmStatTile(maskedAmount("≈ " + java.text.NumberFormat.getIntegerInstance().format(shiftsLeft)), androidx.compose.ui.res.pluralStringResource(R.plurals.debt_shifts_left, shiftsLeft)))
        // With a start amount the progress bar above already says «paid X of Y».
        if (cd.startAmount <= 0) add(ua.rytm.app.ui.components.RytmStatTile(maskedAmount("${formatMoney(cd.paid())} ${currencySymbol(cd.currency)}"), stringResource(if (cd.owedToMe) R.string.debt_received else R.string.debt_paid)))
        add(ua.rytm.app.ui.components.RytmStatTile(cd.paymentCount.toString(), stringResource(R.string.debt_payments)))
        // The date itself under the days: with «Щомісяця» the stored date
        // (10.11) is past while the chip counts to the next one (10.12),
        // which read as a wrong count (outside review, 2026-11-27).
        if (due != null) {
            val next = runCatching { java.time.LocalDate.parse(cd.nextDueDate()) }.getOrNull()
            add(ua.rytm.app.ui.components.RytmStatTile(due, next?.let { stringResource(R.string.debt_due_on, ua.rytm.app.ui.components.formatDayMonth(it)) } ?: stringResource(R.string.debt_due_date)))
        }
    }
    ua.rytm.app.ui.components.RytmStatTiles(tiles)
}

@Composable
private fun dueChipInfo(cd: Debt): String? {
    val next = cd.nextDueDate()
    if (next.isBlank()) return null
    val diffDays = try {
        val due = java.time.LocalDate.parse(next)
        java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), due)
    } catch (e: Exception) { return null }
    return when {
        diffDays < 0 -> stringResource(R.string.debt_days_overdue, -diffDays)
        diffDays == 0L -> stringResource(R.string.action_today)
        else -> stringResource(R.string.debt_days_future, diffDays)
    }
}

@Composable
private fun InfoPanel(viewModel: DebtViewModel, cd: Debt, canEdit: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        Card(shape = RoundedCornerShape(RytmRadii.Input), colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(RytmRadii.Input)).clickable(enabled = canEdit, role = androidx.compose.ui.semantics.Role.Button, onClick = viewModel::toggleInfoPanel).padding(horizontal = RytmSpacing.lg, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.debt_details), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                // The row itself is the control; the chevron only shows its state.
                if (canEdit) Icon(if (viewModel.infoExpanded) RytmIcons.ExpandLess else RytmIcons.ExpandMore, contentDescription = stringResource(R.string.action_edit), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
        ReducedMotionVisibility(visible = viewModel.infoExpanded) {
            var name by remember(cd.id) { mutableStateOf(cd.name) }
            var note by remember(cd.id) { mutableStateOf(cd.note) }
            var currency by remember(cd.id) { mutableStateOf(cd.currency) }
            var startAmount by remember(cd.id) { mutableStateOf(ua.rytm.app.ui.screens.finance.moneyInputText(cd.startAmount)) }
            var dueDate by remember(cd.id) { mutableStateOf(cd.dueDate) }

            fun commit() {
                val amount = ua.rytm.app.ui.screens.finance.parseMoneyEdit(startAmount) ?: cd.startAmount
                viewModel.updateInfo(name, note, currency, amount, dueDate)
            }

            Column(Modifier.fillMaxWidth().padding(top = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                OutlinedTextField(value = name, onValueChange = { name = it; commit() }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.field_name)) })
                OutlinedTextField(value = note, onValueChange = { note = it; commit() }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.note_label)) })
                DebtDirectionChips(cd.direction, viewModel::updateDirection)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                    OutlinedTextField(value = startAmount, onValueChange = { startAmount = it; commit() }, modifier = Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.debt_start_amount)) })
                    CurrencyPickerField(value = currency, onValueChange = { currency = it; commit() }, modifier = Modifier.weight(1f))
                }
                // Bank and card loans charge interest; between people it is usually 0.
                var rateText by remember(cd.id) { mutableStateOf(if (cd.rate > 0) ua.rytm.app.ui.screens.finance.moneyInputText(cd.rate) else "") }
                val rateValue = if (rateText.isBlank()) 0.0 else ua.rytm.app.ui.screens.finance.parseMoneyEdit(rateText)?.takeIf { it in 0.0..1000.0 }
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it; (if (it.isBlank()) 0.0 else ua.rytm.app.ui.screens.finance.parseMoneyEdit(it)?.takeIf { v -> v in 0.0..1000.0 })?.let(viewModel::updateRate) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = rateValue == null,
                    label = { Text(stringResource(R.string.debt_rate)) },
                    supportingText = { Text(stringResource(R.string.debt_rate_hint)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                )
                DatePickerField(
                    value = dueDate,
                    onValueChange = { dueDate = it; commit() },
                    label = stringResource(if (cd.dueMonthly && dueDate.isNotBlank()) R.string.debt_first_due_date else R.string.debt_due_date),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (dueDate.isNotBlank()) {
                    val day = runCatching { java.time.LocalDate.parse(dueDate).dayOfMonth }.getOrNull()
                    NotifToggleRow(
                        title = stringResource(R.string.debt_due_monthly),
                        subtitle = if (day != null) stringResource(R.string.debt_due_monthly_hint, day) else "",
                        checked = cd.dueMonthly,
                        enabled = canEdit,
                        onCheckedChange = viewModel::updateDueMonthly,
                    )
                    if (cd.dueMonthly) {
                        val next = runCatching { java.time.LocalDate.parse(cd.nextDueDate()) }.getOrNull()
                        if (next != null) Text(
                            stringResource(R.string.debt_next_due_date, ua.rytm.app.ui.components.formatDayMonth(next)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DueReminderRow()
                }
                // Apart from the fields, so it can't be hit while editing them;
                // red text only, like every other labelled delete (wallets,
                // categories, «Очистити місяць»). Confirmed in a dialog.
                androidx.compose.foundation.layout.Spacer(Modifier.height(RytmSpacing.lg))
                ua.rytm.app.ui.components.RytmTextButton(onClick = viewModel::requestDeleteCurrentDebt) {
                    Text(stringResource(R.string.debt_delete_title), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun EmptyEntriesState() {
    // Same fix as the "View all"/"Collapse" button a few lines up in
    // DebtScreen (see its own comment): the list's contentPadding only
    // clears the bottom NAV bar, not the floating "+ Платіж" FAB. With
    // zero entries this empty-state text is the LAST list item, so it
    // sat directly behind the FAB with no clearance of its own (reported
    // live, screenshot: "Ще немає платежів" half-covered by the button).
    Column(Modifier.fillMaxWidth().padding(vertical = RytmSpacing.xxl), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.debt_payments_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebtEntryRow(viewModel: DebtViewModel, entry: DebtEntry, currency: String, canEdit: Boolean, owedToMe: Boolean, shape: androidx.compose.ui.graphics.Shape, onSwipeChange: (Boolean) -> Unit = {}) {
    DebtEntrySwipeContainer(
        canEdit = canEdit,
        shape = shape,
        onSwipeChange = onSwipeChange,
        onDelete = { viewModel.deleteEntry(entry) },
        pendingConfirmation = viewModel.pendingDeleteEntryId == entry.id,
    ) {
        DebtEntryContent(viewModel, entry, currency, owedToMe, canEdit, shape)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DebtEntrySwipeContainer(canEdit: Boolean, onDelete: () -> Boolean, pendingConfirmation: Boolean = false, onSwipeChange: (Boolean) -> Unit = {}, shape: androidx.compose.ui.graphics.Shape? = null, content: @Composable () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val swipeThresholdPx = with(LocalDensity.current) { SwipeOpenThreshold.toPx() }
    var deleteCommitted by rememberSaveable { mutableStateOf(false) }
    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { swipeThresholdPx },
        confirmValueChange = { value ->
            // onDelete() says whether the delete started; one refused up
            // front (a save in flight, another delete pending) never lets
            // the box look dismissed, so it slides back on its own.
            if (canEdit && value == SwipeToDismissBoxValue.EndToStart) {
                when {
                    deleteCommitted -> true
                    onDelete() -> {
                        deleteCommitted = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        true
                    }
                    else -> false
                }
            } else false
        },
    )
    // onDelete() above only STARTS deletion -- the save can still fail
    // (rejected write, rollback). But confirmValueChange
    // already told SwipeToDismissBoxState the EndToStart transition is
    // confirmed the moment the swipe crossed the threshold, so the box
    // itself has already committed to looking "dismissed" regardless of
    // what happens next. A failed delete used to leave this row
    // permanently stuck in that dismissed-looking state -- blank content,
    // the red reveal frozen open (reported live, screenshot). If the
    // delete actually goes through, this row leaves composition entirely
    // (removed from the entries list) and this effect never runs a
    // meaningful reset; if it fails, the entry is still there and
    // this snaps the row back to normal.
    val swiping = dismissState.dismissDirection != SwipeToDismissBoxValue.Settled
    LaunchedEffect(swiping) { onSwipeChange(swiping) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onSwipeChange(false) } }
    LaunchedEffect(pendingConfirmation) {
        if (!pendingConfirmation && deleteCommitted) {
            deleteCommitted = false
            dismissState.reset()
        }
    }
    val deleteLabel = stringResource(R.string.action_delete)
    SwipeToDismissBox(
        state = dismissState,
        // Same delete for TalkBack/Switch Access, which can't swipe (WCAG 2.5.1).
        modifier = Modifier.semantics {
            if (canEdit) customActions = listOf(CustomAccessibilityAction(deleteLabel) { onDelete() })
        },
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = canEdit,
        backgroundContent = {
            // The red fill used to live only on the narrow icon-width inner
            // Box -- the rest of the revealed area (between the shrinking
            // content and that square) was unpainted, showing the page
            // background through as a visible gap (reported live,
            // screenshot). Painting red on the OUTER full-width Box, same
            // as FinanceScreen's already-correct swipe-delete row, makes
            // the whole reveal one continuous red field.
            // Only drawn while a swipe is in progress — otherwise it's a full
            // red layer of pure overdraw under every settled row.
            if (dismissState.dismissDirection != SwipeToDismissBoxValue.Settled) Box(
                Modifier.fillMaxSize().clip(shape ?: MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.error),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(Modifier.fillMaxHeight().width(SwipeRevealWidth), contentAlignment = Alignment.Center) {
                    Icon(RytmIcons.Delete, contentDescription = stringResource(R.string.action_delete), tint = MaterialTheme.colorScheme.onError)
                }
            }
        },
    ) {
        content()
    }
}

@Composable
private fun DebtEntryContent(viewModel: DebtViewModel, entry: DebtEntry, currency: String, owedToMe: Boolean, canEdit: Boolean = true, shape: androidx.compose.ui.graphics.Shape) {
    val editing = viewModel.entryEditId == entry.id
    // The whole row opens the editor, not just the pencil: the round FAB can
    // sit over the pencil of the row at its height.
    Card(
        onClick = { viewModel.toggleEntryEdit(entry.id) },
        enabled = canEdit && !editing,
        shape = shape,
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(disabledContainerColor = androidx.compose.material3.CardDefaults.cardColors().containerColor, disabledContentColor = MaterialTheme.colorScheme.onSurface),
    ) {
            Column(Modifier.padding(horizontal = RytmSpacing.lg, vertical = if (editing) RytmSpacing.md else 10.dp)) {
                if (editing) {
                    var amount by remember(entry.id) { mutableStateOf(entry.amount) }
                    var balance by remember(entry.id) { mutableStateOf(entry.balance.toString()) }
                    var date by remember(entry.id) { mutableStateOf(entry.date) }
                    // A new amount recounts the balance; never while the balance itself is typed.
                    var amountTyped by remember(entry.id) { mutableStateOf(false) }
                    LaunchedEffect(entry.balance) { if (amountTyped) balance = ua.rytm.app.ui.screens.debt.formatDebtNumber(entry.balance) }
                    OutlinedTextField(value = amount, onValueChange = { amount = it; amountTyped = true; viewModel.updateEntryAmount(entry, it) }, singleLine = true, label = { Text(stringResource(R.string.amount_label)) }, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().padding(top = RytmSpacing.sm), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                        OutlinedTextField(value = balance, onValueChange = { balance = it; amountTyped = false; viewModel.updateEntryBalance(entry, it) }, singleLine = true, label = { Text(stringResource(R.string.debt_balance)) }, modifier = Modifier.weight(1f))
                        DatePickerField(value = date, onValueChange = { date = it; viewModel.updateEntryDate(entry, it) }, label = stringResource(R.string.date_label), modifier = Modifier.weight(1f), allowEmpty = false)
                    }
                    ua.rytm.app.ui.components.RytmTextButton(onClick = { viewModel.toggleEntryEdit(entry.id) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_done)) }
                } else {
                    // Rytm 3.0 step 6: what the entry was (payment, interest,
                    // new amount) and when on the left; its signed change over
                    // the balance it left on the right.
                    val change = entry.signedChange()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(36.dp).background(
                                if (entry.isPayment) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                androidx.compose.foundation.shape.CircleShape,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                entryKindIcon(entry.kind),
                                contentDescription = null,
                                tint = if (entry.isPayment) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(entryKindLabel(entry.kind, owedToMe), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            val date = normalizeDebtEntryDate(entry.date)
                            val sub = if (entry.kind == DebtEntryKind.ADJUST) listOf(date, stringResource(R.string.debt_entry_agreement)).filter { it.isNotEmpty() }.joinToString(" · ") else date
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            // Masked like the balance under it: a payment's sum showed in hide mode.
                            Text(
                                maskedAmount(change?.let { formatSignedMoney(it) } ?: entry.amount) + " " + currency,
                                fontWeight = FontWeight.SemiBold,
                                color = if (change != null && change > 0) ua.rytm.app.ui.theme.RytmSemantic.warning else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium.tabularNums(),
                                maxLines = 1,
                            )
                            Text(stringResource(R.string.debt_balance_value, maskedAmount(formatMoney(entry.balance)), currency), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                    val cd = viewModel.currentDebt
                    val paid = parsePlainDebtAmount(entry.amount)
                    if (canEdit && cd != null && paid != null && entry.id in viewModel.unmatchedPaymentIds) {
                        // The payment's Finance form was closed unsaved: the wallets don't know about it.
                        val app = ua.rytm.app.ui.rytmApp()
                        val comment = stringResource(if (owedToMe) R.string.debt_finance_comment_owed else R.string.debt_finance_comment_owe, cd.name)
                        val category = stringResource(R.string.debt_finance_category)
                        Row(Modifier.fillMaxWidth().padding(start = 36.dp + RytmSpacing.md), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(if (owedToMe) R.string.debt_not_in_wallet_owed else R.string.debt_not_in_wallet_owe),
                                style = MaterialTheme.typography.labelSmall,
                                color = ua.rytm.app.ui.theme.RytmSemantic.warning,
                                modifier = Modifier.weight(1f),
                            )
                            ua.rytm.app.ui.components.RytmTextButton(onClick = {
                                // Finance's form, filled in; saved only when the user confirms there.
                                app.pendingPrefill.value = ua.rytm.app.bank.TxPrefill(isIncome = owedToMe, amount = paid, currency = cd.currency, comment = comment, category = category)
                                app.pendingLaunchAction.value = ua.rytm.app.MainActivity.ACTION_NEW_TRANSACTION
                            }) { Text(stringResource(R.string.debt_record_in_finance)) }
                        }
                    }
                }
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewEntrySheet(viewModel: DebtViewModel, cd: Debt) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Rytm 3.0 step 6: a payment, interest charged on the balance, or a new
    // amount agreed without money moving. Interest only for a loan with a rate.
    var kind by rememberSaveable { mutableStateOf(DebtEntryKind.PAYMENT) }
    var amount by rememberSaveable { mutableStateOf("") }
    var balance by rememberSaveable { mutableStateOf("") }
    // Either sum can be typed; the other follows it until the user types
    // that one too (outside review, 2026-11-27: the balance followed the
    // payment, but a balance read off a statement left the payment empty).
    var amountAuto by rememberSaveable { mutableStateOf(false) }
    var balanceAuto by rememberSaveable { mutableStateOf(false) }
    var date by rememberSaveable { mutableStateOf(todayLabel()) }
    // Only for a loan saved without its amount (older data): asked here, saved with the payment.
    val askStart = viewModel.needsStartAmount(cd)
    var start by rememberSaveable { mutableStateOf("") }
    val startArg = if (askStart) start else null
    var submitted by rememberSaveable { mutableStateOf(false) }
    // On by default: a repayment is also money leaving (or reaching) a wallet,
    // and recording it twice by hand is what the owner asked to drop.
    var alsoInFinance by rememberSaveable { mutableStateOf(true) }
    val app = ua.rytm.app.ui.rytmApp()
    val financeComment = stringResource(if (cd.owedToMe) R.string.debt_finance_comment_owed else R.string.debt_finance_comment_owe, cd.name)
    val financeCategory = stringResource(R.string.debt_finance_category)
    val isPayment = kind == DebtEntryKind.PAYMENT
    val isAdjust = kind == DebtEntryKind.ADJUST
    val monthlyInterest = DebtInterest.monthly(cd.currentBalance(), cd.rate)
    val kinds = buildList {
        add(DebtEntryKind.PAYMENT)
        if (cd.rate > 0) add(DebtEntryKind.INTEREST)
        add(DebtEntryKind.ADJUST)
    }
    // Per-field validation, marked on the field itself: the sheet used to
    // accept anything and only report a problem after the save round-trip.
    val amountInvalid = submitted && !isAdjust && parsePlainDebtAmount(amount) == null
    val balanceInvalid = submitted && (if (isAdjust) parsePlainDebtAmount(balance) == null else balance.isNotBlank() && parsePlainDebtAmount(balance) == null)
    val startInvalid = submitted && askStart && (ua.rytm.app.ui.screens.finance.parseMoneyInput(start) ?: 0.0) <= 0.0
    // What the entry does to the balance, for the button: «Записати · −500 ₴».
    val change: Double? = when (kind) {
        DebtEntryKind.ADJUST -> parsePlainDebtAmount(balance)?.let { kotlin.math.round((it - cd.currentBalance()) * 100) / 100 }?.takeIf { it != 0.0 }
        DebtEntryKind.INTEREST -> parsePlainDebtAmount(amount)
        else -> parsePlainDebtAmount(amount)?.let { -it }
    }

    RytmModalBottomSheet(onDismissRequest = viewModel::closeNewEntrySheet, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
            RytmSheetTitle(stringResource(when (kind) {
                DebtEntryKind.INTEREST -> R.string.debt_new_interest
                DebtEntryKind.ADJUST -> R.string.debt_new_adjust
                else -> if (cd.owedToMe) R.string.debt_new_repayment else R.string.debt_new_payment
            }))
            // A loan with no amount yet takes a payment first; its kinds come after.
            if (!askStart) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
            ) {
                kinds.forEach { k ->
                    ua.rytm.app.ui.components.RytmFilterChip(
                        selected = kind == k,
                        onClick = {
                            if (kind != k) {
                                kind = k
                                submitted = false
                                amountAuto = false
                                if (k == DebtEntryKind.INTEREST && monthlyInterest > 0) {
                                    // The month's interest on the current balance, ready to confirm.
                                    amount = formatDebtNumber(monthlyInterest)
                                    balance = viewModel.autoFillBalance(amount, null, k)
                                    balanceAuto = balance.isNotEmpty()
                                } else {
                                    amount = ""
                                    balance = ""
                                    balanceAuto = false
                                }
                            }
                        },
                        label = { Text(entryKindLabel(k, cd.owedToMe)) },
                        leadingIcon = { Icon(entryKindIcon(k), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
            if (askStart) {
                OutlinedTextField(
                    value = start,
                    onValueChange = { new ->
                        start = new
                        if (amountAuto) amount = viewModel.autoFillAmount(balance, new)
                        else if (balanceAuto || balance.isEmpty()) { balance = viewModel.autoFillBalance(amount, new); balanceAuto = balance.isNotEmpty() }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = startInvalid,
                    supportingText = { Text(stringResource(if (startInvalid) R.string.debt_start_required else R.string.debt_start_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    label = { Text(stringResource(if (cd.owedToMe) R.string.debt_total_owed else R.string.debt_total_owe)) },
                    suffix = { Text(currencySymbol(cd.currency)) },
                )
            }
            if (!isAdjust) OutlinedTextField(
                value = amount,
                onValueChange = { new ->
                    amount = new
                    amountAuto = false
                    if (balanceAuto || balance.isEmpty()) { balance = viewModel.autoFillBalance(new, startArg, kind); balanceAuto = balance.isNotEmpty() }
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = amountInvalid,
                supportingText = when {
                    amountInvalid -> ({ Text(stringResource(R.string.validation_invalid_amount)) })
                    amountAuto && amount.isNotEmpty() -> ({ Text(stringResource(R.string.debt_auto_from_balance)) })
                    else -> null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                label = { Text(stringResource(when {
                    kind == DebtEntryKind.INTEREST -> R.string.debt_interest_amount
                    cd.owedToMe -> R.string.debt_repayment_amount
                    else -> R.string.debt_payment_amount
                })) },
                suffix = { Text(currencySymbol(cd.currency)) },
            )
            OutlinedTextField(
                value = balance,
                onValueChange = { new ->
                    balance = new
                    balanceAuto = false
                    if (!isAdjust && (amountAuto || amount.isEmpty())) { amount = viewModel.autoFillAmount(new, startArg, kind); amountAuto = amount.isNotEmpty() }
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = balanceInvalid,
                supportingText = when {
                    balanceInvalid -> ({ Text(stringResource(R.string.validation_invalid_amount)) })
                    isAdjust && change != null -> ({ Text(stringResource(R.string.debt_adjust_change, "${formatSignedMoney(change)} ${currencySymbol(cd.currency)}")) })
                    balanceAuto && balance.isNotEmpty() -> ({ Text(stringResource(R.string.debt_auto_from_payment)) })
                    else -> null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                label = { Text(stringResource(R.string.debt_new_balance)) },
                suffix = { Text(currencySymbol(cd.currency)) },
            )
            DatePickerField(value = date, onValueChange = { date = it }, label = stringResource(R.string.date_label), modifier = Modifier.fillMaxWidth(), allowEmpty = false)
            when (kind) {
                DebtEntryKind.INTEREST -> Text(
                    if (monthlyInterest > 0) stringResource(R.string.debt_interest_hint, formatDebtNumber(cd.rate), "${formatMoney(monthlyInterest)} ${currencySymbol(cd.currency)}")
                    else stringResource(R.string.debt_interest_hint_plain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DebtEntryKind.ADJUST -> Text(stringResource(R.string.debt_adjust_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Only a payment moves money through a wallet.
            if (isPayment) Row(
                Modifier.fillMaxWidth().toggleable(value = alsoInFinance, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { alsoInFinance = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = RytmSpacing.md)) {
                    Text(stringResource(R.string.debt_also_finance), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(if (cd.owedToMe) R.string.debt_also_finance_hint_owed else R.string.debt_also_finance_hint_owe), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(checked = alsoInFinance, onCheckedChange = null, colors = ua.rytm.app.ui.theme.rytmSwitchColors())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm, Alignment.End)) {
                // Neither button set an explicit shape, so both fell back
                // to M3's own hardcoded "full" (pill) default instead of
                // this app's own RytmRadii.Row (16dp) most other in-dialog
                // Cancel/Confirm pairs use -- Compose Button/OutlinedButton
                // don't actually read their default shape from this app's
                // custom Shapes object, so this needs setting per call site.
                // Also had no spacing at all between the two bordered
                // buttons -- read as one fused pill (flagged live via
                // screenshot). Arrangement.End alone packs children flush;
                // needs an explicit gap, same 8dp used elsewhere in this
                // app's button rows.
                ua.rytm.app.ui.components.RytmOutlinedButton(onClick = viewModel::closeNewEntrySheet, shape = RoundedCornerShape(RytmRadii.Row)) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = {
                        submitted = true
                        if (isAdjust) {
                            if (parsePlainDebtAmount(balance) != null) viewModel.addEntry("", balance, date, null, kind)
                        } else {
                            val paid = parsePlainDebtAmount(amount)
                            val startOk = !askStart || (ua.rytm.app.ui.screens.finance.parseMoneyInput(start) ?: 0.0) > 0.0
                            if (paid != null && startOk) {
                                viewModel.addEntry(amount, balance, date, startArg, kind)
                                // The sheet closes only when the entry was accepted.
                                if (isPayment && alsoInFinance && !viewModel.newEntrySheetOpen) {
                                    // Opens Finance's form filled in; nothing is saved until the user confirms there.
                                    app.pendingPrefill.value = ua.rytm.app.bank.TxPrefill(
                                        isIncome = cd.owedToMe, amount = paid, currency = cd.currency,
                                        comment = financeComment, category = financeCategory,
                                    )
                                    app.pendingLaunchAction.value = ua.rytm.app.MainActivity.ACTION_NEW_TRANSACTION
                                }
                            }
                        }
                    },
                    enabled = !viewModel.saving,
                    shape = RoundedCornerShape(RytmRadii.Row),
                ) {
                    Text(
                        if (change != null) stringResource(R.string.debt_record_sum, maskedAmount("${formatSignedMoney(change)} ${currencySymbol(cd.currency)}"))
                        else stringResource(R.string.debt_record),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** "−500" / "+1 250,50": a balance change with its sign (a real minus, not a hyphen). */
private fun formatSignedMoney(v: Double): String = (if (v < 0) "−" else "+") + formatMoney(kotlin.math.abs(v))

@Composable
private fun entryKindLabel(kind: String, owedToMe: Boolean): String = stringResource(when (kind) {
    DebtEntryKind.INTEREST -> R.string.debt_kind_interest
    DebtEntryKind.ADJUST -> R.string.debt_kind_adjust
    else -> if (owedToMe) R.string.debt_kind_repayment else R.string.debt_kind_payment
})

private fun entryKindIcon(kind: String): androidx.compose.ui.graphics.vector.ImageVector = when (kind) {
    DebtEntryKind.INTEREST -> RytmIcons.TrendingUp
    DebtEntryKind.ADJUST -> RytmIcons.Tune
    else -> RytmIcons.CheckCircle
}

/**
 * The due date only reminds when push and the «Борги» type are both on, and
 * both lived in Settings, so a date was set and nothing ever came. The type is
 * switched right here; push itself needs the permission flow in Settings.
 */
@Composable
private fun DueReminderRow() {
    val session = ua.rytm.app.ui.LocalSession.current
    val accountUid = session.accountUid ?: return
    val dataUid = session.dataUid ?: return
    val app = ua.rytm.app.ui.rytmApp()
    val pushFlow = remember(accountUid) { app.settingsStore.isPushEnabled(accountUid) }
    val pushOn by pushFlow.collectAsStateWithLifecycle(initialValue = true)
    val notif: ua.rytm.app.ui.screens.NotificationSettingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        key = "debt-due-$dataUid-${session.profileId}",
        factory = ua.rytm.app.ui.screens.NotificationSettingsViewModel.factory(dataUid, app.pushRepository, session.profileId),
    )
    if (notif.loading) return
    NotifToggleRow(
        title = stringResource(R.string.debt_due_reminder),
        subtitle = stringResource(if (pushOn) R.string.notifications_debt_subtitle else R.string.debt_due_reminder_push_off),
        checked = pushOn && notif.debtAlerts,
        enabled = pushOn && !notif.saving,
        onCheckedChange = notif::onDebtAlertsChanged,
    )
    notif.errorMessageRes?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
