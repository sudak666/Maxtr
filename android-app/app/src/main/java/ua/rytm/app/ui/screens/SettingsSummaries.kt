package ua.rytm.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ua.rytm.app.R
import ua.rytm.app.ui.localizedDomainText
import ua.rytm.app.ui.screens.finance.Recurring
import ua.rytm.app.ui.screens.finance.TxType

/**
 * Rytm 3.0 step 4: every first-level Settings row says what is set up right
 * now («2 ліміти», «3 · наступний 12 грудня») instead of describing itself.
 * Pure helpers here; [rememberSettingsSummaries] resolves the strings.
 */
internal object SettingsSummary {
    /** "Картка, Готівка, Скарбничка +2"; null when [names] is empty. */
    fun preview(names: List<String>, max: Int = 3): String? {
        val shown = names.filter { it.isNotBlank() }
        if (shown.isEmpty()) return null
        val head = shown.take(max).joinToString(", ")
        return if (shown.size > max) "$head +${shown.size - max}" else head
    }

    /** Category limits that are actually set (a zero is no limit). */
    fun limitCount(budgets: Map<String, Double>): Int = budgets.values.count { it > 0.0 }

    /** Active payments and the earliest date one of them is due; null date when none is active. */
    fun nextRecurring(list: List<Recurring>): Pair<Int, LocalDate?> {
        val active = list.filter { it.active }
        val next = active.mapNotNull { runCatching { LocalDate.parse(it.nextDate) }.getOrNull() }.minOrNull()
        return active.size to next
    }
}

/** Subtitles for the first level; a null field falls back to the row's own description. */
internal class SettingsSummaries(
    val wallets: String?,
    val categories: String?,
    val tags: String?,
    val budgets: String?,
    val goals: String?,
    val recurring: String?,
    val autoRules: String?,
    val rates: String,
    val shiftTypes: String?,
)

@Composable
internal fun rememberSettingsSummaries(): SettingsSummaries {
    val app = ua.rytm.app.ui.rytmApp()
    val finance = app.financeRepository
    val wallets by finance.wallets.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by finance.categoriesByType.collectAsStateWithLifecycle(initialValue = emptyMap())
    val tags by finance.tags.collectAsStateWithLifecycle(initialValue = emptyList())
    val budgets by finance.budgets.collectAsStateWithLifecycle(initialValue = emptyMap())
    val goals by finance.goals.collectAsStateWithLifecycle(initialValue = emptyList())
    val recurring by finance.recurring.collectAsStateWithLifecycle(initialValue = emptyList())
    val rules by finance.autoRules.collectAsStateWithLifecycle(initialValue = emptyList())
    val shiftTypes by app.shiftsRepository.shiftTypes.collectAsStateWithLifecycle(initialValue = emptyList())
    val ratesSource by app.settingsStore.ratesSource.collectAsStateWithLifecycle(initialValue = "nbu")
    val ratesUpdatedAt by app.settingsStore.ratesUpdatedAt.collectAsStateWithLifecycle(initialValue = null)

    val expense = categories[TxType.EXPENSE].orEmpty().size
    val income = categories[TxType.INCOME].orEmpty().size
    val categoriesText = if (expense + income == 0) null else listOfNotNull(
        expense.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_sub_expense_categories, it, it) },
        income.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_sub_income_categories, it, it) },
    ).joinToString(" · ")

    val limits = SettingsSummary.limitCount(budgets)
    val (activeRecurring, nextDate) = SettingsSummary.nextRecurring(recurring)
    val recurringText = when {
        nextDate != null -> stringResource(R.string.settings_sub_recurring, activeRecurring, ua.rytm.app.ui.components.formatDayMonth(nextDate))
        recurring.isNotEmpty() -> stringResource(R.string.settings_sub_recurring_paused)
        else -> null
    }
    val ratesText = ratesStatusText(ratesSource, ratesUpdatedAt)

    return SettingsSummaries(
        wallets = SettingsSummary.preview(wallets.map { localizedDomainText(it.name) }),
        categories = categoriesText,
        tags = tags.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_sub_tags, it, it) },
        budgets = limits.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_sub_limits, it, it) },
        goals = goals.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_sub_goals, it, it) },
        recurring = recurringText,
        autoRules = rules.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.settings_sub_rules, it, it) },
        rates = ratesText,
        // Shift type names run long («Денна (підвищена)»): two keep the row on one line.
        shiftTypes = SettingsSummary.preview(shiftTypes.map { localizedDomainText(it.name) }, max = 2),
    )
}

/**
 * Where the rates come from and when this phone last fetched them, in the
 * same words on the Settings row and under «Валюти». Rates refresh only on
 * «Оновити онлайн», and the time is kept per device, so a phone that never
 * fetched says so instead of showing a bare «НБУ» that reads as current.
 */
@Composable
internal fun ratesStatusText(source: String, updatedAt: Long?): String {
    val locale = LocalConfiguration.current.locales[0]
    val name = stringResource(if (source == "privat") R.string.settings_sub_rates_privat else R.string.settings_sub_rates_nbu)
    return updatedAt?.let { millis ->
        val at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val pattern = if (at.toLocalDate() == LocalDate.now()) "HH:mm" else "d MMMM, HH:mm"
        stringResource(R.string.settings_sub_rates_updated, name, at.format(DateTimeFormatter.ofPattern(pattern, locale)))
    } ?: stringResource(R.string.settings_sub_rates_not_here, name)
}

/** [ratesStatusText] for the current settings. */
@Composable
internal fun ratesStatusText(): String {
    val store = ua.rytm.app.ui.rytmApp().settingsStore
    val source by store.ratesSource.collectAsStateWithLifecycle(initialValue = "nbu")
    val updatedAt by store.ratesUpdatedAt.collectAsStateWithLifecycle(initialValue = null)
    return ratesStatusText(source, updatedAt)
}
