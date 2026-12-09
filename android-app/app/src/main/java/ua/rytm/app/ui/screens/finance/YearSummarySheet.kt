package ua.rytm.app.ui.screens.finance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.ui.components.RytmModalBottomSheet
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.icons.AutoAwesome
import ua.rytm.app.ui.icons.ChevronLeft
import ua.rytm.app.ui.icons.ChevronRight
import ua.rytm.app.ui.icons.Clear
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.maskedAmount
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSemantic
import ua.rytm.app.ui.theme.RytmSpacing
import java.time.YearMonth
import java.time.format.TextStyle

@Composable
private fun monthTitle(month: YearMonth): String {
    val locale = LocalConfiguration.current.locales[0]
    return month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
}

/** Shown on Finance from mid-December to the end of January until opened or closed. */
@Composable
fun YearSummaryCard(summary: YearSummary, onOpen: () -> Unit, onClose: () -> Unit) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RytmRadii.Card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(start = RytmSpacing.lg, top = RytmSpacing.sm, bottom = RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Icon(RytmIcons.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(RytmSpacing.md))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.year_summary_card_title, summary.year), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(stringResource(R.string.year_summary_card_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(RytmDimens.TouchTarget)) {
                Icon(RytmIcons.Clear, contentDescription = stringResource(R.string.action_close), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearSummarySheet(
    summary: YearSummary,
    onDismiss: () -> Unit,
    onPrevYear: () -> Unit,
    onNextYear: (() -> Unit)?,
) {
    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { RytmSheetTitle(stringResource(R.string.year_summary_title, summary.year)) }
                IconButton(onClick = onPrevYear) { Icon(RytmIcons.ChevronLeft, contentDescription = stringResource(R.string.action_previous_year)) }
                IconButton(onClick = { onNextYear?.invoke() }, enabled = onNextYear != null) { Icon(RytmIcons.ChevronRight, contentDescription = stringResource(R.string.action_next_year)) }
            }
            if (summary.isEmpty) {
                Text(stringResource(R.string.year_summary_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            if (summary.partial) {
                Text(stringResource(R.string.year_summary_partial, summary.year - 1), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(stringResource(R.string.analytics_income_label), uah(summary.income), RytmSemantic.income, Modifier.weight(1f))
                StatTile(stringResource(R.string.analytics_expense_label), uah(summary.expense), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            }
            summary.expenseChangePercent?.let { pct ->
                val amount = formatPercent(kotlin.math.abs(pct))
                Text(
                    when {
                        pct <= -SAME_PACE_BAND -> stringResource(R.string.year_summary_less, amount, summary.year - 1)
                        pct >= SAME_PACE_BAND -> stringResource(R.string.year_summary_more, amount, summary.year - 1)
                        else -> stringResource(R.string.year_summary_same, summary.year - 1)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        pct <= -SAME_PACE_BAND -> RytmSemantic.income
                        pct >= SAME_PACE_BAND -> RytmSemantic.expense
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            val net = summary.net
            Text(
                stringResource(if (net >= 0) R.string.month_summary_saved else R.string.month_summary_overspent, uah(kotlin.math.abs(net))),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (net >= 0) RytmSemantic.income else RytmSemantic.expense,
            )
            YearStories(summary)
            Text(stringResource(R.string.year_summary_months), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            MonthBars(summary)
            if (summary.topCategories.isNotEmpty()) {
                Text(stringResource(R.string.month_summary_top), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                summary.topCategories.forEach { c ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(localizedDomainText(c.category), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (summary.expense > 0) Text(
                                stringResource(R.string.year_summary_share, formatPercent(Math.round(c.amount / summary.expense * 100).toInt())),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(uah(c.amount), fontWeight = FontWeight.SemiBold)
                            if (c.previousAmount > 0) {
                                val diff = Math.round((c.amount - c.previousAmount) / c.previousAmount * 100).toInt()
                                Text(
                                    stringResource(R.string.year_summary_vs_previous, formatPercent((if (diff >= 0) "+" else "−") + kotlin.math.abs(diff)), summary.year - 1),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.size(RytmSpacing.sm))
        }
    }
}

@Composable
private fun YearStories(summary: YearSummary) {
    val stories = buildList {
        summary.priciestMonth?.let { m ->
            add(Story(stringResource(R.string.story_priciest_month), monthTitle(m.month), stringResource(R.string.story_month_spent, uah(m.expense))))
        }
        summary.cheapestMonth?.let { m ->
            add(Story(stringResource(R.string.story_cheapest_month), monthTitle(m.month), stringResource(R.string.story_month_spent, uah(m.expense))))
        }
        summary.favouritePlace?.let { p ->
            add(Story(stringResource(R.string.story_favourite_place), p.name, pluralStringResource(R.plurals.story_place_visits, p.count, p.count, uah(p.amount))))
        }
        if (summary.days > 0) add(Story(
            stringResource(R.string.story_no_spend_days),
            stringResource(R.string.story_no_spend_value, summary.noSpendDays, summary.days),
            null,
        ))
        summary.savedPercent?.let { pct ->
            add(Story(stringResource(R.string.story_saved_share), formatPercent(pct), stringResource(R.string.story_saved_amount, uah(summary.net))))
        }
        summary.biggestExpense?.let { t ->
            add(Story(
                stringResource(R.string.story_biggest), maskedAmount("${formatMoney(t.amount)} ${currencySymbol(t.currency)}"),
                t.comment?.takeIf { it.isNotBlank() } ?: localizedDomainText(t.category),
            ))
        }
    }
    StoryPager(stories)
}

/** Twelve bars of spending, the priciest one in the accent colour. Amounts stay off the chart (hide-amounts safe). */
@Composable
private fun MonthBars(summary: YearSummary) {
    val locale = LocalConfiguration.current.locales[0]
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.surfaceContainerHighest
    val max = summary.months.maxOf { it.expense }.takeIf { it > 0 } ?: 1.0
    val top = summary.priciestMonth?.month
    val description = summary.priciestMonth?.let { stringResource(R.string.story_priciest_month) + ": " + monthTitle(it.month) }.orEmpty()
    Column(Modifier.semantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val slot = size.width / 12f
            val bar = slot * 0.6f
            summary.months.forEachIndexed { i, m ->
                val h = (m.expense / max).toFloat() * size.height
                val shown = if (m.expense > 0) maxOf(h, 3.dp.toPx()) else 3.dp.toPx()
                drawRoundRect(
                    color = if (m.month == top) accent else muted,
                    topLeft = Offset(i * slot + (slot - bar) / 2f, size.height - shown),
                    size = Size(bar, shown),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = RytmSpacing.xs)) {
            summary.months.forEach { m ->
                Text(
                    // «лип», «сер»: one letter repeated (Л, Л, С, С) said nothing.
                    m.month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.').take(3),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    color = if (m.month == top) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
