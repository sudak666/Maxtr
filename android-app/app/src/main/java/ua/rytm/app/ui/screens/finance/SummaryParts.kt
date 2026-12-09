package ua.rytm.app.ui.screens.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.theme.RytmSemantic
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.theme.tabularNums

/**
 * «у 8,1 раза», «у 3 рази», «у 5 разів»; «8.1×» in English. The owner read
 * «×8,1» as «помножити на 8,1» (2026-12-10), so Ukrainian says it in words.
 * A fraction takes «раза»; a whole number agrees like any count.
 */
internal fun timesText(ratio: Double, locale: java.util.Locale): String {
    val rounded = Math.round(ratio * 10) / 10.0
    val number = String.format(locale, "%.1f", rounded).removeSuffix(",0").removeSuffix(".0")
    if (locale.language != "uk") return "$number×"
    val whole = rounded == Math.floor(rounded)
    val n = rounded.toLong()
    val word = when {
        !whole -> "раза"
        n % 10 == 1L && n % 100 != 11L -> "раз"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "рази"
        else -> "разів"
    }
    return "у $number $word"
}

/** A category's change against the comparison period: the text and its colour. */
internal data class CategoryDelta(val text: String, val color: Color)

/**
 * «+45 %», «у 6,6 раза» or «нова», coloured like the month's own change line: more
 * spending warm, less spending green. Outside review, 2026-12-09: every
 * change was the same muted grey, so «+565 %» and «−61 %» read alike, and a
 * category with nothing to compare with had no second line at all.
 * What it is compared with is said once, in [SummaryCategoriesHeader].
 * [comparable]: the previous period has any spending at all (otherwise «нова»
 * would be said of every category).
 */
@Composable
internal fun categoryDelta(amount: Double, previous: Double, comparable: Boolean): CategoryDelta? {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (previous <= 0) return if (comparable && amount > 0) CategoryDelta(stringResource(R.string.summary_category_new), muted) else null
    val pct = Math.round((amount - previous) / previous * 100).toInt()
    val ratio = amount / previous
    val locale = LocalConfiguration.current.locales[0]
    // Past double the percent stops meaning much («+565 %»); «у 6,6 раза» says it plainly.
    val figure = if (ratio >= 2) timesText(ratio, locale)
    else formatPercent((if (pct >= 0) "+" else "−") + kotlin.math.abs(pct), locale)
    val color = when {
        pct >= SAME_PACE_BAND -> RytmSemantic.expense
        pct <= -SAME_PACE_BAND -> RytmSemantic.income
        else -> muted
    }
    return CategoryDelta(figure, color)
}

/**
 * «Найбільші категорії» with what the changes below are compared with, said
 * once on the right («до тих самих днів»): repeated on every row it squeezed
 * the share bars to different lengths (phone check, 2026-12-10).
 */
@Composable
internal fun SummaryCategoriesHeader(comparedWith: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.month_summary_top), Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
        )
        comparedWith?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/**
 * One row of «Найбільші категорії»: the category's icon; its name and sum;
 * under them a thin bar of its share of all spending and its change. The
 * change sits in a slot of its own width, so every bar is the same length.
 * The month and the year recap share it, so the two lists look alike.
 */
@Composable
internal fun SummaryCategoryRow(category: String, iconOverride: String?, amount: Double, share: Float, delta: CategoryDelta?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryIconBadge(category, iconOverride, size = 36.dp)
        Spacer(Modifier.width(RytmSpacing.md))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(localizedDomainText(category), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(RytmSpacing.sm))
                Text(uah(amount), style = MaterialTheme.typography.bodyLarge.tabularNums(), fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val track = MaterialTheme.colorScheme.surfaceContainerHighest
                Box(Modifier.weight(1f).height(4.dp).background(track, RoundedCornerShape(2.dp))) {
                    Box(
                        Modifier.fillMaxWidth(share.coerceIn(0.02f, 1f)).height(4.dp)
                            .background(categoryColor(category), RoundedCornerShape(2.dp)),
                    )
                }
                delta?.let {
                    Text(
                        it.text, Modifier.padding(start = RytmSpacing.sm).widthIn(min = 80.dp),
                        style = MaterialTheme.typography.labelMedium.tabularNums(), color = it.color,
                        textAlign = TextAlign.End, maxLines = 1,
                    )
                }
            }
        }
    }
}
