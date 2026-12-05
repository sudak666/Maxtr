package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.ui.screens.debt.Debt
import ua.rytm.app.ui.screens.debt.DebtEntry
import ua.rytm.app.ui.screens.debt.DebtEntryKind
import ua.rytm.app.ui.screens.debt.DebtWalletCheck
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import java.time.LocalDate

class DebtWalletCheckTest {
    private val today = LocalDate.parse("2026-12-05")
    private fun e(id: Long, amount: String, date: String, kind: String = DebtEntryKind.PAYMENT) = DebtEntry(id = id, amount = amount, balance = 0.0, date = date, kind = kind)
    private fun debt(vararg entries: DebtEntry, direction: String = "owe") =
        Debt(id = 1, name = "Кредит", note = "", currency = "UAH", startAmount = 10_000.0, dueDate = "", entries = entries.toList(), direction = direction)
    private fun tx(amount: Double, date: String, type: TxType = TxType.EXPENSE, currency: String = "UAH", category: String = "Інше", comment: String? = null) =
        Transaction(id = "t$date$amount", type = type, amount = amount, currency = currency, date = date, walletId = "w", category = category, comment = comment)

    @Test fun paymentWithoutWalletOperationIsFlagged() {
        val d = debt(e(1, "1500", "01.12.2026"), e(2, "1500", "03.11.2026"))
        // November's payment was spent from a card two days later; December's form was closed unsaved.
        assertEquals(setOf(1L), DebtWalletCheck.unmatchedPayments(d, listOf(tx(1500.0, "2026-11-05"), tx(80.0, "2026-10-01")), today))
    }

    @Test fun eachOperationAnswersOnePayment() {
        val d = debt(e(1, "500", "01.12.2026"), e(2, "500", "02.12.2026"))
        assertEquals(1, DebtWalletCheck.unmatchedPayments(d, listOf(tx(500.0, "2026-12-01"), tx(10.0, "2026-10-01")), today).size)
    }

    @Test fun onlyPaymentsInRecentHistoryAndAfterFinanceStarted() {
        // Interest and a new amount move no money; a payment before the first operation was never in a wallet here.
        val d = debt(e(1, "200", "01.12.2026", DebtEntryKind.INTEREST), e(2, "+300", "02.12.2026", DebtEntryKind.ADJUST), e(3, "700", "01.11.2026"))
        assertEquals(emptySet<Long>(), DebtWalletCheck.unmatchedPayments(d, listOf(tx(50.0, "2026-11-20")), today))
        assertEquals(emptySet<Long>(), DebtWalletCheck.unmatchedPayments(debt(e(3, "700", "01.11.2026")), emptyList(), today))
    }

    @Test fun loanInAnotherCurrencyIsMatchedByNameOrRepaymentCategory() {
        // 160 $ left a hryvnia card as 6 640 ₴: the amounts never meet, the loan's name or category does.
        val d = debt(e(1, "160", "11.11.2026")).copy(currency = "USD", name = "Борг Роману")
        val early = tx(5.0, "2026-10-01")
        val cats = setOf("Повернення боргу", "Debt repayment")
        assertEquals(setOf(1L), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(6640.0, "2026-11-11")), today, cats))
        assertEquals(emptySet<Long>(), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(6640.0, "2026-11-12", comment = "Повернення боргу · Борг Роману")), today, cats))
        assertEquals(emptySet<Long>(), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(6640.0, "2026-11-10", category = "Повернення боргу")), today, cats))
        // The owner's own way: category «Борг», subcategory «Роман», no comment.
        assertEquals(emptySet<Long>(), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(6640.0, "2026-11-11", category = "Борг").copy(subcategory = "Роман")), today, cats))
        // Nothing of the loan in it: still flagged.
        assertEquals(setOf(1L), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(6640.0, "2026-11-11", category = "Продукти", comment = "Сільпо")), today, cats))
        // Outside the ±3 days it is another payment.
        assertEquals(setOf(1L), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(6640.0, "2026-11-20", comment = "Борг Роману")), today, cats))
    }

    @Test fun loanGivenIsMatchedByIncomeInItsCurrency() {
        val d = debt(e(1, "100", "01.12.2026"), direction = "owed")
        val early = tx(5.0, "2026-10-01")
        assertEquals(setOf(1L), DebtWalletCheck.unmatchedPayments(d.copy(currency = "USD"), listOf(early, tx(100.0, "2026-12-01", TxType.INCOME)), today))
        assertEquals(emptySet<Long>(), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(100.0, "2026-12-01", TxType.INCOME)), today))
        assertEquals(setOf(1L), DebtWalletCheck.unmatchedPayments(d, listOf(early, tx(100.0, "2026-12-01")), today))
    }
}
