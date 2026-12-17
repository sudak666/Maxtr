package ua.rytm.app.bank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.ui.screens.finance.Wallet

class WalletMatcherTest {
    private val fuib = "com.fuib.android.spot.online"
    private val main = Wallet("pumb", "ПУМБ", 0L)
    private val credit = Wallet("credit", "Кредитка Пумб 3151", 0L)
    private val cash = Wallet("cash", "Готівка", 0L)
    private val wallets = listOf(cash, main, credit)

    @Test fun twoWalletsOfOneBankAreAGuessNotAFact() {
        // A51, 2026-12-12: a credit-card push without 3151 in it.
        assertNull(WalletMatcher.confident(wallets, "*9012", fuib))
        assertTrue(WalletMatcher.ambiguous(wallets, "*9012", fuib))
        // The form still opens somewhere sensible for the user to check.
        assertEquals("pumb", WalletMatcher.forCard(wallets, "*9012", fuib)?.id)
    }

    @Test fun cardDigitsInTheNameSettleIt() {
        assertEquals("credit", WalletMatcher.confident(wallets, "*3151", fuib)?.id)
        assertFalse(WalletMatcher.ambiguous(wallets, "*3151", fuib))
    }

    @Test fun aLearnedCardWins() {
        val learned = mapOf("$fuib|7343" to "pumb", "$fuib|9012" to "credit")
        assertEquals("pumb", WalletMatcher.confident(wallets, "*7343", fuib, learned)?.id)
        assertEquals("credit", WalletMatcher.confident(wallets, "*9012", fuib, learned)?.id)
        assertEquals("credit", WalletMatcher.pick(wallets, "*9012", fuib, "UAH", learned)?.id)
        // A learned wallet that was deleted falls back to the usual rules.
        assertNull(WalletMatcher.confident(wallets - credit, "*9012", fuib, learned)?.takeIf { it.id == "credit" })
    }

    @Test fun aCardIsNeverLearnedAsCash() {
        // A51, 2026-12-16: the ПУМБ card's balance was compared with Готівка's.
        val realCash = Wallet("cash", "Готівка", 0L, kind = "cash")
        val owed = Wallet("owed", "Мені винні", 0L, kind = "receivable")
        val all = listOf(realCash, owed, main, credit)
        val learned = mapOf("$fuib|3924" to "cash", "$fuib|1111" to "owed")
        assertNull(WalletMatcher.confident(all, "*3924", fuib, learned))
        assertNull(WalletMatcher.confident(all, "*1111", fuib, learned))
        assertEquals("pumb", WalletMatcher.pick(all, "*3924", fuib, "UAH", learned)?.id)
        assertFalse(WalletMatcher.canHoldCard(realCash))
        assertTrue(WalletMatcher.canHoldCard(main))
    }

    @Test fun savingAPushTeachesTheWalletTheCardBelongsTo() {
        val realCash = Wallet("cash", "Готівка", 0L, kind = "cash")
        val mono = Wallet("mono", "Monobank", 0L)
        val all = listOf(realCash, mono, main, credit)
        fun push(income: Boolean, transfer: Boolean = false, to: String? = null) =
            TxPrefill(income, 5000.0, "UAH", null, isTransfer = transfer, account = "*7343", targetAccount = to, bank = fuib, targetBank = to?.let { fuib })
        val key = "$fuib|7343"
        // A purchase or an income: the form's wallet.
        assertEquals(mapOf(key to "pumb"), WalletMatcher.learnedFrom(push(false), "pumb", null, all))
        assertEquals(mapOf(key to "pumb"), WalletMatcher.learnedFrom(push(true), "pumb", null, all))
        // A top-up saved as a transfer: the card got the money, it is not the source.
        assertEquals(mapOf(key to "pumb"), WalletMatcher.learnedFrom(push(true), "cash", "pumb", all))
        assertEquals(mapOf(key to "pumb"), WalletMatcher.learnedFrom(push(true), "mono", "pumb", all))
        // A withdrawal saved as a transfer: the card paid.
        assertEquals(mapOf(key to "pumb"), WalletMatcher.learnedFrom(push(false), "pumb", "cash", all))
        // Two pushes joined into a transfer name both cards, whichever came last.
        val both = mapOf(key to "pumb", "$fuib|3151" to "credit")
        assertEquals(both, WalletMatcher.learnedFrom(push(true, transfer = true, to = "*3151"), "pumb", "credit", all))
        // Saved to cash: nothing to learn.
        assertTrue(WalletMatcher.learnedFrom(push(false), "cash", null, all).isEmpty())
    }

    @Test fun oneWalletOfTheBankIsStillEnough() {
        val single = listOf(cash, main, Wallet("usd", "ПУМБ USD", 0L, currency = "USD"))
        assertEquals("pumb", WalletMatcher.confident(single, "*7343", fuib, currency = "UAH")?.id)
        assertFalse(WalletMatcher.ambiguous(single, "*7343", fuib, currency = "UAH"))
        assertEquals("$fuib|7343", WalletMatcher.cardKey(fuib, "*7343"))
        assertNull(WalletMatcher.cardKey(fuib, null))
    }
}
