package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.bank.BankNotificationParser

class BankNotificationParserTest {
    private val mono = "com.ftband.mono"
    private val pumb = "com.fuib.android.spot.online"

    @Test fun monoStyleExpenseWithBalance() {
        val s = BankNotificationParser.parse(mono, "−245.50₴", "Сільпо\nБаланс 12 345.67₴")!!
        assertFalse(s.isIncome)
        assertEquals(245.50, s.amount, 0.001)
        assertEquals("UAH", s.currency)
        assertEquals("Сільпо", s.merchant)
    }

    @Test fun keywordExpenseWithCardMaskAndSpacedThousands() {
        val s = BankNotificationParser.parse(pumb, "Списання", "Картка *1234. Оплата АТБ 1 250,00 грн. Доступно: 5 498,25 грн")!!
        assertFalse(s.isIncome)
        assertEquals(1250.0, s.amount, 0.001)
        assertTrue(s.merchant!!.contains("АТБ"))
    }

    @Test fun incomeByKeyword() {
        val s = BankNotificationParser.parse(pumb, "Зарахування", "+5 000.00 UAH від ТОВ Ромашка")!!
        assertTrue(s.isIncome)
        assertEquals(5000.0, s.amount, 0.001)
    }

    @Test fun foreignCurrencyBeforeNumber() {
        val s = BankNotificationParser.parse(mono, "Покупка", "Netflix $15.49")!!
        assertEquals("USD", s.currency)
        assertEquals(15.49, s.amount, 0.001)
        assertEquals("Netflix", s.merchant)
    }

    @Test fun nonBankAppsAndAmbiguousTextAreIgnored() {
        assertNull(BankNotificationParser.parse("org.telegram.messenger", "−245₴", "Сільпо"))
        assertNull("no direction → no guess", BankNotificationParser.parse(mono, "Інформація", "Ваш ліміт 10 000 грн"))
        assertNull("only a balance", BankNotificationParser.parse(mono, "Баланс", "Баланс 100 грн"))
    }

    // Real ПУМБ pushes captured on the owner's phone (2026-10-06): title only
    // a capitalised keyword, amount glued to "UAH", balance can be negative.
    @Test fun realPumbExpense() {
        val s = BankNotificationParser.parse(pumb, "Списання", "500.00UAH\n06-10-2026 22:11\nРахунок: *5536\nДоступно: 2093.53UAH")!!
        assertFalse(s.isIncome)
        assertEquals(500.0, s.amount, 0.001)
        assertNull(s.merchant)
        assertEquals("*5536", s.account)
    }

    @Test fun realPumbKupivlia() {
        val s = BankNotificationParser.parse(pumb, "Купівля", "26.00UAH\nProdukti KIYEV UA\n08-10-2026 15:54\nКартка: *7343\nДоступно: 538.40UAH")!!
        assertFalse(s.isIncome)
        assertEquals(26.0, s.amount, 0.001)
        assertEquals("Produkti KIYEV UA", s.merchant)
        assertEquals("*7343", s.account)
    }

    @Test fun pumbBalanceIsKeptApartFromTheAmount() {
        val s = BankNotificationParser.parse(pumb, "Купівля", "329.00UAH\nGOOGLE *Brawl Stars\n03-12-2026 13:43\nКартка: *7343\nДоступно: 460.13UAH")!!
        assertEquals(329.0, s.amount, 0.001)
        assertEquals(460.13, s.balance!!, 0.001)
    }

    @Test fun negativeAvailableIsANegativeBalance() {
        val s = BankNotificationParser.parse(pumb, "Надходження", "500.00UAH\nРахунок: *3924\nДоступно: -5135.82UAH")!!
        assertEquals(-5135.82, s.balance!!, 0.001)
    }

    @Test fun monoBalanceLineAndNoBalance() {
        assertEquals(12345.67, BankNotificationParser.parse(mono, "−245.50₴", "Сільпо\nБаланс 12 345.67₴")!!.balance!!, 0.001)
        assertNull(BankNotificationParser.parse(mono, "Покупка", "🛒 Сільпо 150.00₴")!!.balance)
    }

    @Test fun creditLimitIsNotABalance() {
        assertNull(BankNotificationParser.parse(pumb, "Купівля", "100.00UAH\nКредитний ліміт: 20000.00UAH")!!.balance)
    }

    @Test fun balanceInAnotherCurrencyIsDropped() {
        assertNull(BankNotificationParser.parse(mono, "Покупка", "Amazon 10.00$\nБаланс 1 000.00₴")!!.balance)
    }

    @Test fun realPumbIncomeWithNegativeAvailable() {
        val s = BankNotificationParser.parse(pumb, "Надходження", "500.00UAH\n06-10-2026 22:11\nРахунок: *3924\nДоступно: -5135.82UAH")!!
        assertTrue(s.isIncome)
        assertEquals(500.0, s.amount, 0.001)
        assertNull(s.merchant)
    }

    @Test fun monoPurchaseWithCashbackLineIsExpense() {
        val s = BankNotificationParser.parse(mono, "Покупка", "🛒 Сільпо 150.00₴\nКешбек: 1.50₴")!!
        assertFalse(s.isIncome)
        assertEquals(150.0, s.amount, 0.001)
    }

    @Test fun monoCashbackPushIsIncome() {
        val s = BankNotificationParser.parse(mono, "Кешбек", "Кешбек 25.40₴ зараховано")!!
        assertTrue(s.isIncome)
        assertEquals(25.4, s.amount, 0.001)
    }

    @Test fun monoTransferFromPerson() {
        val s = BankNotificationParser.parse(mono, "+500.00₴", "Від: Іван І.\nБаланс 1 200.00₴")!!
        assertTrue(s.isIncome)
        assertEquals("Іван І", s.merchant)
    }

    @Test fun monoForeignCurrencyKeepsOriginal() {
        val s = BankNotificationParser.parse(mono, "−10.00$ (−412.30₴)", "Steam")!!
        assertFalse(s.isIncome)
        assertEquals("USD", s.currency)
        assertEquals(10.0, s.amount, 0.001)
    }

    @Test fun creditLimitIsNotTheAmount() {
        val s = BankNotificationParser.parse(mono, "Оплата", "Кредитний ліміт: 5 000₴\nАТБ 89.90₴")!!
        assertEquals(89.9, s.amount, 0.001)
    }

    @Test fun monoIncomingTransferLiveSample() {
        val s = BankNotificationParser.parse(mono, "👉💳 1.00₴", "Від: Afonchenko Vitalii\nБаланс 2.00₴ 🐇")!!
        assertTrue(s.isIncome)
        assertEquals(1.0, s.amount, 0.001)
        assertEquals("UAH", s.currency)
    }

    private val gpay = BankNotificationParser.GPAY_PACKAGE

    @Test fun googlePayPurchaseIsAnExpenseWithTheCard() {
        val s = BankNotificationParser.parse(gpay, "KOLO", "260,50 грн з картки Mastercard •••• 5536")!!
        assertFalse(s.isIncome)
        assertEquals(260.50, s.amount, 0.001)
        assertEquals("KOLO", s.merchant)
        assertEquals("*5536", s.account)
        val en = BankNotificationParser.parse(gpay, "MAHAZYN 257", "UAH 474.67 · Visa ••1234")!!
        assertEquals(474.67, en.amount, 0.001)
        assertEquals("MAHAZYN 257", en.merchant)
    }

    @Test fun googleWalletAppPurchaseIsRead() {
        // Exact text from the owner's A51 (2026-12-11): NBSP thousands and before «грн», en dash, bullets.
        val wallet = BankNotificationParser.WALLET_PACKAGE
        assertTrue(BankNotificationParser.isPaymentNotification(wallet, "tapandpay.transactions.low"))
        assertFalse(BankNotificationParser.isPaymentNotification(wallet, "tapandpay.promotions"))
        val s = BankNotificationParser.parse(wallet, "MAHAZYN 257", "1\u00a0023,37\u00a0грн \u2013 PUMB Visa \u2022\u20227343")!!
        assertFalse(s.isIncome)
        assertEquals(1023.37, s.amount, 0.001)
        assertEquals("UAH", s.currency)
        assertEquals("MAHAZYN 257", s.merchant)
        assertEquals("*7343", s.account)
    }

    @Test fun onlyGooglePayPaymentChannelsAreRead() {
        assertTrue(BankNotificationParser.isPaymentNotification(gpay, "gms.pay_default"))
        assertFalse(BankNotificationParser.isPaymentNotification(gpay, "gms.something_else"))
        assertFalse(BankNotificationParser.isPaymentNotification(gpay, null))
        assertTrue(BankNotificationParser.isPaymentNotification(pumb, null))
        assertFalse(BankNotificationParser.isPaymentNotification("com.whatsapp", "gms.pay_default"))
    }

    @Test fun declinedPaymentIsNotSuggested() {
        assertNull(BankNotificationParser.parse(gpay, "KOLO", "Оплату 260,50 грн відхилено"))
        assertNull(BankNotificationParser.parse(pumb, "Покупка 120 грн не пройшла", "Недостатньо коштів"))
    }
}
