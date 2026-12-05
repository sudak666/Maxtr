package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.data.local.DebtEntryEntity
import ua.rytm.app.ui.screens.debt.Debt
import ua.rytm.app.ui.screens.debt.DebtEntry
import ua.rytm.app.ui.screens.debt.DebtEntryKind
import ua.rytm.app.ui.screens.debt.DebtInterest
import ua.rytm.app.ui.screens.debt.DebtPaceCalc
import ua.rytm.app.ui.screens.debt.autoDebtAmount
import ua.rytm.app.ui.screens.debt.autoDebtBalance
import ua.rytm.app.ui.screens.debt.formatSignedDebtNumber
import ua.rytm.app.ui.screens.debt.interestTotal
import ua.rytm.app.ui.screens.debt.paid
import ua.rytm.app.ui.screens.debt.parseSignedDebtAmount
import ua.rytm.app.ui.screens.debt.paymentCount
import ua.rytm.app.ui.screens.debt.rechainedEntries
import ua.rytm.app.ui.screens.debt.signedChange
import ua.rytm.app.ui.screens.debt.totalOwed

/** Rytm 3.0 step 6: payments, interest and a new amount as kinds of loan entry. */
class DebtEntryKindTest {
    private fun e(id: Long, amount: String, balance: Double, kind: String = DebtEntryKind.PAYMENT, date: String = "0$id.11.2026") =
        DebtEntry(id = id, amount = amount, balance = balance, date = date, kind = kind)

    private fun loan(vararg entries: DebtEntry) = Debt(1, "Банк", "", "UAH", 10_000.0, "", entries.toList(), rate = 12.0)

    // 10 000, paid 1 000, interest +90, paid 1 000, discount −500.
    private val mixed = loan(
        e(1, "1000", 9_000.0),
        e(2, "90", 9_090.0, DebtEntryKind.INTEREST),
        e(3, "1000", 8_090.0),
        e(4, "-500", 7_590.0, DebtEntryKind.ADJUST),
    )

    @Test fun onlyPaymentsCountAsPaid() {
        assertEquals(2_000.0, mixed.paid(), 0.001)
        assertEquals(90.0, mixed.interestTotal(), 0.001)
        assertEquals(9_590.0, mixed.totalOwed(), 0.001)
        assertEquals(2, mixed.paymentCount)
    }

    @Test fun loanWithOnlyPaymentsReadsAsBefore() {
        val plain = loan(e(1, "1000", 9_000.0), e(2, "500", 8_500.0))
        assertEquals(1_500.0, plain.paid(), 0.001)
        assertEquals(10_000.0, plain.totalOwed(), 0.001)
    }

    @Test fun signedChangeFollowsTheKind() {
        assertEquals(-1000.0, e(1, "1000", 0.0).signedChange()!!, 0.0)
        assertEquals(90.0, e(1, "90", 0.0, DebtEntryKind.INTEREST).signedChange()!!, 0.0)
        assertEquals(-500.0, e(1, "-500", 0.0, DebtEntryKind.ADJUST).signedChange()!!, 0.0)
        assertEquals(2000.0, e(1, "+2000", 0.0, DebtEntryKind.ADJUST).signedChange()!!, 0.0)
        assertNull(e(1, "за березень", 0.0).signedChange())
    }

    @Test fun signedAmountsParseAndFormat() {
        assertEquals(-1500.5, parseSignedDebtAmount("−1500,5")!!, 0.0)
        assertEquals(200.0, parseSignedDebtAmount("200")!!, 0.0)
        assertNull(parseSignedDebtAmount("--5"))
        assertEquals("+2000", formatSignedDebtNumber(2000.0))
        assertEquals("-1500.5", formatSignedDebtNumber(-1500.5))
    }

    @Test fun interestFillsTheBalanceUpwards() {
        assertEquals("10100", autoDebtBalance(10_000.0, "100", raises = true))
        assertEquals("100", autoDebtAmount(10_000.0, "10100", raises = true))
        assertEquals("", autoDebtAmount(10_000.0, "9900", raises = true))
        assertEquals("9900", autoDebtBalance(10_000.0, "100"))
    }

    // Recounting from a new loan amount keeps interest and adjustments in their direction.
    @Test fun rechainKeepsEachKindsDirection() {
        val start0 = mixed.entries
        val recounted = rechainedEntries(start0, 10_000.0, 12_000.0)!!
        assertEquals(listOf(11_000.0, 11_090.0, 10_090.0, 9_590.0), recounted.map { it.balance })
    }

    @Test fun interestIsNotAPaydown() {
        val pace = DebtPaceCalc.compute(10_000.0, mixed.entries)!!
        assertEquals(1000.0, pace.typicalPayment, 0.0)
        assertEquals(DebtInterest.perMonth(1000.0, null), DebtInterest.typicalMonthlyPayment(mixed.entries, null)!!, 0.0)
    }

    @Test fun kindSyncsOnlyWhenItIsNotAPayment() {
        val leaves = debtLeaves(
            listOf(ua.rytm.app.data.local.DebtEntity(1, "Банк", "", "UAH", 1000.0, "")),
            listOf(
                DebtEntryEntity(1, 1, "100", 900.0, "01.12.2026"),
                DebtEntryEntity(2, 1, "9", 909.0, "02.12.2026", DebtEntryKind.INTEREST),
            ),
        )
        assertEquals(setOf("id", "amount", "balance", "date"), (leaves[listOf("debts", "1", "entries", "1")] as Map<*, *>).keys)
        assertEquals(DebtEntryKind.INTEREST, (leaves[listOf("debts", "1", "entries", "2")] as Map<*, *>)["kind"])
        assertEquals(DebtEntryKind.PAYMENT, DebtEntryKind.of(null))
        assertEquals(DebtEntryKind.PAYMENT, DebtEntryKind.of("something new"))
    }
}
