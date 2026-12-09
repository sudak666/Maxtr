package ua.rytm.app.ui.screens.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.theme.RytmSemantic
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.theme.tabularNums

/** A category's change against the comparison period: the text and its colour. */
internal data class CategoryDelta(val text: String, val color: Color)

/**
 * «+45 %», «×6,6» or «нова», coloured like the month's own change line: more
 * spending warm, less spending green. Outside review, 2026-12-09: every
 * change was the same muted grey, so «+565 %» and «−61 %» read alike, and a
 * category with nothing to compare with had no second line at all.
 * [label] wraps the figure: «%1$s до тих самих днів», «%1$s vs 2025».
 * [comparable]: the previous period has any spending at all (otherwise «нова»
 * would be said of every category).
 */
@Composable
internal fun categoryDelta(amount: Double, previous: Double, comparable: Boolean, label: (String) -> String): CategoryDelta? {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (previous <= 0) return if (comparable && amount > 0) CategoryDelta(stringResource(R.string.summary_category_new), muted) else null
    val pct = Math.round((amount - previous) / previous * 100).toInt()
    val ratio = amount / previous
    val locale = LocalConfiguration.current.locales[0]
    // Past double the percent stops meaning much («+565 %»); «×6,6» says it plainly.
    val figure = if (ratio >= 2) "×" + String.format(locale, "%.1f", ratio).removeSuffix(",0").removeSuffix(".0")
    else formatPercent((if (pct >= 0) "+" else "−") + kotlin.math.abs(pct), locale)
    val color = when {
        pct >= SAME_PACE_BAND -> RytmSemantic.expense
        pct <= -SAME_PACE_BAND -> RytmSemantic.income
        else -> muted
    }
    return CategoryDelta(label(figure), color)
}

/**
 * One row of «Найбільші категорії»: the category's icon, its name over a thin
 * bar of its share of all spending, the sum over its change. The month and
 * the year recap share it, so the two lists look alike.
 */
@Composable
internal fun SummaryCategoryRow(category: String, iconOverride: String?, amount: Double, share: Float, delta: CategoryDelta?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryIconBadge(category, iconOverride, size = 36.dp)
        Spacer(Modifier.width(RytmSpacing.md))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(localizedDomainText(category), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val track = MaterialTheme.colorScheme.surfaceContainerHighest
            Box(Modifier.fillMaxWidth().height(4.dp).background(track, RoundedCornerShape(2.dp))) {
                Box(
                    Modifier.fillMaxWidth(share.coerceIn(0.02f, 1f)).height(4.dp)
                        .background(categoryColor(category), RoundedCornerShape(2.dp)),
                )
            }
        }
        Spacer(Modifier.width(RytmSpacing.md))
        Column(horizontalAlignment = Alignment.End) {
            Text(uah(amount), style = MaterialTheme.typography.bodyLarge.tabularNums(), fontWeight = FontWeight.SemiBold)
            delta?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = it.color) }
        }
    }
}
