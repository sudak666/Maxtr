package ua.rytm.app.ui.screens
import ua.rytm.app.ui.theme.RytmSpacing
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.layout.layout
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.pluralStringResource
import ua.rytm.app.data.CsvImportError
import ua.rytm.app.data.CsvImportErrorReason
import ua.rytm.app.ui.theme.Cyan
import ua.rytm.app.ui.theme.Slate
import ua.rytm.app.ui.theme.Teal
import ua.rytm.app.ui.theme.BlueDark
import ua.rytm.app.ui.theme.GreenDark
import ua.rytm.app.ui.theme.Gray
import ua.rytm.app.ui.theme.PurpleDark
import ua.rytm.app.ui.theme.RytmSemantic
import ua.rytm.app.ui.theme.OrangeDark
import ua.rytm.app.ui.theme.Pink
import ua.rytm.app.ui.theme.RytmRadii
import ua.rytm.app.ui.icons.Public
import ua.rytm.app.ui.icons.Calculate
import ua.rytm.app.ui.icons.CalendarMonth
import ua.rytm.app.ui.icons.AccountBalance
import ua.rytm.app.ui.icons.BrightnessAuto
import ua.rytm.app.ui.icons.Check
import ua.rytm.app.ui.icons.ChevronRight
import ua.rytm.app.ui.icons.Clear
import ua.rytm.app.ui.icons.DarkMode
import ua.rytm.app.ui.icons.Description
import ua.rytm.app.ui.icons.Language
import ua.rytm.app.ui.icons.LightMode
import ua.rytm.app.ui.icons.PrivacyTip
import androidx.compose.foundation.lazy.items
import ua.rytm.app.ui.components.fadingEdges
import androidx.core.net.toUri

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import ua.rytm.app.R
import ua.rytm.app.ui.LocalCanEditProfile
import ua.rytm.app.data.local.ThemePreference
import ua.rytm.app.data.local.clearAllProfileScopedTables
import ua.rytm.app.ui.screens.auth.AuthViewModel
import ua.rytm.app.ui.theme.RytmDimens
import ua.rytm.app.ui.LocalSnackbarHost
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.derivedStateOf
import ua.rytm.app.ui.icons.WarningAmber
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.AccountBalanceWallet
import ua.rytm.app.ui.icons.Category
import ua.rytm.app.ui.icons.CloudDone
import ua.rytm.app.ui.icons.CurrencyExchange
import ua.rytm.app.ui.icons.Coins
import ua.rytm.app.ui.icons.DeleteForever
import ua.rytm.app.ui.icons.Download
import ua.rytm.app.ui.icons.Flag
import ua.rytm.app.ui.icons.GridView
import ua.rytm.app.ui.icons.Groups
import ua.rytm.app.ui.icons.Lock
import ua.rytm.app.ui.icons.Logout
import ua.rytm.app.ui.icons.Notifications
import ua.rytm.app.ui.icons.NotificationsActive
import ua.rytm.app.ui.icons.PieChart
import ua.rytm.app.ui.icons.Repeat
import ua.rytm.app.ui.icons.RestartAlt
import ua.rytm.app.ui.icons.Search
import ua.rytm.app.ui.icons.Sell
import ua.rytm.app.ui.icons.Star
import ua.rytm.app.ui.icons.Style
import ua.rytm.app.ui.icons.Tune
import ua.rytm.app.ui.icons.Upload
import ua.rytm.app.ui.icons.VisibilityOff
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import ua.rytm.app.ui.icons.ArrowBack
import ua.rytm.app.ui.icons.Language
import ua.rytm.app.ui.icons.MoreVert
import ua.rytm.app.ui.icons.Mobile

// "Гаманці"/"Категорії"/"Типи змін"/"Бюджети"/"Теги"/"Регулярні платежі"/
// "Push-сповіщення" (+ granular "Типи сповіщень")/"Профілі" (own+shared,
// invite/join/leave/roles — steps 30/32/33)/"Вигляд" (тема)/"Акаунт" (вихід
// + видалення, step 35)/"Безпека" (PIN+біометрія)/"Мова" (uk/en toggle) are
// real. The "Мова" entry below used to carry a note claiming this was
// blocked on a full strings.xml migration — stale as of this comment: the
// whole app is on Android string resources (values/ + values-en/, near
// full parity) and MainActivity observes the language setting and calls
// AppCompatDelegate.setApplicationLocales() (see ui/AppLanguage.kt) — the
// toggle genuinely switches the whole app's language, confirmed live on an
// emulator with an English system locale. See ANDROID_MIGRATION.md's
// "Chesno not done" convention for what's still genuinely unbuilt here.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, authViewModel: AuthViewModel = viewModel()) {
    val canEdit = LocalCanEditProfile.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = ua.rytm.app.ui.rytmApp()
    val scope = rememberCoroutineScope()
    var openSheet by rememberSaveable { mutableStateOf<SettingsSheet?>(null) }
    var pendingSignOut by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteAccount by rememberSaveable { mutableStateOf(false) }
    var deletePasswordOpen by rememberSaveable { mutableStateOf(false) }
    var pendingResetProfile by rememberSaveable { mutableStateOf(false) }
    val settingsViewModel: SettingsViewModel = viewModel()
    val csvImportPreview = settingsViewModel.csvImportPreview
    val csvBusy = settingsViewModel.csvBusy
    val themePreference by app.settingsStore.themePreference.collectAsStateWithLifecycle(initialValue = ThemePreference.DARK)
    val financialMonthStart by app.settingsStore.financialMonthStart.collectAsStateWithLifecycle(initialValue = 1)
    val showBalanceAfter by app.settingsStore.showBalanceAfter.collectAsStateWithLifecycle(initialValue = false)
    val amountCalculator by app.settingsStore.amountCalculator.collectAsStateWithLifecycle(initialValue = true)
    val privacyCacheEnabled by app.settingsStore.privacyCacheEnabled.collectAsStateWithLifecycle(initialValue = true)
    val language by app.settingsStore.language.collectAsStateWithLifecycle(initialValue = "uk")
    val uid = authViewModel.currentUser?.uid
    val session = ua.rytm.app.ui.LocalSession.current
    val activeProfileId = session.profileId
    val activeProfileOwnerUid = session.ownerUid
    val pushPermissionDeniedMessage = stringResource(R.string.settings_push_permission_denied)
    val linkOpenFailedMessage = stringResource(R.string.settings_link_open_failed)

    // Falls back to a local host only outside the nav graph (previews/tests).
    val ownHost = remember { SnackbarHostState() }
    val snackbarHostState = LocalSnackbarHost.current ?: ownHost
    var pendingMessage by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingMessage) {
        pendingMessage?.let { snackbarHostState.showSnackbar(it); pendingMessage = null }
    }
    LaunchedEffect(settingsViewModel.message) {
        when (val m = settingsViewModel.message) {
            is SettingsMessage.Text -> pendingMessage = if (m.arg != null) resources.getString(m.res, m.arg) else resources.getString(m.res)
            is SettingsMessage.Plural -> pendingMessage = resources.getQuantityString(m.res, m.count, m.count)
            null -> return@LaunchedEffect
        }
        settingsViewModel.consumeMessage()
    }
    LaunchedEffect(settingsViewModel.resetProfileSucceeded) {
        if (settingsViewModel.resetProfileSucceeded) { pendingResetProfile = false; settingsViewModel.consumeResetSucceeded() }
    }
    LaunchedEffect(authViewModel.errorMessageRes) {
        authViewModel.errorMessageRes?.let { snackbarHostState.showSnackbar(resources.getString(it)); authViewModel.consumeError() }
    }

    val pushBusy = settingsViewModel.pushBusy
    val pushEnabled by (if (uid != null) app.settingsStore.isPushEnabled(uid) else flowOf(false)).collectAsStateWithLifecycle(initialValue = false)
    val displayedPushEnabled = settingsViewModel.pendingPushEnabled ?: pushEnabled
    LaunchedEffect(pushEnabled) { settingsViewModel.settlePendingPush(pushEnabled) }

    // Only relevant on API 33+ — earlier versions never require a runtime
    // notification permission at all.
    fun applyPushEnabled(target: Boolean) {
        val accountUid = uid ?: return
        settingsViewModel.setPushEnabled(accountUid, activeProfileOwnerUid ?: accountUid, activeProfileId, target)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) applyPushEnabled(true) else pendingMessage = pushPermissionDeniedMessage
    }

    fun onTogglePush(target: Boolean) {
        if (uid == null || pushBusy) return
        val needsRuntimePermission = target && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needsRuntimePermission) notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else applyPushEnabled(target)
    }

    fun openExternalUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
            .onFailure { pendingMessage = linkOpenFailedMessage }
    }

    val csvExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) settingsViewModel.exportCsv(uri, language)
    }
    val xlsxExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
        if (uri != null) settingsViewModel.exportXlsx(uri, language)
    }
    var exportChoiceOpen by rememberSaveable { mutableStateOf(false) }
    if (exportChoiceOpen) {
        AlertDialog(
            onDismissRequest = { exportChoiceOpen = false },
            title = { Text(stringResource(R.string.settings_csv_export)) },
            text = { Text(stringResource(R.string.settings_export_choice_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    exportChoiceOpen = false
                    xlsxExportLauncher.launch("rytm-finansy-${java.time.LocalDate.now()}.xlsx")
                }) { Text(stringResource(R.string.settings_export_xlsx)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    exportChoiceOpen = false
                    csvExportLauncher.launch("rytm-finansy-${java.time.LocalDate.now()}.csv")
                }) { Text(stringResource(R.string.settings_export_csv)) }
            },
        )
    }
    var monobankSheetOpen by rememberSaveable { mutableStateOf(false) }
    var paywallOpen by rememberSaveable { mutableStateOf(false) }
    if (paywallOpen) PremiumDialog(onDismiss = { paywallOpen = false })
    val premiumStatus = app.premiumRepository.status.collectAsStateWithLifecycle().value
    val csvImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) settingsViewModel.readImport(uri)
    }
    val summaries = rememberSettingsSummaries()
    val hasPin by (if (uid != null) app.pinStore.hasPin(uid) else flowOf(false)).collectAsStateWithLifecycle(initialValue = false)
    val biometric by (if (uid != null) app.pinStore.isBiometricEnabled(uid) else flowOf(false)).collectAsStateWithLifecycle(initialValue = false)

    // Rytm 3.0 step 4: two levels. The first one holds what a newcomer
    // needs day to day; banks, files, backups, widgets, Premium and the
    // danger zone sit behind «Більше». Theme, language and the month start
    // get their own page instead of a sheet, so the month-start sheet never
    // opens over another sheet.
    var page by rememberSaveable { mutableStateOf(SettingsPage.Main) }
    BackHandler(enabled = page != SettingsPage.Main) { page = SettingsPage.Main }
    val mainListState = rememberLazyListState()
    val moreListState = rememberLazyListState()
    val lookListState = rememberLazyListState()
    val reducedMotion = ua.rytm.app.ui.LocalReducedMotion.current

    val neutral = SettingsGroupColors.Neutral
    val shiftsTabVisible by app.settingsStore.shiftsTabVisible.collectAsStateWithLifecycle(initialValue = true)
    fun link(key: String, icon: ImageVector, @StringRes title: Int, subtitle: String?, @StringRes fallback: Int, onClick: () -> Unit) =
        SettingsItem(key) { SettingsRow(icon, neutral, stringResource(title), subtitle ?: stringResource(fallback), onClick) }

    Scaffold(
        containerColor = Color.Transparent, // background comes from MainActivity's Surface (overdraw)
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(when (page) { SettingsPage.Main -> R.string.settings_title; SettingsPage.More -> R.string.settings_more; SettingsPage.Look -> R.string.settings_look_title }),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (page != SettingsPage.Main) page = SettingsPage.Main else onBack() }) {
                        Icon(RytmIcons.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                // The status bar inset is already applied above the nav graph.
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { if (LocalSnackbarHost.current == null) SnackbarHost(ownHost, Modifier.navigationBarsPadding()) },
    ) { innerPadding ->
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                else {
                    // Deeper pages come in from the right, «Назад» goes the other way.
                    val forward = targetState != SettingsPage.Main
                    (fadeIn(tween(220, delayMillis = 60)) + slideInHorizontally(tween(220)) { w -> if (forward) w / 10 else -w / 10 }) togetherWith
                        (fadeOut(tween(120)) + slideOutHorizontally(tween(180)) { w -> if (forward) -w / 10 else w / 10 })
                }
            },
            label = "settings-page",
        ) { shown ->
        LazyColumn(
            state = when (shown) { SettingsPage.Main -> mainListState; SettingsPage.More -> moreListState; SettingsPage.Look -> lookListState },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            // No floating tab bar here (hidden on Settings): only the system bar to clear.
            contentPadding = PaddingValues(
                start = RytmDimens.ContentHorizontal,
                end = RytmDimens.ContentHorizontal,
                bottom = innerPadding.calculateBottomPadding() + RytmSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(RytmSpacing.xs),
        ) {
            when (shown) {
            SettingsPage.Main -> {
                if (uid != null) item(key = "settings-profile") {
                    ProfileAppearanceCard(
                        uid = uid,
                        dataOwnerUid = activeProfileOwnerUid ?: uid,
                        profileId = activeProfileId,
                        email = authViewModel.currentUser?.email.orEmpty(),
                        repository = app.profileAppearanceRepository,
                        onMessage = { pendingMessage = it },
                    )
                }
                // A read-only (viewer) profile has nothing to manage here.
                if (canEdit) {
                    settingsGroup("ledger", R.string.settings_group_ledger, listOf(
                        link("wallets", RytmIcons.AccountBalanceWallet, R.string.wallets_title, summaries.wallets, R.string.settings_wallets_subtitle) { openSheet = SettingsSheet.Wallets },
                        link("categories", RytmIcons.Category, R.string.categories_title, summaries.categories, R.string.settings_categories_subtitle) { openSheet = SettingsSheet.Categories },
                        link("tags", RytmIcons.Sell, R.string.tags_title, summaries.tags, R.string.settings_tags_subtitle) { openSheet = SettingsSheet.Tags },
                        link("budgets", RytmIcons.PieChart, R.string.budgets_title, summaries.budgets, R.string.settings_budgets_subtitle) { openSheet = SettingsSheet.Budgets },
                        link("goals", RytmIcons.Flag, R.string.goals_title, summaries.goals, R.string.settings_goals_subtitle) { openSheet = SettingsSheet.Goals },
                        link("recurring", RytmIcons.Repeat, R.string.recurring_title, summaries.recurring, R.string.settings_recurring_subtitle) { openSheet = SettingsSheet.Recurring },
                        link("auto-rules", RytmIcons.Tune, R.string.auto_rules_title, summaries.autoRules, R.string.settings_auto_rules_subtitle) { openSheet = SettingsSheet.AutoRules },
                        link("rates", RytmIcons.Coins, R.string.rates_title, summaries.rates, R.string.settings_rates_subtitle) { openSheet = SettingsSheet.Rates },
                    ))
                }
                settingsGroup("shifts", R.string.nav_shifts, buildList {
                    // The tab is per device, so a viewer can switch it too; the types are the profile's.
                    add(SettingsItem("shifts-tab") {
                        SettingsToggleRow(
                            icon = RytmIcons.CalendarMonth,
                            badgeColor = neutral,
                            title = stringResource(R.string.settings_shifts_tab),
                            subtitle = stringResource(if (shiftsTabVisible) R.string.settings_shifts_tab_on else R.string.settings_shifts_tab_off),
                            checked = shiftsTabVisible,
                            enabled = true,
                            onCheckedChange = { on -> scope.launch { app.settingsStore.setShiftsTabVisible(on) } },
                        )
                    })
                    if (canEdit && shiftsTabVisible) add(link("shift-types", RytmIcons.Style, R.string.shift_types_title, summaries.shiftTypes, R.string.settings_shift_types_subtitle) { openSheet = SettingsSheet.ShiftTypes })
                })
                settingsGroup("app", R.string.settings_group_app, buildList {
                    if (uid != null) {
                        add(SettingsItem("push") {
                            SettingsToggleRow(
                                icon = RytmIcons.Notifications,
                                badgeColor = neutral,
                                title = stringResource(R.string.settings_push),
                                subtitle = stringResource(R.string.settings_push_subtitle),
                                checked = displayedPushEnabled,
                                enabled = true,
                                onCheckedChange = ::onTogglePush,
                            )
                        })
                        // Which alerts to send only means something once the device receives any.
                        if (displayedPushEnabled) add(link("notification-types", RytmIcons.NotificationsActive, R.string.settings_notification_types, null, R.string.settings_notification_types_subtitle) { openSheet = SettingsSheet.NotificationTypes })
                    }
                    add(SettingsItem("look") {
                        val theme = stringResource(when (themePreference) { ThemePreference.LIGHT -> R.string.settings_theme_light; ThemePreference.DARK -> R.string.settings_theme_dark; ThemePreference.SYSTEM -> R.string.settings_theme_system })
                        val lang = stringResource(if (language == "en") R.string.settings_language_en else R.string.settings_language_uk)
                        SettingsRow(RytmIcons.Language, neutral, stringResource(R.string.settings_look_title), stringResource(R.string.settings_look_subtitle, theme, lang), onClick = { page = SettingsPage.Look })
                    })
                    if (uid != null) add(SettingsItem("pin") {
                        val pinState = stringResource(when { hasPin && biometric -> R.string.settings_sub_pin_bio; hasPin -> R.string.settings_sub_pin_on; else -> R.string.settings_sub_pin_off })
                        SettingsRow(RytmIcons.Lock, neutral, stringResource(R.string.pin_settings_title), pinState, onClick = { openSheet = SettingsSheet.Pin })
                    })
                })
                settingsGroup("account", R.string.settings_account, buildList {
                    // Same sheet as the profile panel behind the avatar: a new user looks for it here too.
                    if (uid != null) add(link("profiles", RytmIcons.Groups, R.string.profiles_title, null, R.string.settings_profiles_subtitle) { openSheet = SettingsSheet.Profiles })
                    add(link("sign-out", RytmIcons.Logout, R.string.settings_sign_out, null, R.string.settings_sign_out_subtitle) { pendingSignOut = true })
                })
                item(key = "more-gap") { Spacer(Modifier.height(RytmSpacing.lg)) }
                settingsGroup("more", null, listOf(
                    link("more", RytmIcons.MoreVert, R.string.settings_more, null, R.string.settings_more_subtitle) { page = SettingsPage.More },
                ))
            }

            SettingsPage.More -> {
                settingsGroup("banks", R.string.settings_group_banks_files, buildList {
                    if (canEdit) add(link("monobank", RytmIcons.AccountBalance, R.string.settings_monobank, null, R.string.settings_monobank_subtitle) {
                        if (app.premiumRepository.isPremium.value) monobankSheetOpen = true else paywallOpen = true
                    })
                    // Device-level (notification access), so not tied to the profile's role.
                    if (uid != null) add(SettingsItem("bank-suggestions") { BankSuggestionsRow() })
                    if (canEdit) {
                        add(link("csv-import", RytmIcons.Upload, R.string.settings_csv_import, null, R.string.settings_csv_import_subtitle) {
                            if (!csvBusy) csvImportLauncher.launch(arrayOf("*/*"))
                        })
                        add(link("csv-export", RytmIcons.Download, R.string.settings_csv_export, null, R.string.settings_csv_export_subtitle) {
                            if (!csvBusy) exportChoiceOpen = true
                        })
                    }
                })
                settingsGroup("data", R.string.settings_group_data, buildList {
                    if (uid != null) add(link("backups", RytmIcons.CloudDone, R.string.settings_backups_title, null, R.string.settings_backups_subtitle) {
                        if (activeProfileOwnerUid != null) pendingMessage = resources.getString(R.string.backups_shared_unavailable)
                        else openSheet = SettingsSheet.Backups
                    })
                    add(SettingsItem("offline-cache") {
                        SettingsToggleRow(
                            icon = RytmIcons.Mobile,
                            badgeColor = neutral,
                            title = stringResource(R.string.settings_offline_cache),
                            subtitle = stringResource(if (privacyCacheEnabled) R.string.settings_offline_cache_on else R.string.settings_offline_cache_off),
                            checked = privacyCacheEnabled,
                            enabled = true,
                            onCheckedChange = settingsViewModel::setPrivacyCacheEnabled,
                        )
                    })
                })
                settingsGroup("other", R.string.settings_group_other, buildList {
                    if (canEdit) add(link("widgets", RytmIcons.GridView, R.string.widgets_title, null, R.string.settings_widgets_subtitle) { openSheet = SettingsSheet.Widgets })
                    if (uid != null) add(SettingsItem("premium") {
                        SettingsRow(RytmIcons.Star, neutral, stringResource(R.string.settings_premium), premiumSubtitle(premiumStatus), onClick = { paywallOpen = true })
                    })
                })
                // Destructive actions in their own group at the bottom (P5 #8).
                if (uid != null) settingsGroup("danger", R.string.settings_danger_zone, listOf(
                    SettingsItem("reset-profile") {
                        SettingsRow(
                            icon = RytmIcons.RestartAlt,
                            badgeColor = MaterialTheme.colorScheme.error,
                            title = stringResource(R.string.settings_reset_profile),
                            subtitle = stringResource(R.string.settings_reset_profile_subtitle),
                            onClick = {
                                if (activeProfileOwnerUid != null) pendingMessage = resources.getString(R.string.settings_reset_shared_error)
                                else pendingResetProfile = true
                            },
                            titleColor = MaterialTheme.colorScheme.error,
                        )
                    },
                    SettingsItem("delete-account") {
                        SettingsRow(
                            icon = RytmIcons.WarningAmber,
                            badgeColor = MaterialTheme.colorScheme.error,
                            title = stringResource(R.string.settings_delete_account),
                            subtitle = stringResource(R.string.settings_delete_account_subtitle),
                            onClick = { pendingDeleteAccount = true },
                            titleColor = MaterialTheme.colorScheme.error,
                        )
                    },
                ), danger = true)
                item(key = "settings-about") { AboutSection(onOpenUrl = ::openExternalUrl) }
                // "Which version do you have?" is the first support question.
                item(key = "settings-version") {
                    Text(
                        stringResource(R.string.settings_version, ua.rytm.app.BuildConfig.VERSION_NAME, ua.rytm.app.BuildConfig.VERSION_CODE),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = RytmSpacing.sm),
                    )
                }
            }

            SettingsPage.Look -> {
                item(key = "look-theme-label") { SettingsSectionLabel(stringResource(R.string.settings_theme)) }
                // Full-width radio rows: «Системна» never truncates, whatever the font scale.
                item(key = "look-theme") { ThemePreferenceSelector(selected = themePreference, onSelect = settingsViewModel::setThemePreference) }
                item(key = "look-language-label") { SettingsSectionLabel(stringResource(R.string.settings_language)) }
                item(key = "look-language") {
                    RoundedChoiceSelector(
                        labels = listOf(stringResource(R.string.settings_language_uk), stringResource(R.string.settings_language_en)),
                        selectedIndex = if (language == "en") 1 else 0,
                        onSelect = { settingsViewModel.setLanguage(if (it == 0) "uk" else "en") },
                    )
                }
                settingsGroup("look-finance", R.string.settings_finance, listOf(
                    SettingsItem("month-start") {
                        FinancialMonthRow(
                            startDay = financialMonthStart,
                            onPick = { day -> (activeProfileOwnerUid ?: uid)?.let { settingsViewModel.setFinancialMonthStart(it, activeProfileId, day) } },
                        )
                    },
                    SettingsItem("balance-after") {
                        SettingsToggleRow(
                            icon = RytmIcons.AccountBalanceWallet,
                            badgeColor = neutral,
                            title = stringResource(R.string.settings_balance_after),
                            subtitle = stringResource(R.string.settings_balance_after_subtitle),
                            checked = showBalanceAfter,
                            enabled = true,
                            onCheckedChange = settingsViewModel::setShowBalanceAfter,
                        )
                    },
                    SettingsItem("amount-calculator") {
                        SettingsToggleRow(
                            icon = RytmIcons.Calculate,
                            badgeColor = neutral,
                            title = stringResource(R.string.settings_amount_calculator),
                            subtitle = stringResource(R.string.settings_amount_calculator_subtitle),
                            checked = amountCalculator,
                            enabled = true,
                            onCheckedChange = settingsViewModel::setAmountCalculator,
                        )
                    },
                ))
            }
            }
        }
        }
    }

    if (uid != null) {
        SettingsManagerSheets(
            open = openSheet,
            onClose = { openSheet = null },
            uid = uid,
            dataUid = activeProfileOwnerUid ?: uid,
            profileId = activeProfileId,
            isSharedProfile = activeProfileOwnerUid != null,
            settingsViewModel = settingsViewModel,
            onProfileSwitched = { pendingMessage = resources.getString(R.string.settings_profile_switched) },
        )
    }

    if (monobankSheetOpen && uid != null) {
        ua.rytm.app.ui.screens.finance.MonobankManagerSheet(
            uid = activeProfileOwnerUid ?: uid,
            profileId = activeProfileId,
            repository = app.monobankRepository,
            syncCoordinator = app.monobankSyncCoordinator,
            financeRepository = app.financeRepository,
            onDismiss = { monobankSheetOpen = false },
        )
    }

    settingsViewModel.statementTable?.let { draft ->
        StatementMappingSheet(
            table = draft.table,
            initial = draft.mapping,
            onApply = settingsViewModel::applyStatementMapping,
            onDismiss = settingsViewModel::dismissStatementTable,
        )
    }

    csvImportPreview?.let { preview ->
        CsvImportPreviewDialog(
            preview = preview,
            busy = csvBusy,
            canImport = uid != null,
            onConfirm = { uid?.let { settingsViewModel.confirmImport(activeProfileOwnerUid ?: it, activeProfileId) } },
            onDismiss = settingsViewModel::dismissImportPreview,
            onWallet = settingsViewModel::selectStatementWallet,
        )
    }

    if (pendingDeleteAccount) {
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.settings_delete_account),
            body = stringResource(R.string.settings_delete_account_body),
            confirmLabel = stringResource(R.string.action_delete),
            busy = authViewModel.isDeletingAccount,
            busyLabel = stringResource(R.string.settings_deleting_account),
            // Google accounts confirm in the account picker; email accounts
            // type their password in the next dialog.
            onConfirm = {
                if (authViewModel.needsPasswordToDelete) { pendingDeleteAccount = false; deletePasswordOpen = true }
                else authViewModel.deleteAccount(context)
            },
            onDismiss = { pendingDeleteAccount = false },
        )
    }
    if (deletePasswordOpen) {
        var password by remember { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!authViewModel.isDeletingAccount) deletePasswordOpen = false },
            title = { Text(stringResource(R.string.auth_reauth_password_title)) },
            text = {
                androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(ua.rytm.app.ui.theme.RytmSpacing.sm)) {
                    Text(stringResource(R.string.auth_reauth_password_body))
                    androidx.compose.material3.OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        enabled = !authViewModel.isDeletingAccount,
                        label = { Text(stringResource(R.string.auth_password)) },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(
                    onClick = { authViewModel.deleteAccount(context, password) },
                    enabled = password.isNotEmpty() && !authViewModel.isDeletingAccount,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text(stringResource(if (authViewModel.isDeletingAccount) R.string.settings_deleting_account else R.string.action_delete)) }
            },
            dismissButton = {
                ua.rytm.app.ui.components.RytmTextButton(onClick = { deletePasswordOpen = false }, enabled = !authViewModel.isDeletingAccount) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    if (pendingSignOut) {
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.settings_sign_out_title),
            body = stringResource(R.string.settings_sign_out_body),
            confirmLabel = stringResource(R.string.settings_sign_out_action),
            onConfirm = {
                pendingSignOut = false
                scope.launch {
                    if (!privacyCacheEnabled) app.database.clearAllProfileScopedTables()
                    authViewModel.signOut(context)
                }
            },
            onDismiss = { pendingSignOut = false },
        )
    }
    if (pendingResetProfile && uid != null) {
        ua.rytm.app.ui.components.RytmDestructiveConfirm(
            title = stringResource(R.string.settings_reset_title),
            body = stringResource(R.string.settings_reset_body),
            confirmLabel = stringResource(R.string.settings_reset_action),
            busy = settingsViewModel.resetProfileBusy,
            busyLabel = stringResource(R.string.settings_resetting),
            onConfirm = {
                settingsViewModel.resetProfile(uid, activeProfileId, activeProfileOwnerUid)
            },
            onDismiss = { pendingResetProfile = false },
        )
    }
    // The dialog above closes itself once the account is actually gone
    // (authViewModel.currentUser flips to null via the AuthStateListener,
    // which unmounts this whole screen behind the login screen) — no
    // explicit onSuccess callback needed.
}

/** The pages of Settings: the first level, «Більше» and «Вигляд і мова». */
internal enum class SettingsPage { Main, More, Look }

/** One row of a settings group; [content] draws one or more rows. */
internal class SettingsItem(val key: String, val content: @Composable SettingsRowScope.() -> Unit)

/**
 * A labelled group, one LazyColumn item per row (composing a whole card in one
 * frame cost up to ~40ms on the A51); [SettingsCardSegment] joins the slices
 * into one card. An empty group draws nothing, not even its label.
 */
private fun LazyListScope.settingsGroup(key: String, @StringRes label: Int?, rows: List<SettingsItem>, danger: Boolean = false) {
    if (rows.isEmpty()) return
    if (label != null) item(key = "$key-label") {
        SettingsSectionLabel(stringResource(label), color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (rows.size == 1) {
        item(key = "$key-${rows[0].key}") { SettingsGroupCard { rows[0].content(this) } }
        return
    }
    rows.forEachIndexed { i, row ->
        val position = when (i) { 0 -> SegmentPosition.First; rows.lastIndex -> SegmentPosition.Last; else -> SegmentPosition.Middle }
        item(key = "$key-${row.key}") { SettingsCardSegment(position) { row.content(this) } }
    }
}
