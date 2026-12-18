package ua.rytm.app.ui.screens.finance

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.ui.LocalReducedMotion
import ua.rytm.app.ui.components.formatDayMonth
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.localizedShiftCode
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.Close
import ua.rytm.app.ui.maskedAmount
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSemantic
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.theme.tabularNums
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

/**
 * Rytm 3.0's signature (owner, 2026-12-05): the month's money as one line —
 * solid up to today, dashed after it — with the shift days on the same axis
 * under it, the next seven days spelled out and what can go out per day.
 * It replaced the «Прогноз» pill beside the avatar: a tap opens the forecast.
 */
@Composable
internal fun PulseCard(
    pulse: Pulse,
    onClick: () -> Unit,
    canEdit: Boolean = false,
    showIncomeAsk: Boolean = false,
    onReceive: (DueIncome) -> Unit = {},
    onAskIncome: () -> Unit = {},
    onDismissAsk: () -> Unit = {},
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(RytmRadii.Card),
    ) {
        Column(
            Modifier.padding(RytmSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.md),
        ) {
            PulseHeader(pulse)
            // What can go out per day leads (owner's review, 2026-12-06: the
            // most useful figure sat last, smaller than the month-end forecast).
            // What the figure stands on, in one line (owner, 2026-12-14: a new
            // user could not tell why «Пульс» showed a minus without a payday).
            Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                PulsePerDay(pulse)
                PulseBasis(pulse)
                PulsePaceHint(pulse)
            }
            if (canEdit) pulse.due?.let { PulseDue(it, onReceive) }
            if (canEdit && showIncomeAsk) PulseAsk(onAskIncome, onDismissAsk)
            Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                PulseChart(pulse)
                PulseEnd(pulse)
            }
            Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                PulseWeek(pulse)
                PulseWeekLegend(pulse)
            }
        }
    }
}

@Composable
private fun PulseHeader(pulse: Pulse) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.pulse_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        val days = pulse.daysToIncome
        // A gap before payday is spelled out by the footer's pace, so the
        // header keeps the countdown; a later gap, or one with no payday ahead, needs it here.
        val warn = pulse.shortfallDate != null && !(pulse.shortBeforeIncome && days != null)
        val status = when {
            warn -> stringResource(R.string.cash_forecast_hero_minus, formatDayMonth(pulse.shortfallDate!!))
            days == null -> null
            pulse.nextIncome?.late == true -> stringResource(R.string.pulse_payday_awaited)
            days <= 0 -> stringResource(R.string.pulse_payday_today)
            days == 1 -> stringResource(R.string.pulse_payday_tomorrow)
            else -> pluralStringResource(R.plurals.pulse_payday_in, days, days)
        }
        status?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (warn) RytmSemantic.warning else MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = RytmSpacing.sm),
            )
        }
    }
}

@Composable
private fun PulseChart(pulse: Pulse) {
    val accent = MaterialTheme.colorScheme.primary
    val warning = RytmSemantic.warning
    val income = RytmSemantic.income
    val guide = MaterialTheme.colorScheme.outlineVariant
    val weekBand = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    val now = pulse.past.lastOrNull()?.uah ?: pulse.future.firstOrNull()?.balance ?: 0.0
    val description = stringResource(
        R.string.pulse_chart_desc,
        formatDayMonth(pulse.from),
        formatDayMonth(pulse.end),
        maskedAmount(formatMoney(now) + " ₴"),
        maskedAmount(formatMoney(pulse.endBalance) + " ₴"),
    )
    // Today's dot breathes three times when the card appears, then rests:
    // a looping animation on the home screen would cost frames all day.
    val showBand = pulse.showShiftBand
    val reduced = LocalReducedMotion.current
    val halo = remember { Animatable(0f) }
    LaunchedEffect(reduced, pulse.today) {
        if (reduced) return@LaunchedEffect
        repeat(3) {
            halo.snapTo(0f)
            halo.animateTo(1f, tween(1200))
        }
        halo.snapTo(0f)
    }
    Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(112.dp)
                .semantics { contentDescription = description },
        ) {
            val days = ChronoUnit.DAYS.between(pulse.from, pulse.end).toInt().coerceAtLeast(1)
            val bandH = if (showBand) 6.dp.toPx() else 0f
            val bandGap = if (showBand) 6.dp.toPx() else 0f
            val chartH = size.height - bandH - bandGap
            val pad = 6.dp.toPx()
            val values = pulse.past.map { it.uah } + pulse.future.map { it.balance }
            val max = maxOf(values.maxOrNull() ?: 0.0, 0.0)
            val min = minOf(values.minOrNull() ?: 0.0, 0.0)
            val span = (max - min).takeIf { it > 0 } ?: 1.0
            val dayW = size.width / (days + 1)
            fun x(d: java.time.LocalDate) = (ChronoUnit.DAYS.between(pulse.from, d).toInt() + 0.5f) * dayW
            fun y(v: Double) = pad + ((max - v) / span * (chartH - 2 * pad)).toFloat()

            // The next seven days, the ones spelled out under the chart.
            val weekStart = x(pulse.today) - dayW / 2
            drawRoundRect(weekBand, Offset(weekStart, 0f), Size(dayW * Pulse.WEEK_DAYS, chartH), CornerRadius(8.dp.toPx()))

            val zeroY = y(0.0)
            if (min < 0) drawLine(guide, Offset(0f, zeroY), Offset(size.width, zeroY), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))

            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val dashed = Stroke(
                width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
            )
            val past = Path().apply {
                pulse.past.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.date), y(p.uah)) else lineTo(x(p.date), y(p.uah)) }
            }
            val future = Path().apply {
                val start = pulse.past.lastOrNull()
                if (start != null) moveTo(x(start.date), y(start.uah))
                pulse.future.forEachIndexed { i, p -> if (i == 0 && start == null) moveTo(x(p.date), y(p.balance)) else lineTo(x(p.date), y(p.balance)) }
            }
            // Each path drawn twice, clipped at zero: accent above, warning below.
            clipRect(bottom = zeroY) {
                drawPath(past, accent, style = stroke)
                drawPath(future, accent.copy(alpha = 0.7f), style = dashed)
            }
            clipRect(top = zeroY) {
                drawPath(past, warning, style = stroke)
                drawPath(future, warning, style = dashed)
            }
            // Paydays on the line.
            pulse.future.forEach { day ->
                if (day.events.any { it.amountUah > 0 } && day.date.isAfter(pulse.today)) {
                    drawCircle(income, radius = 4.dp.toPx(), center = Offset(x(day.date), y(day.balance)))
                }
            }
            // Today.
            val todayX = x(pulse.today)
            val todayY = y(now)
            if (halo.value > 0f) drawCircle(accent.copy(alpha = 0.35f * (1f - halo.value)), radius = (5 + 9 * halo.value).dp.toPx(), center = Offset(todayX, todayY))
            drawCircle(accent, radius = 5.dp.toPx(), center = Offset(todayX, todayY))

            // Shifts on the same axis: worked solid, ahead lighter, schedule and leave faint.
            val bandY = size.height - bandH
            if (showBand) pulse.marks.forEach { (date, mark) ->
                if (date.isBefore(pulse.from) || date.isAfter(pulse.end)) return@forEach
                val alpha = when (mark.kind) {
                    ShiftMarkKind.WORKED -> 1f
                    ShiftMarkKind.PLANNED -> 0.7f
                    ShiftMarkKind.SCHEDULE, ShiftMarkKind.LEAVE -> 0.35f
                }
                val left = x(date) - dayW / 2 + 0.75.dp.toPx()
                drawRoundRect(
                    Color(mark.colorHex).copy(alpha = alpha),
                    Offset(left, bandY),
                    Size((dayW - 1.5.dp.toPx()).coerceAtLeast(1f), bandH),
                    CornerRadius(2.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(formatDayMonth(pulse.from), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(formatDayMonth(pulse.end), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PulseWeek(pulse: Pulse) {
    val locale = LocalConfiguration.current.locales[0]
    val incomeLabel = stringResource(R.string.pulse_income)
    val paymentLabel = stringResource(R.string.pulse_payment)
    // UI audit 2026-12-05: under the month's line the seven days read as its
    // axis. Their own caption says they are a closer look, and the dots get a
    // legend when the week has any.
    Text(stringResource(R.string.pulse_week_title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth()) {
        pulse.week.forEachIndexed { i, day ->
            val weekday = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale).take(2).replaceFirstChar { it.titlecase(locale) }
            val code = day.shift?.let { localizedShiftCode(it.name, it.code) }
            val spoken = listOfNotNull(
                formatDayMonth(day.date),
                day.shift?.name,
                incomeLabel.takeIf { day.income },
                paymentLabel.takeIf { day.payment },
            ).joinToString(", ")
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = spoken },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs),
            ) {
                // Weekday and date: «Нд» alone did not say which week (owner's review, 2026-12-06).
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        weekday,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (i == 0) FontWeight.Bold else null,
                        color = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        day.date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontWeight = if (i == 0) FontWeight.Bold else null,
                        color = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                val shift = day.shift
                val tokenColor = shift?.let { Color(it.colorHex) }
                val faint = shift != null && (shift.kind == ShiftMarkKind.SCHEDULE || shift.kind == ShiftMarkKind.LEAVE)
                Box(
                    Modifier
                        .size(32.dp)
                        .background(
                            when {
                                tokenColor == null -> MaterialTheme.colorScheme.surfaceContainerHigh
                                faint -> tokenColor.copy(alpha = 0.3f)
                                else -> tokenColor
                            },
                            RoundedCornerShape(9.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        code ?: day.date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.labelMedium.tabularNums(),
                        fontWeight = FontWeight.Bold,
                        color = when {
                            tokenColor == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            faint -> MaterialTheme.colorScheme.onSurface
                            else -> Color.White
                        },
                        maxLines = 1,
                    )
                }
                Row(Modifier.height(6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (day.income) Box(Modifier.size(6.dp).background(RytmSemantic.income, CircleShape))
                    if (day.payment) Box(Modifier.size(6.dp).background(RytmSemantic.expense, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun PulseWeekLegend(pulse: Pulse) {
    val income = pulse.week.any { it.income }
    val payment = pulse.week.any { it.payment }
    if (!income && !payment) return
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.md), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun item(color: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = RytmSpacing.xs))
        }
        if (income) item(RytmSemantic.income, stringResource(R.string.pulse_income))
        if (payment) item(RytmSemantic.expense, stringResource(R.string.pulse_payment))
    }
}

@Composable
private fun PulsePerDay(pulse: Pulse) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            // The date never splits («до 9» / «грудня»): at font 1.3 the
            // second line ended at «до 9» and «грудня» was cut (A51 2026-12-05).
            stringResource(if (pulse.shortBeforeIncome) R.string.pulse_per_day_safe else R.string.pulse_per_day, formatDayMonth(pulse.perDayUntil).replace(' ', ' ')),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
        )
        Text(
            maskedAmount(formatMoney(pulse.perDay) + " ₴"),
            style = MaterialTheme.typography.headlineSmall.tabularNums(),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** What the allowance counts: the next payday, the planned payments, the usual spending. */
@Composable
private fun PulseBasis(pulse: Pulse) {
    val parts = buildList {
        pulse.nextIncome?.let { e ->
            val label = paydayName(e.label)
            val date = formatDayMonth(e.date).replace(' ', '\u00A0')
            add(stringResource(if (e.late) R.string.pulse_basis_income_late else R.string.pulse_basis_income, label, date))
        }
        if (!pulse.incomePlanned) add(stringResource(R.string.pulse_basis_no_income))
        if (pulse.payments > 0) add(pluralStringResource(R.plurals.pulse_basis_payments, pulse.payments, pulse.payments))
        val pace = pulse.pace
        when {
            pace != null -> add(stringResource(R.string.pulse_basis_pace, maskedAmount(formatMoney(pace))))
            else -> add(pulse.habitPerDay?.let { stringResource(R.string.pulse_basis_habit, maskedAmount(formatMoney(it))) } ?: stringResource(R.string.pulse_basis_no_habit))
        }
    }
    Text(
        stringResource(R.string.pulse_basis, parts.joinToString(" · ")),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
    )
}

/**
 * The week's pace in words ([Pulse.paceHint]): a warning when it outruns the
 * allowance, a calm note when the line counts a lower pace.
 */
@Composable
private fun PulsePaceHint(pulse: Pulse) {
    val recent = pulse.recentPerDay ?: return
    val hint = pulse.paceHint ?: return
    val text = when (hint) {
        PaceHint.FAST -> stringResource(R.string.pulse_hint_fast, maskedAmount(formatMoney(recent)), formatDayMonth(pulse.perDayUntil).replace(' ', '\u00A0'))
        PaceHint.SAVING -> {
            // Without a payday ahead the pace runs to the forecast's last day.
            val until = pulse.paceUntil?.takeIf { !it.isAfter(pulse.end) } ?: pulse.end
            stringResource(
                R.string.pulse_hint_saving,
                maskedAmount(formatMoney(recent)),
                maskedAmount(formatMoney(pulse.habitPerDay ?: recent)),
                formatDayMonth(until).replace(' ', '\u00A0'),
            )
        }
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (hint == PaceHint.FAST) FontWeight.SemiBold else null,
        color = if (hint == PaceHint.FAST) RytmSemantic.warning else MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * A payday by its own name: «З/п Осбб», not «Зарплата · З/п Осбб», which read
 * as two payments (A51, 2026-12-14). Without a name, the category.
 */
@Composable
private fun paydayName(label: String): String =
    if (" · " in label) label.substringAfter(" · ") else localizedDomainText(label)

/** An expected income near or past its date: one tap records it, and the record covers it. */
@Composable
private fun PulseDue(due: DueIncome, onReceive: (DueIncome) -> Unit) {
    val today = java.time.LocalDate.now()
    val whenText = when {
        due.late -> stringResource(R.string.pulse_due_late, formatDayMonth(due.date))
        due.date == today -> stringResource(R.string.pulse_due_today)
        else -> stringResource(R.string.pulse_due_expected, formatDayMonth(due.date))
    }
    PulsePanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(
                    paydayName(due.label) + " · " + maskedAmount("+" + formatMoney(due.amount) + "\u00A0" + currencySymbol(due.currency)),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(whenText, style = MaterialTheme.typography.bodySmall, color = if (due.late) RytmSemantic.warning else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(onClick = { onReceive(due) }) { Text(stringResource(R.string.pulse_due_record)) }
        }
    }
}

/** No recurring income yet: the card asks for the next payday instead of guessing. */
@Composable
private fun PulseAsk(onAsk: () -> Unit, onDismiss: () -> Unit) {
    PulsePanel {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = RytmSpacing.xs), verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs)) {
                Text(stringResource(R.string.pulse_ask_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.pulse_ask_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.offset(x = RytmSpacing.sm, y = -RytmSpacing.sm)) {
                Icon(RytmIcons.Close, contentDescription = stringResource(R.string.pulse_ask_close), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FilledTonalButton(onClick = onAsk) { Text(stringResource(R.string.pulse_ask_action)) }
    }
}

@Composable
private fun PulsePanel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f), RoundedCornerShape(RytmRadii.Card))
            .padding(horizontal = RytmSpacing.md, vertical = RytmSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm),
        content = content,
    )
}

/** The month-end balance, as one line right under the chart it ends. */
@Composable
private fun PulseEnd(pulse: Pulse) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.pulse_on_date, formatDayMonth(pulse.end)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Text(
            maskedAmount(formatMoney(pulse.endBalance) + " ₴"),
            style = MaterialTheme.typography.titleSmall.tabularNums(),
            fontWeight = FontWeight.SemiBold,
            color = if (pulse.endBalance < 0) RytmSemantic.warning else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}
