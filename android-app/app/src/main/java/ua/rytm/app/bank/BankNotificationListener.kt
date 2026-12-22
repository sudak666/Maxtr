package ua.rytm.app.bank

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ua.rytm.app.MainActivity
import ua.rytm.app.R
import ua.rytm.app.push.NOTIFICATION_CHANNEL_ID
import ua.rytm.app.push.ensureNotificationChannel
import ua.rytm.app.ui.screens.finance.formatMoney
import ua.rytm.app.ui.screens.finance.TxType
import ua.rytm.app.ui.builtInTextResource
import ua.rytm.app.RytmApplication
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Form pre-fill handed from a bank-push suggestion to the new-transaction sheet. */
data class TxPrefill(val isIncome: Boolean, val amount: Double, val currency: String, val comment: String?, val isTransfer: Boolean = false, val account: String? = null, val targetAccount: String? = null, val bank: String? = null, val targetBank: String? = null, val walletId: String? = null, val category: String? = null, val subcategory: String? = null, val at: Long? = null)

/**
 * Reads ONLY the notifications of the bank apps in
 * [BankNotificationParser.BANK_PACKAGES] (every other package returns at the
 * first line, nothing is stored or sent anywhere) and turns a recognised
 * payment into a Rytm notification "Додати витрату 245 ₴ · Сільпо?". Tapping
 * it opens the pre-filled form; nothing is ever saved without the user.
 * Active only while the user has granted notification access in system
 * settings (Settings → Сповіщення → «Операції з банківських сповіщень»).
 */
class BankNotificationListener : NotificationListenerService() {
    /** Text of a push to when it was last seen and which notification it was. */
    private val seen = LinkedHashMap<String, Seen>()
    private data class Seen(val at: Long, val postedAs: String)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!BankNotificationParser.isPaymentNotification(sbn.packageName, sbn.notification?.channelId)) return
        // The QA build sits next to the Play one; when both read bank pushes, let only Play suggest.
        if (packageName.endsWith(".qa") &&
            NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName.removeSuffix(".qa"))) return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        // Banks re-post/update the same notification; suggest each payment once.
        val dedupeKey = "${sbn.packageName}|$title|$text"
        // The same text a day later is another purchase, not a repeat: the same
        // shop and sum, from a bank that writes no balance.
        val now = System.currentTimeMillis()
        val postedAs = "${sbn.key}|${sbn.notification?.`when` ?: 0L}"
        val last = seen.remove(dedupeKey)
        seen[dedupeKey] = Seen(now, postedAs)
        if (seen.size > 50) seen.remove(seen.keys.first())
        if (last != null && isRepost(last.at, now, last.postedAs == postedAs)) return
        val suggestion = BankNotificationParser.parse(sbn.packageName, title, text) ?: return
        val notificationId = "$dedupeKey|$postedAs".hashCode()
        if (BankNotificationParser.isPhonePay(sbn.packageName)) {
            suggestPhonePay(suggestion, notificationId, now)
            return
        }
        if (!suggestion.isIncome) {
            bankPushes.removeAll { now - it.at > PhonePayDedupe.WINDOW_MS }
            bankPushes += PhonePayDedupe.Push(suggestion.amount, suggestion.currency, now)
        }
        if (suggestion.balance != null) (applicationContext as? RytmApplication)?.let { app ->
            scope.launch { runCatching { recordBalance(app, sbn.packageName, suggestion, now) } }
        }
        recent.removeAll { now - it.at > PAIR_WINDOW_MS }
        // A move between the user's own accounts arrives as a debit and a credit
        // of the same amount within seconds (seen live: ПУМБ *5536 → *3924).
        // Offer one transfer instead of an expense plus an income.
        val pair = recent.firstOrNull {
            // Any bank pair counts: ПУМБ → mono arrives from two different apps.
            it.s.isIncome != suggestion.isIncome &&
                it.s.currency == suggestion.currency && kotlin.math.abs(it.s.amount - suggestion.amount) < 0.005
        }
        if (pair != null) {
            recent.remove(pair)
            NotificationManagerCompat.from(this).cancel("bank", pair.id)
            val from = if (suggestion.isIncome) pair.s.account else suggestion.account
            val to = if (suggestion.isIncome) suggestion.account else pair.s.account
            val route = if (from != null && to != null) "$from → $to" else null
            val fromBank = if (suggestion.isIncome) pair.pkg else sbn.packageName
            val toBank = if (suggestion.isIncome) sbn.packageName else pair.pkg
            suggest(this, suggestion.copy(merchant = route, account = from), pair.id, now, transfer = true, targetAccount = to, bank = fromBank, targetBank = toBank)
            return
        }
        val id = notificationId
        recent += Recent(sbn.packageName, suggestion, now, id)
        // Google Pay got there first (its push came over 90 s before the bank's):
        // the bank's suggestion replaces it, unless it was already saved.
        val phonePay = PhonePayDedupe.shownFor(suggestion, now, phonePayShown.toList())
        if (phonePay != null) {
            phonePayShown.remove(phonePay)
            NotificationManagerCompat.from(this).cancel(BankQuickSaveReceiver.TAG, phonePay.id)
            val app = applicationContext as? RytmApplication
            scope.launch {
                val saved = app?.let { a ->
                    runCatching { a.financeRepository.transactions.first().any { it.createdAt == phonePay.at && kotlin.math.abs(it.amount - phonePay.amount) < 0.005 } }.getOrDefault(false)
                } ?: false
                if (!saved) suggest(this@BankNotificationListener, suggestion, id, now, bank = sbn.packageName)
            }
            return
        }
        suggest(this, suggestion, id, now, bank = sbn.packageName)
    }

    /**
     * A Google Pay push waits for the bank's own push of the same payment
     * (PhonePayDedupe); only a payment no bank pushed is suggested.
     */
    private fun suggestPhonePay(suggestion: BankSuggestion, id: Int, at: Long) {
        val app = applicationContext as? RytmApplication
        scope.launch {
            kotlinx.coroutines.delay(PhonePayDedupe.HOLD_MS)
            val saved = app?.let { a -> runCatching { a.financeRepository.transactions.first() }.getOrNull() }.orEmpty()
            if (PhonePayDedupe.isDuplicate(suggestion, at, bankPushes.toList(), saved)) return@launch
            phonePayShown.removeAll { System.currentTimeMillis() - it.at > PhonePayDedupe.WINDOW_MS }
            phonePayShown += PhonePayDedupe.Push(suggestion.amount, suggestion.currency, at, id)
            suggest(this@BankNotificationListener, suggestion, id, at, bank = BankNotificationParser.GPAY_PACKAGE)
        }
    }

    private data class Recent(val pkg: String, val s: BankSuggestion, val at: Long, val id: Int)
    private val recent = mutableListOf<Recent>()
    // Read from the Google Pay hold's coroutine, written on the main thread.
    private val bankPushes = java.util.concurrent.CopyOnWriteArrayList<PhonePayDedupe.Push>()
    private val phonePayShown = java.util.concurrent.CopyOnWriteArrayList<PhonePayDedupe.Push>()

    companion object {
        const val EXTRA_PREFILL_INCOME = "ua.rytm.app.PREFILL_INCOME"
        const val EXTRA_PREFILL_AMOUNT = "ua.rytm.app.PREFILL_AMOUNT"
        const val EXTRA_PREFILL_CURRENCY = "ua.rytm.app.PREFILL_CURRENCY"
        const val EXTRA_PREFILL_COMMENT = "ua.rytm.app.PREFILL_COMMENT"
        const val EXTRA_PREFILL_TRANSFER = "ua.rytm.app.PREFILL_TRANSFER"
        const val EXTRA_PREFILL_ACCOUNT = "ua.rytm.app.PREFILL_ACCOUNT"
        const val EXTRA_PREFILL_TARGET_ACCOUNT = "ua.rytm.app.PREFILL_TARGET_ACCOUNT"
        const val EXTRA_PREFILL_BANK = "ua.rytm.app.PREFILL_BANK"
        const val EXTRA_PREFILL_TARGET_BANK = "ua.rytm.app.PREFILL_TARGET_BANK"
        const val EXTRA_PREFILL_CATEGORY = "ua.rytm.app.PREFILL_CATEGORY"
        const val EXTRA_PREFILL_SUBCATEGORY = "ua.rytm.app.PREFILL_SUBCATEGORY"
        /** When the bank's push arrived: an operation saved from it later still sorts and reconciles at that time. */
        const val EXTRA_PREFILL_AT = "ua.rytm.app.PREFILL_AT"
        /** A push older than this is not trusted as the operation's time (a stale notification, a wrong clock). */
        private const val MAX_PUSH_AGE_MS = 3L * 24 * 60 * 60 * 1000

        /** The push's time for a new operation's createdAt, or now when it is missing or implausible. */
        fun createdAtFor(at: Long?, now: Long = System.currentTimeMillis()): Long =
            at?.takeIf { it in (now - MAX_PUSH_AGE_MS)..now } ?: now

        /** The day of the payment, by the push's own time: a push of 23:50 tapped in the morning is yesterday's (BNK-2). */
        fun dateFor(at: Long?, now: Long = System.currentTimeMillis()): String =
            java.time.Instant.ofEpochMilli(createdAtFor(at, now)).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()

        private const val REPOST_WINDOW_MS = 10 * 60 * 1000L
        private const val PAIR_WINDOW_MS = 3 * 60 * 1000L

        internal fun isRepost(lastAt: Long, now: Long, sameNotification: Boolean): Boolean = sameNotification || now - lastAt <= REPOST_WINDOW_MS

        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        private const val EXTRA_PREFILL_TOKEN = "ua.rytm.app.PREFILL_TOKEN"

        /**
         * A random per-install secret only this app's own PendingIntents carry.
         * MainActivity is exported (it is the launcher), so any other app could
         * otherwise open the form pre-filled with an amount and comment of its
         * choosing; saving still needed the user's tap, but it shouldn't be possible.
         */
        private fun prefillToken(context: Context): String {
            val prefs = context.getSharedPreferences("bank_prefill", Context.MODE_PRIVATE)
            prefs.getString("token", null)?.let { return it }
            val token = java.util.UUID.randomUUID().toString()
            prefs.edit().putString("token", token).apply()
            return token
        }

        /** Prefill for MainActivity: only from an intent this app built itself. */
        fun trustedPrefillFrom(context: Context, intent: Intent?): TxPrefill? {
            val token = intent?.getStringExtra(EXTRA_PREFILL_TOKEN) ?: return null
            if (token != prefillToken(context)) return null
            return prefillFrom(intent)
        }

        fun prefillFrom(intent: Intent?): TxPrefill? {
            val amount = intent?.getDoubleExtra(EXTRA_PREFILL_AMOUNT, -1.0)?.takeIf { it > 0 } ?: return null
            return TxPrefill(
                isIncome = intent.getBooleanExtra(EXTRA_PREFILL_INCOME, false),
                amount = amount,
                currency = intent.getStringExtra(EXTRA_PREFILL_CURRENCY) ?: "UAH",
                comment = intent.getStringExtra(EXTRA_PREFILL_COMMENT),
                isTransfer = intent.getBooleanExtra(EXTRA_PREFILL_TRANSFER, false),
                account = intent.getStringExtra(EXTRA_PREFILL_ACCOUNT),
                targetAccount = intent.getStringExtra(EXTRA_PREFILL_TARGET_ACCOUNT),
                bank = intent.getStringExtra(EXTRA_PREFILL_BANK),
                targetBank = intent.getStringExtra(EXTRA_PREFILL_TARGET_BANK),
                category = intent.getStringExtra(EXTRA_PREFILL_CATEGORY),
                subcategory = intent.getStringExtra(EXTRA_PREFILL_SUBCATEGORY),
                at = intent.getLongExtra(EXTRA_PREFILL_AT, 0L).takeIf { it > 0 },
            )
        }

        /** The activity intent that opens the form pre-filled from a suggestion's extras. */
        fun formIntent(context: Context, extras: Intent): Intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            extras.extras?.let { putExtras(it) }
            putExtra(EXTRA_PREFILL_TOKEN, prefillToken(context))
            putExtra(MainActivity.EXTRA_LAUNCH_ACTION, MainActivity.ACTION_NEW_TRANSACTION)
            // A tapped category that could not be saved here still lands in the form.
            if (!hasExtra(EXTRA_PREFILL_CATEGORY)) extras.getStringExtra(BankQuickSaveReceiver.EXTRA_CATEGORY)?.let { putExtra(EXTRA_PREFILL_CATEGORY, it) }
            removeExtra(BankQuickSaveReceiver.EXTRA_CATEGORY)
            removeExtra(BankQuickSaveReceiver.EXTRA_NOTIFICATION_ID)
        }

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun suggest(context: Context, s: BankSuggestion, id: Int, at: Long, transfer: Boolean = false, targetAccount: String? = null, bank: String? = null, targetBank: String? = null) {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
            ensureNotificationChannel(context)
            val data = Intent().apply {
                putExtra(EXTRA_PREFILL_INCOME, s.isIncome)
                putExtra(EXTRA_PREFILL_AMOUNT, s.amount)
                putExtra(EXTRA_PREFILL_CURRENCY, s.currency)
                putExtra(EXTRA_PREFILL_COMMENT, s.merchant)
                putExtra(EXTRA_PREFILL_TRANSFER, transfer)
                putExtra(EXTRA_PREFILL_ACCOUNT, s.account)
                putExtra(EXTRA_PREFILL_TARGET_ACCOUNT, targetAccount)
                putExtra(EXTRA_PREFILL_BANK, bank)
                putExtra(EXTRA_PREFILL_TARGET_BANK, targetBank)
                putExtra(EXTRA_PREFILL_AT, at)
            }
            val symbol = when (s.currency) { "USD" -> "$"; "EUR" -> "€"; else -> "₴" }
            val title = context.getString(
                when { transfer -> R.string.bank_suggest_transfer; s.isIncome -> R.string.bank_suggest_income; else -> R.string.bank_suggest_expense },
                "${formatMoney(s.amount)} $symbol",
            )
            val app = context.applicationContext as? RytmApplication
            scope.launch {
                // One-tap categories only where saving here can work: not for a
                // transfer (two wallets to confirm), signed in, editable profile.
                // Nor when two wallets fit the bank and this card is not learned
                // yet: the form asks, and saving there teaches the card.
                val quick = if (transfer || app == null || runCatching { walletUnsure(app, s, bank) }.getOrDefault(true)) emptyList()
                    else runCatching { quickCategoriesFor(app, s.isIncome, s.merchant) }.getOrDefault(emptyList())
                // Saved through the same receiver, so it ends in the «Скасувати» notification.
                val auto = if (quick.isEmpty() || app == null) null else runCatching { autoSaveCategory(app, s) }.getOrNull()
                if (auto != null) {
                    context.sendBroadcast(Intent(context, BankQuickSaveReceiver::class.java).apply {
                        action = BankQuickSaveReceiver.ACTION_SAVE
                        putExtras(data)
                        putExtra(BankQuickSaveReceiver.EXTRA_CATEGORY, auto)
                        putExtra(BankQuickSaveReceiver.EXTRA_NOTIFICATION_ID, id)
                    })
                    return@launch
                }
                val builder = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification_rytm) // the Rytm mark, not the reminder bell
                    .setColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
                    .setContentTitle(title)
                    .setContentText(s.merchant ?: s.account?.let { context.getString(R.string.bank_suggest_account, it) } ?: context.getString(R.string.bank_suggest_tap))
                    .setContentIntent(formPending(context, app, s, id, data, quick.firstOrNull()))
                    .setAutoCancel(true)
                    // Read back by PendingBankSuggestions while it waits unanswered.
                    .addExtras(android.os.Bundle(data.extras))
                quick.forEachIndexed { i, category ->
                    val save = Intent(context, BankQuickSaveReceiver::class.java).apply {
                        action = BankQuickSaveReceiver.ACTION_SAVE
                        putExtras(data)
                        putExtra(BankQuickSaveReceiver.EXTRA_CATEGORY, category)
                        putExtra(BankQuickSaveReceiver.EXTRA_NOTIFICATION_ID, id)
                    }
                    val savePending = PendingIntent.getBroadcast(context, id * 4 + i, save, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    builder.addAction(0, builtInTextResource(category)?.let(context::getString) ?: category, savePending)
                }
                try {
                    NotificationManagerCompat.from(context).notify(BankQuickSaveReceiver.TAG, id, builder.build())
                } catch (e: SecurityException) {
                    // POST_NOTIFICATIONS revoked — nothing to show.
                }
            }
        }

        /**
         * Keeps what the bank says is on the card after this payment, for the
         * Finance screen to compare once the payment is saved. Only for a wallet
         * the push names with certainty (card digits or the bank's name), in the
         * push's currency, and not a credit line: its «Доступно» is the limit left.
         */
        private suspend fun recordBalance(app: RytmApplication, bank: String, s: BankSuggestion, at: Long) {
            val balance = s.balance ?: return
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            val profileId = app.activeProfileStore.getActiveProfileId(uid)
            val owner = app.activeProfileStore.getActiveProfileOwnerUid(uid)
            if (!app.profilesRepository.canEditProfile(uid, owner, profileId)) return
            val learned = app.settingsStore.bankCardWallets(owner ?: uid, profileId).first()
            // Only a wallet Rytm is sure of: a guess put a credit card's balance on the main card.
            val wallet = WalletMatcher.confident(app.financeRepository.wallets.first(), s.account, bank, learned, s.currency) ?: return
            if (wallet.currency != s.currency || wallet.kind == "credit" || !WalletMatcher.canHoldCard(wallet)) return
            app.settingsStore.setBankBalance(owner ?: uid, profileId, wallet.id, balance, at)
        }

        /**
         * Tapping the suggestion itself opens the form with the best guess the
         * buttons lead with: it used to open on the form's default category,
         * and a Google One charge was saved as «Продукти» (A51, 2026-12-05).
         */
        private suspend fun formPending(context: Context, app: RytmApplication?, s: BankSuggestion, id: Int, data: Intent, best: String?): PendingIntent {
            val extras = Intent(data)
            if (best != null) {
                extras.putExtra(EXTRA_PREFILL_CATEGORY, best)
                val sub = app?.let { a ->
                    val type = if (s.isIncome) TxType.INCOME else TxType.EXPENSE
                    val subs = a.financeRepository.subcategoriesByKey.first()[ua.rytm.app.data.subKey(type.name, best)].orEmpty()
                    runCatching { BankQuickSaveReceiver.merchantSubcategory(a.financeRepository.transactions.first(), s.isIncome, s.merchant, best, subs) }.getOrNull()
                }
                sub?.let { extras.putExtra(EXTRA_PREFILL_SUBCATEGORY, it) }
            }
            return PendingIntent.getActivity(context, id, formIntent(context, extras), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private suspend fun walletUnsure(app: RytmApplication, s: BankSuggestion, bank: String?): Boolean {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return false
            val profileId = app.activeProfileStore.getActiveProfileId(uid)
            val owner = app.activeProfileStore.getActiveProfileOwnerUid(uid)
            val learned = app.settingsStore.bankCardWallets(owner ?: uid, profileId).first()
            val wallets = app.financeRepository.wallets.first()
            // Nor a payment in another currency than the card's: its real sum is only in the form.
            if (WalletMatcher.pick(wallets, s.account, bank, s.currency, learned)?.currency != s.currency) return true
            return WalletMatcher.ambiguous(wallets, s.account, bank, learned, s.currency)
        }

        private suspend fun autoSaveCategory(app: RytmApplication, s: BankSuggestion): String? {
            if (!app.settingsStore.bankAutoSave.first() || !app.premiumRepository.isPremium.value) return null
            val cats = app.financeRepository.categoriesByType.first()[if (s.isIncome) TxType.INCOME else TxType.EXPENSE].orEmpty()
            return BankQuickSaveReceiver.confidentCategory(app.financeRepository.transactions.first(), cats, s.isIncome, s.merchant)
        }

        private suspend fun quickCategoriesFor(app: RytmApplication, isIncome: Boolean, merchant: String?): List<String> {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return emptyList()
            val profileId = app.activeProfileStore.getActiveProfileId(uid)
            val owner = app.activeProfileStore.getActiveProfileOwnerUid(uid)
            if (!app.profilesRepository.canEditProfile(uid, owner, profileId)) return emptyList()
            if (app.financeRepository.wallets.first().isEmpty()) return emptyList()
            val cats = app.financeRepository.categoriesByType.first()[if (isIncome) TxType.INCOME else TxType.EXPENSE].orEmpty()
            val typeName = (if (isIncome) TxType.INCOME else TxType.EXPENSE).name
            val rules = app.financeRepository.autoRules.first()
                .filter { it.type.equals(typeName, ignoreCase = true) }
                .map { it.keyword to it.category }
            return BankQuickSaveReceiver.quickCategories(app.financeRepository.transactions.first(), cats, isIncome, LocalDate.now(), merchant, rules)
        }
    }
}
