package ua.rytm.app.ui.screens

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import ua.rytm.app.data.toTransactions
import ua.rytm.app.data.totalsGap
import ua.rytm.app.R
import ua.rytm.app.RytmApplication
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import ua.rytm.app.data.BackupCreateResult
import ua.rytm.app.data.BackupException
import ua.rytm.app.data.BackupInfo
import ua.rytm.app.data.CsvImportPreview

/** A snackbar message, resolved by the screen so it follows the in-app language. */
sealed interface SettingsMessage {
    data class Text(@StringRes val res: Int, val arg: Any? = null) : SettingsMessage
    data class Plural(@PluralsRes val res: Int, val count: Int) : SettingsMessage
}

// CSV import/export and push registration used to run in SettingsScreen's
// own rememberCoroutineScope: switching tabs or recreating the Activity
// mid-operation cancelled it half-way, and the rememberSaveable busy flag
// then restored as `true` with no job left to clear it, leaving the CSV
// buttons disabled. viewModelScope outlives both.
class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as RytmApplication
    private val csvRepository get() = app.transactionsCsvRepository

    var message by mutableStateOf<SettingsMessage?>(null)
        private set
    fun consumeMessage() { message = null }
    fun postMessage(m: SettingsMessage) { message = m }

    // Preference writes run here, not in the screen's scope, so they outlive
    // a recreation (a language change recreates the Activity).
    fun setThemePreference(pref: ua.rytm.app.data.local.ThemePreference) { viewModelScope.launch { app.settingsStore.setThemePreference(pref) } }
    fun setLanguage(language: String) {
        // Android 13+: the platform per-app locale is the one source of truth
        // (it is what system Settings → App languages shows); MainActivity
        // copies it into the stored setting. Older versions: the stored setting.
        ua.rytm.app.ui.setSystemAppLanguage(app, language)
        viewModelScope.launch { app.settingsStore.setLanguage(language) }
    }
    fun setHideAmounts(hidden: Boolean) { viewModelScope.launch { app.settingsStore.setHideAmounts(hidden) } }
    fun setFinancialMonthStart(uid: String, profileId: String, day: Int) {
        viewModelScope.launch { app.widgetSettingsSyncRepository.saveFinancialMonthStart(uid, profileId, day) }
    }
    fun setShowBalanceAfter(show: Boolean) { viewModelScope.launch { app.settingsStore.setShowBalanceAfter(show) } }
    fun setAmountCalculator(on: Boolean) { viewModelScope.launch { app.settingsStore.setAmountCalculator(on) } }
    fun setPrivacyCacheEnabled(enabled: Boolean) { viewModelScope.launch { app.settingsStore.setPrivacyCacheEnabled(enabled) } }

    var csvBusy by mutableStateOf(false)
        private set
    var csvImportPreview by mutableStateOf<CsvImportPreview?>(null)
        private set
    /** A statement's rows all go to one wallet; the user can change the matched one. */
    fun selectStatementWallet(wallet: ua.rytm.app.ui.screens.finance.Wallet) {
        val preview = csvImportPreview ?: return
        val statement = preview.statement
        if (statement == null) {
            csvImportPreview = preview.copy(transactions = preview.transactions.map { it.copy(walletId = wallet.id, currency = wallet.currency) })
            return
        }
        // Which stored operations a row corrects depends on the wallet: plan again.
        viewModelScope.launch {
            val plan = planStatement(statement, wallet)
            csvImportPreview = preview.copy(transactions = plan.added, corrected = plan.corrected)
        }
    }

    private suspend fun planStatement(statement: ua.rytm.app.data.Statement, wallet: ua.rytm.app.ui.screens.finance.Wallet? = null): ua.rytm.app.data.StatementPlan {
        val me = FirebaseAuth.getInstance().currentUser
        val finance = app.financeRepository
        return statement.toTransactions(
            finance.wallets.first(), finance.transactions.first(), finance.categoriesByType.first(),
            me?.uid, me?.displayName?.takeIf { it.isNotBlank() } ?: me?.email?.substringBefore('@'), wallet,
        )
    }

    fun dismissImportPreview() { if (!csvBusy) csvImportPreview = null }

    /** A statement table from a bank without its own reader, waiting for the user to name its columns. */
    data class StatementTableDraft(val table: List<List<String>>, val mapping: ua.rytm.app.data.StatementTable.Mapping)
    var statementTable by mutableStateOf<StatementTableDraft?>(null)
        private set
    fun dismissStatementTable() { statementTable = null }

    fun applyStatementMapping(mapping: ua.rytm.app.data.StatementTable.Mapping) {
        val draft = statementTable ?: return
        viewModelScope.launch {
            try {
                val result = ua.rytm.app.data.StatementTable.apply(draft.table, mapping)
                val finance = app.financeRepository
                val plan = planStatement(result.statement)
                app.settingsStore.setStatementMapping(
                    ua.rytm.app.data.StatementTable.signature(draft.table, mapping.headerRow),
                    with(mapping) { listOf(headerRow, date, amount, debit, credit, details).joinToString(",") { it?.toString().orEmpty() } },
                )
                statementTable = null
                if (plan.isEmpty) message = SettingsMessage.Text(R.string.settings_csv_empty)
                else csvImportPreview = ua.rytm.app.data.CsvImportPreview(plan.added, emptyList(), null, finance.wallets.first(), plan.corrected, result.statement)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = SettingsMessage.Text(R.string.settings_csv_import_failed)
            }
        }
    }

    /** The saved mapping for this header line, if it still fits the table. */
    private suspend fun savedMapping(table: List<List<String>>): ua.rytm.app.data.StatementTable.Mapping? {
        val guess = ua.rytm.app.data.StatementTable.guess(table)
        val raw = app.settingsStore.statementMapping(ua.rytm.app.data.StatementTable.signature(table, guess.headerRow)) ?: return null
        val parts = raw.split(",").map { it.toIntOrNull() }
        if (parts.size != 6 || parts[0] == null || parts[1] == null) return null
        val width = table.getOrNull(parts[0]!!)?.size ?: return null
        if (parts.drop(1).any { it != null && it >= width }) return null
        return ua.rytm.app.data.StatementTable.Mapping(parts[0]!!, parts[1]!!, parts[2], parts[3], parts[4], parts[5])
    }

    private suspend fun openStatementTable(bytes: ByteArray): Boolean {
        val table = withContext(Dispatchers.Default) { ua.rytm.app.data.StatementTable.read(bytes) } ?: return false
        if (!app.premiumRepository.isPremium.value) {
            message = SettingsMessage.Text(R.string.premium_required)
            return true
        }
        statementTable = StatementTableDraft(table, savedMapping(table) ?: ua.rytm.app.data.StatementTable.guess(table))
        return true
    }

    var pushBusy by mutableStateOf(false)
        private set
    var pendingPushEnabled by mutableStateOf<Boolean?>(null)
        private set
    fun settlePendingPush(actual: Boolean) { if (pendingPushEnabled == actual) pendingPushEnabled = null }

    fun exportCsv(uri: Uri, language: String) {
        if (csvBusy) return
        csvBusy = true
        viewModelScope.launch {
            try {
                val csv = csvRepository.export(language)
                val written = withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)); true } ?: false
                }
                message = SettingsMessage.Text(if (written) R.string.settings_csv_exported else R.string.settings_csv_export_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = SettingsMessage.Text(R.string.settings_csv_export_failed)
            } finally {
                csvBusy = false
            }
        }
    }

    fun exportXlsx(uri: Uri, language: String) {
        if (csvBusy) return
        csvBusy = true
        viewModelScope.launch {
            try {
                val bytes = csvRepository.exportXlsx(language)
                val written = withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { it.write(bytes); true } ?: false
                }
                message = SettingsMessage.Text(if (written) R.string.settings_xlsx_exported else R.string.settings_csv_export_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = SettingsMessage.Text(R.string.settings_csv_export_failed)
            } finally {
                csvBusy = false
            }
        }
    }

    fun readImport(uri: Uri) {
        if (csvBusy) return
        csvBusy = true
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                if (bytes != null && ua.rytm.app.data.StatementTable.isLegacyXls(bytes)) {
                    message = SettingsMessage.Text(R.string.statement_old_xls)
                    return@launch
                }
                // An xlsx that is not monobank's own layout is another bank's table.
                val monobankRows = if (bytes != null && ua.rytm.app.data.MonobankStatement.isXlsx(bytes)) {
                    withContext(Dispatchers.Default) { runCatching { ua.rytm.app.data.MonobankStatement.parse(bytes).rows.size }.getOrDefault(0) }
                } else 0
                // Rytm's own Excel export comes back like its CSV: free, no column mapping.
                if (bytes != null && ua.rytm.app.data.MonobankStatement.isXlsx(bytes) && monobankRows == 0) {
                    val table = withContext(Dispatchers.Default) { ua.rytm.app.data.StatementTable.read(bytes) }
                    if (table != null && csvRepository.isOwnTable(table)) {
                        val preview = csvRepository.parseRows(table)
                        when {
                            preview.transactions.isNotEmpty() -> csvImportPreview = preview
                            preview.errors.isEmpty() -> message = SettingsMessage.Text(R.string.settings_csv_empty)
                            else -> message = SettingsMessage.Plural(R.plurals.settings_csv_no_valid_rows, preview.errors.size)
                        }
                        return@launch
                    }
                }
                if (bytes != null && ua.rytm.app.data.MonobankStatement.isXlsx(bytes) && monobankRows == 0) {
                    if (!openStatementTable(bytes)) message = SettingsMessage.Text(R.string.settings_csv_read_failed)
                    return@launch
                }
                if (bytes != null && (ua.rytm.app.data.MonobankStatement.isXlsx(bytes) || ua.rytm.app.data.PumbStatement.isPdf(bytes))) {
                    if (!app.premiumRepository.isPremium.value) {
                        message = SettingsMessage.Text(R.string.premium_required)
                        return@launch
                    }
                    val finance = app.financeRepository
                    val statement = withContext(Dispatchers.Default) {
                        if (ua.rytm.app.data.PumbStatement.isPdf(bytes)) ua.rytm.app.data.PumbStatement.read(app, bytes) else ua.rytm.app.data.MonobankStatement.parse(bytes)
                    }
                    val plan = planStatement(statement)
                    if (plan.isEmpty) message = SettingsMessage.Text(R.string.settings_csv_empty)
                    else csvImportPreview = ua.rytm.app.data.CsvImportPreview(plan.added, emptyList(), statement.totalsGap(), finance.wallets.first(), plan.corrected, statement)
                    return@launch
                }
                val text = bytes?.toString(Charsets.UTF_8)
                if (text == null) {
                    message = SettingsMessage.Text(R.string.settings_csv_read_failed)
                    return@launch
                }
                // Rytm's own CSV export has 11 columns; any other table is a bank's.
                val preview = runCatching { csvRepository.parse(text) }.getOrNull()
                // A bank table that happens to have 11 columns fails every row of our own format.
                if (preview == null || (preview.transactions.isEmpty() && preview.errors.isNotEmpty())) {
                    if (!openStatementTable(checkNotNull(bytes))) message = if (preview == null) SettingsMessage.Text(R.string.settings_csv_read_failed)
                        else SettingsMessage.Plural(R.plurals.settings_csv_no_valid_rows, preview.errors.size)
                    return@launch
                }
                when {
                    preview.transactions.isNotEmpty() -> csvImportPreview = preview
                    preview.errors.isEmpty() -> message = SettingsMessage.Text(R.string.settings_csv_empty)
                    else -> message = SettingsMessage.Plural(R.plurals.settings_csv_no_valid_rows, preview.errors.size)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = SettingsMessage.Text(R.string.settings_csv_import_failed)
            } finally {
                csvBusy = false
            }
        }
    }

    fun confirmImport(dataOwnerUid: String, profileId: String) {
        val preview = csvImportPreview ?: return
        if (csvBusy) return
        csvBusy = true
        viewModelScope.launch {
            try {
                if (dataOwnerUid == FirebaseAuth.getInstance().currentUser?.uid) safetyBackup(profileId, "pre_import")
                csvRepository.import(dataOwnerUid, profileId, preview.transactions + preview.corrected)
                message = SettingsMessage.Text(R.string.settings_csv_imported, preview.transactions.size)
                csvImportPreview = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = SettingsMessage.Text(R.string.settings_csv_import_save_failed)
            } finally {
                csvBusy = false
            }
        }
    }

    // Mirrors js/notifications.js's enablePushNotifications(): persist the
    // user's intent first, then register/unregister the FCM token.
    fun setPushEnabled(accountUid: String, dataOwnerUid: String, profileId: String, target: Boolean) {
        if (pushBusy) return
        pendingPushEnabled = target
        pushBusy = true
        viewModelScope.launch {
            var preferenceSaved = false
            try {
                app.settingsStore.setPushEnabled(accountUid, target)
                preferenceSaved = true
                withTimeout(10_000) {
                    if (target) app.pushRepository.enable(accountUid, dataOwnerUid, profileId)
                    else app.pushRepository.disable(accountUid, dataOwnerUid, profileId)
                }
                message = SettingsMessage.Text(if (target) R.string.settings_push_enabled else R.string.settings_push_disabled)
            } catch (e: TimeoutCancellationException) {
                // withTimeout's own exception IS a CancellationException — must be
                // handled as a failure here, not rethrown as a scope cancellation.
                Log.e("RytmPush", "Push registration timed out; keeping user preference=$target", e)
                message = SettingsMessage.Text(R.string.settings_push_change_failed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("RytmPush", "Push registration failed; keeping user preference=$target", e)
                message = SettingsMessage.Text(R.string.settings_push_change_failed)
                if (!preferenceSaved) pendingPushEnabled = null
            } finally {
                pushBusy = false
            }
        }
    }

    // Deletes remote docs, then local tables — a multi-step destructive
    // operation that must never be cancelled half-way by leaving the screen.
    var resetProfileBusy by mutableStateOf(false)
        private set
    var resetProfileSucceeded by mutableStateOf(false)
        private set
    fun consumeResetSucceeded() { resetProfileSucceeded = false }

    fun resetProfile(uid: String, profileId: String, activeProfileOwnerUid: String?) {
        if (resetProfileBusy) return
        resetProfileBusy = true
        viewModelScope.launch {
            try {
                if (activeProfileOwnerUid == null) safetyBackup(profileId, "pre_reset")
                app.profileSyncCoordinator.resetOwnProfile(uid, profileId, activeProfileOwnerUid)
                resetProfileSucceeded = true
                message = SettingsMessage.Text(R.string.settings_reset_success)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = SettingsMessage.Text(R.string.settings_reset_failed)
            } finally {
                resetProfileBusy = false
            }
        }
    }

    // ── Cloud backups (functions/lib/backup.js) ──
    /** null while loading. Own profiles only — the screen hides this for shared ones. */
    fun backups(uid: String, profileId: String): Flow<List<BackupInfo>?> =
        app.backupsRepository.observe(uid, profileId).catch { emit(emptyList()) }

    var backupBusy by mutableStateOf(false)
        private set
    var restoringBackupId by mutableStateOf<String?>(null)
        private set
    var restoreSucceeded by mutableStateOf(false)
        private set
    fun consumeRestoreSucceeded() { restoreSucceeded = false }

    fun createBackup(profileId: String) {
        if (backupBusy) return
        backupBusy = true
        viewModelScope.launch {
            try {
                message = SettingsMessage.Text(
                    when (app.backupsRepository.create(profileId)) {
                        BackupCreateResult.Created -> R.string.backups_created
                        BackupCreateResult.Unchanged -> R.string.backups_unchanged
                        BackupCreateResult.Empty -> R.string.backups_nothing
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("RytmBackup", "Backup failed", e)
                message = SettingsMessage.Text(backupErrorRes(e))
            } finally {
                backupBusy = false
            }
        }
    }

    fun restoreBackup(uid: String, profileId: String, backupId: String) {
        if (restoringBackupId != null) return
        restoringBackupId = backupId
        viewModelScope.launch {
            try {
                app.backupsRepository.restore(backupId)
                app.profileSyncCoordinator.reloadActiveProfile(uid, profileId)
                restoreSucceeded = true
                message = SettingsMessage.Text(R.string.backups_restored)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("RytmBackup", "Restore failed", e)
                message = SettingsMessage.Text(backupErrorRes(e))
            } finally {
                restoringBackupId = null
            }
        }
    }

    private fun backupErrorRes(e: Exception) =
        if ((e as? BackupException)?.code == FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED) R.string.backups_rate_limited
        else R.string.backups_failed

    // Best-effort snapshot before a destructive bulk action. Never blocks the
    // action itself (offline, server hiccup) — the daily backup still exists.
    private suspend fun safetyBackup(profileId: String, reason: String) {
        try {
            withTimeout(20_000) { app.backupsRepository.create(profileId, reason) }
        } catch (e: TimeoutCancellationException) {
            Log.w("RytmBackup", "Safety backup ($reason) timed out", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RytmBackup", "Safety backup ($reason) failed", e)
        }
    }
}
