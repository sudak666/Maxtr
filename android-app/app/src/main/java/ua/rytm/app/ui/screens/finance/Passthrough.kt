package ua.rytm.app.ui.screens.finance

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Money that only passes through: 600 ₴ arrive, 10 % is the user's fee, the
 * rest goes on to its owner. Saved as two plain entries, so the PWA and older
 * builds read them as they are:
 *  - income of the user's share into the receiving wallet;
 *  - a transfer of the rest from a «до віддачі» credit wallet into the same
 *    wallet, which leaves the credit wallet at minus what is still owed.
 * Forwarding the money is then an ordinary transfer back into that wallet.
 */
object Passthrough {
    /** Default fee for the first use. */
    const val DEFAULT_PERCENT = "10"

    /** The user's share, 0 ≤ p < 100; null for anything else. */
    fun parsePercent(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it < 100.0 }

    /** (mine, rest) in cents; mine is rounded, the rest takes the remainder so the two add up exactly. */
    fun split(amount: Double, percent: Double): Pair<Double, Double> {
        val total = BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
        val mine = total.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal(100), 2, RoundingMode.HALF_UP)
        return mine.toDouble() to total.subtract(mine).toDouble()
    }

    /** «percent|walletId» as SettingsStore keeps it. */
    fun parseLast(stored: String): Pair<String, String> {
        val percent = stored.substringBefore('|').takeIf { parsePercent(it) != null } ?: DEFAULT_PERCENT
        return percent to stored.substringAfter('|', "")
    }
}
