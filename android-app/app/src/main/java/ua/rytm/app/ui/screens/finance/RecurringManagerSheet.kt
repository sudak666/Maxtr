package ua.rytm.app.ui.screens.finance
import ua.rytm.app.ui.theme.tabularNums
import ua.rytm.app.ui.theme.RytmSemantic
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.RytmModalBottomSheet
import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import ua.rytm.app.ui.theme.RytmDimens
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import ua.rytm.app.R
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.components.DatePickerField
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.RecurringSyncRepository
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.theme.RytmRadii
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import ua.rytm.app.ui.icons.ExpandLess
import ua.rytm.app.ui.icons.ExpandMore
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.Close
import ua.rytm.app.ui.icons.Delete
import ua.rytm.app.ui.icons.Edit

// Mirrors js/settings-managers.js's recurring-modal — see
// RecurringManagerViewModel's doc comment for scope. The most field-heavy
// manager sheet in the app so far (type/amount/category/wallet/frequency/
// nextDate/active), same collapsed-summary-row shape as budgets/shift types.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringManagerSheet(
    repository: FinanceRepository,
    syncRepository: RecurringSyncRepository,
    uid: String,
    profileId: String,
    onDismiss: () -> Unit,
    viewModel: RecurringManagerViewModel = viewModel(
        key = "recurring-$uid-$profileId",
        factory = RecurringManagerViewModel.factory(repository, syncRepository, uid, profileId),
    ),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var createOpen by rememberSaveable { mutableStateOf(false) }

    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.md),
        ) {
            RytmSheetTitle(stringResource(R.string.recurring_title), subtitle = stringResource(R.string.recurring_body))

            if (viewModel.isSaving) LinearProgressIndicator(Modifier.fillMaxWidth())
            viewModel.errorMessageRes?.let { messageRes ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(messageRes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = viewModel::consumeError) { Icon(RytmIcons.Close, contentDescription = stringResource(R.string.action_dismiss)) }
                }
            }

            if (viewModel.rows.isEmpty()) {
                Text(stringResource(R.string.recurring_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Owner, 2026-12-08: ten payments as ten separate cards. Now grouped
            // by when they come, as a timeline: the next week, later, paused.
            val today = java.time.LocalDate.now()
            val soon = today.plusDays(7)
            fun dateOf(r: Recurring) = runCatching { java.time.LocalDate.parse(r.nextDate) }.getOrNull()
            val groups = listOf(
                R.string.recurring_group_soon to viewModel.rows.filter { it.active && dateOf(it)?.isAfter(soon) == false },
                R.string.recurring_group_later to viewModel.rows.filter { it.active && dateOf(it)?.isAfter(soon) != false },
                R.string.recurring_group_paused to viewModel.rows.filter { !it.active },
            ).filter { it.second.isNotEmpty() }
            groups.forEach { (header, rows) ->
                ua.rytm.app.ui.components.RytmListGroup(header = if (groups.size > 1) stringResource(header) else null) {
                    rows.forEachIndexed { index, r ->
                        if (index > 0) ua.rytm.app.ui.components.RytmListDivider()
                        androidx.compose.runtime.key(r.id) {
                        RecurringRow(
                            r = r,
                            expanded = viewModel.expandedId == r.id,
                            categoriesByType = viewModel.categoriesByType,
                            wallets = viewModel.wallets,
                            iconOverride = viewModel.categoryIcons[r.category],
                            onToggleEdit = { viewModel.toggleEdit(r.id) },
                            onTypeChange = { viewModel.updateType(r, it) },
                            onAmountChange = { viewModel.updateAmount(r, it) },
                            onCategoryChange = { viewModel.updateCategory(r, it) },
                            onWalletChange = { viewModel.updateWallet(r, it) },
                            onFrequencyChange = { viewModel.updateFrequency(r, it) },
                            onNextDateChange = { viewModel.updateNextDate(r, it) },
                            onActiveChange = { viewModel.updateActive(r, it) },
                            onDelete = { viewModel.requestDelete(r.id) },
                        )
                        }
                    }
                }
            }

            ua.rytm.app.ui.components.RytmAddButton(stringResource(R.string.recurring_add), enabled = !viewModel.isSaving) { createOpen = true }
        }
    }

    if (createOpen) {
        RecurringCreateDialog(
            categoriesByType = viewModel.categoriesByType,
            wallets = viewModel.wallets,
            onDismiss = { createOpen = false },
            onCreate = { type, amount, category, walletId, frequency, start, comment ->
                viewModel.addRecurring(type, amount, category, walletId, frequency, start, comment)
                createOpen = false
            },
        )
    }

    viewModel.pendingDeleteId?.let {
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.recurring_delete_title),
            body = stringResource(R.string.recurring_delete_body),
            busy = viewModel.isSaving,
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }
}

/**
 * «Коли наступна виплата?» from «Пульс»: a recurring income in four fields,
 * without the whole recurring form. It is expected, never recorded by itself
 * (ExpectedIncome), so the date may be approximate.
 */
@Composable
internal fun PayDayDialog(
    categories: List<String>,
    wallets: List<Wallet>,
    onDismiss: () -> Unit,
    onCreate: (amount: Double, category: String, walletId: String, frequency: String, date: java.time.LocalDate) -> Unit,
) {
    val frequencyOptions = listOf("monthly" to stringResource(R.string.frequency_monthly), "weekly" to stringResource(R.string.frequency_weekly))
    var amountText by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(categories.firstOrNull().orEmpty()) }
    var walletId by rememberSaveable { mutableStateOf(wallets.firstOrNull()?.id.orEmpty()) }
    var frequency by rememberSaveable { mutableStateOf("monthly") }
    var date by rememberSaveable { mutableStateOf("") }
    val amount = parseMoneyInput(amountText)
    val day = runCatching { java.time.LocalDate.parse(date) }.getOrNull()
    val canCreate = amount != null && amount > 0 && category in categories && wallets.any { it.id == walletId } && day != null

    ua.rytm.app.ui.components.RytmCreateDialog(
        title = stringResource(R.string.pay_dialog_title),
        canCreate = canCreate,
        onCreate = { if (canCreate) onCreate(amount!!, category, walletId, frequency, day!!) },
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            isError = amountText.isNotBlank() && amount == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            label = { Text(stringResource(R.string.amount_label)) },
            modifier = Modifier.fillMaxWidth(),
        )
        DatePickerField(value = date, onValueChange = { date = it }, label = stringResource(R.string.pay_dialog_date))
        DropdownField(
            label = stringResource(R.string.frequency_label),
            options = frequencyOptions.map { it.second },
            selected = frequencyOptions.first { it.first == frequency }.second,
            onSelect = { label -> frequencyOptions.firstOrNull { it.second == label }?.let { frequency = it.first } },
        )
        if (categories.size > 1) DropdownField(label = stringResource(R.string.tx_category), options = categories, selected = category, onSelect = { category = it })
        if (wallets.size > 1) WalletDropdown(label = stringResource(R.string.wallet_label), wallets = wallets, selectedId = walletId, onSelect = { walletId = it })
        Text(stringResource(R.string.pay_dialog_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Wallet and amount are the user's choice: a guessed first wallet is how bills ended up in «Монети». */
@Composable
private fun RecurringCreateDialog(
    categoriesByType: Map<TxType, List<String>>,
    wallets: List<Wallet>,
    onDismiss: () -> Unit,
    onCreate: (TxType, Double, String, String, String, java.time.LocalDate, String) -> Unit,
) {
    val incomeLabel = stringResource(R.string.tx_income)
    val expenseLabel = stringResource(R.string.tx_expense)
    val frequencyOptions = listOf("daily" to stringResource(R.string.frequency_daily), "weekly" to stringResource(R.string.frequency_weekly), "monthly" to stringResource(R.string.frequency_monthly))
    var type by rememberSaveable { mutableStateOf(TxType.EXPENSE) }
    var amountText by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var walletId by rememberSaveable { mutableStateOf(wallets.singleOrNull()?.id.orEmpty()) }
    var frequency by rememberSaveable { mutableStateOf("monthly") }
    var date by rememberSaveable { mutableStateOf(java.time.LocalDate.now().toString()) }
    var comment by rememberSaveable { mutableStateOf("") }
    val amount = ua.rytm.app.ui.screens.finance.parseMoneyInput(amountText)
    val start = runCatching { java.time.LocalDate.parse(date) }.getOrNull()
    val categories = categoriesByType[type].orEmpty()
    val canCreate = amount != null && amount > 0 && category in categories && wallets.any { it.id == walletId } && start != null

    ua.rytm.app.ui.components.RytmCreateDialog(
        title = stringResource(R.string.recurring_add),
        canCreate = canCreate,
        onCreate = { if (canCreate) onCreate(type, amount!!, category, walletId, frequency, start!!, comment) },
        onDismiss = onDismiss,
    ) {
        DropdownField(
            label = stringResource(R.string.tx_type),
            options = listOf(expenseLabel, incomeLabel),
            selected = if (type == TxType.INCOME) incomeLabel else expenseLabel,
            onSelect = { picked -> val t = if (picked == incomeLabel) TxType.INCOME else TxType.EXPENSE; if (t != type) { type = t; category = "" } },
        )
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            isError = amountText.isNotBlank() && amount == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            label = { Text(stringResource(R.string.amount_label)) },
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownField(label = stringResource(R.string.tx_category), options = categories, selected = category, onSelect = { category = it })
        WalletDropdown(label = stringResource(R.string.wallet_label), wallets = wallets, selectedId = walletId, onSelect = { walletId = it })
        DropdownField(
            label = stringResource(R.string.frequency_label),
            options = frequencyOptions.map { it.second },
            selected = frequencyOptions.first { it.first == frequency }.second,
            onSelect = { label -> frequencyOptions.firstOrNull { it.second == label }?.let { frequency = it.first } },
        )
        DatePickerField(value = date, onValueChange = { date = it }, label = stringResource(R.string.recurring_first_date), allowEmpty = false)
        OutlinedTextField(
            value = comment,
            onValueChange = { comment = it },
            singleLine = true,
            label = { Text(stringResource(R.string.recurring_comment)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.recurring_create_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RecurringRow(
    r: Recurring,
    expanded: Boolean,
    categoriesByType: Map<TxType, List<String>>,
    wallets: List<Wallet>,
    iconOverride: String?,
    onToggleEdit: () -> Unit,
    onTypeChange: (TxType) -> Unit,
    onAmountChange: (Double) -> Unit,
    onCategoryChange: (String) -> Unit,
    onWalletChange: (String) -> Unit,
    onFrequencyChange: (String) -> Unit,
    onNextDateChange: (String) -> Unit,
    onActiveChange: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val incomeLabel = stringResource(R.string.tx_income)
    val expenseLabel = stringResource(R.string.tx_expense)
    val frequencyOptions = listOf("daily" to stringResource(R.string.frequency_daily), "weekly" to stringResource(R.string.frequency_weekly), "monthly" to stringResource(R.string.frequency_monthly))
    val freqLabel = frequencyOptions.firstOrNull { it.first == r.frequency }?.second ?: stringResource(R.string.frequency_monthly)
    // Outside review 2026-11-28: the card's title was «Дохід» / «Витрата» —
    // the icon and the amount's colour already say that — while the name sat
    // in a grey run-on line that wrapped before a «·». Now the name is the
    // title, the amount sits on the right in its colour (monobank's layout),
    // and the line under the name is only how often and when.
    // «Підписки · ChatGPT» repeated «Підписки» on five rows (owner, 2026-12-08):
    // the name leads, the category moves to the grey line.
    val label = CashForecast.eventLabel(r)
    val named = label.startsWith(r.category + " · ")
    val title = if (named) label.removePrefix(r.category + " · ") else localizedDomainText(label)
    // «30.11» this year, «09.01.27» otherwise: with the «Пауза» badge beside it
    // the full «30.11.2026» was cut to «30.11…» (seen on the emulator).
    val nextDate = runCatching {
        val d = java.time.LocalDate.parse(r.nextDate)
        d.format(java.time.format.DateTimeFormatter.ofPattern(if (d.year == java.time.LocalDate.now().year) "dd.MM" else "dd.MM.yy"))
    }.getOrDefault(r.nextDate)
    // The date first: it is what differs between rows and what got cut off;
    // «Щомісяця» stood on every row, so only another frequency is named.
    val meta = listOfNotNull(nextDate, if (named) localizedDomainText(r.category) else null, if (r.frequency != "monthly") freqLabel else null).joinToString(" · ")
    val currency = currencySymbol(wallets.firstOrNull { it.id == r.walletId }?.currency ?: "UAH")
    val cardAmount = ua.rytm.app.ui.maskedAmount((if (r.type == TxType.INCOME) "+" else "\u2212") + formatMoney(r.amount) + "\u00A0" + currency)

    // A row of its group (RytmListGroup draws the container); it opens in place.
    run {
    Column(Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.lg, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.action_edit), role = androidx.compose.ui.semantics.Role.Button, onClick = onToggleEdit), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            // A paused payment is dimmed and badged, so what runs and what waits
            // reads at a glance («на паузі» at the end of a grey line did not).
            val dim = if (r.active) 1f else 0.55f
            Row(
                Modifier.weight(1f).graphicsLayer { alpha = dim },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
            ) {
                CategoryIconBadge(r.category, iconOverride = iconOverride, size = RytmDimens.IconBadge)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (!r.active) Text(
                            stringResource(R.string.recurring_paused_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), androidx.compose.foundation.shape.RoundedCornerShape(RytmRadii.Pill))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    cardAmount,
                    style = MaterialTheme.typography.bodyMedium.tabularNums(),
                    fontWeight = FontWeight.Bold,
                    color = if (r.type == TxType.INCOME) RytmSemantic.income else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            Icon(if (expanded) RytmIcons.ExpandLess else RytmIcons.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                DropdownField(
                    label = stringResource(R.string.tx_type),
                    options = listOf(incomeLabel, expenseLabel),
                    selected = if (r.type == TxType.INCOME) incomeLabel else expenseLabel,
                    onSelect = { onTypeChange(if (it == incomeLabel) TxType.INCOME else TxType.EXPENSE) },
                    modifier = Modifier.weight(1f),
                )

                // Keyed on the id only: keying on r.amount reset the field to the
                // saved, regrouped value 400 ms into typing ("11 000" ↔ "1 100").
                var amountText by remember(r.id) { mutableStateOf(moneyInputText(r.amount)) }
                var amountTextEdited by remember(r.id) { mutableStateOf(false) }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        amountTextEdited = true
                    },
                    isError = amountText.isNotBlank() && parseMoneyEdit(amountText)?.let { it > 0 } != true,
                    supportingText = if (amountText.isNotBlank() && parseMoneyEdit(amountText)?.let { it > 0 } != true) ({ Text(stringResource(R.string.validation_invalid_amount)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text(stringResource(R.string.amount_label)) },
                )
                LaunchedEffect(amountText, amountTextEdited) {
                    if (!amountTextEdited) return@LaunchedEffect
                    delay(400)
                    val parsed = parseMoneyEdit(amountText) ?: return@LaunchedEffect
                    if (parsed > 0 && parsed != r.amount) onAmountChange(parsed)
                }
            }

            DropdownField(
                label = stringResource(R.string.tx_category),
                options = categoriesByType[r.type].orEmpty(),
                selected = r.category,
                onSelect = onCategoryChange,
            )

            WalletDropdown(label = stringResource(R.string.wallet_label), wallets = wallets, selectedId = r.walletId, onSelect = onWalletChange)

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                DropdownField(
                    label = stringResource(R.string.frequency_label),
                    options = frequencyOptions.map { it.second },
                    selected = freqLabel,
                    onSelect = { label -> frequencyOptions.firstOrNull { it.second == label }?.let { onFrequencyChange(it.first) } },
                    modifier = Modifier.weight(1f),
                )

                DatePickerField(
                    value = r.nextDate,
                    onValueChange = onNextDateChange,
                    modifier = Modifier.weight(1f),
                    label = stringResource(R.string.recurring_next_date),
                    allowEmpty = false,
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = r.active, role = Role.Switch, onValueChange = onActiveChange)
                    .semantics(mergeDescendants = true) {}
                    .heightIn(min = RytmDimens.TouchTarget),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.recurring_active), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = r.active, onCheckedChange = null, colors = ua.rytm.app.ui.theme.rytmSwitchColors())
            }

            ua.rytm.app.ui.components.RytmCardDeleteButton(onClick = onDelete)
        }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(label: String, options: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = localizedDomainText(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(localizedDomainText(option)) }, onClick = { onSelect(option); expanded = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletDropdown(label: String, wallets: List<Wallet>, selectedId: String, onSelect: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selected = wallets.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.let { walletOptionLabel(it.name, it.currency) } ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            wallets.forEach { wallet ->
                DropdownMenuItem(
                    text = { Text(walletOptionLabel(wallet.name, wallet.currency)) },
                    onClick = { onSelect(wallet.id); expanded = false },
                )
            }
        }
    }
}
