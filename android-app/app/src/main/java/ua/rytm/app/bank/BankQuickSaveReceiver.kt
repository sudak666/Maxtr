package ua.rytm.app.bank

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import ua.rytm.app.R
import ua.rytm.app.RytmApplication
import ua.rytm.app.data.toEntity
import ua.rytm.app.data.toMatchEntry
import ua.rytm.app.push.NOTIFICATION_CHANNEL_ID
import ua.rytm.app.ui.builtInTextResource
import ua.rytm.app.ui.screens.finance.FinanceInsights
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import ua.rytm.app.ui.screens.finance.currencySymbol
import ua.rytm.app.ui.screens.finance.formatMoney
import java.time.LocalDate

/**
 * The category buttons on a bank suggestion («Кафе · Продукти · Інше»):
 * one tap saves the entry without opening the app, then the notification turns
 * into «Додано … · Скасувати». A tap is the user's explicit choice — nothing is
 * ever saved without one. Falls back to opening the pre-filled form when the
 * entry can't be saved here (signed out, read-only shared profile, no wallet).
 */
class BankQuickSaveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as RytmApplication
        scope.launch {
            try {
                withTimeout(9_000) {
                    when (intent.action) {
                        // One at a time, and each suggestion once: a second tap
                        // before the buttons went away saved the payment twice.
                        ACTION_SAVE -> saveMutex.withLock {
                            val key = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0) to intent.getLongExtra(BankNotificationListener.EXTRA_PREFILL_AT, 0L)
                            if (key !in handled) {
                                save(context, app, intent)
                                handled += key
                                if (handled.size > 50) handled.remove(handled.first())
                            }
                        }
                        ACTION_UNDO -> undo(context, app, intent)
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                openForm(context, intent)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun profilePath(app: RytmApplication): Pair<String, String>? {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return null
        val profileId = app.activeProfileStore.getActiveProfileId(uid)
        val owner = app.activeProfileStore.getActiveProfileOwnerUid(uid)
        if (!app.profilesRepository.canEditProfile(uid, owner, profileId)) return null
        return (owner ?: uid) to profileId
    }

    private suspend fun save(context: Context, app: RytmApplication, intent: Intent) {
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val prefill = BankNotificationListener.prefillFrom(intent) ?: return
        val category = intent.getStringExtra(EXTRA_CATEGORY) ?: return
        val path = profilePath(app) ?: return openForm(context, intent)
        val learned = app.settingsStore.bankCardWallets(path.first, path.second).first()
        val wallet = WalletMatcher.pick(app.financeRepository.wallets.first(), prefill.account, prefill.bank, prefill.currency, learned)
            ?: return openForm(context, intent)
        // 10 $ on a hryvnia card is not 10 ₴: the user types what really left it (audit 2026-12-22, BNK-1).
        if (wallet.currency != prefill.currency) return openForm(context, intent)
        val type = if (prefill.isIncome) TxType.INCOME else TxType.EXPENSE
        val date = BankNotificationListener.dateFor(prefill.at)
        // A recurring payment already recorded this charge (a subscription):
        // the push confirms it with the real amount and date instead of adding
        // a second entry (RecurringBankMatch, owner 2026-12-06).
        val all = app.financeRepository.transactions.first()
        val occurrence = ua.rytm.app.data.RecurringBankMatch.occurrenceFor(
            all.map { it.toMatchEntry() }, type.name, wallet.id, prefill.amount, date, category, prefill.comment,
        )?.let { hit -> all.firstOrNull { it.id == hit.id } }
        if (occurrence != null) {
            val confirmed = occurrence.copy(amount = prefill.amount, date = date)
            app.transactionsSyncRepository.saveTransaction(path.first, path.second, confirmed.toEntity())
            app.financeRepository.upsertTransaction(confirmed)
            notifySaved(context, notifId, confirmed, wallet.name, previous = occurrence)
            return
        }
        val me = FirebaseAuth.getInstance().currentUser
        val tx = Transaction(
            id = operationId(notifId, prefill),
            type = type,
            amount = prefill.amount, currency = wallet.currency, date = date,
            walletId = wallet.id, category = category, subcategory = subcategoryFor(app, prefill.isIncome, prefill.comment, category),
            comment = prefill.comment?.takeIf { it.isNotBlank() },
            // The push's time, not the tap's: an income tapped after a later purchase still came first.
            createdAt = BankNotificationListener.createdAtFor(prefill.at),
            createdBy = me?.uid, createdByName = me?.displayName?.takeIf { it.isNotBlank() } ?: me?.email?.substringBefore('@'),
        )
        app.transactionsSyncRepository.saveTransaction(path.first, path.second, tx.toEntity())
        app.financeRepository.upsertTransaction(tx)
        notifySaved(context, notifId, tx, wallet.name)
    }

    private suspend fun subcategoryFor(app: RytmApplication, isIncome: Boolean, merchant: String?, category: String): String? {
        val type = if (isIncome) TxType.INCOME else TxType.EXPENSE
        val subs = app.financeRepository.subcategoriesByKey.first()[ua.rytm.app.data.subKey(type.name, category)].orEmpty()
        return merchantSubcategory(app.financeRepository.transactions.first(), isIncome, merchant, category, subs)
    }

    private suspend fun undo(context: Context, app: RytmApplication, intent: Intent) {
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val txId = intent.getStringExtra(EXTRA_TX_ID) ?: return
        val path = profilePath(app) ?: return
        val prevDate = intent.getStringExtra(EXTRA_PREV_DATE)
        if (prevDate != null) {
            // Undo of a confirmed recurring payment: put its planned amount and
            // date back, never delete the occurrence.
            val current = app.financeRepository.transactions.first().firstOrNull { it.id == txId } ?: return
            val restored = current.copy(amount = intent.getDoubleExtra(EXTRA_PREV_AMOUNT, current.amount), date = prevDate)
            app.transactionsSyncRepository.saveTransaction(path.first, path.second, restored.toEntity())
            app.financeRepository.upsertTransaction(restored)
        } else {
            app.transactionsSyncRepository.deleteTransaction(path.first, path.second, txId)
            app.financeRepository.deleteTransaction(txId)
        }
        NotificationManagerCompat.from(context).cancel(TAG, notifId)
    }

    /**
     * A receiver may not start an activity (Android 12+ blocks notification
     * trampolines), so the fallback is the same suggestion again, now saying it
     * could not be saved here — its tap opens the pre-filled form.
     */
    private fun openForm(context: Context, intent: Intent) {
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val open = PendingIntent.getActivity(context, notifId * 4, BankNotificationListener.formIntent(context, intent), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_rytm)
            .setColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
            .setContentTitle(context.getString(R.string.bank_quick_failed))
            .setContentText(context.getString(R.string.bank_suggest_tap))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(context).notify(TAG, notifId, n) } catch (_: SecurityException) { }
    }

    private fun notifySaved(context: Context, notifId: Int, tx: Transaction, walletName: String, previous: Transaction? = null) {
        val undo = Intent(context, BankQuickSaveReceiver::class.java).apply {
            action = ACTION_UNDO
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
            putExtra(EXTRA_TX_ID, tx.id)
            previous?.let {
                putExtra(EXTRA_PREV_AMOUNT, it.amount)
                putExtra(EXTRA_PREV_DATE, it.date)
            }
        }
        val undoPending = PendingIntent.getBroadcast(context, notifId * 4 + 3, undo, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val label = builtInTextResource(tx.category)?.let(context::getString) ?: tx.category
        val n = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_rytm)
            .setColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
            .setContentTitle(
                if (previous != null) context.getString(R.string.bank_quick_recurring_confirmed, "${formatMoney(tx.amount)}\u00A0${currencySymbol(tx.currency)}")
                else context.getString(R.string.bank_quick_saved, "${formatMoney(tx.amount)}\u00A0${currencySymbol(tx.currency)}", label),
            )
            .setContentText(listOfNotNull(tx.comment, walletName).joinToString(" · "))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setTimeoutAfter(UNDO_WINDOW_MS)
            .addAction(0, context.getString(R.string.action_undo), undoPending)
            .build()
        try { NotificationManagerCompat.from(context).notify(TAG, notifId, n) } catch (_: SecurityException) { }
    }

    companion object {
        const val TAG = "bank"
        const val ACTION_SAVE = "ua.rytm.app.bank.QUICK_SAVE"
        const val ACTION_UNDO = "ua.rytm.app.bank.QUICK_UNDO"
        private const val AUTO_SAVE_MIN_HISTORY = 3
        const val EXTRA_CATEGORY = "ua.rytm.app.bank.CATEGORY"
        const val EXTRA_NOTIFICATION_ID = "ua.rytm.app.bank.NOTIFICATION_ID"
        const val EXTRA_TX_ID = "ua.rytm.app.bank.TX_ID"
        const val EXTRA_PREV_AMOUNT = "ua.rytm.app.bank.PREV_AMOUNT"
        const val EXTRA_PREV_DATE = "ua.rytm.app.bank.PREV_DATE"
        private const val UNDO_WINDOW_MS = 10 * 60 * 1000L
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val saveMutex = Mutex()
        private val handled = LinkedHashSet<Pair<Int, Long>>()

        /** The same suggestion always gives the same operation, also after the process was restarted between two taps. */
        internal fun operationId(notifId: Int, prefill: TxPrefill): String =
            if (prefill.at == null) java.util.UUID.randomUUID().toString()
            else java.util.UUID.nameUUIDFromBytes("push|$notifId|${prefill.at}|${prefill.amount}".toByteArray()).toString()

        /**
         * Up to three one-tap categories for a suggestion, best guess first:
         * 1) a matching auto-rule keyword in the merchant text,
         * 2) what this merchant was filed under before (most often first),
         * 3) the type's most used ones over 90 days, 4) its category list.
         * Only real categories of the type survive. Empty → no buttons.
         */
        fun quickCategories(
            transactions: List<Transaction>,
            categories: List<String>,
            isIncome: Boolean,
            today: LocalDate,
            merchant: String? = null,
            rules: List<Pair<String, String>> = emptyList(), // keyword to category, same type
        ): List<String> {
            val type = if (isIncome) TxType.INCOME else TxType.EXPENSE
            val known = categories.toSet()
            val text = merchant?.lowercase().orEmpty()
            val byRule = if (text.isEmpty()) emptyList() else
                rules.filter { (k, _) -> k.isNotBlank() && text.contains(k.lowercase()) }.map { it.second }
            val key = merchantKey(merchant)
            val byMerchant = if (key == null) emptyList() else transactions
                .filter { it.type == type && merchantKey(it.comment) == key }
                .groupingBy { it.category }.eachCount()
                .entries.sortedByDescending { it.value }.map { it.key }
            val frequent = FinanceInsights.frequentCategories(transactions, type, known, today.minusDays(90), limit = 3)
            return (byRule + byMerchant).filter { it in known }.plus(frequent).plus(categories).distinct().take(3)
        }

        /**
         * The category to file a merchant under without asking: it has at least
         * [AUTO_SAVE_MIN_HISTORY] past operations of this type, all in one
         * category that still exists. Any mixed history means no auto-save.
         */
        internal fun confidentCategory(transactions: List<Transaction>, categories: List<String>, isIncome: Boolean, merchant: String?): String? {
            val key = merchantKey(merchant) ?: return null
            val type = if (isIncome) TxType.INCOME else TxType.EXPENSE
            val past = transactions.filter { it.type == type && merchantKey(it.comment) == key }
            if (past.size < AUTO_SAVE_MIN_HISTORY) return null
            return past.map { it.category }.distinct().singleOrNull()?.takeIf { it in categories }
        }

        /**
         * The subcategory this merchant always went to inside [category]
         * («Підписки › Google One»), if it still exists. Any mix → none.
         */
        internal fun merchantSubcategory(transactions: List<Transaction>, isIncome: Boolean, merchant: String?, category: String, subcategories: List<String>): String? {
            val key = merchantKey(merchant) ?: return null
            val type = if (isIncome) TxType.INCOME else TxType.EXPENSE
            val past = transactions.filter { it.type == type && it.category == category && merchantKey(it.comment) == key }
            if (past.isEmpty()) return null
            return past.map { it.subcategory }.distinct().singleOrNull()?.takeIf { it in subcategories }
        }

        /** Payment gateways: the word after them names the real merchant. */
        private val GATEWAYS = setOf("google", "apple", "apple.com/bill", "itunes.com/bill", "paypal", "liqpay", "wfp", "fondy", "portmone")

        /**
         * The merchant's first word, e.g. "Apteka AGP 56 KIYEV UA" → "apteka",
         * so the same chain matches across branches. Saved quick-adds keep the
         * merchant as the comment. Too short or numeric → no match.
         *
         * Behind a gateway it is the service after it: «GOOGLE *GOOGLE*ONE» →
         * "google one", «GOOGLE *ChatGPT» → "google chatgpt". One key for every
         * Google Play charge mixed YouTube, games and cloud, so no merchant
         * behind it was ever consistent enough to save on its own (A51, 2026-12-05).
         */
        internal fun merchantKey(text: String?): String? {
            val words = text?.trim()?.split(' ', '*')?.filter { it.isNotEmpty() }?.map { it.lowercase() } ?: return null
            val first = words.firstOrNull() ?: return null
            if (first in GATEWAYS) {
                val service = words.drop(1).dropWhile { it == first }
                    .firstOrNull { it.length >= 3 && it.any(Char::isLetter) && '.' !in it && '/' !in it }
                if (service != null) return "$first $service"
            }
            return first.takeIf { it.length >= 3 && it.any(Char::isLetter) }
        }
    }
}
