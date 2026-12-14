package ua.rytm.app.ui.screens.finance
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.RytmModalBottomSheet
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ua.rytm.app.R
import ua.rytm.app.ui.icons.Add
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import ua.rytm.app.ui.localizedDomainText
import androidx.lifecycle.viewmodel.compose.viewModel
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.CategoriesSyncRepository
import ua.rytm.app.ui.theme.RytmDimens
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.theme.RytmRadii
import androidx.compose.runtime.saveable.rememberSaveable
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Close
import ua.rytm.app.ui.icons.Delete
import ua.rytm.app.ui.icons.Edit
import ua.rytm.app.ui.icons.ExpandLess
import ua.rytm.app.ui.icons.ExpandMore
import ua.rytm.app.ui.icons.MoreVert

// Mirrors js/settings-managers.js's categories-modal, including the
// toggleSubcatPanel()/addSubcategory()/deleteSubcategory() subcategory panel
// (icons/budgets still out of scope — see CategoriesManagerViewModel's doc comment).
@androidx.compose.material3.ExperimentalMaterial3Api
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CategoriesManagerSheet(
    repository: FinanceRepository,
    syncRepository: CategoriesSyncRepository,
    uid: String,
    profileId: String,
    onDismiss: () -> Unit,
    viewModel: CategoriesManagerViewModel = viewModel(factory = CategoriesManagerViewModel.factory(repository, syncRepository, uid, profileId)),
) {
    var addingSub by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var newName by rememberSaveable { mutableStateOf("") }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var newSubName by rememberSaveable { mutableStateOf("") }
    var pendingDeleteSub by remember { mutableStateOf<Pair<String, String>?>(null) } // (categoryName, subName)
    var pendingRename by remember { mutableStateOf<Pair<String, String>?>(null) }
    var openMenuId by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingCategory by rememberSaveable { mutableStateOf(false) }
    // Kept out here so the list is where it was after the icon page.
    val listScroll = rememberScrollState()

    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        // The icon picker is a page of this sheet, not a second sheet over it
        // (2026-12-14): back (arrow or system) returns to the list.
        viewModel.iconPickerCategory?.let { category ->
            androidx.activity.compose.BackHandler(onBack = viewModel::closeIconPicker)
            CategoryIconPage(category, onBack = viewModel::closeIconPicker, onSelect = viewModel::selectIcon)
            return@RytmModalBottomSheet
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            // The add row stays pinned: at the end of a long list it sat under the navigation bar.
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(listScroll), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            RytmSheetTitle(stringResource(R.string.categories_title), subtitle = stringResource(R.string.categories_body))

            Row(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                ua.rytm.app.ui.components.RytmFilterChip(selected = viewModel.activeType == TxType.EXPENSE, onClick = { viewModel.setType(TxType.EXPENSE) }, label = { Text(stringResource(R.string.tx_expense)) })
                ua.rytm.app.ui.components.RytmFilterChip(selected = viewModel.activeType == TxType.INCOME, onClick = { viewModel.setType(TxType.INCOME) }, label = { Text(stringResource(R.string.tx_income)) })
            }

            viewModel.errorMessageRes?.let { messageRes ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(messageRes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = viewModel::consumeError) { Icon(RytmIcons.Close, contentDescription = stringResource(R.string.action_dismiss)) }
                }
            }

            ua.rytm.app.ui.components.RytmTextButton(onClick = viewModel::addPresets, modifier = Modifier.heightIn(min = RytmDimens.TouchTarget)) {
                Icon(RytmIcons.Add, contentDescription = null)
                Spacer(Modifier.width(RytmSpacing.sm))
                Text(stringResource(R.string.categories_add_presets))
            }
            viewModel.presetsAdded?.let { n ->
                Text(
                    if (n > 0) androidx.compose.ui.res.pluralStringResource(R.plurals.categories_presets_added, n, n) else stringResource(R.string.categories_presets_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (viewModel.categories.isEmpty()) {
                Text(stringResource(R.string.categories_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Owner, 2026-12-08: thirty categories as thirty cards, an open one
            // in a card inside a card. Now one list; an open category shows its
            // subcategories right under its row.
            if (viewModel.categories.isNotEmpty()) ua.rytm.app.ui.components.RytmListGroup {
            viewModel.categories.forEachIndexed { index, (id, name) ->
                val expanded = viewModel.expandedCategoryName == name
                val subs = viewModel.subcategoriesFor(name)
                if (index > 0) ua.rytm.app.ui.components.RytmListDivider(inset = 68.dp)
                Column(Modifier.fillMaxWidth().background(if (expanded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.18f) else Color.Transparent)) {
                    val subsLabel = stringResource(R.string.subcategories_title)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(onClickLabel = subsLabel, role = Role.Button) { newSubName = ""; addingSub = false; viewModel.toggleExpanded(name) }
                            .padding(start = RytmSpacing.sm, end = RytmSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val iconAction = stringResource(R.string.category_change_icon, localizedDomainText(name))
                        Box(
                            Modifier
                                .size(RytmDimens.TouchTarget)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { viewModel.openIconPicker(name) }
                                .semantics { contentDescription = iconAction },
                            contentAlignment = Alignment.Center,
                        ) {
                            CategoryIconBadge(name, iconOverride = viewModel.categoryIcons[name], size = RytmDimens.IconBadge)
                        }
                        Spacer(Modifier.size(RytmSpacing.md))
                        Text(localizedDomainText(name), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (subs.isNotEmpty()) Text(subs.size.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box {
                            IconButton(onClick = { openMenuId = id }) {
                                Icon(RytmIcons.MoreVert, contentDescription = stringResource(R.string.action_more), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            DropdownMenu(expanded = openMenuId == id, onDismissRequest = { openMenuId = null }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_rename)) },
                                    leadingIcon = { Icon(RytmIcons.Edit, contentDescription = null) },
                                    onClick = { openMenuId = null; pendingRename = id to name },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                                    onClick = { openMenuId = null; pendingDeleteId = id },
                                )
                            }
                        }
                    }
                    if (expanded) {
                        Column(Modifier.fillMaxWidth().padding(start = 68.dp, end = RytmSpacing.lg, bottom = RytmSpacing.md), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                            if (subs.isNotEmpty()) {
                                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    subs.forEach { sub ->
                                        InputChip(
                                            selected = false,
                                            onClick = { pendingDeleteSub = name to sub },
                                            label = { Text(sub) },
                                            trailingIcon = { Icon(RytmIcons.Close, contentDescription = stringResource(R.string.subcategory_delete_title), modifier = Modifier.size(16.dp)) },
                                        )
                                    }
                                }
                            }
                            if (addingSub) {
                                val subFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                                LaunchedEffect(Unit) { runCatching { subFocus.requestFocus() } }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedTextField(
                                        value = newSubName,
                                        onValueChange = { newSubName = it },
                                        label = { Text(stringResource(R.string.subcategory_label)) },
                                        modifier = Modifier.weight(1f).focusRequester(subFocus),
                                        singleLine = true,
                                    )
                                    ua.rytm.app.ui.components.RytmTextButton(onClick = { viewModel.addSubcategory(name, newSubName); newSubName = ""; addingSub = false }, enabled = newSubName.isNotBlank()) { Text(stringResource(R.string.action_add)) }
                                }
                            } else {
                                ua.rytm.app.ui.components.RytmAddButton(stringResource(R.string.subcategory_add)) { addingSub = true }
                            }
                        }
                    }
                }
            }
            }

            // A field always open under the list held space nobody used most of
            // the time; a new category opens its own small form.
            ua.rytm.app.ui.components.RytmAddButton(stringResource(R.string.category_add)) { newName = ""; creatingCategory = true }
            }
        }
    }

    if (creatingCategory) {
        ua.rytm.app.ui.components.RytmCreateDialog(
            title = stringResource(R.string.category_add),
            canCreate = newName.isNotBlank(),
            onCreate = { viewModel.addCategory(newName); newName = ""; creatingCategory = false },
            onDismiss = { creatingCategory = false },
        ) {
            OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text(stringResource(R.string.category_name)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
    }

    pendingRename?.let { (id, initialName) ->
        var editedName by remember(id) { mutableStateOf(initialName) }
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text(stringResource(R.string.category_rename_title)) },
            text = { OutlinedTextField(value = editedName, onValueChange = { editedName = it }, singleLine = true, label = { Text(stringResource(R.string.field_name)) }) },
            confirmButton = {
                Button(onClick = { viewModel.renameCategory(id, editedName); pendingRename = null }, enabled = editedName.trim().isNotEmpty(), shape = RoundedCornerShape(RytmRadii.Row)) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { ua.rytm.app.ui.components.RytmOutlinedButton(onClick = { pendingRename = null }, shape = RoundedCornerShape(RytmRadii.Row)) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    pendingDeleteId?.let { id ->
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.category_delete_title),
            body = stringResource(R.string.category_delete_body),
            onConfirm = { viewModel.deleteCategory(id); pendingDeleteId = null },
            onDismiss = { pendingDeleteId = null },
        )
    }

    pendingDeleteSub?.let { (categoryName, subName) ->
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.subcategory_delete_title),
            body = stringResource(R.string.subcategory_delete_body, subName),
            onConfirm = { viewModel.deleteSubcategory(categoryName, subName); pendingDeleteSub = null },
            onDismiss = { pendingDeleteSub = null },
        )
    }
}

// Mirrors js/settings-managers.js's category-icon-modal
// (renderCategoryIconGrid()/selectCategoryIcon()) — offers every name in
// PICKER_ICONS (window.ICON_NAMES's own set, see that map's doc comment).
// A page of CategoriesManagerSheet with a back arrow; until 2026-12-14 it was
// a second sheet stacked over the manager.
@Composable
private fun CategoryIconPage(category: String, onBack: () -> Unit, onSelect: (String) -> Unit) {
    val icons = PICKER_ICONS

    // Full height, like the list it replaces: the sheet does not jump down.
    Column(Modifier.fillMaxWidth().fillMaxHeight().navigationBarsPadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
        RytmSheetTitle(stringResource(R.string.category_icon_title), subtitle = ua.rytm.app.ui.localizedDomainText(category), onBack = onBack)
        LazyVerticalGrid(
            columns = GridCells.Fixed(6),
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
        ) {
            val entries = icons.entries.toList()
            gridItems(entries) { (name, icon) ->
                Icon(
                    icon,
                    // Keys are internal ids ("trendUp"); TalkBack gets a localized position instead.
                    contentDescription = stringResource(R.string.category_icon_option, entries.indexOfFirst { it.key == name } + 1, entries.size),
                    modifier = Modifier
                        .size(RytmDimens.TouchTarget)
                        .clip(CircleShape)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { onSelect(name) }
                        .padding(10.dp),
                )
            }
        }
    }
}
