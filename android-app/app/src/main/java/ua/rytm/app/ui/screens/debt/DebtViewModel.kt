package ua.rytm.app.ui.screens.debt

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import com.google.firebase.auth.FirebaseAuth
import ua.rytm.app.RytmApplication
import ua.rytm.app.data.DebtRepository
import java.text.SimpleDateFormat
import java.util.Locale
import androidx.annotation.StringRes
import ua.rytm.app.R

// Mirrors js/debt.js's getCurrentDebt()/renderDebt()/addDebtEntry()/etc.
// Deliberately scoped like SHIFTS_SCREEN_SPEC.md's precedent: the SVG/Preact
// payoff-forecast burndown chart is NOT ported in this step (see
// ANDROID_MIGRATION.md's "chesno not done" for this step) — everything else
// (chips, hero balance, progress bar, due chip, collapsible info/history,
// payment CRUD with swipe-to-delete) is real.
/** Where a debt edit is saved and whether it's allowed — injectable for tests. */
interface DebtSaver {
    sealed interface Target {
        data class Editable(val ownerUid: String, val profileId: String) : Target
        data object ReadOnly : Target
        data object SignedOut : Target
    }
    suspend fun target(): Target
    suspend fun save(ownerUid: String, profileId: String, currentDebtId: Long?)
}

private class AppDebtSaver(private val app: RytmApplication) : DebtSaver {
    override suspend fun target(): DebtSaver.Target {
        val accountUid = FirebaseAuth.getInstance().currentUser?.uid ?: return DebtSaver.Target.SignedOut
        val profileId = app.activeProfileStore.getActiveProfileId(accountUid)
        val activeOwnerUid = app.activeProfileStore.getActiveProfileOwnerUid(accountUid)
        if (!app.profilesRepository.canEditProfile(accountUid, activeOwnerUid, profileId)) return DebtSaver.Target.ReadOnly
        return DebtSaver.Target.Editable(activeOwnerUid ?: accountUid, profileId)
    }
    override suspend fun save(ownerUid: String, profileId: String, currentDebtId: Long?) {
        app.debtSyncRepository.saveSnapshot(ownerUid, profileId, currentDebtId)
    }
}

class DebtViewModel(
    private val repository: DebtRepository,
    private val saver: DebtSaver,
    private val fieldSaveDebounceMs: Long = 600,
    shiftScaleFlow: kotlinx.coroutines.flow.Flow<ShiftScale?> = kotlinx.coroutines.flow.emptyFlow(),
    transactionsFlow: kotlinx.coroutines.flow.Flow<List<ua.rytm.app.ui.screens.finance.Transaction>> = kotlinx.coroutines.flow.emptyFlow(),
    /** The category the payment sheet's Finance form fills in («Повернення боргу»), in both app languages. */
    private val repaymentCategories: Set<String> = emptySet(),
) : ViewModel() {

    companion object {
        fun factory(app: RytmApplication) = viewModelFactory {
            initializer {
                val scale = kotlinx.coroutines.flow.combine(
                    app.shiftsRepository.shiftTypes,
                    app.shiftsRepository.shiftsByDate,
                    app.shiftsRepository.autoFillSchedule,
                    app.financeRepository.currencyRates,
                ) { types, days, schedule, rates ->
                    ua.rytm.app.ui.screens.shifts.EarningsForecast.typicalShiftPay(days, types, schedule)?.let { ShiftScale(it, rates) }
                }
                DebtViewModel(app.debtRepository, AppDebtSaver(app), shiftScaleFlow = scale, transactionsFlow = app.financeRepository.transactions, repaymentCategories = listOf("uk", "en").mapTo(HashSet()) { lang ->
                    app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(lang)) })
                        .getString(R.string.debt_finance_category)
                })
            }
        }
    }

    var debts by mutableStateOf<List<Debt>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    var currentDebtId by mutableStateOf<Long?>(null)
        private set

    val currentDebt: Debt?
        get() = debts.firstOrNull { it.id == currentDebtId } ?: debts.firstOrNull()

    var entryEditId by mutableStateOf<Long?>(null)
        private set

    var infoExpanded by mutableStateOf(false)
        private set

    var historyExpanded by mutableStateOf(false)
        private set

    var newEntrySheetOpen by mutableStateOf(false)
        private set

    var pendingDeleteDebt by mutableStateOf(false)
        private set

    /**
     * A payment whose swipe-delete is under way. Its row stays swiped until
     * Room drops it (cleared in the debts collector) or the delete fails.
     */
    var pendingDeleteEntryId by mutableStateOf<Long?>(null)
        private set

    /** The payment just deleted, for the screen's undo bar; consumed once shown. */
    var deletedEntry by mutableStateOf<DeletedEntry?>(null)
        private set
    fun consumeDeletedEntry() { deletedEntry = null }

    @get:StringRes
    var errorMessageRes by mutableStateOf<Int?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    fun consumeError() { errorMessageRes = null }

    /** Null until shifts with pay exist; then «≈ N shifts» shows on a loan I owe. */
    var shiftScale by mutableStateOf<ShiftScale?>(null)
        private set

    private var transactions by mutableStateOf<List<ua.rytm.app.ui.screens.finance.Transaction>>(emptyList())

    /** Recent payments of the open loan with no matching wallet operation (see [DebtWalletCheck]). */
    val unmatchedPaymentIds: Set<Long> by androidx.compose.runtime.derivedStateOf {
        currentDebt?.let { DebtWalletCheck.unmatchedPayments(it, transactions, java.time.LocalDate.now(), repaymentCategories) }.orEmpty()
    }

    init {
        shiftScaleFlow.onEach { shiftScale = it }.catch { }.launchIn(viewModelScope)
        transactionsFlow.onEach { transactions = it }.catch { }.launchIn(viewModelScope)
        repository.debts
            .onEach { list ->
                debts = list
                pendingDeleteEntryId?.let { id -> if (list.none { d -> d.entries.any { it.id == id } }) pendingDeleteEntryId = null }
                loading = false
                loadFailed = false
                if (currentDebtId == null || list.none { it.id == currentDebtId }) currentDebtId = list.firstOrNull()?.id
            }
            .catch { loading = false; loadFailed = true }
            .launchIn(viewModelScope)
    }

    fun switchDebt(id: Long) { currentDebtId = id }

    fun addDebt(
        name: String,
        fallbackName: String,
        direction: String = "owe",
        startAmount: Double = 0.0,
        currency: String = "UAH",
        dueDate: String = "",
    ) {
        val clean = name.trim().ifBlank { fallbackName }
        val debt = Debt(id = System.currentTimeMillis(), name = clean, note = "", currency = currency, startAmount = startAmount, dueDate = dueDate, entries = emptyList(), direction = direction)
        mutate(debt.id) { repository.addDebt(debt) }
        currentDebtId = debt.id
    }

    fun requestDeleteCurrentDebt() {
        pendingDeleteDebt = true
    }

    fun confirmDeleteDebt() {
        val id = currentDebtId ?: return
        mutate(null) { repository.deleteDebt(id) }
        pendingDeleteDebt = false
    }

    fun cancelDeleteDebt() { pendingDeleteDebt = false }

    fun updateInfo(name: String, note: String, currency: String, startAmount: Double, dueDate: String) {
        val cd = currentDebt ?: return
        mutate(cd.id, dropIfBusy = false) {
            repository.updateDebt(cd.copy(name = name.trim().ifBlank { cd.name }, note = note.trim(), currency = currency.ifBlank { "UAH" }, startAmount = startAmount, dueDate = dueDate))
            // Auto-filled balances follow a changed amount (a loan saved
            // without one showed «−100» until each payment was fixed by hand).
            rechainedEntries(cd.entries, cd.startAmount, startAmount)?.forEach { repository.updateEntry(cd.id, it) }
        }
    }

    fun updateRate(rate: Double) {
        val cd = currentDebt ?: return
        if (rate == cd.rate) return
        mutate(cd.id, dropIfBusy = false) { repository.updateDebt(cd.copy(rate = rate)) }
    }

    fun updateDueMonthly(monthly: Boolean) {
        val cd = currentDebt ?: return
        mutate(cd.id) { repository.updateDebt(cd.copy(dueMonthly = monthly)) }
    }

    fun updateDirection(direction: String) {
        val cd = currentDebt ?: return
        mutate(cd.id) { repository.updateDebt(cd.copy(direction = direction)) }
    }

    fun toggleInfoPanel() { infoExpanded = !infoExpanded }
    fun toggleHistoryPanel() { historyExpanded = !historyExpanded }

    fun openNewEntrySheet() { newEntrySheetOpen = true }
    fun closeNewEntrySheet() { newEntrySheetOpen = false }

    /** Mirrors addDebtEntry()'s auto-fill: a plain-number amount computes balance from the running total. */
    fun autoFillBalance(amountText: String, startText: String? = null, kind: String = DebtEntryKind.PAYMENT): String {
        val cd = currentDebt ?: return ""
        val base = if (startText != null) ua.rytm.app.ui.screens.finance.parseMoneyInput(startText) ?: return "" else cd.currentBalance()
        return autoDebtBalance(base, amountText, raises = kind == DebtEntryKind.INTEREST)
    }

    /** The other direction: a balance read off a statement gives the payment. */
    fun autoFillAmount(balanceText: String, startText: String? = null, kind: String = DebtEntryKind.PAYMENT): String {
        val cd = currentDebt ?: return ""
        val base = if (startText != null) ua.rytm.app.ui.screens.finance.parseMoneyInput(startText) ?: return "" else cd.currentBalance()
        return autoDebtAmount(base, balanceText, raises = kind == DebtEntryKind.INTEREST)
    }

    /**
     * A loan with no amount and no payments yet has nothing to count down
     * from: a first payment went straight below zero. The entry sheet then
     * asks for the total too ([addEntry]'s startText) and saves it with the payment.
     */
    fun needsStartAmount(cd: Debt): Boolean = cd.startAmount <= 0 && cd.entries.isEmpty()

    /**
     * A new amount for the loan without money moving (a discount, a new
     * agreement, a mistake fixed): the user types the new balance, the entry
     * keeps the signed difference as its amount.
     */
    fun addAdjustment(balanceText: String, dateText: String) {
        val cd = currentDebt ?: return
        val balance = ua.rytm.app.ui.screens.finance.parseMoneyInput(balanceText)?.takeIf { it >= 0 } ?: run { errorMessageRes = R.string.debt_balance_required; return }
        val change = kotlin.math.round((balance - cd.currentBalance()) * 100) / 100
        if (change == 0.0) { errorMessageRes = R.string.debt_adjust_same; return }
        val date = normalizeDebtEntryDate(dateText).ifBlank { todayLabel() }
        mutate(cd.id) {
            repository.addEntry(cd.id, DebtEntry(id = System.currentTimeMillis(), amount = formatSignedDebtNumber(change), balance = balance, date = date, kind = DebtEntryKind.ADJUST))
        }
        newEntrySheetOpen = false
    }

    fun addEntry(amountText: String, balanceText: String, dateText: String, startText: String? = null, kind: String = DebtEntryKind.PAYMENT) {
        if (kind == DebtEntryKind.ADJUST) return addAdjustment(balanceText, dateText)
        val cd = currentDebt ?: return
        val start = if (startText != null) {
            ua.rytm.app.ui.screens.finance.parseMoneyInput(startText)?.takeIf { it > 0 } ?: run { errorMessageRes = R.string.debt_start_required; return }
        } else null
        val base = start ?: cd.currentBalance()
        // A comma-decimal plain number is stored as "200.5" so the PWA parses it too.
        val amount = amountText.trim().let { if (parsePlainDebtAmount(it) != null) it.replace(',', '.') else it }
        if (amount.isEmpty()) { errorMessageRes = R.string.debt_amount_required; return }
        var balance = ua.rytm.app.ui.screens.finance.parseMoneyInput(balanceText)
        if (balance == null) {
            val plain = parsePlainDebtAmount(amount)
            balance = when {
                plain == null -> { errorMessageRes = R.string.debt_balance_required; return }
                kind == DebtEntryKind.INTEREST -> base + plain
                else -> base - plain
            }
        }
        val date = normalizeDebtEntryDate(dateText).ifBlank { todayLabel() }
        mutate(cd.id) {
            if (start != null) repository.updateDebt(cd.copy(startAmount = start))
            repository.addEntry(cd.id, DebtEntry(id = System.currentTimeMillis(), amount = amount, balance = balance, date = date, kind = kind))
        }
        newEntrySheetOpen = false
    }

    fun toggleEntryEdit(id: Long) {
        entryEditId = if (entryEditId == id) null else id
        editBaseline = if (entryEditId == id) currentDebt else null
    }

    /** The loan as it was when an entry's editor opened; null once its balance was typed by hand. */
    private var editBaseline: Debt? = null

    /** The balance follows the new amount, and so do the later ones that were counted from it ([recountedByAmount]). */
    fun updateEntryAmount(entry: DebtEntry, amount: String) {
        val cd = currentDebt ?: return
        val recounted = editBaseline?.takeIf { it.id == cd.id }?.recountedByAmount(entry.id, amount)?.associate { it.id to it.balance }
        mutate(cd.id, dropIfBusy = false) {
            repository.updateEntry(cd.id, entry.copy(amount = amount, balance = recounted?.get(entry.id) ?: entry.balance))
            val now = currentDebt?.takeIf { it.id == cd.id } ?: cd
            now.entries.forEach { e ->
                val balance = if (e.id == entry.id) null else recounted?.get(e.id)
                if (balance != null && balance != e.balance) repository.updateEntry(cd.id, e.copy(balance = balance))
            }
        }
    }

    fun updateEntryBalance(entry: DebtEntry, balanceText: String) {
        val cd = currentDebt ?: return
        val balance = ua.rytm.app.ui.screens.finance.parseMoneyEdit(balanceText) ?: return
        editBaseline = null
        mutate(cd.id, dropIfBusy = false) { repository.updateEntry(cd.id, entry.copy(balance = balance)) }
    }

    fun updateEntryDate(entry: DebtEntry, date: String) {
        val cd = currentDebt ?: return
        mutate(cd.id, dropIfBusy = false) { repository.updateEntry(cd.id, entry.copy(date = normalizeDebtEntryDate(date))) }
    }

    /**
     * Swipe deletes a payment at once and the screen offers undo for
     * [ua.rytm.app.ui.components.UNDO_SECONDS] (owner 2026-12-13); a confirm
     * dialog used to come first. Success lands in [deletedEntry].
     */
    /** Starts deleting [entry]; false when it is refused up front (no loan, a save or another delete in flight). */
    fun deleteEntry(entry: DebtEntry): Boolean {
        val cd = currentDebt ?: return false
        val debtId = cd.id
        if (saving || pendingDeleteEntryId != null) return false
        pendingDeleteEntryId = entry.id
        // Later balances go back up by what this payment took off.
        val moved = cd.shiftedByDeleting(entry.id)
        val movedIds = moved.mapTo(HashSet()) { it.id }
        viewModelScope.launch {
            val deleted = try {
                saveMutex.lock()
                try { mutateLocked(currentDebtId, { repository.deleteEntry(entry.id); moved.forEach { repository.updateEntry(debtId, it) } }) } finally { saveMutex.unlock() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!deleted) pendingDeleteEntryId = null
            if (deleted) {
                if (entryEditId == entry.id) entryEditId = null
                deletedEntry = DeletedEntry(debtId, entry, cd.entries.filter { it.id in movedIds })
            }
        }
        return true
    }

    /** Puts back a payment [deleteEntry] removed, with the same id, date and balance, and the balances it moved. */
    fun restoreEntry(deleted: DeletedEntry) {
        val (debtId, entry, shifted) = deleted
        viewModelScope.launch {
            saveMutex.lock()
            try { mutateLocked(currentDebtId, {
                repository.addEntry(debtId, entry)
                shifted.forEach { repository.updateEntry(debtId, it) }
            }) } finally { saveMutex.unlock() }
        }
    }

    // Field edits commit on every keystroke; dropping them while a save was in
    // flight kept only the first character ("1000,5" saved as 1, seen live).
    // Edits queue behind the mutex; add/delete keep the double-tap drop.
    private val saveMutex = kotlinx.coroutines.sync.Mutex()
    private fun mutate(nextCurrentDebtId: Long?, dropIfBusy: Boolean = true, change: suspend () -> Unit) {
        if (dropIfBusy && saving) return
        viewModelScope.launch { saveMutex.lock(); try { mutateLocked(nextCurrentDebtId, change, debounceSave = !dropIfBusy) } finally { saveMutex.unlock() } }
    }

    // Field edits fire per keystroke; each used to rewrite the whole debt doc
    // in Firestore (and echo to every other device). Room updates at once, the
    // cloud snapshot goes out once typing pauses.
    private var pendingSave: kotlinx.coroutines.Job? = null

    /** True once the change is in Room and (unless debounced) saved. */
    private suspend fun mutateLocked(nextCurrentDebtId: Long?, change: suspend () -> Unit, debounceSave: Boolean = false): Boolean {
        val target = when (val t = saver.target()) {
            is DebtSaver.Target.Editable -> t
            DebtSaver.Target.ReadOnly -> { errorMessageRes = R.string.profile_read_only; return false }
            DebtSaver.Target.SignedOut -> return false
        }
        val ownerUid = target.ownerUid
        val profileId = target.profileId
        val before = repository.snapshot()
        saving = true
        try {
            ua.rytm.app.data.LocalWriteLock.mutex.withLock { change() }
            pendingSave?.cancel()
            if (debounceSave && fieldSaveDebounceMs > 0) {
                pendingSave = viewModelScope.launch {
                    kotlinx.coroutines.delay(fieldSaveDebounceMs)
                    runCatching { ua.rytm.app.data.LocalWriteLock.mutex.withLock { saver.save(ownerUid, profileId, nextCurrentDebtId) } }
                        .onFailure { if (it !is CancellationException) errorMessageRes = R.string.common_save_failed }
                }
            } else {
                ua.rytm.app.data.LocalWriteLock.mutex.withLock { saver.save(ownerUid, profileId, nextCurrentDebtId) }
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            repository.restore(before)
            errorMessageRes = R.string.common_save_failed
            return false
        } finally {
            saving = false
        }
    }
}


fun formatDebtNumber(v: Double): String {
    val r = Math.round(v * 100) / 100.0
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
}

fun todayLabel(): String = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(java.util.Date())
