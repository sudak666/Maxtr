package ua.rytm.app.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ua.rytm.app.ui.theme.RytmSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import ua.rytm.app.data.toUi
import ua.rytm.app.R
import ua.rytm.app.data.CsvImportPreview
import ua.rytm.app.ui.icons.CheckCircle
import ua.rytm.app.ui.icons.CloudDone
import ua.rytm.app.ui.icons.GridView
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.UploadFile
import ua.rytm.app.ui.icons.Star
import ua.rytm.app.ui.rytmApp
import ua.rytm.app.ui.screens.finance.AutoRulesManagerSheet
import ua.rytm.app.ui.screens.finance.BudgetsManagerSheet
import ua.rytm.app.ui.screens.finance.CategoriesManagerSheet
import ua.rytm.app.ui.screens.finance.GoalsManagerSheet
import ua.rytm.app.ui.screens.finance.RatesManagerSheet
import ua.rytm.app.ui.screens.finance.RecurringManagerSheet
import ua.rytm.app.ui.screens.finance.TagsManagerSheet
import ua.rytm.app.ui.screens.finance.WalletsManagerSheet
import ua.rytm.app.ui.screens.finance.WidgetsManagerSheet
import ua.rytm.app.ui.screens.pin.PinSettingsSheet
import ua.rytm.app.ui.screens.pin.PinViewModel
import ua.rytm.app.ui.screens.shifts.ShiftTypesManagerSheet
import ua.rytm.app.ui.theme.OrangeDark
import ua.rytm.app.ui.theme.Pink
import ua.rytm.app.ui.theme.RytmRadii

/** The manager sheets Settings can open; only one is ever open at a time. */
enum class SettingsSheet {
    Wallets, Categories, Budgets, Tags, Recurring, AutoRules, Goals, Widgets, Rates,
    ShiftTypes, NotificationTypes, Backups, Profiles, Pin,
}

/**
 * [uid] is the signed-in account, [dataUid] whose tree holds the active
 * profile's data (the owner's, for a shared profile).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsManagerSheets(
    open: SettingsSheet?,
    onClose: () -> Unit,
    uid: String,
    dataUid: String,
    profileId: String,
    isSharedProfile: Boolean,
    settingsViewModel: SettingsViewModel,
    onProfileSwitched: () -> Unit,
) {
    val app = rytmApp()
    when (open) {
        null -> Unit
        SettingsSheet.Wallets -> WalletsManagerSheet(app.financeRepository, app.financeSyncRepository, app.recurringSyncRepository, app.goalsSyncRepository, dataUid, profileId, onDismiss = onClose)
        SettingsSheet.Categories -> CategoriesManagerSheet(app.financeRepository, app.categoriesSyncRepository, dataUid, profileId, onDismiss = onClose)
        SettingsSheet.Budgets -> BudgetsManagerSheet(repository = app.financeRepository, syncRepository = app.budgetsSyncRepository, uid = dataUid, profileId = profileId, onDismiss = onClose)
        SettingsSheet.Tags -> TagsManagerSheet(repository = app.financeRepository, syncRepository = app.tagsSyncRepository, uid = dataUid, profileId = profileId, onDismiss = onClose)
        SettingsSheet.Recurring -> RecurringManagerSheet(repository = app.financeRepository, syncRepository = app.recurringSyncRepository, uid = dataUid, profileId = profileId, onDismiss = onClose)
        SettingsSheet.AutoRules -> AutoRulesManagerSheet(repository = app.financeRepository, sync = app.autoRulesSyncRepository, uid = dataUid, profileId = profileId, onDismiss = onClose)
        SettingsSheet.Goals -> GoalsManagerSheet(repository = app.financeRepository, syncRepository = app.goalsSyncRepository, uid = dataUid, profileId = profileId, onDismiss = onClose)
        SettingsSheet.Widgets -> WidgetsManagerSheet(settingsStore = app.settingsStore, syncRepository = app.widgetSettingsSyncRepository, uid = dataUid, profileId = profileId, onDismiss = onClose)
        SettingsSheet.Rates -> RatesManagerSheet(
            uid = dataUid,
            profileId = profileId,
            financeRepository = app.financeRepository,
            syncRepository = app.currencyRatesSyncRepository,
            settingsStore = app.settingsStore,
            onDismiss = onClose,
        )
        SettingsSheet.ShiftTypes -> ShiftTypesManagerSheet(repository = app.shiftsRepository, uid = dataUid, profileId = profileId, onDismiss = onClose)
        SettingsSheet.NotificationTypes -> NotificationSettingsSheet(uid = dataUid, repository = app.pushRepository, profileId = profileId, onDismiss = onClose)
        // Backups are only ever of the account's own profiles.
        SettingsSheet.Backups -> if (!isSharedProfile) BackupsSheet(uid = uid, profileId = profileId, viewModel = settingsViewModel, onDismiss = onClose)
        SettingsSheet.Profiles -> ProfilesManagerSheet(uid = uid, onDismiss = onClose, onSwitched = { onClose(); onProfileSwitched() })
        SettingsSheet.Pin -> {
            // Same Activity-scoped viewModelStoreOwner as MainActivity's own PinViewModel
            // — see that call site's comment for why they must resolve to one instance.
            val activity = androidx.activity.compose.LocalActivity.current as androidx.fragment.app.FragmentActivity
            val pinViewModel: PinViewModel = viewModel(factory = PinViewModel.factory(app.pinStore, uid), viewModelStoreOwner = activity)
            PinSettingsSheet(pinViewModel, onDismiss = onClose)
        }
    }
}

@Composable
fun CsvImportPreviewDialog(preview: CsvImportPreview, busy: Boolean, canImport: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit, onWallet: (ua.rytm.app.ui.screens.finance.Wallet) -> Unit = {}) {
    val importCount = pluralStringResource(R.plurals.settings_csv_operations, preview.transactions.size, preview.transactions.size)
    val skippedCount = pluralStringResource(R.plurals.settings_csv_errors, preview.errors.size, preview.errors.size)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(RytmRadii.Sheet),
        icon = {
            Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(RytmIcons.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        },
        title = { Text(stringResource(R.string.settings_csv_import), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (preview.wallets.isNotEmpty()) stringResource(R.string.statement_confirm, importCount) else if (preview.errors.isEmpty()) stringResource(R.string.settings_csv_confirm, importCount) else stringResource(R.string.settings_csv_confirm_with_errors, importCount, skippedCount))
                if (preview.wallets.isNotEmpty()) {
                    Text(stringResource(R.string.statement_wallet), style = MaterialTheme.typography.labelMedium)
                    val selected = preview.transactions.firstOrNull()?.walletId
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        preview.wallets.forEach { wallet ->
                            androidx.compose.material3.FilterChip(selected = wallet.id == selected, onClick = { onWallet(wallet) }, label = { Text(wallet.name, maxLines = 1) })
                        }
                    }
                }
                if (preview.corrected.isNotEmpty()) {
                    Text(
                        pluralStringResource(R.plurals.statement_corrected, preview.corrected.size, preview.corrected.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                preview.totalsGap?.let { (debits, credits) ->
                    Text(
                        stringResource(R.string.statement_totals_gap, ua.rytm.app.ui.screens.finance.formatMoney(debits), ua.rytm.app.ui.screens.finance.formatMoney(credits)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                preview.errors.take(10).forEach { error ->
                    Text(csvImportErrorText(error), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (preview.errors.size > 10) Text(stringResource(R.string.settings_csv_more_errors, preview.errors.size - 10), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = !busy && canImport, onClick = onConfirm, shape = RoundedCornerShape(RytmRadii.Control)) { Text(stringResource(R.string.settings_csv_import_action)) }
        },
        dismissButton = {
            ua.rytm.app.ui.components.RytmOutlinedButton(enabled = !busy, onClick = onDismiss, shape = RoundedCornerShape(RytmRadii.Control)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * The plan in a few words: «Безкоштовний план», «Поновиться 27 грудня», «Діє
 * до 27 грудня» once renewal is off, «Подарований доступ», or «Усе відкрито»
 * in a debug build. A date in another year carries the year.
 */
@Composable
fun premiumSubtitle(status: ua.rytm.app.data.PremiumStatus): String {
    if (!status.active) return stringResource(R.string.settings_free_plan)
    if (status.ungated) return stringResource(R.string.premium_plan_active)
    val until = status.expiresAt?.let { premiumDate(it) }
    return when {
        status.source == "grant" -> stringResource(R.string.premium_grant)
        until != null && status.autoRenewing -> stringResource(R.string.premium_renews, until)
        until != null -> stringResource(R.string.premium_until, until)
        else -> stringResource(R.string.premium_plan_active)
    }
}

@Composable
private fun premiumDate(millis: Long): String {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val date = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val pattern = if (date.year == java.time.LocalDate.now().year) "d MMMM" else "d MMMM yyyy"
    return date.format(java.time.format.DateTimeFormatter.ofPattern(pattern, locale))
}

/** The plan's name before [premiumSubtitle]: «Річний план · Поновиться 27 грудня». */
@Composable
private fun premiumStatusLine(status: ua.rytm.app.data.PremiumStatus): String? {
    if (status.ungated) return null
    val plan = when (status.basePlan) {
        "yearly" -> stringResource(R.string.premium_plan_yearly)
        "monthly" -> stringResource(R.string.premium_plan_monthly)
        else -> null
    }
    val subtitle = premiumSubtitle(status)
    return listOfNotNull(plan, subtitle).joinToString(" · ")
}

@Composable
fun PremiumDialog(onDismiss: () -> Unit) {
    val premium = ua.rytm.app.ui.rytmApp().premiumRepository
    val owned by premium.isPremium.collectAsStateWithLifecycle()
    val status by premium.status.collectAsStateWithLifecycle()
    val offers by premium.offers.collectAsStateWithLifecycle()
    val offersState by premium.offersState.collectAsStateWithLifecycle()
    val purchaseError by premium.purchaseError.collectAsStateWithLifecycle()
    val activity = androidx.activity.compose.LocalActivity.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(Unit) { premium.clearPurchaseError(); runCatching { premium.loadOffers() } }
    PremiumDialogContent(
        owned = owned,
        statusLine = if (owned) premiumStatusLine(status) else null,
        canManage = status.manageable,
        plans = offers.map { it.toUi() },
        offersState = offersState,
        purchaseError = purchaseError,
        onBuy = { index -> premium.clearPurchaseError(); offers.getOrNull(index)?.let { offer -> activity?.let { premium.buy(it, offer) } } },
        onRetry = { scope.launch { runCatching { premium.loadOffers() } } },
        onDismiss = onDismiss,
    )
}

/** The dialog itself, without Play: tests render it with made-up plans. */
@Composable
fun PremiumDialogContent(
    owned: Boolean,
    statusLine: String? = null,
    canManage: Boolean = owned,
    plans: List<ua.rytm.app.data.PremiumPlanUi>,
    offersState: ua.rytm.app.data.OffersState,
    purchaseError: Int?,
    onBuy: (Int) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Box(
                modifier = Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(RytmIcons.Star, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
            }
        },
        title = { Text(stringResource(R.string.settings_premium_title), fontWeight = FontWeight.Bold) },
        text = {
            // Scrolls: at 200 % font the last perks were cut off with no way to reach them.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(RytmSpacing.md)) {
                Text(stringResource(if (owned) R.string.premium_active else R.string.premium_body))
                // «Річний план · поновиться 27 грудня»: what a subscriber looks for first.
                statusLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) }
                PremiumPerkRow(RytmIcons.CheckCircle, MaterialTheme.colorScheme.primary, stringResource(R.string.premium_sync_title), stringResource(R.string.premium_sync_body))
                PremiumPerkRow(RytmIcons.UploadFile, MaterialTheme.colorScheme.primary, stringResource(R.string.premium_import_title), stringResource(R.string.premium_import_body))
                PremiumPerkRow(RytmIcons.CloudDone, MaterialTheme.colorScheme.primary, stringResource(R.string.premium_auto_title), stringResource(R.string.premium_auto_body))
                PremiumPerkRow(RytmIcons.GridView, MaterialTheme.colorScheme.primary, stringResource(R.string.premium_pdf_title), stringResource(R.string.premium_pdf_body))
                // Loading, failed and "not sold here" used to be one message: «недоступно» while still loading.
                if (!owned && plans.isEmpty()) when (offersState) {
                    ua.rytm.app.data.OffersState.LOADING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.premium_loading), style = MaterialTheme.typography.bodySmall)
                    }
                    ua.rytm.app.data.OffersState.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.premium_load_failed), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        ua.rytm.app.ui.components.RytmTextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                    }
                    else -> Text(stringResource(R.string.premium_unavailable), style = MaterialTheme.typography.bodySmall)
                }
                purchaseError?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(RytmSpacing.sm)) {
                val saving = ua.rytm.app.data.yearlySavingPercent(plans)
                // Yearly first and filled, monthly outlined: one clear main choice.
                if (!owned) plans.withIndex().sortedBy { if (it.value.basePlan == "yearly") 0 else 1 }.forEach { (index, offer) ->
                    val base = stringResource(if (offer.basePlan == "yearly") R.string.premium_yearly else R.string.premium_monthly, offer.price)
                    val label = if (offer.basePlan == "yearly" && saving != null) stringResource(R.string.premium_saving, base, saving) else base
                    val text: @Composable () -> Unit = { Text(if (offer.hasTrial) stringResource(R.string.premium_trial, label) else label, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                    if (offer.basePlan == "yearly") {
                        Button(onClick = { onBuy(index) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(RytmRadii.Row)) { text() }
                    } else {
                        ua.rytm.app.ui.components.RytmOutlinedButton(onClick = { onBuy(index) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(RytmRadii.Row)) { text() }
                    }
                }
                // What a subscriber must know before paying, and the way out after.
                if (!owned && plans.isNotEmpty()) {
                    Text(
                        stringResource(R.string.premium_terms_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val context = LocalContext.current
                val legalDocsEn = androidx.compose.ui.res.booleanResource(R.bool.legal_docs_en)
                fun open(url: String) { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) } }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    // Only a Play subscription has anything to manage in Play.
                    if (owned && canManage) {
                        ua.rytm.app.ui.components.RytmTextButton(onClick = { open("https://play.google.com/store/account/subscriptions?sku=rytm_premium&package=" + context.packageName) }) {
                            Text(stringResource(R.string.premium_manage))
                        }
                    }
                    ua.rytm.app.ui.components.RytmTextButton(onClick = { open(if (legalDocsEn) "https://maxtr-c238f.web.app/terms-en.html" else "https://maxtr-c238f.web.app/terms.html") }) {
                        Text(stringResource(R.string.settings_terms_row))
                    }
                }
                // A plain text button, so it doesn't read as a third plan.
                if (!owned && plans.isNotEmpty()) {
                    ua.rytm.app.ui.components.RytmTextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_done)) }
                } else {
                    ua.rytm.app.ui.components.RytmOutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(RytmRadii.Row)) { Text(stringResource(R.string.action_done)) }
                }
            }
        },
    )
}
