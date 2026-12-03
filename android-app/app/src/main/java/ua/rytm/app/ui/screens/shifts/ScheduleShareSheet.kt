package ua.rytm.app.ui.screens.shifts

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ua.rytm.app.R
import ua.rytm.app.data.ScheduleFeedRepository
import ua.rytm.app.ui.components.RytmModalBottomSheet
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.icons.CalendarExport
import ua.rytm.app.ui.icons.Group
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSpacing

private sealed interface FeedState {
    data object Loading : FeedState
    data object None : FeedState
    data class Active(val token: String) : FeedState
    data object Failed : FeedState
}

/**
 * «Поділитися графіком»: this month as a file (any calendar app), or a link
 * that stays up to date for family — shift names only, no pay. The link is
 * offered for the account's own profiles; a shared profile is the owner's to share.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleShareSheet(viewModel: ShiftsViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val session = ua.rytm.app.ui.LocalSession.current
    val repo = ua.rytm.app.ui.rytmApp().scheduleFeedRepository
    val ownProfile = session.ownerUid == null && session.accountUid != null
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<FeedState>(FeedState.Loading) }
    var busy by remember { mutableStateOf(false) }
    if (ownProfile) LaunchedEffect(session.accountUid, session.profileId) {
        state = runCatching { repo.find(session.accountUid!!, session.profileId) }
            .fold({ token -> token?.let { FeedState.Active(it) } ?: FeedState.None }, { FeedState.Failed })
    }
    val fileTitle = stringResource(R.string.shifts_export_calendar)
    val shareTitle = stringResource(R.string.schedule_link_share)

    RytmModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.md),
        ) {
            RytmSheetTitle(stringResource(R.string.schedule_share_title))
            ShareOption(RytmIcons.CalendarExport, stringResource(R.string.schedule_share_file), stringResource(R.string.schedule_share_file_hint)) {
                shareMonthIcs(context, viewModel, fileTitle)
                onDismiss()
            }
            if (ownProfile) {
                Text(stringResource(R.string.schedule_link_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = RytmSpacing.sm))
                Text(stringResource(R.string.schedule_link_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (val s = state) {
                    FeedState.Loading -> Text(stringResource(R.string.common_loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FeedState.Failed -> Text(stringResource(R.string.common_save_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    FeedState.None -> ua.rytm.app.ui.components.RytmOutlinedButton(
                        onClick = {
                            if (busy) return@RytmOutlinedButton
                            busy = true
                            scope.launch {
                                state = runCatching { FeedState.Active(repo.create(session.accountUid!!, session.profileId)) }.getOrElse { FeedState.Failed }
                                busy = false
                            }
                        },
                        shape = RoundedCornerShape(RytmRadii.Row),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.schedule_link_create)) }
                    is FeedState.Active -> {
                        val url = ScheduleFeedRepository.url(s.token)
                        Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        val message = stringResource(R.string.schedule_link_message, url, ScheduleFeedRepository.webcalUrl(s.token))
                        ShareOption(RytmIcons.Group, shareTitle, null) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
                            context.startActivity(Intent.createChooser(send, shareTitle))
                        }
                        ua.rytm.app.ui.components.RytmTextButton(onClick = {
                            if (busy) return@RytmTextButton
                            busy = true
                            scope.launch {
                                state = runCatching { repo.revoke(s.token); FeedState.None }.getOrElse { FeedState.Failed }
                                busy = false
                            }
                        }) { Text(stringResource(R.string.schedule_link_revoke), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(RytmRadii.Row)).clickable(role = Role.Button, onClick = onClick).heightIn(min = RytmDimens.TouchTarget).padding(vertical = RytmSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RytmSpacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
