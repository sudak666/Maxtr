package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ExpectedIncomeTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun plan(id: String, amount: Double, next: String, name: String = "", category: String = "Зарплата", frequency: String = "monthly", currency: String = "UAH") =
        ExpectedIncome.Plan(id, amount, currency, category, name, frequency, d(next), d(next).dayOfMonth)
    private fun income(id: String, amount: Double, date: String, category: String = "Зарплата", comment: String? = null, currency: String = "UAH") =
        ExpectedIncome.Entry(id, "INCOME", amount, currency, d(date), category, comment)

    @Test fun onlyWeeklyAndMonthlyIncomeIsExpected() {
        assertTrue(ExpectedIncome.isExpected("INCOME", "monthly"))
        assertTrue(ExpectedIncome.isExpected("INCOME", "weekly"))
        assertFalse(ExpectedIncome.isExpected("INCOME", "daily"))
        assertFalse(ExpectedIncome.isExpected("EXPENSE", "monthly"))
    }

    @Test fun paidTwoWeeksEarlyCoversTheNextOccurrence() {
        // The owner's case: 15 000 due on 1 January, paid on 16 December.
        val s = ExpectedIncome.statuses(listOf(plan("osbb", 15_000.0, "2027-01-01")), listOf(income("t1", 15_000.0, "2026-12-16")), d("2026-12-17")).getValue("osbb")
        assertEquals(d("2027-02-01"), s.date)
        assertFalse(s.late)
        assertEquals(d("2027-01-01"), s.keep)
        assertEquals(listOf(d("2027-01-01") to d("2026-12-16")), s.received)
    }

    @Test fun paidLateWithinTheWindowCoversIt() {
        val s = ExpectedIncome.statuses(listOf(plan("pay", 30_000.0, "2026-12-09")), listOf(income("t1", 31_000.0, "2026-12-12")), d("2026-12-12")).getValue("pay")
        assertEquals(d("2027-01-09"), s.date)
    }

    @Test fun notPaidYetIsLateAndStillAwaited() {
        val s = ExpectedIncome.statuses(listOf(plan("pay", 30_000.0, "2026-12-09")), emptyList(), d("2026-12-12")).getValue("pay")
        assertEquals(d("2026-12-09"), s.date)
        assertTrue(s.late)
        assertEquals(d("2026-12-09"), s.keep)
    }

    @Test fun aClosedWindowWithoutMoneyIsDropped() {
        // 9 + 9 = the 18th is the last day it is awaited.
        val s = ExpectedIncome.statuses(listOf(plan("pay", 30_000.0, "2026-12-09")), emptyList(), d("2026-12-19")).getValue("pay")
        assertEquals(d("2027-01-09"), s.date)
        assertFalse(s.late)
        assertEquals(d("2027-01-09"), s.keep)
    }

    @Test fun twoSalariesOfOneCategoryKeepTheirOwnPayments() {
        val plans = listOf(plan("big", 30_000.0, "2027-01-10"), plan("osbb", 15_000.0, "2027-01-01"))
        val out = ExpectedIncome.statuses(plans, listOf(income("t1", 15_000.0, "2026-12-16")), d("2026-12-17"))
        assertEquals(d("2027-01-10"), out.getValue("big").date)
        assertEquals(d("2027-02-01"), out.getValue("osbb").date)
    }

    @Test fun twoEqualPaymentsAMonthDoNotShareOne() {
        // An advance on the 15th and the rest on the 30th, the same amount.
        val plans = listOf(plan("rest", 10_000.0, "2026-12-30"), plan("advance", 10_000.0, "2026-12-15"))
        val out = ExpectedIncome.statuses(plans, listOf(income("t1", 10_000.0, "2026-12-15")), d("2026-12-20"))
        assertEquals(d("2027-01-15"), out.getValue("advance").date)
        assertEquals(d("2026-12-30"), out.getValue("rest").date)
    }

    // Audit 2026-12-22, MON-1: from the 25th the advance's stored date is already
    // next month, and its payment used to pass for the one due on the 30th.
    @Test fun aSettledAdvanceDoesNotPassForTheNextPayment() {
        val plans = listOf(plan("rest", 10_000.0, "2026-12-30"), plan("advance", 10_000.0, "2027-01-15"))
        val paid = listOf(income("t1", 10_000.0, "2026-12-15"))
        for (day in listOf("2026-12-25", "2026-12-29", "2027-01-02")) {
            val out = ExpectedIncome.statuses(plans, paid, d(day))
            assertEquals(day, d("2026-12-30"), out.getValue("rest").date)
            assertEquals(day, d("2027-01-15"), out.getValue("advance").date)
            // The settled advance is not reported as a payment from the stored date on.
            assertTrue(day, out.getValue("advance").received.isEmpty())
        }
        val both = ExpectedIncome.statuses(plans, paid + income("t2", 10_000.0, "2026-12-29"), d("2026-12-29"))
        assertEquals(d("2027-01-30"), both.getValue("rest").date)
    }

    @Test fun aSettledWeeklyPaymentDoesNotCoverAMonthlyOne() {
        val plans = listOf(plan("month", 5_000.0, "2026-12-30"), plan("week", 5_000.0, "2026-12-25", frequency = "weekly"))
        val paid = listOf(income("w1", 5_000.0, "2026-12-11"), income("w2", 5_000.0, "2026-12-18"))
        assertEquals(d("2026-12-30"), ExpectedIncome.statuses(plans, paid, d("2026-12-22")).getValue("month").date)
    }

    @Test fun anotherCategoryCountsOnlyWhenTheAmountIsClose() {
        val p = listOf(plan("pay", 30_000.0, "2026-12-10"))
        val sale = ExpectedIncome.statuses(p, listOf(income("t1", 26_000.0, "2026-12-10", category = "Продаж")), d("2026-12-11")).getValue("pay")
        assertEquals(d("2026-12-10"), sale.date)
        val bank = ExpectedIncome.statuses(p, listOf(income("t1", 30_500.0, "2026-12-10", category = "Інше")), d("2026-12-11")).getValue("pay")
        assertEquals(d("2027-01-10"), bank.date)
    }

    @Test fun aWordOfTheNameRelatesAnotherCategory() {
        val p = listOf(plan("osbb", 15_000.0, "2027-01-01", name = "З/п Осбб"))
        val s = ExpectedIncome.statuses(p, listOf(income("t1", 13_000.0, "2026-12-20", category = "Підробіток", comment = "осбб грудень")), d("2026-12-21")).getValue("osbb")
        assertEquals(d("2027-02-01"), s.date)
    }

    @Test fun anotherRecurringOccurrenceOrCurrencyDoesNotCover() {
        val p = listOf(plan("pay", 30_000.0, "2026-12-10"))
        val entries = listOf(
            income("rec_other_2026-12-10", 30_000.0, "2026-12-10"),
            income("t1", 30_000.0, "2026-12-10", currency = "USD"),
        )
        assertEquals(d("2026-12-10"), ExpectedIncome.statuses(p, entries, d("2026-12-11")).getValue("pay").date)
        val own = listOf(income("rec_pay_2026-12-10", 30_000.0, "2026-12-10"))
        assertEquals(d("2027-01-10"), ExpectedIncome.statuses(p, own, d("2026-12-11")).getValue("pay").date)
    }

    @Test fun weeklyWindowIsThreeDays() {
        val p = listOf(plan("week", 5_000.0, "2026-12-18", frequency = "weekly"))
        val early = ExpectedIncome.statuses(p, listOf(income("t1", 5_000.0, "2026-12-15")), d("2026-12-15")).getValue("week")
        assertEquals(d("2026-12-25"), early.date)
        val tooEarly = ExpectedIncome.statuses(p, listOf(income("t1", 5_000.0, "2026-12-14")), d("2026-12-15")).getValue("week")
        assertEquals(d("2026-12-18"), tooEarly.date)
    }

    @Test fun anOldStoredDateCatchesUp() {
        // Not opened since summer: every closed window is passed, the payment of each month covers its own.
        val entries = listOf(income("a", 30_000.0, "2026-10-10"), income("b", 30_000.0, "2026-11-11"))
        val s = ExpectedIncome.statuses(listOf(plan("pay", 30_000.0, "2026-07-10")), entries, d("2026-12-01")).getValue("pay")
        assertEquals(d("2026-12-10"), s.date)
        assertEquals(listOf(d("2026-10-10") to d("2026-10-10"), d("2026-11-10") to d("2026-11-11")), s.received)
    }
}
