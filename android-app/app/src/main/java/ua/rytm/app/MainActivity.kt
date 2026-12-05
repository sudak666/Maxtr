package ua.rytm.app

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.lifecycleScope
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import ua.rytm.app.data.local.ThemePreference
import ua.rytm.app.navigation.RytmNavHost
import ua.rytm.app.ui.screens.auth.AuthViewModel
import ua.rytm.app.ui.screens.auth.LoginScreen
import ua.rytm.app.ui.screens.pin.PinLockScreen
import ua.rytm.app.ui.screens.pin.PinViewModel
import ua.rytm.app.ui.screens.onboarding.OnboardingScreen
import ua.rytm.app.ui.theme.RytmTheme
import ua.rytm.app.ui.LocalHideAmounts
import ua.rytm.app.ui.applyAppLanguage
import ua.rytm.app.ui.systemAppLanguage
import ua.rytm.app.ui.wrapContext
import ua.rytm.app.ui.LocalReducedMotion
import ua.rytm.app.ui.rememberReducedMotion

// FragmentActivity (not plain ComponentActivity) — androidx.biometric's
// BiometricPrompt requires a FragmentActivity host for the PIN screen's
// fingerprint/face fallback (see ui/screens/pin/BiometricUtil.kt). Compose's
// setContent extension works identically on either base class.
class MainActivity : FragmentActivity() {
    // See ui/AppLanguage.kt's wrapContext() doc comment: this is what
    // actually makes the in-app language toggle change visible text —
    // AppCompatDelegate.setApplicationLocales() alone was verified live to
    // not persist on two independent test environments.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Compose paints an opaque full-screen Surface, so the theme's window
        // background is pure overdraw once the first frame is up.
        window.decorView.post { window.setBackgroundDrawable(null) }
        val app = application as RytmApplication
        handleLaunchAction(intent)
        ua.rytm.app.shortcuts.AppShortcuts.publish(this)
        setContent {
            // Nullable initial on purpose (same reasoning as `hasPin` below):
            // committing to a theme before DataStore is read guaranteed a
            // dark first frame for every light-theme user.
            val themePreference by app.settingsStore.themePreference.collectAsStateWithLifecycle(initialValue = null)
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themePreference) {
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
                ThemePreference.SYSTEM -> systemDark
                null -> systemDark
            }
            val hideAmounts by app.settingsStore.hideAmounts.collectAsStateWithLifecycle(initialValue = false)
            var language by remember { mutableStateOf<String?>(null) }
            val reducedMotion = rememberReducedMotion()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            LaunchedEffect(Unit) { app.settingsStore.language.collect { language = it } }
            // Android 13+: the platform per-app locale (system Settings → App
            // languages, or the in-app toggle, which writes it too) wins; the
            // stored setting just follows it. Without one (first start, older
            // Android) the stored setting is applied.
            LaunchedEffect(language) {
                val lang = language ?: return@LaunchedEffect
                val system = systemAppLanguage(this@MainActivity)
                if (system != null && system != lang) { app.settingsStore.setLanguage(system); return@LaunchedEffect }
                if (applyAppLanguage(this@MainActivity, lang)) recreate()
            }
            RytmTheme(darkTheme = darkTheme) {
                CompositionLocalProvider(LocalHideAmounts provides hideAmounts, LocalReducedMotion provides reducedMotion) {
                // Overdraw: this Surface is the ONE full-screen background layer.
                // It uses `background` (what every tab's Scaffold used to paint on
                // top of it), the tabs' Scaffolds are transparent, and the window
                // background is dropped after the first frame (onCreate below) —
                // measured live on an A51: the whole screen was drawn 3x before.
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (themePreference == null) return@Surface
                    val authViewModel: AuthViewModel = viewModel()
                    val uid = authViewModel.currentUser?.uid
                    if (uid == null) {
                        LoginScreen(authViewModel)
                    } else {
                        // One-time cold sync on sign-in, against whichever profile this
                        // device was last active on (defaults to the account's own
                        // default profile — see ActiveProfileStore) — see
                        // ProfileSyncCoordinator for exactly what runs and in what order
                        // (step 30 pulled this out of being inlined here directly, so an
                        // in-session profile switch, see ProfilesManagerSheet, can reuse
                        // the identical sequence instead of risking the two paths
                        // drifting apart).
                        //
                        // Real bug found verifying this against the Firestore emulator
                        // (still true after the step-30 extraction): each domain's
                        // seedIfEmpty() only ever ran from its own ViewModel.init, i.e.
                        // only once the user actually visited that tab — a first-time
                        // sign-in landing on Finance (the start destination) pushed real
                        // seed wallets but pushed an EMPTY shiftTypes array, since
                        // ShiftsViewModel never got created. seedIfEmpty() is idempotent
                        // (checks count()==0 first), so calling it for every synced
                        // domain before syncing is a safe, correct fix.
                        // Sign-out releases this device's push token; re-register it
                        // for an account that has push turned on (also heals a token
                        // that drifted while the app was closed).
                        LaunchedEffect(uid) {
                            if (app.settingsStore.isPushEnabled(uid).first()) runCatching { app.pushRepository.enable(uid) }
                        }
                        LaunchedEffect(uid) {
                            app.profileSyncCoordinator.loadOnSignIn(uid)
                        }
                        DisposableEffect(uid) {
                            // Keep the app-scoped listeners across a configuration change
                            // (theme/language/rotation); stopping here forced a full cold
                            // re-sync of every domain on each recreation.
                            onDispose { if (!isChangingConfigurations) app.profileSyncCoordinator.stopRealtimeSync() }
                        }

                        // PIN re-lock gate, between Auth and the main nav — mirrors
                        // js/auth.js's checkPinLock(), a local gate on top of the
                        // already-signed-in session, not a second login.
                        // Explicit Activity-scoped viewModelStoreOwner: SettingsScreen
                        // (reached via RytmNavHost, a different composition scope)
                        // creates a PinViewModel for the same purpose too, and both
                        // need to resolve to the SAME instance — otherwise setting a
                        // new PIN in Settings wouldn't mark this gate's own isUnlocked
                        // true, and the app would immediately re-lock right after the
                        // user just set their PIN.
                        val pinViewModel: PinViewModel = viewModel(
                            factory = PinViewModel.factory(app.pinStore, uid),
                            viewModelStoreOwner = this@MainActivity,
                        )
                        // Nullable initial value on purpose: collapsing "still reading
                        // DataStore" and "confirmed no PIN set" into the same `false`
                        // would flash the real app content for a frame before a PIN
                        // gate kicks in — a real gap for a security feature. Render
                        // nothing until the read actually completes.
                        val hasPin by pinViewModel.hasPin.collectAsStateWithLifecycle(initialValue = null)
                        // Re-lock after a longer trip to the background, not only on a
                        // cold process start.
                        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                        DisposableEffect(lifecycleOwner, pinViewModel) {
                            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                                when (event) {
                                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> if (!isChangingConfigurations) pinViewModel.onAppBackgrounded()
                                    androidx.lifecycle.Lifecycle.Event.ON_START -> pinViewModel.onAppForegrounded()
                                    else -> {}
                                }
                            }
                            lifecycleOwner.lifecycle.addObserver(observer)
                            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                        }
                        // With a PIN on, keep balances out of the Recents thumbnail. API 33+
                        // can drop just the thumbnail (screenshots keep working - the owner's
                        // bug reports are screenshots); older versions only have FLAG_SECURE.
                        LaunchedEffect(hasPin) {
                            val secure = hasPin == true
                            if (android.os.Build.VERSION.SDK_INT >= 33) {
                                setRecentsScreenshotEnabled(!secure)
                            } else if (secure) {
                                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                            } else {
                                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                            }
                        }
                        val onboardingComplete by app.settingsStore.onboardingComplete.collectAsStateWithLifecycle(initialValue = null)
                        when {
                            onboardingComplete == null -> {}
                            onboardingComplete == false -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                                OnboardingScreen(onAnswerShifts = { worksShifts ->
                                    // Yes: straight to the shift type and schedule. No: the tab
                                    // goes away (Settings brings it back) and the first expense opens.
                                    app.pendingLaunchAction.value = if (worksShifts) ACTION_SHIFTS_SETUP else ACTION_NEW_EXPENSE
                                    lifecycleScope.launch {
                                        app.settingsStore.setShiftsTabVisible(worksShifts)
                                        app.settingsStore.setOnboardingComplete(true)
                                    }
                                }, onComplete = {
                                    lifecycleScope.launch { app.settingsStore.setOnboardingComplete(true) }
                                })
                            }
                            hasPin == null -> {}
                            hasPin == true && !pinViewModel.isUnlocked -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { PinLockScreen(pinViewModel) }
                            else -> RytmNavHost()
                        }
                    }
                }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleLaunchAction(intent)
    }

    private fun handleLaunchAction(intent: android.content.Intent?) {
        val app = application as RytmApplication
        app.pendingPrefill.value = ua.rytm.app.bank.BankNotificationListener.trustedPrefillFrom(this, intent)
        intent?.getStringExtra(EXTRA_LAUNCH_ACTION)?.let { app.pendingLaunchAction.value = it }
    }

    companion object {
        const val EXTRA_LAUNCH_ACTION = "ua.rytm.app.LAUNCH_ACTION"
        const val ACTION_NEW_TRANSACTION = "new_transaction"
        const val ACTION_NEW_EXPENSE = "new_expense"
        const val ACTION_NEW_INCOME = "new_income"
        const val ACTION_QUICK_ENTRY = "quick_entry"
        const val ACTION_MONTH_SUMMARY = "month_summary"
        /** Shifts tab with «Швидке заповнення» open: the onboarding's «Так, змінами». */
        const val ACTION_SHIFTS_SETUP = "shifts_setup"
        /** Actions FinanceScreen consumes (the nav host switches to Finance first). */
        val FINANCE_ACTIONS = setOf(ACTION_NEW_TRANSACTION, ACTION_NEW_EXPENSE, ACTION_NEW_INCOME, ACTION_QUICK_ENTRY, ACTION_MONTH_SUMMARY)
    }
}
