package ua.rytm.app.ui.screens

import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.components.RytmModalBottomSheet
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import ua.rytm.app.R
import ua.rytm.app.data.ProfileMeta
import ua.rytm.app.ui.localizedDomainText
import androidx.compose.foundation.layout.imePadding
import ua.rytm.app.ui.components.RytmDestructiveConfirm
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.theme.RytmRadii
import androidx.compose.runtime.saveable.rememberSaveable
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.Check
import ua.rytm.app.ui.icons.Close
import ua.rytm.app.ui.icons.Delete
import ua.rytm.app.ui.icons.Edit
import ua.rytm.app.ui.icons.ExitToApp
import ua.rytm.app.ui.icons.Group
import ua.rytm.app.ui.icons.MoreVert
import ua.rytm.app.ui.icons.Share

// Mirrors js/color-picker.js's profiles-modal (renderProfilesUI()), plus
// (step 32) the "Поділитись поточним профілем"/"Приєднатися за кодом" rows
// from the same modal. A switched-to profile takes effect live: every
// screen already observes its data through Room Flows, so once
// ProfileSyncCoordinator.switchProfile() finishes clearing+resyncing the
// local tables, the currently-open tab just re-renders with the new
// profile's data — no navigation/restart needed, same as the PWA's own
// re-render-in-place after switchProfile().
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesManagerSheet(
    uid: String,
    onDismiss: () -> Unit,
    onSwitched: (String) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = ua.rytm.app.ui.rytmApp()
    val viewModel: ProfilesManagerViewModel = viewModel(factory = ProfilesManagerViewModel.factory(app, uid))
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var newName by rememberSaveable { mutableStateOf("") }
    var creatingProfile by rememberSaveable { mutableStateOf(false) }
    var joiningByCode by rememberSaveable { mutableStateOf(false) }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var joinCode by rememberSaveable { mutableStateOf("") }

    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.md),
        ) {
            RytmSheetTitle(stringResource(R.string.profiles_title), subtitle = stringResource(R.string.profiles_body))

            viewModel.errorMessageRes?.let { messageRes ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(messageRes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = viewModel::consumeError) { Icon(RytmIcons.Close, contentDescription = stringResource(R.string.action_dismiss)) }
                }
            }

            if (viewModel.loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = RytmSpacing.lg), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }

            if (viewModel.profiles.isNotEmpty()) ua.rytm.app.ui.components.RytmListGroup { viewModel.profiles.forEachIndexed { __i, profile -> if (__i > 0) ua.rytm.app.ui.components.RytmListDivider(inset = RytmSpacing.lg)

                ProfileRow(
                    profile = profile,
                    isActive = viewModel.isRowActive(profile),
                    renaming = renamingId == profile.id,
                    onStartRename = { renamingId = profile.id },
                    onRename = { name -> viewModel.renameProfile(profile.id, name); renamingId = null },
                    onCancelRename = { renamingId = null },
                    onSwitch = { viewModel.requestSwitch(profile) },
                    onDelete = { viewModel.requestDelete(profile) },
                    onShare = { viewModel.shareProfile(profile) },
                    onLeave = { viewModel.requestLeave(profile) },
                    onManageMembers = { viewModel.openMembersManager(profile) },
                )
            } }

            // Two always-open fields under the list became two quiet actions
            // with their own small forms (owner, 2026-12-08).
            ua.rytm.app.ui.components.RytmAddButton(stringResource(R.string.profile_new), enabled = !viewModel.loading) { newName = ""; creatingProfile = true }
            ua.rytm.app.ui.components.RytmTextButton(onClick = { joinCode = ""; joiningByCode = true }, enabled = !viewModel.joining) { Text(stringResource(R.string.profile_join_by_code)) }
        }
    }

    if (creatingProfile) {
        ua.rytm.app.ui.components.RytmCreateDialog(
            title = stringResource(R.string.profile_new),
            canCreate = newName.isNotBlank(),
            onCreate = { viewModel.addProfile(newName); newName = ""; creatingProfile = false },
            onDismiss = { creatingProfile = false },
        ) {
            OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text(stringResource(R.string.profile_name)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
    }

    if (joiningByCode) {
        AlertDialog(
            onDismissRequest = { joiningByCode = false },
            title = { Text(stringResource(R.string.profile_join_by_code)) },
            text = { OutlinedTextField(value = joinCode, onValueChange = { joinCode = it }, label = { Text(stringResource(R.string.profile_invite_code)) }, modifier = Modifier.fillMaxWidth(), singleLine = true) },
            confirmButton = {
                androidx.compose.material3.Button(onClick = { viewModel.joinByCode(joinCode); joinCode = ""; joiningByCode = false }, enabled = joinCode.isNotBlank(), shape = androidx.compose.foundation.shape.RoundedCornerShape(ua.rytm.app.ui.theme.RytmRadii.Row)) { Text(stringResource(R.string.profile_join)) }
            },
            dismissButton = { ua.rytm.app.ui.components.RytmOutlinedButton(onClick = { joiningByCode = false }, shape = androidx.compose.foundation.shape.RoundedCornerShape(ua.rytm.app.ui.theme.RytmRadii.Row)) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    viewModel.inviteCode?.let { code ->
        AlertDialog(
            onDismissRequest = viewModel::consumeInviteCode,
            title = { Text(stringResource(R.string.profile_invite_code)) },
            text = { Text(stringResource(R.string.profile_invite_body, code)) },
            confirmButton = { ua.rytm.app.ui.components.RytmTextButton(onClick = viewModel::consumeInviteCode) { Text(stringResource(R.string.action_done)) } },
            // The code had to be retyped by hand into a messenger before.
            dismissButton = {
                val context = androidx.compose.ui.platform.LocalContext.current
                ua.rytm.app.ui.components.RytmTextButton(onClick = {
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Rytm", code))
                }) { Text(stringResource(R.string.action_copy_code)) }
            },
        )
    }

    // These three used to be hand-rolled AlertDialogs with plain TextButton
    // confirms (one of them, delete, even the exact same drift
    // RytmDestructiveConfirm's own doc comment describes finding and fixing
    // once already for "reset profile data"/"delete account" — this file
    // just never got migrated along with those). RytmDestructiveConfirm is
    // this app's one confirm-then-proceed dialog pattern, no exceptions —
    // used even for non-destructive-but-blocking cases like Sign Out.
    viewModel.pendingLeave?.let { profile ->
        RytmDestructiveConfirm(
            title = stringResource(R.string.profile_leave_title),
            body = stringResource(R.string.profile_leave_body, localizedDomainText(profile.name)),
            confirmLabel = stringResource(R.string.profile_leave),
            onConfirm = viewModel::confirmLeave,
            onDismiss = viewModel::cancelLeave,
        )
    }

    viewModel.pendingDeleteId?.let {
        RytmDestructiveConfirm(
            title = stringResource(R.string.profile_delete_title),
            body = stringResource(R.string.profile_delete_body),
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }

    viewModel.pendingSwitch?.let { target ->
        RytmDestructiveConfirm(
            title = stringResource(R.string.profile_switch_title),
            body = stringResource(R.string.profile_switch_body),
            confirmLabel = stringResource(R.string.profile_switch),
            busy = viewModel.switching,
            busyLabel = stringResource(R.string.profile_switching),
            onConfirm = {
                scope.launch {
                    // onSwitched() (which the caller uses to dismiss this
                    // sheet and show a success toast) only fires on a real
                    // success — see confirmSwitch()'s own doc comment for
                    // the real bug this guards against.
                    if (viewModel.confirmSwitch()) onSwitched(target.id)
                }
            },
            onDismiss = viewModel::cancelSwitch,
        )
    }

    viewModel.managingMembersFor?.let { profile ->
        var removeConfirmFor by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = viewModel::closeMembersManager,
            title = { Text(stringResource(R.string.profile_members_title, localizedDomainText(profile.name))) },
            text = {
                val members = viewModel.members
                when {
                    viewModel.membersLoading -> Box(Modifier.fillMaxWidth().padding(vertical = RytmSpacing.lg), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    members == null -> Text(stringResource(R.string.profile_members_not_shared))
                    else -> {
                        val currentUid = uid
                        val others = members.members.filter { it != currentUid }
                        if (others.isEmpty()) {
                            Text(stringResource(R.string.profile_members_empty))
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                                others.forEach { memberUid ->
                                    val role = members.roles[memberUid] ?: "editor"
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        // No cross-account display-name infra exists (this app has no
                                        // contacts/friends list) — a shortened uid is the only real
                                        // identifier available, same as js/color-picker.js's own
                                        // renderSharedMembersList().
                                        Text(memberUid.take(8) + "…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        ua.rytm.app.ui.components.RytmTextButton(onClick = { viewModel.toggleMemberRole(memberUid, role) }) {
                                            Text(stringResource(if (role == "viewer") R.string.profile_role_viewer else R.string.profile_role_editor))
                                        }
                                        IconButton(onClick = { removeConfirmFor = memberUid }) {
                                            Icon(RytmIcons.Delete, contentDescription = stringResource(R.string.profile_member_remove), tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { ua.rytm.app.ui.components.RytmTextButton(onClick = viewModel::closeMembersManager) { Text(stringResource(R.string.action_done)) } },
        )
        removeConfirmFor?.let { memberUid ->
            ua.rytm.app.ui.components.RytmDestructiveConfirm(
                title = stringResource(R.string.profile_member_remove),
                body = stringResource(R.string.profile_member_remove_body),
                confirmLabel = stringResource(R.string.profile_member_remove_action),
                onConfirm = { viewModel.removeMember(memberUid); removeConfirmFor = null },
                onDismiss = { removeConfirmFor = null },
            )
        }
    }
}

@Composable
private fun ProfileRow(
    profile: ProfileMeta,
    isActive: Boolean,
    renaming: Boolean,
    onStartRename: () -> Unit,
    onRename: (String) -> Unit,
    onCancelRename: () -> Unit,
    onSwitch: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onLeave: () -> Unit,
    onManageMembers: () -> Unit,
) {
    if (renaming) {
        var text by remember(profile.id) { mutableStateOf(profile.name) }
        Row(Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.md, vertical = RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f), singleLine = true)
            IconButton(onClick = { onRename(text) }) { Icon(RytmIcons.Check, contentDescription = stringResource(R.string.action_save)) }
            IconButton(onClick = onCancelRename) { Icon(RytmIcons.Close, contentDescription = stringResource(R.string.action_cancel)) }
        }
        return
    }

    // Whole inactive row switches; its card was surfaceContainerLow — the
    // sheet's own color — so it rendered as bare text with no card.
    Surface(
        onClick = onSwitch,
        enabled = !isActive,
        modifier = Modifier.fillMaxWidth(),
        // A row of the group: only the active profile is tinted.
        shape = androidx.compose.ui.graphics.RectangleShape,
        color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else androidx.compose.ui.graphics.Color.Transparent,
    ) {
    Row(Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.lg, vertical = RytmSpacing.md), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            // The "Перемкнути" TextButton + up to 4 IconButtons alongside
            // this column eat most of a narrow screen's width, and without
            // a maxLines cap the name wrapped letter-by-letter into a
            // squeezed vertical sliver instead of truncating (reported
            // live, screenshot: "Max" rendered as "Ma"/"x" stacked).
            Text(
                localizedDomainText(profile.name),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isActive) Text(stringResource(R.string.profile_active), style = MaterialTheme.typography.labelSmall, color = ua.rytm.app.ui.theme.RytmSemantic.link)
                if (profile.isShared) Text(stringResource(R.string.profile_shared), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                // Was a trailing TextButton in the outer Row, vertically
                // centered against the WHOLE row -- for the active row
                // (two lines: name + "Активний") that landed roughly at the
                // name's line, while "Активний" itself sits a line lower,
                // so the two never lined up between rows (flagged live,
                // screenshot). Moved into this same status-line Row so both
                // "Активний" and "Перемкнути" occupy the identical slot.
                // Plain label: the row itself is the button (a TextButton's 48dp
                // min height pushed this line far below the name).
                if (!isActive) Text(stringResource(R.string.profile_switch), style = MaterialTheme.typography.labelSmall, color = ua.rytm.app.ui.theme.RytmSemantic.link)
            }
        }
        if (profile.isShared) {
            IconButton(onClick = onLeave) { Icon(RytmIcons.ExitToApp, contentDescription = stringResource(R.string.profile_leave)) }
        } else {
            // Was 4 separate IconButtons (Share/Members/Rename/Delete)
            // inline, alongside the "Перемкнути" TextButton on non-active
            // rows -- 5 interactive elements left the name column almost no
            // width, truncating a real name down to one letter + ellipsis
            // (flagged live, screenshot: "Stas" showing as "S..."). The
            // active row has none of these and rendered fine, confirming
            // it's this crowding, not the ellipsis logic itself. Collapsed
            // into a single overflow menu, same Box+IconButton+DropdownMenu
            // pattern CategoriesManagerSheet.kt already uses for its own
            // row actions -- "Перемкнути" stays inline since it's the
            // single most common action on a non-active row.
            var menuOpen by remember(profile.id) { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(RytmIcons.MoreVert, contentDescription = stringResource(R.string.action_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.profile_share)) },
                        leadingIcon = { Icon(RytmIcons.Share, contentDescription = null) },
                        onClick = { menuOpen = false; onShare() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.profile_members)) },
                        leadingIcon = { Icon(RytmIcons.Group, contentDescription = null) },
                        onClick = { menuOpen = false; onManageMembers() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.profile_rename)) },
                        leadingIcon = { Icon(RytmIcons.Edit, contentDescription = null) },
                        onClick = { menuOpen = false; onStartRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
        }
    }
    }
}
