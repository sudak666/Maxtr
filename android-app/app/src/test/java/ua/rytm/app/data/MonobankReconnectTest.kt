package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.data.local.WalletEntity

/** Connecting again must not add the same cards twice (audit 2026-12-22, BNK-5), nor fill a deleted wallet (BNK-3). */
class MonobankReconnectTest {
    private val black = MonobankAccount("acc1", "account", "444111******5129", "UAH", 100.0, "black")
    private val jar = MonobankAccount("jar1", "jar", "Відпустка", "UAH", 900.0)
    private fun wallet(id: String, name: String, currency: String = "UAH") = WalletEntity(id, name, 0L, currency)

    @Test fun theRememberedWalletIsUsedUnderAnyName() {
        val wallets = listOf(wallet("w1", "Моя чорна"), wallet("w2", "Інше"))
        assertEquals(mapOf("acc1" to "w1"), reuseWallets(listOf(black, jar), wallets, mapOf("acc1" to "w1", "jar1" to "deleted")))
    }

    @Test fun withoutAMemoryTheAppsOwnNameSettlesIt() {
        val wallets = listOf(wallet("w1", MonobankNames.walletName(black)), wallet("w2", "Monobank Відпустка"), wallet("w3", "Monobank 444111******5129"))
        assertEquals(mapOf("acc1" to "w1", "jar1" to "w2"), reuseWallets(listOf(black, jar), wallets, emptyMap()))
        assertEquals(mapOf("acc1" to "w3"), reuseWallets(listOf(black), wallets.drop(2), emptyMap()))
    }

    @Test fun anotherCurrencyOrATakenWalletIsNotReused() {
        assertEquals(emptyMap<String, String>(), reuseWallets(listOf(black), listOf(wallet("w1", "Моя", "USD")), mapOf("acc1" to "w1")))
        val twin = black.copy(id = "acc2")
        assertEquals(mapOf("acc1" to "w1"), reuseWallets(listOf(black, twin), listOf(wallet("w1", MonobankNames.walletName(black))), emptyMap()))
    }

    @Test fun anAccountOfADeletedWalletIsNoLongerImported() {
        val c = MonobankConnection("t", "", listOf(black, jar), mapOf("acc1" to "w1", "jar1" to "gone"), 1L)
        assertEquals(mapOf("acc1" to "w1"), c.withWallets(setOf("w1")).mapping)
    }
}
