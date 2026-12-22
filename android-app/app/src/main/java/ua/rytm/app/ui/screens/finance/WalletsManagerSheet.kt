package ua.rytm.app.ui.screens.finance
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.theme.tabularNums
import ua.rytm.app.ui.components.RytmModalBottomSheet
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.border
import ua.rytm.app.R
import ua.rytm.app.ui.theme.RytmDimens
import androidx.lifecycle.viewmodel.compose.viewModel
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.FinanceSyncRepository
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.components.RytmDestructiveConfirm
import androidx.compose.runtime.saveable.rememberSaveable
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.GripVertical
import ua.rytm.app.ui.icons.Close
import ua.rytm.app.ui.icons.Delete
import ua.rytm.app.ui.icons.ExpandLess
import ua.rytm.app.ui.icons.ExpandMore
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip

// Implements FINANCE_SCREEN_SPEC.md §10 — 1:1 with js/settings-managers.js's
// wallets-modal: inline-editable name, currency dropdown, palette picker, two-guard
// delete (last-wallet / in-use), matching UK copy.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletsManagerSheet(
    repository: FinanceRepository,
    syncRepository: FinanceSyncRepository,
    recurringSyncRepository: ua.rytm.app.data.RecurringSyncRepository,
    goalsSyncRepository: ua.rytm.app.data.GoalsSyncRepository,
    uid: String,
    profileId: String,
    onDismiss: () -> Unit,
    viewModel: WalletsManagerViewModel = viewModel(
        key = "wallets-$uid-$profileId",
        factory = WalletsManagerViewModel.factory(repository, syncRepository, recurringSyncRepository, goalsSyncRepository, uid, profileId),
    ),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    var createOpen by rememberSaveable { mutableStateOf(false) }
    var orderOpen by rememberSaveable { mutableStateOf(false) }
    var revealNewWallet by remember { mutableStateOf(false) }

    // A new wallet lands at the end of the list, which may be off screen.
    androidx.compose.runtime.LaunchedEffect(viewModel.wallets.size) {
        if (!revealNewWallet) return@LaunchedEffect
        revealNewWallet = false
        androidx.compose.runtime.withFrameNanos { }
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        // The order is a page of this sheet, not a second sheet over it (2026-12-14):
        // back (arrow or system) returns to the list where it was.
        if (orderOpen) {
            androidx.activity.compose.BackHandler { orderOpen = false }
            WalletOrderPage(viewModel, focusId = null, onBack = { orderOpen = false })
            return@RytmModalBottomSheet
        }
        Column(Modifier.fillMaxWidth().verticalScroll(scrollState).navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
            RytmSheetTitle(stringResource(R.string.wallets_title), subtitle = stringResource(R.string.wallets_body))
            if (viewModel.wallets.size > 1) {
                androidx.compose.material3.TextButton(onClick = { orderOpen = true }) {
                    Icon(RytmIcons.GripVertical, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.wallet_order_open), modifier = Modifier.padding(start = RytmSpacing.sm))
                }
            }


            if (viewModel.wallets.isEmpty()) {
                Text(stringResource(R.string.wallets_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Owner, 2026-12-08: thirteen wallets as thirteen separate cards, the
            // empty ones as tall as the rest. Now one group per kind, in the
            // user's own order, and the empty wallets folded at the bottom.
            val groups = walletGroups(viewModel.wallets, viewModel.balances)
            val showHeaders = groups.size > 1
            var emptyOpen by rememberSaveable { mutableStateOf(false) }
            groups.forEach { group ->
                val folded = group.kind == WalletGroupKind.Empty && !emptyOpen
                ua.rytm.app.ui.components.RytmListGroup(
                    header = if (showHeaders) stringResource(group.kind.label) else null,
                    headerTrailing = if (group.kind == WalletGroupKind.Empty) {
                        @Composable {
                            androidx.compose.material3.TextButton(onClick = { emptyOpen = !emptyOpen }) {
                                Text(group.wallets.size.toString())
                                Icon(if (emptyOpen) RytmIcons.ExpandLess else RytmIcons.ExpandMore, contentDescription = stringResource(if (emptyOpen) R.string.action_collapse else R.string.action_view_all), modifier = Modifier.size(20.dp))
                            }
                        }
                    } else null,
                ) {
                    if (folded) {
                        val names = group.wallets.map { ua.rytm.app.ui.localizedDomainText(it.name) }
                        // One quiet line instead of the rows: the names, so the user
                        // knows what is inside without opening it.
                        ua.rytm.app.ui.components.RytmListRow(
                            title = names.joinToString(" · "),
                            titleWeight = androidx.compose.ui.text.font.FontWeight.Normal,
                            onClick = { emptyOpen = true },
                        )
                    } else group.wallets.forEachIndexed { index, wallet ->
                        if (index > 0) ua.rytm.app.ui.components.RytmListDivider()
                        androidx.compose.runtime.key(wallet.id) {
                            WalletRow(
                                wallet = wallet,
                                balance = viewModel.balances[wallet.id],
                                onRename = { viewModel.renameWallet(wallet, it) },
                                onCurrencyChange = { viewModel.changeCurrency(wallet, it) },
                                onColorChange = { viewModel.changeColor(wallet, it) },
                                onUpdate = viewModel::update,
                                onDelete = { viewModel.requestDelete(wallet.id) },
                            )
                        }
                    }
                }
            }

            ua.rytm.app.ui.components.RytmAddButton(stringResource(R.string.wallet_add)) { createOpen = true }
        }
    }

    if (createOpen) {
        WalletCreateDialog(
            onDismiss = { createOpen = false },
            onCreate = { name, currency, kind, opening ->
                revealNewWallet = true
                viewModel.addWallet(name, currency, kind, opening)
                createOpen = false
            },
        )
    }

    // A dialog, not a line at the top: the delete button is usually far down the list.
    viewModel.errorMessageRes?.let { messageRes ->
        AlertDialog(
            onDismissRequest = viewModel::consumeError,
            text = { Text(stringResource(messageRes)) },
            confirmButton = { ua.rytm.app.ui.components.RytmTextButton(onClick = viewModel::consumeError) { Text(stringResource(R.string.action_ok)) } },
        )
    }

    viewModel.pendingMove?.let { request -> WalletMoveDialog(request, onMove = viewModel::confirmMove, onDismiss = viewModel::cancelMove) }

    viewModel.pendingDeleteId?.let {
        RytmDestructiveConfirm(
            title = stringResource(R.string.wallet_delete_title),
            body = stringResource(R.string.wallet_delete_body),
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }
}

/** Picks where a wallet's operations go before it is deleted. */
@Composable
private fun WalletMoveDialog(request: WalletMoveRequest, onMove: (String) -> Unit, onDismiss: () -> Unit) {
    var selected by rememberSaveable(request.walletId) { mutableStateOf(request.targets.firstOrNull()?.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wallet_move_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                Text(androidx.compose.ui.res.pluralStringResource(R.plurals.wallet_move_body, request.useCount, request.walletName, request.useCount))
                if (request.targets.isEmpty()) {
                    Text(stringResource(R.string.wallet_move_no_target), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                request.targets.forEach { target ->
                    Row(
                        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(RytmRadii.Row)).clickable { selected = target.id }.padding(vertical = RytmSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = selected == target.id, onClick = { selected = target.id })
                        Text(target.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        },
        confirmButton = {
            if (request.targets.isNotEmpty()) {
                ua.rytm.app.ui.components.RytmTextButton(onClick = { selected?.let(onMove) }, enabled = selected != null) {
                    Text(stringResource(R.string.wallet_move_confirm), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = { ua.rytm.app.ui.components.RytmTextButton(onClick = onDismiss) { Text(stringResource(if (request.targets.isEmpty()) R.string.action_ok else R.string.action_cancel)) } },
    )
}

/** Nothing is saved until the user confirms, so a stray tap leaves no placeholder wallet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletCreateDialog(onDismiss: () -> Unit, onCreate: (name: String, currency: String, kind: String, openingBalance: Double) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf("UAH") }
    var kind by rememberSaveable { mutableStateOf("card") }
    var openingText by rememberSaveable { mutableStateOf("") }
    var currencyExpanded by remember { mutableStateOf(false) }
    val opening = if (openingText.isBlank()) 0.0 else openingText.replace(',', '.').toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wallet_new_default)) },
        text = {
            val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.field_name)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
                WalletCurrencyField(currency, currencyExpanded, { currencyExpanded = it }) { currency = it }
                WalletKindChips(kind) { kind = it }
                OutlinedTextField(
                    value = openingText,
                    onValueChange = { openingText = it },
                    singleLine = true,
                    isError = opening == null,
                    label = { Text(stringResource(R.string.wallet_opening_balance)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            androidx.compose.runtime.LaunchedEffect(Unit) { focusRequester.requestFocus() }
        },
        confirmButton = {
            androidx.compose.material3.Button(
                onClick = { opening?.let { onCreate(name, currency, kind, it) } },
                enabled = name.isNotBlank() && opening != null,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(RytmRadii.Row),
            ) { Text(stringResource(R.string.action_add)) }
        },
        dismissButton = {
            ua.rytm.app.ui.components.RytmOutlinedButton(onClick = onDismiss, shape = androidx.compose.foundation.shape.RoundedCornerShape(RytmRadii.Row)) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletCurrencyField(currency: String, expanded: Boolean, onExpandedChange: (Boolean) -> Unit, onPick: (String) -> Unit) {
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = onExpandedChange, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        OutlinedTextField(
            value = currency,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.field_currency)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            CURRENCY_LIST.forEach { code ->
                DropdownMenuItem(text = { Text(code) }, onClick = { onPick(code); onExpandedChange(false) })
            }
        }
    }
}

/** The hint only appears for the kinds it is true of. */
@Composable
private fun WalletKindChips(selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
        WALLET_KINDS.forEach { kind ->
            androidx.compose.material3.FilterChip(
                selected = selected == kind,
                onClick = { onSelect(kind) },
                label = {
                    Text(
                        stringResource(when (kind) { "cash" -> R.string.wallet_kind_cash; "deposit" -> R.string.wallet_kind_deposit; "credit" -> R.string.wallet_kind_credit; "receivable" -> R.string.wallet_kind_receivable; else -> R.string.wallet_kind_card }),
                        maxLines = 1,
                    )
                },
            )
        }
    }
    if (selected in NON_SPENDABLE_WALLET_KINDS) {
        Text(stringResource(R.string.wallet_kind_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // A debt between people also fits the «Позики» tab, which wallets cannot
    // match (due-date reminders, payoff forecast); one debt kept in both is
    // counted twice in «З урахуванням позик» (backlog, owner 2026-12-14).
    when (selected) {
        "receivable" -> R.string.wallet_kind_receivable_hint
        "credit" -> R.string.wallet_kind_credit_hint
        else -> null
    }?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletRow(
    wallet: Wallet,
    balance: Double?,
    onRename: (String) -> Unit,
    onCurrencyChange: (String) -> Unit,
    onColorChange: (Long) -> Unit,
    onUpdate: (Wallet) -> Unit,
    onDelete: () -> Unit,
) {
    var nameText by remember(wallet.id) { mutableStateOf(wallet.name) }
    // Auto-save has no button, so confirm it visibly once the rename lands.
    var justSaved by remember(wallet.id) { mutableStateOf(false) }
    var currencyExpanded by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable(wallet.id) { mutableStateOf(false) }

    // Fields, currency menus and red bins on every row read as one big form:
    // the list only reads, editing opens on the row that was tapped.
    // A row of its group (RytmListGroup draws the container); it opens in place.
    run {
        Column(Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.lg, vertical = RytmSpacing.xs), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = stringResource(R.string.action_edit), role = androidx.compose.ui.semantics.Role.Button) { expanded = !expanded }
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RytmSpacing.md),
            ) {
                // The wallet's icon in its colour, as on the home screen and in the
                // form; both are picked in the open card below.
                Box(Modifier.size(RytmDimens.IconBadge).background(Color(wallet.colorHex).copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(walletIcon(wallet), contentDescription = null, tint = Color(wallet.colorHex), modifier = Modifier.size(18.dp))
                }
                Text(ua.rytm.app.ui.localizedDomainText(if (expanded) nameText else wallet.name), style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                // The balance where a bare «₴» stood on every row (UI audit 2026-12-06);
                // the currency code stays in the currency field when the row is open.
                if (balance != null) Text(
                    ua.rytm.app.ui.maskedAmount((if (balance < 0) "−" else "") + formatMoney(kotlin.math.abs(balance)) + " " + currencySymbol(wallet.currency)),
                    style = MaterialTheme.typography.bodyMedium.tabularNums(),
                    color = if (balance < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Icon(if (expanded) RytmIcons.ExpandLess else RytmIcons.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it; justSaved = false },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.field_name)) },
                    supportingText = if (justSaved) { { Text(stringResource(R.string.field_autosaved), color = ua.rytm.app.ui.theme.RytmSemantic.link) } } else null,
                    // Live-save on every keystroke, matching the PWA's inline <input> with no separate "Save".
                )
                // Commit on unfocus-equivalent: since Compose has no cheap onBlur here, save as the user types
                // (debounce-free, matches the field's small size/low write cost).
                androidx.compose.runtime.LaunchedEffect(nameText) {
                    kotlinx.coroutines.delay(400)
                    if (nameText != wallet.name) {
                        onRename(nameText)
                        justSaved = true
                        kotlinx.coroutines.delay(2000)
                        justSaved = false
                    }
                }
                WalletLookPicker(wallet, onIconChange = { onUpdate(wallet.copy(icon = it)) }, onColorChange = onColorChange)
                WalletCurrencyField(wallet.currency, currencyExpanded, { currencyExpanded = it }, onCurrencyChange)
                WalletAccountingFields(wallet, onUpdate)
                // Apart from the fields, so it can't be hit while editing them.
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    androidx.compose.material3.TextButton(onClick = onDelete, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.action_delete)) }
                }
            }
        }
    }
}

@Composable
private fun WalletAccountingFields(wallet: Wallet, onUpdate: (Wallet) -> Unit) {
    var openingText by remember(wallet.id) { mutableStateOf(if (wallet.openingBalance == 0.0) "" else wallet.openingBalance.toString()) }
    // Saved once the user leaves the field or the wallet closes, not while
    // typing: a pause after «1 0» stored 10 as the balance.
    val commitOpening by androidx.compose.runtime.rememberUpdatedState {
        val amount = if (openingText.isBlank()) 0.0 else parseMoneyInput(openingText)
        if (amount != null && amount.isFinite() && amount != wallet.openingBalance) onUpdate(wallet.copy(openingBalance = amount))
    }
    androidx.compose.runtime.DisposableEffect(wallet.id) { onDispose { commitOpening() } }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    OutlinedTextField(
        value = openingText,
        onValueChange = { openingText = it },
        modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) commitOpening() },
        singleLine = true,
        label = { Text(stringResource(R.string.wallet_opening_balance)) },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { focus.clearFocus() }),
    )
    WalletKindChips(wallet.kind) { onUpdate(wallet.copy(kind = it)) }
    WalletSwitch(R.string.wallet_in_capital, R.string.wallet_in_capital_hint, wallet.inCapital) { onUpdate(wallet.copy(inCapital = it)) }
    WalletSwitch(R.string.wallet_in_stats, R.string.wallet_in_stats_hint, wallet.inStats) { onUpdate(wallet.copy(inStats = it)) }
}

@Composable
private fun WalletSwitch(@androidx.annotation.StringRes title: Int, @androidx.annotation.StringRes hint: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row toggles and TalkBack reads the label with the switch.
    Row(Modifier.fillMaxWidth().heightIn(min = RytmDimens.TouchTarget).toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = null, colors = ua.rytm.app.ui.theme.rytmSwitchColors())
    }
}

/**
 * Icon and colour of one wallet, in the open card (owner, 2026-12-06: three
 * cash wallets shared one icon; the colour hid behind a tap on the dot).
 * The first icon is the kind's own and stores «card», the PWA's default.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WalletLookPicker(wallet: Wallet, onIconChange: (String) -> Unit, onColorChange: (Long) -> Unit) {
    val tint = Color(wallet.colorHex)
    val kindIcon = walletKindIcon(wallet.kind)
    val options = listOf("card" to kindIcon) + WALLET_ICON_KEYS.mapNotNull { key -> walletIconFor(key)?.takeIf { it != kindIcon }?.let { key to it } }
    val current = wallet.icon.takeIf { key -> key.isNotBlank() && walletIconFor(key) != null && walletIconFor(key) != kindIcon } ?: "card"
    val optionLabels = options.indices.map { stringResource(R.string.category_icon_option, it + 1, options.size) }
    Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        Text(stringResource(R.string.wallet_icon), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs), verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
            options.forEachIndexed { index, (key, icon) ->
                val selected = key == current
                Box(
                    Modifier
                        .size(RytmDimens.TouchTarget)
                        .clip(CircleShape)
                        .background(if (selected) tint.copy(alpha = 0.22f) else Color.Transparent, CircleShape)
                        .then(if (selected) Modifier.border(2.dp, tint, CircleShape) else Modifier)
                        .clickable(role = androidx.compose.ui.semantics.Role.RadioButton) { if (!selected) onIconChange(key) }
                        .semantics { contentDescription = optionLabels[index]; this.selected = selected },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = if (selected) tint else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                }
            }
        }
        Text(stringResource(R.string.wallet_color), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs), verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
            PALETTE.forEach { color ->
                val selected = color == wallet.colorHex
                Box(
                    Modifier
                        .size(RytmDimens.TouchTarget)
                        .clip(CircleShape)
                        .clickable(role = androidx.compose.ui.semantics.Role.RadioButton) { if (!selected) onColorChange(color) }
                        .semantics { this.selected = selected },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(28.dp).background(Color(color), CircleShape).then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier))
                }
            }
        }
    }
}

internal enum class WalletGroupKind(@androidx.annotation.StringRes val label: Int) {
    Money(R.string.wallets_group_money),
    Deposit(R.string.wallet_kind_deposit),
    Receivable(R.string.wallet_kind_receivable),
    Credit(R.string.wallet_kind_credit),
    Empty(R.string.wallets_group_empty),
}

internal data class WalletGroup(val kind: WalletGroupKind, val wallets: List<Wallet>)

/**
 * Wallets by kind in the user's own order; wallets at zero go to one folded
 * group at the end, unless every wallet is empty (a new profile), when the
 * kinds stay as they are.
 */
internal fun walletGroups(wallets: List<Wallet>, balances: Map<String, Double>): List<WalletGroup> {
    val empty = wallets.filter { kotlin.math.abs(balances[it.id] ?: 0.0) < 0.005 }
    val foldEmpty = empty.isNotEmpty() && empty.size < wallets.size
    val shown = if (foldEmpty) wallets - empty.toSet() else wallets
    fun kindOf(w: Wallet) = when (w.kind) {
        "deposit" -> WalletGroupKind.Deposit
        "receivable" -> WalletGroupKind.Receivable
        "credit" -> WalletGroupKind.Credit
        else -> WalletGroupKind.Money
    }
    val byKind = shown.groupBy(::kindOf)
    val out = WalletGroupKind.entries.filter { it != WalletGroupKind.Empty }.mapNotNull { k -> byKind[k]?.let { WalletGroup(k, it) } }
    return if (foldEmpty) out + WalletGroup(WalletGroupKind.Empty, empty) else out
}
