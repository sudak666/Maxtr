package ua.rytm.app.ui.screens.finance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ua.rytm.app.R
import ua.rytm.app.data.SUB_BUDGET_SEPARATOR
import ua.rytm.app.ui.icons.CurrencyExchange
import ua.rytm.app.ui.icons.Coins
import ua.rytm.app.ui.icons.Flag
import ua.rytm.app.ui.icons.PieChart
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.maskedAmount
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.theme.RytmSemantic
import ua.rytm.app.ui.theme.RytmSpacing
import ua.rytm.app.ui.theme.tabularNums

/** One category limit on Finance's «План на місяць»: this financial month's spending against it, in UAH. */
@Immutable
data class BudgetLine(val category: String, val spent: Double, val limit: Double)

object MonthPlan {
    /** Lines shown on Finance; the rest live in the budgets sheet. */
    const val SHOWN = 3

    /**
     * Category limits (subcategory limits stay in the sheet), the most used
     * share first — the one closest to running out is the one to see.
     */
    fun lines(budgets: Map<String, Double>, spentByCategory: Map<String, Double>): List<BudgetLine> =
        budgets.asSequence()
            .filter { (key, limit) -> limit > 0 && SUB_BUDGET_SEPARATOR !in key }
            .map { (key, limit) -> BudgetLine(key, spentByCategory[key] ?: 0.0, limit) }
            .sortedWith(compareByDescending<BudgetLine> { it.spent / it.limit }.thenBy { it.category })
            .toList()
}

/**
 * Rytm 3.0 home (owner, 2026-12-05): the round «Валюти / Бюджети / Цілі»
 * buttons sat between the balance and the history; now the month's limits and
 * those three ways in live under the history, as the prototype's «План».
 * The «+» stays a single tap to a new operation — the most frequent action
 * should not go behind a menu.
 */
@Composable
internal fun MonthPlanSection(
    lines: List<BudgetLine>,
    canEdit: Boolean,
    onBudgets: () -> Unit,
    onGoals: () -> Unit,
    onTools: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
        Text(
            stringResource(R.string.home_plan_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = RytmSpacing.xs),
        )
        if (lines.isNotEmpty()) {
            Card(onClick = onBudgets, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(RytmRadii.Card)) {
                Column(Modifier.padding(RytmSpacing.lg), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
                    lines.take(MonthPlan.SHOWN).forEach { BudgetLineRow(it) }
                    if (lines.size > MonthPlan.SHOWN) {
                        Text(
                            stringResource(R.string.home_plan_more, lines.size - MonthPlan.SHOWN),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        } else if (canEdit) {
            Text(
                stringResource(R.string.home_plan_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = RytmSpacing.xs),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
            if (canEdit) {
                PlanChip(stringResource(R.string.budgets_title), RytmIcons.PieChart, onBudgets)
                PlanChip(stringResource(R.string.goals_title), RytmIcons.Flag, onGoals)
            }
            PlanChip(stringResource(R.string.tools_title), RytmIcons.Coins, onTools)
        }
    }
}

@Composable
private fun BudgetLineRow(line: BudgetLine) {
    val elapsed = remember { budgetMonthElapsed(java.time.LocalDate.now()) }
    val pace = budgetPace(line.spent, line.limit, elapsed)
    val color = when (pace) {
        BudgetPace.OVER -> MaterialTheme.colorScheme.error
        BudgetPace.AHEAD -> RytmSemantic.warning
        BudgetPace.ON_TRACK -> MaterialTheme.colorScheme.primary
    }
    val rest = line.limit - line.spent
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                localizedDomainText(line.category),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(RytmSpacing.sm))
            Text(
                maskedAmount(stringResource(R.string.budgets_spent_of, formatMoney(line.spent), formatMoney(line.limit))),
                style = MaterialTheme.typography.labelMedium.tabularNums(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        LinearProgressIndicator(
            progress = { (line.spent / line.limit).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = color,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            drawStopIndicator = {},
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (rest >= 0) stringResource(R.string.budgets_left, maskedAmount(formatMoney(rest)))
                else stringResource(R.string.budgets_over, maskedAmount(formatMoney(-rest)))).replaceFirstChar { c -> c.uppercase() },
                style = MaterialTheme.typography.labelSmall,
                color = if (rest < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                formatPercent(kotlin.math.round(line.spent / line.limit * 100).toInt()),
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontWeight = FontWeight.SemiBold,
                color = if (pace == BudgetPace.ON_TRACK) MaterialTheme.colorScheme.onSurfaceVariant else color,
                maxLines = 1,
            )
        }
        // The amber bar said «too fast» only by colour (owner's review,
        // 2026-12-06: 62 % on the 6th). The same rule, in words.
        if (pace == BudgetPace.AHEAD && line.spent < line.limit * 0.9) {
            Text(
                stringResource(
                    R.string.budget_pace_ahead,
                    formatPercent(kotlin.math.round(elapsed * 100).toInt()),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = RytmSemantic.warning,
            )
        }
    }
}

@Composable
private fun PlanChip(label: String, icon: ImageVector, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
        shape = RoundedCornerShape(RytmRadii.Pill),
        modifier = Modifier.height(ua.rytm.app.ui.theme.RytmDimens.TouchTarget).padding(vertical = RytmSpacing.xs),
    )
}
