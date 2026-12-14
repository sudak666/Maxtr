package ua.rytm.app.ui.components

import ua.rytm.app.ui.theme.RytmSpacing
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.stringResource
import ua.rytm.app.R
import ua.rytm.app.ui.icons.ArrowBack
import ua.rytm.app.ui.icons.RytmIcons
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The one title treatment for every modal bottom sheet.
 *
 * The app previously used three different sizes and two different type roles
 * for the same element — `headlineSmall` (an M3 default, since `headline*`
 * wasn't even defined in Type.kt) in five sheets, `titleLarge` in three,
 * `titleMedium` in three more — with the single most important sheet in the
 * app (the transaction form) getting the smallest of them.
 */
@Composable
fun RytmSheetTitle(
    text: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    centered: Boolean = false,
    // A second page inside the same sheet (no sheet over a sheet, 2026-12-14):
    // a back arrow before the title, its glyph on the content edge.
    onBack: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(bottom = RytmSpacing.xs), horizontalAlignment = if (centered) androidx.compose.ui.Alignment.CenterHorizontally else androidx.compose.ui.Alignment.Start) {
        val title = @Composable { m: Modifier ->
            Text(
                text,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                // Explicit: inherited content color rendered the title muted grey, like a disabled label.
                color = MaterialTheme.colorScheme.onSurface,
                modifier = m.semantics { heading() },
            )
        }
        if (onBack != null) {
            Row(Modifier.offset(x = (-12).dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(RytmIcons.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                title(Modifier)
            }
        } else {
            title(Modifier)
        }
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
