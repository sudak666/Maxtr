package ua.rytm.app.ui.screens.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.ui.components.RytmFilterChip
import ua.rytm.app.ui.components.fadingEdges
import ua.rytm.app.ui.components.formatDayMonth
import ua.rytm.app.ui.icons.CalendarMonth
import ua.rytm.app.ui.icons.GridView
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSpacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// Rytm 3.0 «new operation without dropdowns» (owner, 2026-12-05): every
// choice on the form is one tap on something already visible.

/** Tiles in the category grid besides «Усі»: two rows of four. */
const val CATEGORY_GRID_TILES = 7

/**
 * The categories the grid shows: the chosen one always (it would otherwise
 * vanish when picked from «Усі»), then the frequent ones, at most [tiles].
 */
fun categoryGridItems(selected: String?, frequent: List<String>, tiles: Int = CATEGORY_GRID_TILES): List<String> {
    val head = frequent.take(tiles)
    return if (selected == null || selected in head) head else (head.take(tiles - 1) + selected)
}

/**
 * Categories as a grid of icon tiles, the most used first, «Усі» last. A tap
 * on the chosen tile opens the full picker for its subcategories.
 */
@Composable
internal fun CategoryGrid(
    items: List<String>,
    selected: String?,
    subcategory: String?,
    icons: Map<String, String>,
    onPick: (String) -> Unit,
    onAll: () -> Unit,
) {
    val cells = items.map { it as String? } + null
    Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
        cells.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                row.forEach { cat ->
                    Box(Modifier.weight(1f)) {
                        if (cat == null) {
                            GridTile(
                                label = stringResource(R.string.category_all),
                                chosen = false,
                                onClick = onAll,
                            ) {
                                Box(
                                    Modifier.size(36.dp).clip(RoundedCornerShape(RytmRadii.Compact)),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(RytmIcons.GridView, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            }
                        } else {
                            val chosen = cat == selected
                            GridTile(
                                label = localizedDomainText(cat) + (subcategory?.takeIf { chosen }?.let { " › " + localizedDomainText(it) } ?: ""),
                                chosen = chosen,
                                onClick = { if (chosen) onAll() else onPick(cat) },
                            ) { CategoryIconBadge(cat, icons[cat], size = 36.dp) }
                        }
                    }
                }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun GridTile(label: String, chosen: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val shape = RoundedCornerShape(RytmRadii.Row)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .clip(shape)
            // The app's one «selected» look (UI audit 2026-12-05): the same
            // petrol wash as the wallet and date chips, not a 2dp outline.
            .then(
                if (chosen) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), shape)
                else Modifier,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = chosen }
            .padding(vertical = RytmSpacing.sm, horizontal = RytmSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon()
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (chosen) FontWeight.SemiBold else null,
            color = if (chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Wallets as one scrolling row of chips, the chosen one filled and brought
 * into view. A wrapping row took four lines with ten wallets and pushed the
 * date off the screen (A51, 2026-12-05).
 */
@Composable
internal fun WalletChips(label: String, wallets: List<Wallet>, selectedId: String, onSelect: (String) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(selectedId, wallets.size) {
        val i = wallets.indexOfFirst { it.id == selectedId }
        if (i > 0 && state.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset >= 0 }) state.animateScrollToItem(i)
    }
    Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(state = state, modifier = Modifier.fadingEdges(state), horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            items(wallets, key = { it.id }) { w ->
                RytmFilterChip(
                    selected = w.id == selectedId,
                    onClick = { onSelect(w.id) },
                    label = { Text(walletOptionLabel(w.name, w.currency), maxLines = 1) },
                    leadingIcon = { Icon(walletKindIcon(w.kind), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.heightIn(min = RytmDimens.TouchTarget),
                )
            }
        }
    }
}

/** «Сьогодні · Вчора · Інша дата»: the date is a tap, the calendar only for anything older. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateChips(value: String, today: LocalDate, onChange: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val date = runCatching { LocalDate.parse(value) }.getOrNull() ?: today
    val yesterday = today.minusDays(1)
    val other = date != today && date != yesterday
    FlowRow(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        RytmFilterChip(
            selected = date == today,
            onClick = { onChange(today.toString()) },
            label = { Text(stringResource(R.string.action_today)) },
            modifier = Modifier.heightIn(min = RytmDimens.TouchTarget),
        )
        RytmFilterChip(
            selected = date == yesterday,
            onClick = { onChange(yesterday.toString()) },
            label = { Text(stringResource(R.string.finance_day_yesterday)) },
            modifier = Modifier.heightIn(min = RytmDimens.TouchTarget),
        )
        RytmFilterChip(
            selected = other,
            onClick = { open = true },
            label = { Text(if (other) formatDayMonth(date) else stringResource(R.string.date_other)) },
            leadingIcon = { Icon(RytmIcons.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.heightIn(min = RytmDimens.TouchTarget),
        )
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                Button(
                    onClick = {
                        state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                        open = false
                    },
                    shape = RoundedCornerShape(RytmRadii.Pill),
                ) { Text(stringResource(R.string.action_done), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                ua.rytm.app.ui.components.RytmOutlinedButton(onClick = { open = false }, shape = RoundedCornerShape(RytmRadii.Pill)) {
                    Text(stringResource(R.string.action_cancel), fontWeight = FontWeight.Bold)
                }
            },
        ) {
            DatePicker(state = state, title = null, headline = null, showModeToggle = false)
        }
    }
}
