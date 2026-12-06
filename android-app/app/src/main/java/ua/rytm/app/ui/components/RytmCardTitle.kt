package ua.rytm.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight

/**
 * The title inside a card («Прогноз заробітку», «Динаміка за 6 місяців»).
 * UI audit 2026-12-05: headings came in four styles — a grey uppercase-ish
 * label with an icon on Shifts and Loans, a bold title in Analytics, petrol
 * in Settings. Now: a screen section is titleMedium (outside cards), a group
 * label is muted labelLarge (day headers, settings groups), and a card's own
 * title is this.
 */
@Composable
fun RytmCardTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = modifier.semantics { heading() },
    )
}
