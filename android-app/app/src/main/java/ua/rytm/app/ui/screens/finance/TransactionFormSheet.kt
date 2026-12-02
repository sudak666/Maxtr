package ua.rytm.app.ui.screens.finance
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.rememberRytmHaptics
import ua.rytm.app.ui.components.RytmModalBottomSheet
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import ua.rytm.app.ui.icons.ChevronRight
import ua.rytm.app.ui.theme.tabularNums
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File
import ua.rytm.app.data.ReceiptOcrRepository
import ua.rytm.app.ui.components.DatePickerField
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import ua.rytm.app.R
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.theme.BlueDark2
import ua.rytm.app.ui.theme.BlueLight2
import ua.rytm.app.ui.theme.GreenDark2
import ua.rytm.app.ui.theme.GreenLight2
import ua.rytm.app.ui.theme.RedDark2
import ua.rytm.app.ui.theme.RedLight2
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSemantic
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.components.fadingEdges
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.saveable.rememberSaveable
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.ArrowDownward
import ua.rytm.app.ui.icons.ArrowUpward
import ua.rytm.app.ui.icons.CameraAlt
import ua.rytm.app.ui.icons.DocumentScanner
import ua.rytm.app.ui.icons.Mic
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.Close
import ua.rytm.app.ui.icons.PhotoLibrary
import ua.rytm.app.ui.icons.SwapHoriz

// Implements FINANCE_SCREEN_SPEC.md §9 — fields, labels, and validation
// mirror js/finance.js's setFinanceType()/readTransactionForm() and
// js/tx-validation.js exactly. Tags are now real (Tag entity + FilterChip
// multi-select, see FinanceViewModel.formSelectedTagIds/toggleFormTag()).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionFormSheet(vm: FinanceViewModel, onDelete: (() -> Unit)? = null) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ocr = remember { ReceiptOcrRepository() }
    // Plain remember: the scan's coroutine dies with the composition, so a
    // saved `true` would leave the button disabled forever after a rotation.
    var ocrBusy by remember { mutableStateOf(false) }
    var ocrMessage by rememberSaveable { mutableStateOf<String?>(null) }
    // Saveable: the camera app often outlives our process, and the photo's
    // URI must survive that to be processed when we come back.
    var cameraUri by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val ocrFound = stringResource(R.string.receipt_found)
    val ocrNotFound = stringResource(R.string.receipt_not_found)
    val ocrFailed = stringResource(R.string.receipt_failed)
    fun processReceipt(uri: android.net.Uri) {
        if (ocrBusy) return
        scope.launch {
            ocrBusy = true
            ocrMessage = null
            try {
                val result = ocr.scan(context, uri)
                result.amount?.let(vm.form::setAmount)
                result.date?.let(vm.form::onDateChange)
                ocrMessage = if (result.amount != null || result.date != null) ocrFound else ocrNotFound
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ocrMessage = ocrFailed
            } finally {
                ocrBusy = false
            }
        }
    }
    var scanSourceOpen by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val submitHaptics = rememberRytmHaptics()
    val largeFont = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f
    val formLocale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val decimalSeparator = remember(formLocale) { java.text.DecimalFormatSymbols.getInstance(formLocale).decimalSeparator }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::processReceipt) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success -> if (success) cameraUri?.let(::processReceipt) }

    var moreOpen by rememberSaveable { mutableStateOf(false) }
    var categoryPickerOpen by rememberSaveable { mutableStateOf(false) }
    var amountFocused by remember { mutableStateOf(false) }
    var tagDialogOpen by rememberSaveable { mutableStateOf(false) }
    if (categoryPickerOpen && vm.form.type != TxType.TRANSFER) CategoryPickerSheet(vm) { categoryPickerOpen = false }
    if (tagDialogOpen) NewTagDialog(onDismiss = { tagDialogOpen = false }, onAdd = { vm.createTagFromForm(it); tagDialogOpen = false })
    val openedDate = remember { vm.form.date }
    val showMore = moreOpen || vm.form.editingTxId != null || vm.form.comment.isNotEmpty() ||
        vm.form.selectedTagIds.isNotEmpty() || vm.form.splits.isNotEmpty() || vm.form.date != openedDate ||
        vm.form.errorField == TxFormField.COMMENT

    RytmModalBottomSheet(onDismissRequest = vm.form::close, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
        // The title and «Скасувати» stay put above the scrolling form
        // (outside review 2026-11-28: scrolled to the date they were cut in
        // half by the sheet's top edge; monobank pins them the same way).
        Row(
            Modifier.fillMaxWidth().padding(start = RytmSpacing.xl, end = RytmSpacing.xl, top = RytmSpacing.sm, bottom = RytmSpacing.xs),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RytmSheetTitle(
                stringResource(if (vm.form.editingTxId != null) R.string.transaction_edit_title else R.string.transaction_new_title),
                modifier = Modifier.weight(1f),
            )
            // Always offered: it used to appear only while editing, so a
            // half-filled new transaction had no visible way back.
            ua.rytm.app.ui.components.RytmTextButton(onClick = vm.form::close) { Text(stringResource(R.string.action_cancel)) }
        }
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {

            TypeSegmentedRow(vm)

            // Design audit 2026-11-26: the sum is the one thing typed every
            // time, so it comes first and big (it was a 16sp outlined field
            // under the wallet). Receipt and voice moved next to it as two
            // round icon buttons instead of a full row of outlined buttons.
            Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                val amountInvalid = vm.form.errorField == TxFormField.AMOUNT
                // A new entry starts in the amount field with the keyboard up —
                // the first thing typed is always the sum.
                val amountFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) {
                    if (vm.form.editingTxId == null && vm.form.amountText.isEmpty()) runCatching { amountFocus.requestFocus() }
                }
                // A TextFieldValue so an operator button leaves the cursor at
                // the end: with a plain String it stayed put, and «2 × 70»
                // came out as «270 ×».
                var amountField by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(vm.form.amountText, androidx.compose.ui.text.TextRange(vm.form.amountText.length))) }
                if (amountField.text != vm.form.amountText) {
                    amountField = androidx.compose.ui.text.input.TextFieldValue(vm.form.amountText, androidx.compose.ui.text.TextRange(vm.form.amountText.length))
                }
                val amountLabel = stringResource(R.string.transaction_amount_currency, currencySymbol(vm.formWalletCurrency))
                Text(amountLabel, style = MaterialTheme.typography.labelMedium, color = if (amountInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                    val amountStyle = MaterialTheme.typography.displayMedium.tabularNums().copy(color = MaterialTheme.colorScheme.onSurface)
                    val calcResult = amountCalcResult(vm.form.amountText, vm.formWalletCurrency)
                    androidx.compose.foundation.text.BasicTextField(
                        value = amountField,
                        onValueChange = { v ->
                            vm.form.onAmountChange(v.text)
                            amountField = if (v.text == vm.form.amountText) v
                            else androidx.compose.ui.text.input.TextFieldValue(vm.form.amountText, androidx.compose.ui.text.TextRange(vm.form.amountText.length))
                        },
                        textStyle = amountStyle,
                        singleLine = true,
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(amountFocus)
                            .onFocusChanged { amountFocused = it.isFocused }
                            .semantics { contentDescription = amountLabel },
                        decorationBox = { inner ->
                            Column {
                                // The currency is in the label above («Сума (₴)»).
                                Box {
                                    if (amountField.text.isEmpty()) Text("0${decimalSeparator}00", style = amountStyle, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                                    inner()
                                }
                                // The result of «2 × 70» stays on the field: a line under it hid behind the keyboard.
                                calcResult?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = RytmSemantic.link) }
                                Spacer(Modifier.height(RytmSpacing.xs))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(if (amountFocused || amountInvalid) 2.dp else 1.dp)
                                        .background(
                                            when {
                                                amountInvalid -> MaterialTheme.colorScheme.error
                                                amountFocused -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.outlineVariant
                                            },
                                        ),
                                )
                            }
                        },
                    )
                    if (vm.form.type != TxType.TRANSFER) {
                        AmountSideButton(RytmIcons.DocumentScanner, stringResource(R.string.receipt_scan), enabled = !ocrBusy) { scanSourceOpen = true }
                        // A new transaction only: one line or voice re-fills the whole form.
                        if (vm.form.editingTxId == null) AmountSideButton(RytmIcons.Mic, stringResource(R.string.quick_entry_button)) { vm.quickEntryOpen = true }
                    }
                }
                val supporting: String? = vm.form.errorRes.takeIf { amountInvalid }?.let { stringResource(it) }
                    ?: vm.form.amountText.takeIf { AmountExpression.isExpression(it) && AmountExpression.evaluate(it) == null }?.let { stringResource(R.string.amount_calc_invalid) }
                    ?: vm.formShiftCost?.let { shifts -> shiftCostText(shifts) }
                    ?: vm.formSalaryMatch?.let { (expected, diff) ->
                        stringResource(
                            R.string.salary_match_hint,
                            ua.rytm.app.ui.maskedAmount("${formatMoney(expected)}\u00A0₴"),
                            ua.rytm.app.ui.maskedAmount((if (diff >= 0) "+" else "−") + formatMoney(kotlin.math.abs(diff)) + "\u00A0₴"),
                        )
                    }
                supporting?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = if (amountInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (ocrBusy) Row(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) { CircularProgressIndicator(Modifier.size(20.dp)); Text(stringResource(R.string.receipt_scanning)) }
                ocrMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                LazyRow(Modifier.padding(top = RytmSpacing.xs), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                    items(listOf(50.0, 100.0, 200.0, 500.0)) { amount ->
                        AssistChip(onClick = { vm.form.setAmount(amount) }, label = { Text(amount.toLong().toString()) })
                    }
                }
            }

            if (scanSourceOpen) {
                // Cancel joins the option list as a muted third row: in
                // AlertDialog's own confirm slot it floated alone, far below.
                AlertDialog(
                    onDismissRequest = { scanSourceOpen = false },
                    title = { Text(stringResource(R.string.receipt_scan)) },
                    text = {
                        Column {
                            ua.rytm.app.ui.components.RytmTextButton(
                                onClick = {
                                    scanSourceOpen = false
                                    val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(dir, "receipt-${System.currentTimeMillis()}.jpg"))
                                    cameraUri = uri
                                    cameraLauncher.launch(uri)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(RytmIcons.CameraAlt, contentDescription = null)
                                Spacer(Modifier.width(RytmSpacing.sm))
                                Text(stringResource(R.string.receipt_camera), modifier = Modifier.weight(1f))
                            }
                            ua.rytm.app.ui.components.RytmTextButton(
                                onClick = { scanSourceOpen = false; galleryLauncher.launch("image/*") },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(RytmIcons.PhotoLibrary, contentDescription = null)
                                Spacer(Modifier.width(RytmSpacing.sm))
                                Text(stringResource(R.string.receipt_gallery), modifier = Modifier.weight(1f))
                            }
                            HorizontalDivider(Modifier.padding(vertical = RytmSpacing.xs))
                            ua.rytm.app.ui.components.RytmTextButton(
                                onClick = { scanSourceOpen = false },
                                modifier = Modifier.fillMaxWidth(),
                                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            ) {
                                Text(stringResource(R.string.action_cancel), modifier = Modifier.weight(1f))
                            }
                        }
                    },
                    confirmButton = {},
                )
            }

            if (vm.form.type != TxType.TRANSFER) {
                val categories = vm.categoriesByType[vm.form.type].orEmpty()
                if (categories.isNotEmpty()) {
                    // One control for the category, not chips plus a row that
                    // repeated the same choice. The chosen category always
                    // leads (with its subcategory), then the frequent ones,
                    // then «Усі категорії» for the full picker.
                    val selected = vm.form.category ?: categories.first()
                    // A new account has no history yet: without chips the default category went unnoticed.
                    val frequent = vm.formFrequentCategories.takeIf { it.size >= 2 } ?: categories.take(6)
                    val chips = listOf(selected) + frequent.filter { it != selected }
                    val fadeState = androidx.compose.foundation.lazy.rememberLazyListState()
                    LazyRow(state = fadeState, modifier = Modifier.fadingEdges(fadeState), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                        items(chips, key = { it }) { cat ->
                            val sub = vm.form.subcategory.takeIf { cat == selected }
                            ua.rytm.app.ui.components.RytmFilterChip(
                                selected = cat == selected,
                                onClick = { if (cat == selected) categoryPickerOpen = true else vm.form.onCategoryChange(cat) },
                                label = { Text(localizedDomainText(cat) + (sub?.let { " › " + localizedDomainText(it) } ?: "")) },
                                leadingIcon = if (cat == selected) ({ CategoryIconBadge(cat, vm.categoryIcons[cat], size = 22.dp) }) else null,
                            )
                        }
                        item(key = "all-categories") {
                            AssistChip(
                                onClick = { categoryPickerOpen = true },
                                label = { Text(stringResource(R.string.category_all)) },
                                trailingIcon = { Icon(RytmIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }

            val walletLabel = when (vm.form.type) {
                TxType.INCOME -> stringResource(R.string.wallet_label)
                TxType.EXPENSE -> stringResource(R.string.transaction_wallet_expense)
                TxType.TRANSFER -> stringResource(R.string.transaction_wallet_source)
            }
            WalletDropdown(label = walletLabel, wallets = vm.wallets, selectedId = vm.form.walletId, onSelect = vm.form::onWalletChange)
            val balanceAfter = vm.formBalanceAfter
            balanceAfter?.let { BalanceAfterLine(it.source, it.sourceCurrency) }

            if (vm.form.type == TxType.TRANSFER) {
                WalletDropdown(label = stringResource(R.string.transaction_wallet_target), wallets = vm.wallets, selectedId = vm.form.targetWalletId, onSelect = vm.form::onTargetWalletChange)
                balanceAfter?.target?.let { BalanceAfterLine(it, balanceAfter.targetCurrency ?: "UAH") }
                vm.formTransferHint?.let { hint ->
                    Text(
                        text = if (hint.isWarning) stringResource(R.string.transaction_wallet_same) else stringResource(R.string.transaction_conversion_hint, hint.sourceText, hint.targetText),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hint.isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Between currencies: the bank's real sum, if it differs from the rate.
                vm.formReceivedSuggestion?.let { suggestion ->
                    OutlinedTextField(
                        value = vm.form.receivedText,
                        onValueChange = vm.form::onReceivedChange,
                        label = { Text(stringResource(R.string.transaction_received, currencySymbol(vm.formTargetCurrency))) },
                        placeholder = { Text(suggestion) },
                        supportingText = { Text(stringResource(R.string.transaction_received_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (vm.form.type != TxType.TRANSFER) {
                val categories = vm.categoriesByType[vm.form.type].orEmpty()
                if (showMore && vm.form.canSplit && categories.size >= 2) SplitPartsEditor(vm, categories)
            }

            // Daily entries need amount and category only. Anything already
            // filled (editing, voice, receipt) stays visible.
            if (showMore) {
                DatePickerField(value = vm.form.date, onValueChange = vm.form::onDateChange, label = stringResource(R.string.date_label), modifier = Modifier.fillMaxWidth(), allowEmpty = false)
                val commentInvalid = vm.form.errorField == TxFormField.COMMENT
                OutlinedTextField(
                    value = vm.form.comment,
                    onValueChange = vm.form::onCommentChange,
                    label = { Text(stringResource(R.string.comment_label)) },
                    placeholder = { Text(stringResource(R.string.transaction_comment_hint)) },
                    isError = commentInvalid,
                    // The counter used to be a loose Text under the field: not
                    // aligned to M3's own supporting-text metrics, and not read by
                    // TalkBack as part of the field.
                    supportingText = {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(vm.form.errorRes?.takeIf { commentInvalid }?.let { stringResource(it) } ?: "")
                            // Only near the limit: an always-on 0/500 is noise in a form opened daily.
                            if (vm.form.comment.length > TX_COMMENT_MAX - 100) Text("${vm.form.comment.length}/$TX_COMMENT_MAX")
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus(); vm.submitForm() }),
                    modifier = Modifier.fillMaxWidth(),
                )

                run {
                    val fadeState = androidx.compose.foundation.lazy.rememberLazyListState()
                    LazyRow(state = fadeState, modifier = Modifier.fadingEdges(fadeState), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                        // A new user had no way to make a first tag from here: the row only appeared once tags existed.
                        item {
                            AssistChip(
                                onClick = { tagDialogOpen = true },
                                label = { Text(stringResource(R.string.tag_new)) },
                                leadingIcon = { Icon(RytmIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            )
                        }
                        items(vm.tags) { tag ->
                            ua.rytm.app.ui.components.RytmFilterChip(
                                selected = tag.id in vm.form.selectedTagIds,
                                onClick = { vm.form.toggleTag(tag.id) },
                                label = { Text(tag.name) },
                            )
                        }
                    }
                }
            } else {
                ua.rytm.app.ui.components.RytmTextButton(onClick = { moreOpen = true }, modifier = Modifier.fillMaxWidth().heightIn(min = RytmDimens.TouchTarget)) {
                    Text(stringResource(R.string.transaction_more_fields))
                }
            }
        }
        // Pinned outside the scroll: it used to sit below every field, out of
        // sight behind the keyboard, on the form opened most often.
        Column(Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            // Pinned with the button: in the scroll they sat under the keyboard.
            if (amountFocused) OperatorRow(onOperator = vm.form::appendOperator)
            // Only the errors that do not belong to a visible field land here
            // now; everything else is marked on the field itself.
            if (vm.form.errorField == null || vm.form.errorField == TxFormField.WALLET ||
                vm.form.errorField == TxFormField.TARGET_WALLET || vm.form.errorField == TxFormField.CATEGORY ||
                vm.form.errorField == TxFormField.DATE
            ) {
                vm.form.errorRes?.let { errorRes ->
                    Text(stringResource(errorRes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }

            Button(onClick = { submitHaptics.confirm(); vm.submitForm() }, enabled = !vm.isSaving, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(RytmRadii.Row)) {
                Text(stringResource(if (vm.isSaving) R.string.action_saving else if (vm.form.editingTxId != null) R.string.action_save_changes else R.string.transaction_add))
            }
            if (onDelete != null && vm.form.editingTxId != null) {
                ua.rytm.app.ui.components.RytmTextButton(
                    onClick = onDelete,
                    enabled = !vm.isSaving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = RytmDimens.TouchTarget),
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            }
        }
        }
    }
}

@Composable
private fun TypeSegmentedRow(vm: FinanceViewModel) {
    // Was a local isDark check with its own color pairs; now the shared
    // semantic layer, whose light tones also clear 4.5:1 against this
    // segment's own tinted wash (#059669 on it was 3.43:1).
    val isDark = RytmSemantic.isDark
    val typeHaptics = rememberRytmHaptics()
    val largeFont = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f
    val options = listOf(
        TransactionTypeOption(TxType.INCOME, stringResource(R.string.tx_income), RytmIcons.ArrowUpward, RytmSemantic.income),
        TransactionTypeOption(TxType.EXPENSE, stringResource(R.string.tx_expense), RytmIcons.ArrowDownward, MaterialTheme.colorScheme.onSurface),
        TransactionTypeOption(TxType.TRANSFER, stringResource(R.string.tx_transfer), RytmIcons.SwapHoriz, if (isDark) BlueDark2 else BlueLight2),
    )
    // A segmented control (design pass 2026-10-20): one quiet track, only the
    // selected segment filled. Three permanently tinted outlined buttons were
    // loud, and the selected "Витрата" with its red 2dp border read as an error.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(RytmRadii.Input))
            .padding(RytmSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs),
    ) {
        options.forEach { option ->
            val isSelected = vm.form.type == option.type
            val fill by androidx.compose.animation.animateColorAsState(
                if (isSelected) option.color.copy(alpha = 0.18f) else Color.Transparent,
                animationSpec = ua.rytm.app.ui.motionAwareSpec(androidx.compose.animation.core.tween(160)),
                label = "segment",
            )
            val content = if (isSelected) option.color else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = RytmDimens.TouchTarget)
                    .clip(RoundedCornerShape(RytmRadii.Control))
                    .background(fill)
                    .semantics { selected = isSelected }
                    .clickable(role = Role.RadioButton) {
                        if (!isSelected) typeHaptics.tick()
                        vm.form.onTypeChange(option.type)
                    }
                    .padding(horizontal = RytmSpacing.sm, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // At a large system font the arrow ate the label ("Дохі"): the
                // label alone carries the meaning, and it shrinks rather than cut.
                if (!largeFont) {
                    Icon(option.icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                ua.rytm.app.ui.components.FitText(option.label, style = MaterialTheme.typography.labelLarge, color = content, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

private data class TransactionTypeOption(
    val type: TxType,
    val label: String,
    val icon: ImageVector,
    val color: Color,
)

/** "Баланс після: 417,09\u00A0₴" under a wallet field, as a bank statement shows it. */
/**
 * One receipt, several categories: each part becomes its own entry with the
 * same date/wallet/comment/tags; the form's own category keeps the rest.
 * Plain entries on purpose — no new field, so the PWA and old builds read them as-is.
 */
@Composable
private fun SplitPartsEditor(vm: FinanceViewModel, categories: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        vm.form.splits.forEachIndexed { index, part ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                Box(Modifier.weight(1.3f)) {
                    DropdownField(
                        label = stringResource(R.string.tx_category),
                        options = categories,
                        selected = part.category.takeIf { it in categories } ?: categories.first(),
                        onSelect = { vm.form.updateSplitPart(index, part.copy(category = it)) },
                    )
                }
                OutlinedTextField(
                    value = part.amountText,
                    onValueChange = { vm.form.updateSplitPart(index, part.copy(amountText = it)) },
                    label = { Text(currencySymbol(vm.formWalletCurrency)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.form.removeSplitPart(index) }, modifier = Modifier.size(RytmDimens.TouchTarget)) {
                    Icon(RytmIcons.Close, contentDescription = stringResource(R.string.split_remove))
                }
            }
        }
        vm.form.splitRemainder?.let { rest ->
            val main = ua.rytm.app.ui.localizedDomainText(vm.form.category ?: categories.first())
            Text(
                stringResource(R.string.split_remainder, main, ua.rytm.app.ui.maskedAmount("${formatMoney(rest)}\u00A0${currencySymbol(vm.formWalletCurrency)}")),
                style = MaterialTheme.typography.bodySmall,
                color = if (rest > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
        ua.rytm.app.ui.components.RytmTextButton(onClick = vm.form::addSplitPart, modifier = Modifier.heightIn(min = RytmDimens.TouchTarget)) {
            Icon(RytmIcons.Add, contentDescription = null)
            Spacer(Modifier.width(RytmSpacing.sm))
            Text(stringResource(if (vm.form.splits.isEmpty()) R.string.split_add else R.string.split_add_part))
        }
    }
}

@Composable
private fun BalanceAfterLine(balance: Double, currency: String) {
    val sign = if (balance < 0) "−" else ""
    Text(
        text = stringResource(R.string.transaction_balance_after, ua.rytm.app.ui.maskedAmount("$sign${formatMoney(kotlin.math.abs(balance))}\u00A0${currencySymbol(currency)}")),
        style = MaterialTheme.typography.bodySmall,
        color = if (balance < 0) RytmSemantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = RytmSpacing.lg),
    )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(label: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = localizedDomainText(selected),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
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

/** «+ − × ÷» under the amount: the Decimal keyboard has no operator keys. */
@Composable
private fun OperatorRow(onOperator: (Char) -> Unit) {
    val ops = listOf(
        AmountExpression.PLUS to R.string.amount_op_plus,
        AmountExpression.MINUS to R.string.amount_op_minus,
        AmountExpression.TIMES to R.string.amount_op_times,
        AmountExpression.DIVIDE to R.string.amount_op_divide,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        ops.forEach { (op, label) ->
            val description = stringResource(label)
            androidx.compose.material3.FilledTonalButton(
                onClick = { onOperator(op) },
                modifier = Modifier.weight(1f).heightIn(min = RytmDimens.TouchTarget).semantics { this.contentDescription = description },
                shape = RoundedCornerShape(RytmRadii.Control),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) { Text(op.toString(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics { }) }
        }
    }
}

/** «= 140 ₴» for a finished sum; null for a plain number or an unfinished one. */
@Composable
private fun amountCalcResult(text: String, currency: String): String? {
    if (!AmountExpression.isExpression(text)) return null
    val value = AmountExpression.evaluate(text) ?: return null
    return stringResource(R.string.amount_calc_result, ua.rytm.app.ui.maskedAmount("${formatMoney(value)}\u00A0${currencySymbol(currency)}"))
}

@Composable
private fun NewTagDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tag_new)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 40) name = it },
                label = { Text(stringResource(R.string.tag_new_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onAdd(name) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { ua.rytm.app.ui.components.RytmTextButton(onClick = { onAdd(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_add)) } },
        dismissButton = { ua.rytm.app.ui.components.RytmTextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** "≈ 1,4 зміни роботи" / "≈ 3 зміни роботи" — whole numbers take the plural form. */
@Composable
private fun shiftCostText(shifts: Double): String {
    val rounded = Math.round(shifts * 10) / 10.0
    return when {
        rounded < 0.1 -> stringResource(R.string.transaction_shift_cost_tiny)
        rounded == Math.floor(rounded) -> androidx.compose.ui.res.pluralStringResource(R.plurals.transaction_shift_cost_whole, rounded.toInt(), rounded.toInt())
        else -> stringResource(R.string.transaction_shift_cost, java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(rounded))
    }
}

/** Round tonal icon button beside the amount (receipt, voice). */
@Composable
private fun AmountSideButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    androidx.compose.material3.FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(RytmDimens.TouchTarget),
        colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
    ) { Icon(icon, contentDescription = description) }
}
