package ua.rytm.app.ui.screens.debt

import ua.rytm.app.ui.theme.RytmSpacing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ua.rytm.app.ui.motionProgress
import ua.rytm.app.ui.ReducedMotionVisibility
import ua.rytm.app.ui.components.RytmTextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import ua.rytm.app.R
import ua.rytm.app.ui.screens.finance.formatMoney
import ua.rytm.app.ui.screens.finance.currencySymbol
import ua.rytm.app.ui.maskedAmount
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.TrendingUp

// Payoff forecast: mirrors js/debt.js's renderDebtForecast()/DebtBurndownChart —
// a balance-burndown mini chart + "≈ N payments left at this pace" estimate,
// purely derived from existing entries (no new inputs/schema change). Shown
// only when there's enough signal: startAmount set, ≥2 payments (same guard
// as the PWA). The PWA draws this as inline SVG via Preact (a proof-of-concept
// the PWA itself calls out, see CLAUDE.md's "Preact adoption" note) — here it's
// a native Compose Canvas, matching this port's convention of using the
// platform's own primitive rather than porting a browser-specific workaround
// (see ANDROID_MIGRATION.md §3's improvement list).
@Composable
fun DebtForecastCard(debt: Debt) {
    val start = debt.startAmount
    val entries = debt.entries
    if (start <= 0 || entries.size < 2) return

    val series = listOf(start) + entries.map { it.balance }
    val currentBalance = debt.currentBalance()

    val pace = DebtPaceCalc.compute(start, entries)
    val avgDown = pace?.typicalPayment ?: 0.0
    var explain by rememberSaveable(debt.id) { mutableStateOf(false) }

    // Matches the PWA's .debt-forecast: an uppercase icon+label header, same
    // shape/label treatment as Shifts' IncomeChartSection (step 39).
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(RytmRadii.Chart)) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(RytmIcons.TrendingUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.height(15.dp))
                Text(
                    stringResource(R.string.debt_forecast_title),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 7.dp),
                )
            }
            val left = if (currentBalance > 0 && avgDown > 0) max(1, ceil(currentBalance / avgDown).roundToInt()) else 0
            // UI audit 2026-12-05: history used to take a share by payment count
            // (21 payments against 404 left gave the next 30 years less than
            // two thirds of the width, at a slope that looked like a few years).
            // Now the paid part is drawn to time scale on a fixed share, and the
            // projection is visibly cut (a break on the dashed line): two scales
            // that say so instead of one that pretends.
            val historyShare = if (left == 0) 1f else 0.55f
            val axis = MaterialTheme.typography.labelSmall
            val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
            val symbol = currencySymbol(debt.currency)
            val startLabel = maskedAmount("${formatMoney(start)} $symbol")
            // Amounts above the chart, time under it: one row used to mix
            // «75 000 $ · зараз · 2055–2060» (design review, 2026-12-01).
            if (left > 0) {
                Row(Modifier.fillMaxWidth().padding(top = RytmSpacing.md)) {
                    Text(startLabel, style = axis, color = axisColor, maxLines = 1, modifier = Modifier.weight(historyShare))
                    Row(Modifier.weight(1f - historyShare)) {
                        Text(maskedAmount("${formatMoney(currentBalance)} $symbol"), style = axis, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                        Text("0 $symbol", style = axis, color = axisColor, maxLines = 1)
                    }
                }
            }
            val seriesLabels = series.map { maskedAmount(formatMoney(it)) }
            val burndownSummary = stringResource(R.string.debt_forecast_title) + ": " + seriesLabels.joinToString(", ")
            // P5 #7: the chart used to show only the paid part — a nearly flat
            // line that said nothing. It now continues as a dashed projection
            // down to zero at the current pace. The x-axis is not to scale:
            // history keeps at least a third of the width so it stays readable
            // even when hundreds of payments remain.
            DebtBurndownCanvas(
                series,
                xs = remember(entries) { historyPositions(entries) },
                historyShare = historyShare,
                modifier = Modifier.fillMaxWidth().height(if (left > 0) 80.dp else 84.dp).padding(top = if (left > 0) RytmSpacing.xs else RytmSpacing.md)
                    .semantics { contentDescription = burndownSummary },
            )
            // The chart's end says what the text below says: one date at one
            // pace, or the same year range when the two paces disagree
            // («лют 2060» over «≈ 2055–2060» read as a contradiction).
            val finishLabel = pace?.typicalGapDays?.takeIf { left > 0 }?.let { gap ->
                val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
                val today = java.time.LocalDate.now()
                val typicalEnd = DebtPaceCalc.finishDate(currentBalance, avgDown, gap, today)
                val recentEnd = DebtPaceCalc.finishDate(currentBalance, pace.recentPayment, gap, today)
                if (typicalEnd.year == recentEnd.year) typicalEnd.format(java.time.format.DateTimeFormatter.ofPattern("LLL yyyy", locale))
                else "${minOf(typicalEnd.year, recentEnd.year)}–${maxOf(typicalEnd.year, recentEnd.year)}"
            }
            if (left > 0) {
                // "now" sits at the junction of the solid and dashed parts.
                Row(Modifier.fillMaxWidth().padding(top = RytmSpacing.xs, bottom = RytmSpacing.sm)) {
                    Text(stringResource(R.string.debt_forecast_start), style = axis, color = axisColor, maxLines = 1, modifier = Modifier.weight(historyShare))
                    Row(Modifier.weight(1f - historyShare)) {
                        Text(stringResource(R.string.debt_forecast_now), style = axis, color = ua.rytm.app.ui.theme.RytmSemantic.link, modifier = Modifier.weight(1f))
                        if (finishLabel != null) Text(finishLabel, style = axis, color = axisColor, maxLines = 1)
                    }
                }
            } else {
                Text(startLabel, style = axis, color = axisColor, modifier = Modifier.padding(top = RytmSpacing.xs, bottom = RytmSpacing.sm))
            }
            when {
                currentBalance <= 0 -> Text(stringResource(R.string.debt_paid_off), color = ua.rytm.app.ui.theme.RytmSemantic.link, fontWeight = FontWeight.SemiBold)
                avgDown <= 0 -> Text(stringResource(R.string.debt_forecast_insufficient), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    val paymentsLeft = max(1, ceil(currentBalance / avgDown).roundToInt())
                    val avgStr = maskedAmount("${formatMoney(avgDown.roundToInt().toDouble())}\u00A0${currencySymbol(debt.currency)}")
                    // A near round goal leads; the decades-long count is context
                    // under it (design review, 2026-12-01).
                    val milestone = DebtPaceCalc.nextMilestone(start, currentBalance)
                    if (milestone != null) {
                        Text(
                            stringResource(
                                R.string.debt_forecast_milestone,
                                maskedAmount("${formatMoney(milestone)} $symbol"),
                                maskedAmount("${formatMoney(currentBalance - milestone)} $symbol"),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        pluralStringResource(R.plurals.debt_payments_left, paymentsLeft, paymentsLeft),
                        style = if (milestone != null) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                        color = if (milestone != null) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified,
                    )
                    Text(stringResource(R.string.debt_average_payment, avgStr), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // At the user's real cadence: payments left × median gap between them.
                    pace?.typicalGapDays?.let { gap ->
                        val today = java.time.LocalDate.now()
                        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
                        // "листопада 2071": format-style (genitive) month after "до".
                        val monthYear = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", locale)
                        val finish = DebtPaceCalc.finishDate(currentBalance, avgDown, gap, today)
                        val latestFinish = DebtPaceCalc.finishDate(currentBalance, pace.recentPayment, gap, today)
                        val finishText = if (finish.year == latestFinish.year) {
                            stringResource(R.string.debt_forecast_finish, finish.format(monthYear))
                        } else {
                            stringResource(R.string.debt_forecast_finish_range, minOf(finish.year, latestFinish.year), maxOf(finish.year, latestFinish.year))
                        }
                        Text(finishText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val whatIf = DebtPaceCalc.whatIfPayment(avgDown)
                        // With a rate the interest lines below say it better.
                        if (debt.rate <= 0) Text(
                            stringResource(R.string.debt_forecast_what_if, maskedAmount("${formatMoney(whatIf)}\u00A0${currencySymbol(debt.currency)}"), DebtPaceCalc.finishDate(currentBalance, whatIf, gap, today).format(monthYear)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (debt.rate > 0) InterestLines(debt, currentBalance, pace?.typicalGapDays)
                    RytmTextButton(onClick = { explain = !explain }) {
                        Text(stringResource(R.string.cash_forecast_how))
                    }
                    ReducedMotionVisibility(visible = explain) {
                        Text(
                            stringResource(R.string.debt_forecast_explanation, DebtPaceCalc.WINDOW) +
                                if (debt.rate > 0) " " + stringResource(R.string.debt_interest_explanation) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Interest per month now, overpayment at the usual payment, and what paying more saves. */
@Composable
private fun InterestLines(debt: Debt, balance: Double, gapDays: Long?) {
    val symbol = currencySymbol(debt.currency)
    val hidden = ua.rytm.app.ui.LocalHideAmounts.current
    fun money(v: Double) = if (hidden) "••••" else "${formatMoney(v.roundToInt().toDouble())} $symbol"
    val small = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(stringResource(R.string.debt_interest_monthly, money(DebtInterest.monthly(balance, debt.rate))), style = small, color = muted)
    val monthly = DebtInterest.typicalMonthlyPayment(debt.entries, gapDays) ?: return
    val now = DebtInterest.payoff(balance, debt.rate, monthly)
    if (now == null) {
        Text(stringResource(R.string.debt_interest_not_covered), style = small, color = ua.rytm.app.ui.theme.RytmSemantic.warning)
        return
    }
    Text(stringResource(R.string.debt_interest_total, money(now.interest)), style = small, color = muted)
    val more = DebtInterest.whatIfMonthly(monthly)
    val then = DebtInterest.payoff(balance, debt.rate, more) ?: return
    if (now.interest - then.interest >= 1) {
        Text(stringResource(R.string.debt_interest_what_if, money(more), money(now.interest - then.interest)), style = small, color = muted)
    }
}

@Composable
private fun DebtBurndownCanvas(series: List<Double>, xs: List<Float>?, historyShare: Float, modifier: Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = lineColor.copy(alpha = 0.34f)
    val transparent = lineColor.copy(alpha = 0f)
    val progress = motionProgress(series, 500)
    val cardColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val maxV = max(series.max(), 1.0)
        val minV = min(series.min(), 0.0)
        val span = (maxV - minV).let { if (it == 0.0) 1.0 else it }
        val historyW = w * historyShare

        fun xAt(i: Int) = historyW * (xs?.getOrNull(i) ?: (i.toFloat() / (series.size - 1)))
        fun yAt(v: Double): Float {
            val target = (h * (1 - (v - minV) / span)).toFloat()
            return h + (target - h) * progress
        }

        val points = series.mapIndexed { i, v -> Offset(xAt(i), yAt(v)) }

        val areaPath = Path().apply {
            moveTo(points.first().x, h)
            points.forEach { lineTo(it.x, it.y) }
            lineTo(points.last().x, h)
            close()
        }
        drawPath(areaPath, brush = Brush.verticalGradient(listOf(fillColor, transparent)))

        val linePath = Path().apply {
            points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        }
        // Raw pixels, not dp: this line was 6px, i.e. 2dp on xxhdpi and 6dp
        // on mdpi — a 3x thickness swing between devices. The neighbouring
        // ToolsSheet chart already used dp.toPx() correctly.
        drawPath(linePath, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        if (historyShare < 1f) {
            val end = Offset(w, yAt(0.0))
            drawLine(
                color = lineColor.copy(alpha = 0.6f),
                start = points.last(),
                end = end,
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
            )
            drawCircle(color = lineColor.copy(alpha = 0.6f), radius = 3.dp.toPx(), center = end)
            // The break: the time scale changes after «зараз». Two short
            // slanted strokes across the dashed line, on a gap of the card.
            val from = points.last()
            val mid = Offset(from.x + (end.x - from.x) * 0.3f, from.y + (end.y - from.y) * 0.3f)
            val half = 7.dp.toPx()
            val offset = 3.dp.toPx()
            drawCircle(color = cardColor, radius = half, center = mid)
            listOf(-offset, offset).forEach { dx ->
                drawLine(
                    color = lineColor.copy(alpha = 0.8f),
                    start = Offset(mid.x + dx - half * 0.35f, mid.y + half * 0.8f),
                    end = Offset(mid.x + dx + half * 0.35f, mid.y - half * 0.8f),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
        drawCircle(color = lineColor, radius = 4.dp.toPx(), center = points.last())
    }
}

/**
 * Where each point of the paid part sits, 0..1, by its date: the start one
 * typical gap before the first payment. Null when a date is missing — the
 * points are then spread evenly, as before.
 */
private fun historyPositions(entries: List<DebtEntry>): List<Float>? {
    val dates = entries.map { parseDebtEntryDate(it.date) ?: return null }
    if (dates.size < 2) return null
    val gaps = dates.zipWithNext { a, b -> java.time.temporal.ChronoUnit.DAYS.between(a, b) }.filter { it > 0 }.sorted()
    val gap = gaps.getOrNull(gaps.size / 2) ?: 30L
    val start = dates.first().minusDays(gap)
    val total = java.time.temporal.ChronoUnit.DAYS.between(start, dates.last()).toFloat()
    if (total <= 0f || dates.zipWithNext().any { (a, b) -> b < a }) return null
    return listOf(0f) + dates.map { java.time.temporal.ChronoUnit.DAYS.between(start, it) / total }
}
