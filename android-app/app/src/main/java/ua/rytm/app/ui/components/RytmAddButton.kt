package ua.rytm.app.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ua.rytm.app.ui.icons.Add
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.theme.RytmSpacing

/**
 * «+ Додати …» under a manager's list. UI audit 2026-12-06: Rules and
 * Recurring had a full-width filled bar, Goals and Budgets this quiet link —
 * one look now, so the list, not the button, is what the sheet shows.
 */
@Composable
fun RytmAddButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    RytmTextButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Icon(RytmIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(RytmSpacing.sm))
        Text(label)
    }
}
