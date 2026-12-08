package ua.rytm.app.ui.screens.finance
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.RytmModalBottomSheet
import androidx.compose.foundation.layout.navigationBarsPadding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import ua.rytm.app.R
import androidx.lifecycle.viewmodel.compose.viewModel
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.TagsSyncRepository
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.components.RytmDestructiveConfirm
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.Close
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

// Mirrors js/finance.js's tags-modal — see TagsManagerViewModel's doc comment for scope.
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun TagsManagerSheet(
    repository: FinanceRepository,
    syncRepository: TagsSyncRepository,
    uid: String,
    profileId: String,
    onDismiss: () -> Unit,
    viewModel: TagsManagerViewModel = viewModel(key = "tags-$uid-$profileId", factory = TagsManagerViewModel.factory(repository, syncRepository, uid, profileId)),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var newName by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Tag?>(null) }

    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        androidx.compose.foundation.layout.Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.md),
        ) {
            RytmSheetTitle(stringResource(R.string.tags_title), subtitle = stringResource(R.string.tags_body))

            viewModel.errorMessageRes?.let { messageRes ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(messageRes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = viewModel::consumeError) { Icon(RytmIcons.Close, contentDescription = stringResource(R.string.action_dismiss)) }
                }
            }

            if (viewModel.tags.isEmpty()) {
                Text(stringResource(R.string.tags_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Owner, 2026-12-08: nine tags took the whole screen as full-width
            // cards. A tag is a short label, so it is a chip; tap to change it.
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
            ) {
                viewModel.tags.forEach { tag ->
                    androidx.compose.runtime.key(tag.id) {
                        TagChip(tag.name, onClick = { editing = tag }) {
                            Box(Modifier.size(12.dp).background(Color(tag.colorHex), CircleShape))
                        }
                    }
                }
                TagChip(stringResource(R.string.tags_new), onClick = { creating = true }, accent = true) {
                    Icon(RytmIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp), tint = ua.rytm.app.ui.theme.RytmSemantic.link)
                }
            }
        }
    }

    if (creating) {
        ua.rytm.app.ui.components.RytmCreateDialog(
            title = stringResource(R.string.tags_new),
            canCreate = newName.isNotBlank(),
            onCreate = { viewModel.addTag(newName); newName = ""; creating = false },
            onDismiss = { newName = ""; creating = false },
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(stringResource(R.string.tags_name)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (newName.isNotBlank()) { viewModel.addTag(newName); newName = ""; creating = false } }),
            )
        }
    }

    editing?.let { tag ->
        var name by rememberSaveable(tag.id) { mutableStateOf(tag.name) }
        var color by rememberSaveable(tag.id) { mutableStateOf(tag.colorHex) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.tags_edit_title)) },
            text = {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.tags_name)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Text(stringResource(R.string.tags_color), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                        PALETTE.forEach { hex ->
                            val selected = hex == color
                            Box(
                                Modifier.size(RytmDimens.TouchTarget).clip(CircleShape)
                                    .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton) { color = hex },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(if (selected) 32.dp else 26.dp).background(Color(hex), CircleShape)
                                        .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                                )
                            }
                        }
                    }
                    androidx.compose.material3.TextButton(
                        onClick = { viewModel.requestDelete(tag.id); editing = null },
                        modifier = Modifier.heightIn(min = RytmDimens.TouchTarget),
                    ) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(
                    onClick = { viewModel.renameTag(tag, name, color); editing = null },
                    enabled = name.isNotBlank(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(RytmRadii.Row),
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                ua.rytm.app.ui.components.RytmOutlinedButton(onClick = { editing = null }, shape = androidx.compose.foundation.shape.RoundedCornerShape(RytmRadii.Row)) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    viewModel.pendingDeleteId?.let { id ->
        RytmDestructiveConfirm(
            title = stringResource(R.string.tags_delete_title),
            body = stringResource(R.string.tags_delete_body),
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }
}

@Composable
private fun TagChip(label: String, onClick: () -> Unit, accent: Boolean = false, leading: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(RytmRadii.Pill),
        color = if (accent) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (accent) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
        ) {
            leading()
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (accent) ua.rytm.app.ui.theme.RytmSemantic.link else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}
