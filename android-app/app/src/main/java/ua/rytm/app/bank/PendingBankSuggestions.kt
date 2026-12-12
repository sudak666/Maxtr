package ua.rytm.app.bank

import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import ua.rytm.app.ui.screens.finance.Wallet

/** A bank suggestion still waiting in the shade: [signed] is what saving it would add to [walletId]. */
data class PendingBankOp(val walletId: String, val signed: Double, val at: Long)

/**
 * Bank suggestions the user has not answered yet, read back from Rytm's own
 * notifications. The bank's «Доступно» already counts them, Rytm does not:
 * A51, 2026-12-12, a 4 850 ₴ income waited in the shade while the Finance
 * screen offered «Додати різницю» for exactly 4 850 ₴, which, with the
 * income tapped later, would have counted it twice.
 */
object PendingBankSuggestions {
    fun read(context: Context, wallets: List<Wallet>, learned: Map<String, String> = emptyMap()): List<PendingBankOp> {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return emptyList()
        val active = runCatching { manager.activeNotifications }.getOrNull() ?: return emptyList()
        return active.filter { it.tag == BankQuickSaveReceiver.TAG }.flatMap { fromExtras(it.notification.extras, wallets, learned) }
    }

    private fun fromExtras(e: Bundle?, wallets: List<Wallet>, learned: Map<String, String>): List<PendingBankOp> {
        // Only suggestions carry the amount; the «Скасувати» notification does not.
        if (e == null || !e.containsKey(BankNotificationListener.EXTRA_PREFILL_AMOUNT)) return emptyList()
        return ops(
            amount = e.getDouble(BankNotificationListener.EXTRA_PREFILL_AMOUNT),
            isIncome = e.getBoolean(BankNotificationListener.EXTRA_PREFILL_INCOME),
            transfer = e.getBoolean(BankNotificationListener.EXTRA_PREFILL_TRANSFER),
            currency = e.getString(BankNotificationListener.EXTRA_PREFILL_CURRENCY),
            account = e.getString(BankNotificationListener.EXTRA_PREFILL_ACCOUNT),
            bank = e.getString(BankNotificationListener.EXTRA_PREFILL_BANK),
            targetAccount = e.getString(BankNotificationListener.EXTRA_PREFILL_TARGET_ACCOUNT),
            targetBank = e.getString(BankNotificationListener.EXTRA_PREFILL_TARGET_BANK),
            at = e.getLong(BankNotificationListener.EXTRA_PREFILL_AT),
            wallets = wallets,
            learned = learned,
        )
    }

    /** Only a confident wallet match counts, the same one the bank's balance was recorded under. */
    fun ops(
        amount: Double, isIncome: Boolean, transfer: Boolean, currency: String?,
        account: String?, bank: String?, targetAccount: String?, targetBank: String?,
        at: Long, wallets: List<Wallet>, learned: Map<String, String> = emptyMap(),
    ): List<PendingBankOp> {
        fun wallet(mask: String?, pkg: String?) = WalletMatcher.confident(wallets, mask, pkg, learned, currency)?.takeIf { it.currency == currency }
        if (amount <= 0 || at <= 0) return emptyList()
        if (transfer) {
            val from = wallet(account, bank)
            val to = wallet(targetAccount, targetBank)
            if (from != null && from == to) return emptyList()
            return listOfNotNull(from?.let { PendingBankOp(it.id, -amount, at) }, to?.let { PendingBankOp(it.id, amount, at) })
        }
        val w = wallet(account, bank) ?: return emptyList()
        return listOf(PendingBankOp(w.id, if (isIncome) amount else -amount, at))
    }
}
