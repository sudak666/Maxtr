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
        // A51, 2026-12-16: ПУМБ *5536 → *3924 saved as a transfer to Готівка.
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

    @Test fun oneWalletOfTheBankIsStillEnough() {
        val single = listOf(cash, main, Wallet("usd", "ПУМБ USD", 0L, currency = "USD"))
        assertEquals("pumb", WalletMatcher.confident(single, "*7343", fuib, currency = "UAH")?.id)
        assertFalse(WalletMatcher.ambiguous(single, "*7343", fuib, currency = "UAH"))
        assertEquals("$fuib|7343", WalletMatcher.cardKey(fuib, "*7343"))
        assertNull(WalletMatcher.cardKey(fuib, null))
    }
}
