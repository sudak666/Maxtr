package ua.rytm.app.data

import ua.rytm.app.bank.BankQuickSaveReceiver
import kotlin.math.abs

/**
 * A bank push gives a foreign purchase at an estimate (329 ₴); the statement
 * and the Monobank API later carry what the bank really took (333.88 ₴).
 * Matched to the cent, the two looked like two purchases and the import added
 * a duplicate. Within [SHARE] of the bank's amount, on the same day, wallet and
 * type, from the same merchant (when both name one), it is the same operation:
 * the stored one keeps its category and comment and takes the bank's amount.
 */
object NearAmountMatch {
    const val SHARE = 0.05

    fun isNear(stored: Double, bank: Double): Boolean = abs(stored - bank) >= 0.005 && abs(stored - bank) <= bank * SHARE

    /** The first word of both texts agrees, or one of them names no merchant. */
    fun sameMerchant(a: String?, b: String?): Boolean {
        val ka = BankQuickSaveReceiver.merchantKey(a) ?: return true
        val kb = BankQuickSaveReceiver.merchantKey(b) ?: return true
        return ka == kb
    }

    /** A statement's own rows (`stmt_…`) and bank-synced ones already carry the real amount. */
    fun mayCorrect(id: String, monobankId: String?): Boolean = monobankId == null && !id.startsWith("stmt_")

    fun <T> closest(candidates: List<T>, amount: (T) -> Double, bank: Double): T? =
        candidates.filter { isNear(amount(it), bank) }.minByOrNull { abs(amount(it) - bank) }
}
