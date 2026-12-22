package ua.rytm.app.ui.screens.finance
import ua.rytm.app.ui.theme.RytmSpacing
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ua.rytm.app.ui.components.RytmModalBottomSheet
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import ua.rytm.app.R
import ua.rytm.app.ui.localizedDomainText
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import ua.rytm.app.data.AutoRulesSyncRepository
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.local.AutoRuleEntity
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.theme.RytmRadii
import androidx.compose.runtime.saveable.rememberSaveable
import ua.rytm.app.ui.icons.ExpandLess
import ua.rytm.app.ui.icons.ExpandMore
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.Delete
import ua.rytm.app.ui.icons.Edit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoRulesManagerSheet(repository: FinanceRepository, sync: AutoRulesSyncRepository, uid: String, profileId: String, onDismiss: () -> Unit) {
    val rules by repository.autoRules.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by repository.categoriesByType.collectAsStateWithLifecycle(initialValue = emptyMap())
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by rememberSaveable { mutableStateOf(false) }
    var errorVisible by rememberSaveable { mutableStateOf(false) }
    var createOpen by rememberSaveable { mutableStateOf(false) }
    // App scope + a mutex: edits are serialized instead of dropped while a save is
    // in flight, and a save started as the sheet closes still completes.
    val appScope = (androidx.compose.ui.platform.LocalContext.current.applicationContext as ua.rytm.app.RytmApplication).appScope
    val saveMutex = remember { kotlinx.coroutines.sync.Mutex() }
    fun persist(block: suspend () -> Unit) {
        appScope.launch {
            saveMutex.lock()
            try {
                saving = true
                runCatching { ua.rytm.app.data.LocalWriteLock.mutex.withLock { block(); sync.save(uid, profileId) } }.onFailure { if (it !is kotlinx.coroutines.CancellationException) errorVisible = true }
            } finally { saving = false; saveMutex.unlock() }
        }
    }

    // A rule whose keyword was cleared does nothing and showed as «Нове правило —
    // заповни ключове слово» (A51, 2026-12-06: two such rows). The editor no
    // longer saves a blank keyword; old blank rules are dropped when the sheet opens.
    LaunchedEffect(Unit) {
        val blank = repository.autoRules.first().filter { it.keyword.isBlank() }
        if (blank.isNotEmpty()) persist { blank.forEach { repository.deleteAutoRule(it.id) } }
    }
    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
            RytmSheetTitle(stringResource(R.string.auto_rules_title), subtitle = stringResource(R.string.auto_rules_body))
            if (errorVisible) Text(stringResource(R.string.auto_rules_save_failed), color = MaterialTheme.colorScheme.error)
            if (rules.isEmpty()) Text(stringResource(R.string.auto_rules_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (rules.isNotEmpty()) ua.rytm.app.ui.components.RytmListGroup { rules.forEachIndexed { __i, rule -> if (__i > 0) ua.rytm.app.ui.components.RytmListDivider(inset = RytmSpacing.lg)

                run {
                Column(Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.sm, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                    Row(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.action_edit), role = androidx.compose.ui.semantics.Role.Button, enabled = !saving, onClick = { expandedId = if (expandedId == rule.id) null else rule.id }).padding(start = RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        val isDraft = rule.keyword.isEmpty()
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (isDraft) stringResource(R.string.auto_rules_draft) else stringResource(R.string.auto_rules_summary, rule.keyword, localizedDomainText(rule.category)),
                                fontWeight = if (isDraft) FontWeight.Normal else FontWeight.SemiBold,
                                fontStyle = if (isDraft) FontStyle.Italic else FontStyle.Normal,
                                color = if (isDraft) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(stringResource(if (rule.type == "income") R.string.tx_income else R.string.tx_expense), style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(if (expandedId == rule.id) RytmIcons.ExpandLess else RytmIcons.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (expandedId == rule.id) {
                        RuleEditor(rule, categories, onUpdate = { persist { repository.updateAutoRule(it) } })
                        ua.rytm.app.ui.components.RytmCardDeleteButton(onClick = { pendingDelete = rule.id }, enabled = !saving)
                    }
                }
                }
            } }
            // «+ Додати …» under the list, as in every manager (UI audit 2026-12-06);
            // the sheet closes by a swipe like the others, no separate «Готово».
            ua.rytm.app.ui.components.RytmAddButton(stringResource(R.string.auto_rules_add), enabled = !saving) { createOpen = true }
        }
    }
    if (createOpen) {
        var type by rememberSaveable { mutableStateOf("expense") }
        var keyword by rememberSaveable { mutableStateOf("") }
        var category by rememberSaveable { mutableStateOf("") }
        val options = categories[if (type == "income") TxType.INCOME else TxType.EXPENSE].orEmpty()
        val canCreate = keyword.isNotBlank() && category in options
        ua.rytm.app.ui.components.RytmCreateDialog(
            title = stringResource(R.string.auto_rules_add),
            canCreate = canCreate,
            onCreate = { if (canCreate) { persist { repository.addAutoRule(type, keyword, category) }; createOpen = false } },
            onDismiss = { createOpen = false },
        ) {
            RuleDropdown(R.string.tx_type, listOf("expense", "income"), type, true) { if (it != type) { type = it; category = "" } }
            OutlinedTextField(keyword, { keyword = it }, label = { Text(stringResource(R.string.auto_rules_keyword)) }, placeholder = { Text(stringResource(R.string.auto_rules_example)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            RuleDropdown(R.string.tx_category, options, category, false) { category = it }
        }
    }
    pendingDelete?.let { id ->
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.auto_rules_delete_title),
            body = stringResource(R.string.auto_rules_delete_body),
            busy = saving,
            onConfirm = { persist { repository.deleteAutoRule(id) }; pendingDelete = null },
            onDismiss = { pendingDelete = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleEditor(rule: AutoRuleEntity, categories: Map<TxType, List<String>>, onUpdate: (AutoRuleEntity) -> Unit) {
    val type = if (rule.type == "income") TxType.INCOME else TxType.EXPENSE
    RuleDropdown(R.string.tx_type, listOf("expense", "income"), rule.type, true) { newType ->
        val txType = if (newType == "income") TxType.INCOME else TxType.EXPENSE
        onUpdate(rule.copy(type = newType, category = categories[txType]?.firstOrNull().orEmpty()))
    }
    // Local text + debounced save: binding the field straight to the persisted
    // rule dropped keystrokes (each one round-tripped through Room/Firestore —
    // "coffee" typed quickly was saved as "c") and wrote to Firestore per char.
    var keyword by remember(rule.id) { mutableStateOf(rule.keyword) }
    val latestRule by rememberUpdatedState(rule)
    LaunchedEffect(keyword) {
        kotlinx.coroutines.delay(400)
        if (keyword.isNotBlank() && keyword != latestRule.keyword) onUpdate(latestRule.copy(keyword = keyword))
    }
    val latestKeyword by rememberUpdatedState(keyword)
    DisposableEffect(rule.id) {
        // Closing the editor/sheet inside the debounce window must not drop the edit.
        onDispose { if (latestKeyword.isNotBlank() && latestKeyword != latestRule.keyword) onUpdate(latestRule.copy(keyword = latestKeyword)) }
    }
    OutlinedTextField(
        keyword, { keyword = it },
        label = { Text(stringResource(R.string.auto_rules_keyword)) },
        placeholder = { Text(stringResource(R.string.auto_rules_example)) },
        isError = keyword.isBlank(),
        supportingText = if (keyword.isBlank()) { { Text(stringResource(R.string.auto_rules_keyword_required)) } } else null,
        modifier = Modifier.fillMaxWidth(), singleLine = true,
    )
    RuleDropdown(R.string.tx_category, categories[type].orEmpty(), rule.category, false) { onUpdate(rule.copy(category = it)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleDropdown(@StringRes labelRes: Int, options: List<String>, selected: String, typeValues: Boolean, onSelect: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        val selectedText = if (typeValues) stringResource(if (selected == "income") R.string.tx_income else R.string.tx_expense) else localizedDomainText(selected)
        OutlinedTextField(selectedText, {}, readOnly = true, label = { Text(stringResource(labelRes)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) }, modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable))
        ExposedDropdownMenu(open, { open = false }) { options.forEach { value -> DropdownMenuItem(text = { Text(if (typeValues) stringResource(if (value == "income") R.string.tx_income else R.string.tx_expense) else localizedDomainText(value)) }, onClick = { onSelect(value); open = false }) } }
    }
}
