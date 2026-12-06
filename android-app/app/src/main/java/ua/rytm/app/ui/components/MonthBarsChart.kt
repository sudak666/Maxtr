package ua.rytm.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import ua.rytm.app.ui.motionProgress
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.theme.tabularNums
import java.time.YearMonth
import java.time.format.TextStyle

/**
 * Six months as bars, one look for Analytics and Shifts (UI audit
 * 2026-12-05: Analytics drew a glowing line, Shifts bars, for the same kind
 * of figure). The chosen month's sum stands above the bars — the last one
 * first, a tap picks another. A month still running is a dashed, hollow bar:
 * a part, not a result. Negative values hang below a zero line in the error
 * tone («Різниця» of a month in deficit).
 */
@Composable
fun MonthBarsChart(
    months: List<YearMonth>,
    values: List<Double>,
    /** The last month is still running. */
    runningLast: Boolean,
    /** What TalkBack hears for the whole chart. */
    summary: String,
    valueText: @Composable (Double) -> String,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 96.dp,
) {
    if (months.isEmpty() || values.size != months.size) return
    val locale = LocalConfiguration.current.locales[0]
    var selected by remember(months) { mutableIntStateOf(months.lastIndex) }
    val progress = motionProgress(values, 500)
    val primary = MaterialTheme.colorScheme.primary
    val negative = MaterialTheme.colorScheme.error
    val zeroColor = MaterialTheme.colorScheme.outline
    Column(modifier) {
        months.getOrNull(selected)?.let { m ->
            Text(
                m.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) } + " · " + valueText(values[selected]),
                style = MaterialTheme.typography.titleSmall.tabularNums(),
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = RytmSpacing.sm).clearAndSetSemantics {},
            )
        }
        val top = maxOf(values.max(), 0.0)
        val bottom = minOf(values.min(), 0.0)
        val span = (top - bottom).takeIf { it > 0 } ?: 1.0
        Canvas(
            Modifier.fillMaxWidth().height(chartHeight)
                .semantics { contentDescription = summary }
                .pointerInput(months) {
                    detectTapGestures { o -> selected = (o.x / size.width * months.size).toInt().coerceIn(0, months.lastIndex) }
                },
        ) {
            val gap = 6.dp.toPx()
            val barW = (size.width - gap * (months.size - 1)) / months.size
            val zeroY = (size.height * (top / span)).toFloat()
            val minBar = 2.dp.toPx()
            val radius = CornerRadius(6.dp.toPx())
            if (bottom < 0) {
                drawLine(zeroColor, Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1.dp.toPx())
            }
            values.forEachIndexed { i, v ->
                val h = ((kotlin.math.abs(v) / span) * size.height).toFloat().coerceAtLeast(minBar) * progress
                val y = if (v >= 0) zeroY - h else zeroY
                val x = i * (barW + gap)
                val base = if (v < 0) negative else primary
                val isSelected = i == selected
                if (runningLast && i == values.lastIndex) {
                    drawRoundRect(base.copy(alpha = if (isSelected) 0.22f else 0.10f), Offset(x, y), Size(barW, h), radius)
                    val inset = 1.dp.toPx()
                    drawRoundRect(
                        base.copy(alpha = if (isSelected) 1f else 0.6f),
                        Offset(x + inset, y + inset),
                        Size((barW - 2 * inset).coerceAtLeast(0f), (h - 2 * inset).coerceAtLeast(0f)),
                        radius,
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                    )
                } else {
                    drawRoundRect(base.copy(alpha = if (isSelected) 1f else 0.35f), Offset(x, y), Size(barW, h), radius)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 3.dp).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            months.forEachIndexed { i, m ->
                val isSelected = i == selected
                FitText(
                    m.month.getDisplayName(TextStyle.SHORT, locale).trimEnd('.'),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center),
                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    minSize = TextUnit(8f, TextUnitType.Sp),
                )
            }
        }
    }
}
