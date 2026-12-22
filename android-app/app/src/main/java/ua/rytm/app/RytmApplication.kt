package ua.rytm.app

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import android.app.Application
import androidx.room.Room
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import ua.rytm.app.data.BudgetsSyncRepository
import ua.rytm.app.data.AutoRulesSyncRepository
import ua.rytm.app.data.CategoriesSyncRepository
import ua.rytm.app.data.CurrencyRatesSyncRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ua.rytm.app.data.WidgetSettingsSyncRepository
import ua.rytm.app.data.DebtRepository
import ua.rytm.app.data.DebtSyncRepository
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.FinanceSyncRepository
import ua.rytm.app.data.GoalsSyncRepository
import ua.rytm.app.data.RecurringSyncRepository
import ua.rytm.app.data.TransactionsSyncRepository
import ua.rytm.app.data.ShiftsRepository
import ua.rytm.app.data.ShiftsSyncRepository
import ua.rytm.app.data.TagsSyncRepository
import ua.rytm.app.data.BackupsRepository
import ua.rytm.app.data.PushRepository
import ua.rytm.app.data.ProfileSyncCoordinator
import ua.rytm.app.data.ProfileAppearanceRepository
import ua.rytm.app.data.ProfilesRepository
import ua.rytm.app.data.local.ActiveProfileStore
import ua.rytm.app.data.local.PinStore
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.RytmMigrations
import ua.rytm.app.data.local.SettingsStore
import ua.rytm.app.push.ensureNotificationChannel

class RytmApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Crash reports (release/qa only): stack traces + device model/OS, no
        // user id or financial data is attached. Debug builds stay silent.
        com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance()
            .isCrashlyticsCollectionEnabled = !BuildConfig.DEBUG
        // See build.gradle.kts's USE_FIREBASE_EMULATOR comment — off by default,
        // only set by an explicit -PuseFirebaseEmulator=true build. Must run before
        // anything touches FirebaseAuth/FirebaseFirestore (both below are `by lazy`,
        // so this is safe as long as onCreate() runs first, which Application
        // guarantees). 10.0.2.2 is the Android emulator's alias for the host
        // machine's localhost.
        if (BuildConfig.USE_FIREBASE_EMULATOR) {
            // "127.0.0.1", not the usual AVD host-alias "10.0.2.2" — this environment's
            // Windows Firewall silently drops inbound connections to the emulator ports
            // from the AVD's virtual subnet (a real, unprivileged constraint: creating a
            // firewall rule needs admin rights this session doesn't have and shouldn't
            // take). `adb reverse tcp:8080 tcp:8080`/`tcp:9099 tcp:9099` tunnels the
            // device's own localhost through the already-established ADB connection
            // instead, sidestepping the firewall question entirely.
            FirebaseAuth.getInstance().useEmulator("127.0.0.1", 9099)
            FirebaseFirestore.getInstance().useEmulator("127.0.0.1", 8080)
        }
        // Created unconditionally at process start, not lazily from Settings —
        // the system's own auto-display path for a backgrounded push (see
        // RytmMessagingService's doc comment) needs the channel to already
        // exist the first time a push arrives, which can happen before the
        // user ever opens Settings on a device that registered a token on a
        // previous install/run. NotificationManager.createNotificationChannel()
        // is a safe no-op when the channel already exists (same id, same
        // settings), so calling this on every cold start is fine.
        ensureNotificationChannel(this)
        runCatching { ua.rytm.app.summary.MonthSummaryWorker.schedule(this) }
        startWidgetRefresh()
        ua.rytm.app.alarm.ShiftAlarms.observe(this)
    }

    // Home-screen widget follows the data: any change to the inputs it shows
    // (debounced — a sync writes many rows at once) re-renders placed widgets.
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun startWidgetRefresh() {
        val auth = kotlinx.coroutines.flow.callbackFlow {
            val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
            FirebaseAuth.getInstance().addAuthStateListener(listener)
            awaitClose { FirebaseAuth.getInstance().removeAuthStateListener(listener) }
        }
        kotlinx.coroutines.flow.merge(
            financeRepository.wallets, financeRepository.transactions, financeRepository.currencyRates,
            shiftsRepository.shiftTypes, shiftsRepository.shiftsByDate, shiftsRepository.autoFillSchedule,
            settingsStore.hideAmounts, auth,
        )
            .debounce(1500)
            .onEach { runCatching { ua.rytm.app.widget.RytmWidget.refresh(this) } }
            .launchIn(appScope)
        // Each sign-in (and sign-out) asks again: Premium belongs to the account, not the device.
        auth.distinctUntilChanged().onEach { runCatching { premiumRepository.refresh() } }.launchIn(appScope)
        settingsStore.financialMonthStart.onEach { ua.rytm.app.data.FinancialMonth.startDay = it }.launchIn(appScope)
        appScope.launch(Dispatchers.IO) { runCatching { ua.rytm.app.widget.RytmWidget.publishPreviewOnce(this@RytmApplication) } }
    }

    val database: RytmDatabase by lazy {
        // Room is a cache of Firestore, so the destructive fallback re-pulls
        // from the cloud — but it drops any not-yet-synced local edits, and
        // the app now has Play testers. Every schema bump from v16 on must
        // ship a real Migration (schemas/ is exported for exactly that).
        Room.databaseBuilder(this, RytmDatabase::class.java, "rytm.db")
            .addMigrations(*RytmMigrations.ALL)
            // Only pre-release schemas (<13) have no migration path; from 13 up
            // a missing Migration must crash in testing, not silently wipe data.
            .fallbackToDestructiveMigrationFrom(true, *(1 until RytmMigrations.FIRST_MIGRATED_VERSION).toList().toIntArray())
            .build()
    }
    val financeRepository: FinanceRepository by lazy { FinanceRepository(database) }
    val shiftsRepository: ShiftsRepository by lazy { ShiftsRepository(database, shiftsSyncRepository) }
    val debtRepository: DebtRepository by lazy { DebtRepository(database) }
    val settingsStore: SettingsStore by lazy { SettingsStore(this) }
    val pinStore: PinStore by lazy { PinStore(this) }
    val financeDoc: ua.rytm.app.data.FinanceDoc by lazy {
        ua.rytm.app.data.FinanceDoc(FirebaseFirestore.getInstance(), ua.rytm.app.data.PrefsOutboxStorage(this), appScope, { FirebaseAuth.getInstance().currentUser?.uid }) { uid, profileId ->
            appScope.launch(Dispatchers.IO) { profileSyncCoordinator.undoRejectedEdit(uid, profileId) }
        }
    }
    val financeSyncRepository: FinanceSyncRepository by lazy { FinanceSyncRepository(database, financeDoc) }
    val shiftsSyncRepository: ShiftsSyncRepository by lazy { ShiftsSyncRepository(database, FirebaseFirestore.getInstance()) }
    val categoriesSyncRepository: CategoriesSyncRepository by lazy { CategoriesSyncRepository(database, financeDoc) }
    val transactionsSyncRepository: TransactionsSyncRepository by lazy { TransactionsSyncRepository(database, FirebaseFirestore.getInstance()) }
    val debtSyncRepository: DebtSyncRepository by lazy { DebtSyncRepository(database, FirebaseFirestore.getInstance()) }
    val budgetsSyncRepository: BudgetsSyncRepository by lazy { BudgetsSyncRepository(database, financeDoc) }
    val tagsSyncRepository: TagsSyncRepository by lazy { TagsSyncRepository(database, financeDoc) }
    val recurringSyncRepository: RecurringSyncRepository by lazy { RecurringSyncRepository(database, financeDoc) }
    val goalsSyncRepository: GoalsSyncRepository by lazy { GoalsSyncRepository(database, financeDoc) }
    val currencyRatesSyncRepository: CurrencyRatesSyncRepository by lazy { CurrencyRatesSyncRepository(database, FirebaseFirestore.getInstance()) }
    val transactionsCsvRepository: ua.rytm.app.data.TransactionsCsvRepository by lazy { ua.rytm.app.data.TransactionsCsvRepository(database, FirebaseFirestore.getInstance()) }
    /** Process-lifetime scope for work that must outlive any single screen. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val premiumRepository: ua.rytm.app.data.PremiumRepository by lazy { ua.rytm.app.data.PremiumRepository(this, settingsStore, appScope) }
    val monobankRepository: ua.rytm.app.data.MonobankRepository by lazy { ua.rytm.app.data.MonobankRepository(database, com.google.firebase.firestore.FirebaseFirestore.getInstance(), com.google.firebase.auth.FirebaseAuth.getInstance(), settingsStore, financeDoc) }
    val monobankSyncCoordinator: ua.rytm.app.data.MonobankSyncCoordinator by lazy { ua.rytm.app.data.MonobankSyncCoordinator(monobankRepository, appScope) { ownerUid, profileId ->
        val me = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        me != null && activeProfileStore.getActiveProfileId(me) == profileId && (activeProfileStore.getActiveProfileOwnerUid(me) ?: me) == ownerUid
    } }

    /**
     * One-shot action requested from outside the UI (home-screen widget "+").
     * Held until a screen consumes it, so it survives the PIN gate.
     */
    val pendingLaunchAction = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Pre-fill for that new-transaction sheet (bank-push suggestion), consumed with it. */
    val pendingPrefill = kotlinx.coroutines.flow.MutableStateFlow<ua.rytm.app.bank.TxPrefill?>(null)
    /** «До операцій» from the Analytics tab: the history filter Finance applies once it shows. */
    val pendingHistoryJump = kotlinx.coroutines.flow.MutableStateFlow<ua.rytm.app.ui.screens.finance.HistoryJump?>(null)
    val widgetSettingsSyncRepository: WidgetSettingsSyncRepository by lazy { WidgetSettingsSyncRepository(settingsStore, FirebaseFirestore.getInstance()) }
    val autoRulesSyncRepository: AutoRulesSyncRepository by lazy { AutoRulesSyncRepository(database, financeDoc) }
    val pushRepository: PushRepository by lazy { PushRepository(FirebaseFirestore.getInstance()) }
    val scheduleFeedRepository: ua.rytm.app.data.ScheduleFeedRepository by lazy { ua.rytm.app.data.ScheduleFeedRepository(FirebaseFirestore.getInstance()) }
    val backupsRepository: BackupsRepository by lazy {
        BackupsRepository(FirebaseFirestore.getInstance(), com.google.firebase.functions.FirebaseFunctions.getInstance())
    }
    val insightsRepository: ua.rytm.app.data.InsightsRepository by lazy { ua.rytm.app.data.InsightsRepository() }
    val activeProfileStore: ActiveProfileStore by lazy { ActiveProfileStore(this) }
    val profilesRepository: ProfilesRepository by lazy { ProfilesRepository(FirebaseFirestore.getInstance()) }
    val profileAppearanceRepository: ProfileAppearanceRepository by lazy { ProfileAppearanceRepository(FirebaseFirestore.getInstance()) }
    val profileSyncCoordinator: ProfileSyncCoordinator by lazy { ProfileSyncCoordinator(this) }
}
