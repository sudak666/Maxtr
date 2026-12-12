package ua.rytm.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

// Mirrors js/theme-preinit.js/js/classic-globals.js's mxTheme localStorage key:
// a device-global (not per-account) theme choice. The PWA only ever has
// light/dark; Android adds SYSTEM as a third option because "follow the
// system theme" is a baseline platform expectation here (auto dark mode by
// schedule/battery). DataStore Preferences is this app's equivalent of the
// PWA's device-global localStorage keys.
private val Context.settingsDataStore by preferencesDataStore(name = "rytm_settings")

enum class ThemePreference { LIGHT, DARK, SYSTEM;
    companion object {
        fun fromStored(value: String?): ThemePreference = when (value) {
            "light" -> LIGHT
            "system" -> SYSTEM
            else -> DARK
        }
    }

    val stored: String get() = name.lowercase()
}

class SettingsStore(private val context: Context) {
    private val darkThemeKey = booleanPreferencesKey("dark_theme")
    private val themePreferenceKey = stringPreferencesKey("theme_preference")
    private val hideAmountsKey = booleanPreferencesKey("hide_amounts")
    private val privacyCacheKey = booleanPreferencesKey("privacy_cache")
    private val showBalanceAfterKey = booleanPreferencesKey("show_balance_after")
    private val amountCalculatorKey = booleanPreferencesKey("amount_calculator")
    private val bankAutoSaveKey = booleanPreferencesKey("bank_auto_save")
    private val passthroughKey = stringPreferencesKey("passthrough_last")
    // "uid|validUntilMillis": the old bare boolean had no owner and no end.
    private val premiumCacheKey = stringPreferencesKey("premium_cache")
    private val onboardingCompleteKey = booleanPreferencesKey("onboarding_complete")
    private val shiftsTabVisibleKey = booleanPreferencesKey("shifts_tab_visible")
    private val languageKey = stringPreferencesKey("language")

    val isDarkTheme: Flow<Boolean> = context.settingsDataStore.data.map { it[darkThemeKey] ?: true }

    suspend fun setDarkTheme(dark: Boolean) {
        context.settingsDataStore.edit { it[darkThemeKey] = dark }
    }

    // Falls back to the legacy boolean key so a device that already picked a
    // theme before the SYSTEM option existed keeps its choice.
    val themePreference: Flow<ThemePreference> = context.settingsDataStore.data.map { prefs ->
        prefs[themePreferenceKey]?.let { ThemePreference.fromStored(it) }
            ?: if (prefs[darkThemeKey] == false) ThemePreference.LIGHT else ThemePreference.DARK
    }

    suspend fun setThemePreference(preference: ThemePreference) {
        context.settingsDataStore.edit {
            it[themePreferenceKey] = preference.stored
            // Keep the legacy key coherent for anything still reading it.
            if (preference != ThemePreference.SYSTEM) it[darkThemeKey] = preference == ThemePreference.DARK
        }
    }

    val hideAmounts: Flow<Boolean> = context.settingsDataStore.data.map { it[hideAmountsKey] ?: false }
    suspend fun setHideAmounts(hidden: Boolean) { context.settingsDataStore.edit { it[hideAmountsKey] = hidden } }

    /** A small "balance after" under each history row's amount (bank-statement style). */
    val showBalanceAfter: Flow<Boolean> = context.settingsDataStore.data.map { it[showBalanceAfterKey] ?: false }
    suspend fun setShowBalanceAfter(show: Boolean) { context.settingsDataStore.edit { it[showBalanceAfterKey] = show } }
    /** «+ − × ÷» over the keyboard in the amount field (on by default, like mono). */
    val amountCalculator: Flow<Boolean> = context.settingsDataStore.data.map { it[amountCalculatorKey] ?: true }
    suspend fun setAmountCalculator(on: Boolean) { context.settingsDataStore.edit { it[amountCalculatorKey] = on } }
    /** «percent|walletId» of the last income with someone else's share, so the next one starts there. */
    val passthroughLast: Flow<String> = context.settingsDataStore.data.map { it[passthroughKey].orEmpty() }
    suspend fun setPassthroughLast(percent: String, walletId: String) { context.settingsDataStore.edit { it[passthroughKey] = "$percent|$walletId" } }

    /** The last server "yes": whose it was and until when it may stand offline. */
    val premiumCache: Flow<PremiumCache?> = context.settingsDataStore.data.map { prefs ->
        prefs[premiumCacheKey]?.let(PremiumCache::parse)
    }
    suspend fun setPremiumCache(cache: PremiumCache?) {
        context.settingsDataStore.edit { if (cache == null) it.remove(premiumCacheKey) else it[premiumCacheKey] = cache.encode() }
    }

    /** Device-only: familiar bank operations save without a tap, with an undo. */
    val bankAutoSave: Flow<Boolean> = context.settingsDataStore.data.map { it[bankAutoSaveKey] ?: false }
    suspend fun setBankAutoSave(enabled: Boolean) { context.settingsDataStore.edit { it[bankAutoSaveKey] = enabled } }

    /** Device-only: which columns a bank's statement table uses, keyed by its header line. */
    private fun statementMappingKey(signature: String) = stringPreferencesKey(
        "stmt_map_" + java.security.MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }.take(16),
    )
    suspend fun statementMapping(signature: String): String? = context.settingsDataStore.data.first()[statementMappingKey(signature)]
    suspend fun setStatementMapping(signature: String, value: String) { context.settingsDataStore.edit { it[statementMappingKey(signature)] = value } }

    /** Cached from the active profile's finance doc (`monthStartDay`). */
    private val financialMonthStartKey = androidx.datastore.preferences.core.intPreferencesKey("financial_month_start")
    val financialMonthStart: Flow<Int> = context.settingsDataStore.data.map { it[financialMonthStartKey] ?: 1 }
    suspend fun setFinancialMonthStart(day: Int) { context.settingsDataStore.edit { it[financialMonthStartKey] = day } }

    val privacyCacheEnabled: Flow<Boolean> = context.settingsDataStore.data.map { it[privacyCacheKey] ?: true }
    suspend fun setPrivacyCacheEnabled(enabled: Boolean) { context.settingsDataStore.edit { it[privacyCacheKey] = enabled } }
    suspend fun isPrivacyCacheEnabled(): Boolean = privacyCacheEnabled.first()

    val onboardingComplete: Flow<Boolean> = context.settingsDataStore.data.map { it[onboardingCompleteKey] ?: false }
    suspend fun setOnboardingComplete(complete: Boolean) { context.settingsDataStore.edit { it[onboardingCompleteKey] = complete } }

    /**
     * The «Зміни» tab in the bottom bar (Rytm 3.0 step 7). On by default; the
     * onboarding's «Ти працюєш змінами? — Ні» hides it, Settings brings it back.
     * Per device, like the onboarding itself.
     */
    val shiftsTabVisible: Flow<Boolean> = context.settingsDataStore.data.map { it[shiftsTabVisibleKey] ?: true }
    suspend fun setShiftsTabVisible(visible: Boolean) { context.settingsDataStore.edit { it[shiftsTabVisibleKey] = visible } }
    val language: Flow<String> = context.settingsDataStore.data.map { if (it[languageKey] == "en") "en" else "uk" }
    suspend fun setLanguage(language: String) { context.settingsDataStore.edit { it[languageKey] = if (language == "en") "en" else "uk" } }

    private fun biometricOnboardingDismissedKey(uid: String) = booleanPreferencesKey("biometric_onboarding_dismissed_$uid")
    fun biometricOnboardingDismissed(uid: String): Flow<Boolean> = context.settingsDataStore.data.map { it[biometricOnboardingDismissedKey(uid)] ?: false }
    suspend fun setBiometricOnboardingDismissed(uid: String, dismissed: Boolean) {
        context.settingsDataStore.edit { it[biometricOnboardingDismissedKey(uid)] = dismissed }
    }

    // Mirrors js/notifications.js's pushEnabledKey() (`mx_pushEnabled_<uid>`
    // in localStorage) — per-account, same uid-prefixed-key-in-one-shared-
    // DataStore convention PinStore already established (a second account on
    // the same device gets its own independent toggle state). This is purely
    // a local "did this device register a token" flag for the Settings UI's
    // own checked state — PushRepository's Firestore writes are the source
    // of truth for whether push actually fires.
    private fun pushEnabledKey(uid: String) = booleanPreferencesKey("push_enabled_$uid")

    fun isPushEnabled(uid: String): Flow<Boolean> = context.settingsDataStore.data.map { it[pushEnabledKey(uid)] ?: false }

    suspend fun setPushEnabled(uid: String, enabled: Boolean) {
        context.settingsDataStore.edit { it[pushEnabledKey(uid)] = enabled }
    }

    private val ratesSourceKey = stringPreferencesKey("rates_source")
    private val ratesUpdatedAtKey = longPreferencesKey("rates_updated_at")
    val ratesSource: Flow<String> = context.settingsDataStore.data.map { it[ratesSourceKey] ?: "nbu" }
    val ratesUpdatedAt: Flow<Long?> = context.settingsDataStore.data.map { it[ratesUpdatedAtKey] }

    suspend fun setRatesSource(source: String) {
        context.settingsDataStore.edit { it[ratesSourceKey] = if (source == "privat") "privat" else "nbu" }
    }

    suspend fun setRatesUpdatedAt(value: Long) {
        context.settingsDataStore.edit { it[ratesUpdatedAtKey] = value }
    }

    private val widgetsEnabledKey = stringPreferencesKey("finance_widgets_enabled")
    private val widgetsOrderKey = stringPreferencesKey("finance_widgets_order")
    private val cryptoCacheKey = stringPreferencesKey("crypto_top_cache")
    private val cryptoCacheAtKey = longPreferencesKey("crypto_top_cache_at")

    val financeWidgets: Flow<FinanceWidgetsConfig> = context.settingsDataStore.data.map { prefs ->
        val enabled = prefs[widgetsEnabledKey]?.split(',')?.filter { it in FINANCE_WIDGET_KEYS }?.toSet()
            // Crypto prices are opt-in: off-topic noise for most new users (first-run audit).
            ?: (FINANCE_WIDGET_KEYS - "cryptoTop").toSet()
        val storedOrder = prefs[widgetsOrderKey]?.split(',')?.filter { it in FINANCE_WIDGET_KEYS }.orEmpty()
        FinanceWidgetsConfig(enabled, (storedOrder + FINANCE_WIDGET_KEYS).distinct())
    }

    suspend fun setWidgetEnabled(key: String, enabled: Boolean) {
        require(key in FINANCE_WIDGET_KEYS)
        context.settingsDataStore.edit { prefs ->
            val values = prefs[widgetsEnabledKey]?.split(',')?.filter { it in FINANCE_WIDGET_KEYS }?.toMutableSet()
                ?: FINANCE_WIDGET_KEYS.toMutableSet()
            if (enabled) values += key else values -= key
            prefs[widgetsEnabledKey] = FINANCE_WIDGET_KEYS.filter { it in values }.joinToString(",")
        }
    }

    suspend fun moveWidget(key: String, direction: Int) {
        require(key in FINANCE_WIDGET_KEYS)
        context.settingsDataStore.edit { prefs ->
            val order = (prefs[widgetsOrderKey]?.split(',')?.filter { it in FINANCE_WIDGET_KEYS }.orEmpty() + FINANCE_WIDGET_KEYS).distinct().toMutableList()
            val from = order.indexOf(key)
            val to = from + direction
            if (from >= 0 && to in order.indices) {
                order[from] = order[to].also { order[to] = order[from] }
                prefs[widgetsOrderKey] = order.joinToString(",")
            }
        }
    }

    suspend fun replaceFinanceWidgets(config: FinanceWidgetsConfig) {
        context.settingsDataStore.edit { prefs ->
            prefs[widgetsEnabledKey] = FINANCE_WIDGET_KEYS.filter { it in config.enabled }.joinToString(",")
            prefs[widgetsOrderKey] = (config.order.filter { it in FINANCE_WIDGET_KEYS } + FINANCE_WIDGET_KEYS).distinct().joinToString(",")
        }
    }

    suspend fun getFinanceWidgets(): FinanceWidgetsConfig = financeWidgets.first()

    // Editable earnings target for the Shifts hero metric — a per-account
    // local preference, not synced to Firestore. Both PWA (js/core.js's
    // SALARY_GOAL) and the pre-step-52 Android build hardcoded this to
    // 20000; a design-audit follow-up (§3.10) decided it should be an
    // editable, personal figure since it obviously differs per user. Kept
    // Local cache; synced with the finance doc's `salaryGoal` by
    // WidgetSettingsSyncRepository.
    private fun salaryGoalKey(uid: String) = doublePreferencesKey("salary_goal_$uid")

    // Last month whose recap (MonthSummary) was opened or closed, "yyyy-MM", per account.
    private fun summarySeenKey(uid: String) = stringPreferencesKey("month_summary_seen_$uid")
    fun monthSummarySeen(uid: String): Flow<String?> = context.settingsDataStore.data.map { it[summarySeenKey(uid)] }
    suspend fun setMonthSummarySeen(uid: String, month: String) { context.settingsDataStore.edit { it[summarySeenKey(uid)] = month } }

    // Last year whose recap (YearSummary) card was opened or closed, "yyyy", per account.
    private fun yearSummarySeenKey(uid: String) = stringPreferencesKey("year_summary_seen_$uid")
    fun yearSummarySeen(uid: String): Flow<String?> = context.settingsDataStore.data.map { it[yearSummarySeenKey(uid)] }
    suspend fun setYearSummarySeen(uid: String, year: String) { context.settingsDataStore.edit { it[yearSummarySeenKey(uid)] = year } }

    private fun summaryNotifiedKey(uid: String) = stringPreferencesKey("month_summary_notified_$uid")
    fun monthSummaryNotified(uid: String): Flow<String?> = context.settingsDataStore.data.map { it[summaryNotifiedKey(uid)] }
    suspend fun setMonthSummaryNotified(uid: String, month: String) { context.settingsDataStore.edit { it[summaryNotifiedKey(uid)] = month } }

    // Subscription suggestions the user said "no" to (SubscriptionDetector keys), per account.
    private fun dismissedSubscriptionsKey(uid: String) = stringSetPreferencesKey("dismissed_subscriptions_$uid")
    fun dismissedSubscriptions(uid: String): Flow<Set<String>> = context.settingsDataStore.data.map { it[dismissedSubscriptionsKey(uid)] ?: emptySet() }
    suspend fun dismissSubscription(uid: String, key: String) {
        context.settingsDataStore.edit { it[dismissedSubscriptionsKey(uid)] = (it[dismissedSubscriptionsKey(uid)] ?: emptySet()) + key }
    }
    fun salaryGoal(uid: String): Flow<Double> = context.settingsDataStore.data.map { it[salaryGoalKey(uid)] ?: DEFAULT_SALARY_GOAL }
    suspend fun setSalaryGoal(uid: String, amount: Double) {
        context.settingsDataStore.edit { it[salaryGoalKey(uid)] = amount.coerceAtLeast(0.0) }
    }

    // Shift alarms are this phone's, not the profile's: a partner sharing the
    // profile wants no alarm for my shifts. Entries "dataUid|profileId|typeId=minuteOfDay".
    private val shiftAlarmsKey = stringSetPreferencesKey("shift_alarms")
    /** Every profile's entries, raw: only to notice a change. */
    val shiftAlarmEntries: Flow<Set<String>> = context.settingsDataStore.data.map { it[shiftAlarmsKey] ?: emptySet() }
    /** typeId -> minute of day, for one profile (owner uid of its data + profile id). */
    fun shiftAlarms(dataUid: String, profileId: String): Flow<Map<String, Int>> = context.settingsDataStore.data.map { prefs ->
        val prefix = "$dataUid|$profileId|"
        (prefs[shiftAlarmsKey] ?: emptySet()).mapNotNull { entry ->
            if (!entry.startsWith(prefix)) return@mapNotNull null
            val typeId = entry.removePrefix(prefix).substringBeforeLast('=')
            val minute = entry.substringAfterLast('=').toIntOrNull()?.takeIf { it in 0 until 24 * 60 } ?: return@mapNotNull null
            typeId to minute
        }.toMap()
    }
    /** [minuteOfDay] null removes the alarm. */
    suspend fun setShiftAlarm(dataUid: String, profileId: String, typeId: String, minuteOfDay: Int?) {
        val prefix = "$dataUid|$profileId|$typeId="
        context.settingsDataStore.edit { prefs ->
            val kept = (prefs[shiftAlarmsKey] ?: emptySet()).filterNot { it.startsWith(prefix) }.toSet()
            prefs[shiftAlarmsKey] = if (minuteOfDay == null) kept else kept + "$prefix$minuteOfDay"
        }
    }

    // The last balance a bank push reported per wallet, on this device only:
    // "dataUid|profileId|walletId=amount@millis". Read by the Finance screen's
    // «Баланс не збігається з банком» card (bank/BankBalanceCheck.kt).
    private val bankBalancesKey = stringSetPreferencesKey("bank_balances")
    fun bankBalances(dataUid: String, profileId: String): Flow<List<ua.rytm.app.bank.BankBalance>> = context.settingsDataStore.data.map { prefs ->
        val prefix = "$dataUid|$profileId|"
        (prefs[bankBalancesKey] ?: emptySet()).mapNotNull { entry ->
            if (!entry.startsWith(prefix)) return@mapNotNull null
            val walletId = entry.removePrefix(prefix).substringBeforeLast('=')
            val parts = entry.substringAfterLast('=').split('@')
            val amount = parts[0].toDoubleOrNull() ?: return@mapNotNull null
            val at = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            ua.rytm.app.bank.BankBalance(walletId, amount, at, complete = parts.getOrNull(2) == "s")
        }
    }
    /**
     * [amount] null forgets the wallet's figure (answered or dismissed).
     * [complete]: a Monobank sync's figure, which covers every operation saved before [at]
     * ("…@millis@s"); a push's figure covers only up to the push's own operation.
     */
    suspend fun setBankBalance(dataUid: String, profileId: String, walletId: String, amount: Double?, at: Long = System.currentTimeMillis(), complete: Boolean = false) {
        val prefix = "$dataUid|$profileId|$walletId="
        context.settingsDataStore.edit { prefs ->
            val kept = (prefs[bankBalancesKey] ?: emptySet()).filterNot { it.startsWith(prefix) }.toSet()
            prefs[bankBalancesKey] = if (amount == null) kept else kept + "$prefix$amount@$at${if (complete) "@s" else ""}"
        }
    }

    // Which wallet the user saved a bank card's operations to, on this device:
    // "dataUid|profileId|bankPackage|digits=walletId" (bank/WalletMatcher.kt).
    private val bankCardsKey = stringSetPreferencesKey("bank_card_wallets")
    fun bankCardWallets(dataUid: String, profileId: String): Flow<Map<String, String>> = context.settingsDataStore.data.map { prefs ->
        val prefix = "$dataUid|$profileId|"
        (prefs[bankCardsKey] ?: emptySet()).filter { it.startsWith(prefix) }.associate { entry ->
            entry.removePrefix(prefix).substringBeforeLast('=') to entry.substringAfterLast('=')
        }
    }
    suspend fun rememberBankCard(dataUid: String, profileId: String, cardKey: String, walletId: String) {
        val prefix = "$dataUid|$profileId|$cardKey="
        context.settingsDataStore.edit { prefs ->
            val kept = (prefs[bankCardsKey] ?: emptySet()).filterNot { it.startsWith(prefix) }.toSet()
            prefs[bankCardsKey] = kept + "$prefix$walletId"
        }
    }

    val cryptoCache: Flow<CryptoCache?> = context.settingsDataStore.data.map { prefs ->
        prefs[cryptoCacheKey]?.let { CryptoCache(it, prefs[cryptoCacheAtKey] ?: 0L) }
    }

    suspend fun setCryptoCache(json: String, at: Long) {
        context.settingsDataStore.edit { prefs ->
            prefs[cryptoCacheKey] = json
            prefs[cryptoCacheAtKey] = at
        }
    }
}

const val DEFAULT_SALARY_GOAL = 20000.0
val FINANCE_WIDGET_KEYS = listOf("goals", "dailyTip", "cryptoTop")
data class FinanceWidgetsConfig(val enabled: Set<String>, val order: List<String>)
data class CryptoCache(val json: String, val at: Long)

/**
 * The last server answer about Premium. [validUntil] gates offline starts;
 * the rest only describes the plan for the profile panel and the dialog:
 * [source] «play» or «grant», whether Play will renew it, its base plan and
 * the subscription's own end ([expiresAt], null for a grant).
 */
data class PremiumCache(
    val uid: String,
    val validUntil: Long,
    val source: String? = null,
    val autoRenewing: Boolean = false,
    val basePlan: String? = null,
    val expiresAt: Long? = null,
) {
    fun encode(): String = listOf(uid, validUntil, source.orEmpty(), autoRenewing, basePlan.orEmpty(), expiresAt?.toString().orEmpty()).joinToString("|")

    companion object {
        /** Reads both the old «uid|until» form and the full one. */
        fun parse(raw: String): PremiumCache? {
            val p = raw.split('|')
            if (p.size < 2) return null
            val until = p[1].toLongOrNull() ?: return null
            return PremiumCache(
                uid = p[0],
                validUntil = until,
                source = p.getOrNull(2)?.ifBlank { null },
                autoRenewing = p.getOrNull(3) == "true",
                basePlan = p.getOrNull(4)?.ifBlank { null },
                expiresAt = p.getOrNull(5)?.toLongOrNull(),
            )
        }
    }
}
