package ua.rytm.app.ui.screens.finance

import ua.rytm.app.ui.theme.RytmSpacing
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import ua.rytm.app.ui.icons.ChevronRight
import ua.rytm.app.ui.icons.ChevronLeft
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import ua.rytm.app.ui.theme.tabularNums
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.ui.components.RytmModalBottomSheet
import ua.rytm.app.ui.components.RytmSheetTitle
import ua.rytm.app.ui.icons.Clear
import ua.rytm.app.ui.icons.AutoAwesome
import ua.rytm.app.ui.icons.PieChart
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Share
import ua.rytm.app.ui.maskedAmount
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSemantic
import java.time.YearMonth
import java.time.format.TextStyle

@Composable
private fun monthName(month: YearMonth): String {
    val locale = LocalConfiguration.current.locales[0]
    return month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
}

@Composable
// No-break space: "−1 190,93" and "₴" were split across lines (P5).
internal fun uah(amount: Double): String = maskedAmount("${formatMoney(amount)}\u00A0₴")

/** Shown on Finance in the first week of a month until opened or closed. */
@Composable
fun MonthSummaryCard(summary: MonthSummary, onOpen: () -> Unit, onClose: () -> Unit) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RytmRadii.Card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(start = RytmSpacing.lg, top = RytmSpacing.sm, bottom = RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Icon(RytmIcons.PieChart, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(RytmSpacing.md))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.month_summary_card_title, monthName(summary.month)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(stringResource(R.string.month_summary_card_body, uah(summary.expense)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(RytmDimens.TouchTarget)) {
                Icon(RytmIcons.Clear, contentDescription = stringResource(R.string.action_close), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthSummarySheet(
    summary: MonthSummary,
    onDismiss: () -> Unit,
    onSharePdf: (() -> Unit)? = null,
    onPrevMonth: (() -> Unit)? = null,
    onNextMonth: (() -> Unit)? = null,
    onOpenYear: (() -> Unit)? = null,
    ai: FinanceViewModel.AiInsight? = null,
    aiKey: ((String) -> String)? = null,
    onAskAi: ((lang: String, label: (String) -> String) -> Unit)? = null,
    categoryIcons: Map<String, String> = emptyMap(),
) {
    RytmModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // The month and its arrows stay put while the figures scroll under
        // them (outside review, 2026-12-09: scrolled down, the sheet no longer
        // said which month it showed).
        Row(Modifier.padding(horizontal = RytmSpacing.xl).padding(top = RytmSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { RytmSheetTitle(stringResource(R.string.month_summary_title, monthName(summary.month))) }
            if (onPrevMonth != null) {
                androidx.compose.material3.IconButton(onClick = onPrevMonth) { Icon(RytmIcons.ChevronLeft, contentDescription = stringResource(R.string.month_summary_prev)) }
                androidx.compose.material3.IconButton(onClick = { onNextMonth?.invoke() }, enabled = onNextMonth != null) { Icon(RytmIcons.ChevronRight, contentDescription = stringResource(R.string.month_summary_next)) }
            }
        }
        // A hairline under the pinned header once the content scrolls under it
        // (phone check, 2026-12-10: text slid under the title with no edge).
        // Always laid out, only shown, so nothing shifts by a pixel.
        val scroll = rememberScrollState()
        androidx.compose.material3.HorizontalDivider(
            Modifier.padding(top = RytmSpacing.xs)
                .alpha(if (scroll.canScrollBackward) 1f else 0f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scroll).navigationBarsPadding().padding(horizontal = RytmSpacing.xl, vertical = RytmSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (summary.isEmpty) {
                Text(stringResource(R.string.month_summary_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            // The month's result first, then the story cards and the AI text
            // (owner-approved review, 2026-12-07: the result sat under both).
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(stringResource(R.string.analytics_income_label), uah(summary.income), RytmSemantic.income, Modifier.weight(1f))
                StatTile(stringResource(R.string.analytics_expense_label), uah(summary.expense), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            }
            // The month-over-month change, in the words Finance and Analytics use.
            summary.expenseChangePercent?.let { pct ->
                Text(
                    spendingVsMonthText(pct, summary.month.minusMonths(1), partial = summary.partial, money = uah(kotlin.math.abs(summary.expense - summary.previousExpense))),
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
            SpentShareLine(summary.income, summary.expense)
            MonthStories(summary)
            if (onAskAi != null && aiKey != null) {
                val lang = if (LocalConfiguration.current.locales[0].language == "en") "en" else "uk"
                // Category names as the user sees them (built-ins are localized).
                val labels = summary.allCategories.associate { it.category to localizedDomainText(it.category) }
                AiSummaryCard(ai?.takeIf { it.key == aiKey(lang) }) { onAskAi(lang) { labels[it] ?: it } }
            }
            if (summary.topCategories.isNotEmpty()) {
                // Same days as the line above while the month runs, so the two never disagree.
                val comparable = summary.previousExpense > 0
                SummaryCategoriesHeader(
                    if (!comparable) null
                    else stringResource(if (summary.partial) R.string.month_summary_vs_same_days else R.string.month_summary_vs_previous),
                )
                Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                    summary.topCategories.forEach { c ->
                        SummaryCategoryRow(
                            c.category, categoryIcons[c.category], c.amount,
                            share = if (summary.expense > 0) (c.amount / summary.expense).toFloat() else 0f,
                            delta = categoryDelta(c.amount, c.previousAmount, comparable),
                        )
                    }
                }
            }
            if (onOpenYear != null) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = onOpenYear,
                    modifier = Modifier.fillMaxWidth().heightIn(min = RytmDimens.TouchTarget),
                    shape = RoundedCornerShape(RytmRadii.Row),
                ) {
                    Icon(RytmIcons.AutoAwesome, contentDescription = null)
                    Spacer(Modifier.width(RytmSpacing.sm))
                    Text(stringResource(R.string.year_summary_open))
                }
            }
            // The biggest purchase has its own story card above; repeating it here doubled it.
            if (!summary.isEmpty && onSharePdf != null) {
                ua.rytm.app.ui.components.RytmOutlinedButton(
                    onClick = onSharePdf,
                    modifier = Modifier.fillMaxWidth().heightIn(min = RytmDimens.TouchTarget),
                    shape = RoundedCornerShape(RytmRadii.Row),
                ) {
                    Icon(RytmIcons.Share, contentDescription = null)
                    Spacer(Modifier.width(RytmSpacing.sm))
                    Text(stringResource(R.string.month_report_share))
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}

/** «Витрачено 20 % доходу»: how much of the income the spending took, under «Залишилось». */
@Composable
internal fun SpentShareLine(income: Double, expense: Double) {
    if (income <= 0 || expense <= 0) return
    Text(
        stringResource(R.string.month_summary_spent_share, formatPercent(Math.round(expense / income * 100).toInt())),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** "Explain the month" by Gemini: asked on tap only, since it sends category totals off the phone. */
@Composable
private fun AiSummaryCard(state: FinanceViewModel.AiInsight?, onAsk: () -> Unit) {
    Card(shape = RoundedCornerShape(RytmRadii.Card), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(RytmSpacing.lg), verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RytmIcons.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(RytmSpacing.sm))
                Text(stringResource(R.string.ai_summary_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            when {
                state?.loading == true -> Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(RytmSpacing.sm))
                    Text(stringResource(R.string.ai_summary_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state?.text != null -> {
                    Text(maskedAmount(state.text), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.ai_summary_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> {
                    Text(
                        state?.error?.let { stringResource(it) } ?: stringResource(R.string.ai_summary_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.material3.FilledTonalButton(
                        onClick = onAsk,
                        modifier = Modifier.fillMaxWidth().heightIn(min = RytmDimens.TouchTarget),
                        shape = RoundedCornerShape(RytmRadii.Row),
                    ) {
                        Text(stringResource(if (state?.error != null) R.string.action_retry else R.string.ai_summary_ask))
                    }
                    Text(stringResource(R.string.ai_summary_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun StatTile(label: String, value: String, color: Color, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(RytmRadii.Row), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium.tabularNums(), fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        }
    }
}

/**
 * The month as swipeable "story" cards, one big fact each (Spotify Wrapped /
 * Revolut style), above the detailed figures.
 *
 * Outside review 2026-11-27: the cards used to retell the sheet below them —
 * spent, top category, overspend — so the sheet said everything twice. Now
 * they carry what the tables can't: days without spending, the priciest
 * weekday, the average purchase and the biggest one.
 */
/** One big fact on a story card. */
internal data class Story(val label: String, val value: String, val caption: String?)

@Composable
private fun MonthStories(summary: MonthSummary) {
    val locale = LocalConfiguration.current.locales[0]
    val stories = buildList {
        // «0 з 9» opened the recap with its gloomiest fact on the biggest card
        // (outside review, 2026-12-09): the card only shows a day to be glad of.
        if (summary.days > 0 && summary.noSpendDays > 0) add(Story(
            stringResource(R.string.story_no_spend_days),
            stringResource(R.string.story_no_spend_value, summary.noSpendDays, summary.days),
            if (summary.longestNoSpendRun >= 2) pluralStringResource(R.plurals.story_no_spend_run, summary.longestNoSpendRun, summary.longestNoSpendRun) else null,
        ))
        summary.priciestWeekday?.let { day ->
            add(Story(
                stringResource(R.string.story_priciest_weekday),
                day.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) },
                stringResource(R.string.story_priciest_weekday_avg, uah(summary.priciestWeekdayAverage)),
            ))
        }
        if (summary.expenseCount > 0) add(Story(
            stringResource(R.string.story_average_purchase),
            uah(summary.averageExpense),
            stringResource(R.string.story_expense_count, summary.expenseCount),
        ))
        summary.biggestExpense?.let { t ->
            add(Story(
                stringResource(R.string.story_biggest), maskedAmount("${formatMoney(t.amount)}\u00A0${currencySymbol(t.currency)}"),
                t.comment?.takeIf { it.isNotBlank() } ?: localizedDomainText(t.category),
            ))
        }
    }
    StoryPager(stories)
}

/** Swipeable story cards with indicator dots; the month and year recaps share it. */
@Composable
internal fun StoryPager(stories: List<Story>) {
    if (stories.isEmpty()) return
    val pager = androidx.compose.foundation.pager.rememberPagerState { stories.size }
    Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        // Full bleed: the sheet pads its content by RytmSpacing.xl, so a pager
        // inside it cut the sliding cards off on a hard vertical line 20dp in
        // from the screen edge (read as a hitch on the owner's phone,
        // 2026-12-09). The pager spans the screen and contentPadding keeps the
        // card at rest where it was. The neighbour is kept composed, so the
        // first frame of a swipe doesn't build a page.
        val bleed = RytmSpacing.xl
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            pageSpacing = bleed, // no less than the padding, or the next card peeks in at rest
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = bleed),
            beyondViewportPageCount = 1,
            modifier = Modifier.layout { measurable, constraints ->
                val extra = bleed.roundToPx() * 2
                val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
            }
                // Own layers for the pager and every card: a swipe then only moves
                // recorded cards instead of redrawing the whole sheet each frame
                // (A51 gfxinfo: every late frame was «slow issue draw commands»).
                .graphicsLayer(),
        ) { page ->
            val st = stories[page]
            Column(
                Modifier
                    .graphicsLayer()
                    .fillMaxWidth()
                    .heightIn(min = 150.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(RytmRadii.Card))
                    .padding(RytmSpacing.xl),
                verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm, Alignment.CenterVertically),
            ) {
                val ink = MaterialTheme.colorScheme.onPrimaryContainer
                Text(st.label, style = MaterialTheme.typography.titleSmall, color = ink.copy(alpha = 0.85f))
                // Tabular figures: with proportional ones the narrow «1» left the
                // group space in «1 043,78» looking like no space at all.
                Text(st.value, style = MaterialTheme.typography.displaySmall.tabularNums(), fontWeight = FontWeight.Black, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                st.caption?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        // Every dot sits in a fixed 8dp slot, centred, and only its scale and
        // colour follow the swipe: before, the current dot was 8dp, top-aligned,
        // and the size swap halfway through a swipe nudged the whole row.
        // Its own layer: the dots redraw on every frame of a swipe, and without
        // one that redrew the whole sheet each frame (A51: 18–20 % late frames
        // against 15 % before the dots followed the swipe, 2026-12-09).
        Row(Modifier.fillMaxWidth().graphicsLayer(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            val active = MaterialTheme.colorScheme.primary
            val idle = MaterialTheme.colorScheme.outlineVariant
            repeat(stories.size) { i ->
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .size(6.dp)
                        .drawBehind {
                            val off = (pager.currentPage - i + pager.currentPageOffsetFraction).let { kotlin.math.abs(it) }.coerceIn(0f, 1f)
                            val t = 1f - off
                            drawCircle(androidx.compose.ui.graphics.lerp(idle, active, t), radius = size.minDimension / 2f * (0.75f + 0.25f * t))
                        },
                )
            }
        }
    }
}
