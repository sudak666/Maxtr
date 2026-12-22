package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.ui.screens.finance.CashForecast
import ua.rytm.app.ui.screens.finance.Recurring
import ua.rytm.app.ui.screens.finance.SpendingHabit
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import java.time.LocalDate

class CashForecastTest {
    private val today = LocalDate.parse("2026-11-10")
    private val end = LocalDate.parse("2026-11-30")
    private val uah = { amount: Double, _: String -> amount }

    private fun rent(amount: Double, date: String, type: TxType = TxType.EXPENSE, active: Boolean = true) =
        Recurring("r", type, amount, "Оренда", "w", "monthly", date, active, "")

    private fun forecast(balance: Double, recurring: List<Recurring>, daily: Double?) =
        CashForecast.compute(balance, recurring, { "UAH" }, today, end, daily?.let { SpendingHabit(it, 60) }, uah)

    private fun spent(id: String, date: String, amount: Double) =
        Transaction(id = id, type = TxType.EXPENSE, amount = amount, date = date, walletId = "w", category = "c")

    @Test fun enoughMoneyHasNoShortfall() {
        val f = forecast(10_000.0, listOf(rent(3_000.0, "2026-11-18")), 100.0)
        assertNull(f.shortfallDate)
        assertEquals(0.0, f.shortfall, 0.01)
        assertEquals(5_000.0, f.endBalance, 0.01)
        assertEquals(1, f.events.size)
        assertEquals(6_200.0, f.events[0].balanceAfter, 0.01)
    }

    @Test fun firstNegativeDayAndDeepestGap() {
        val f = forecast(1_000.0, listOf(rent(3_000.0, "2026-11-18")), 100.0)
        assertEquals(LocalDate.parse("2026-11-18"), f.shortfallDate)
        assertEquals(4_000.0, f.shortfall, 0.01)
    }

    // A gap before income still counts, even though the month ends in plus.
    @Test fun gapBeforeIncomeIsReported() {
        val f = forecast(1_000.0, listOf(rent(3_000.0, "2026-11-12"), rent(9_000.0, "2026-11-20", TxType.INCOME)), null)
        assertEquals(LocalDate.parse("2026-11-12"), f.shortfallDate)
        assertEquals(2_000.0, f.shortfall, 0.01)
        assertEquals(7_000.0, f.endBalance, 0.01)
    }

    // Outside review 2026-11-27: «По днях» held only the salary while the
    // gap happened on two days not in the list.
    @Test fun keyDaysHoldTheGapTheDeepestDayAndTheWayBack() {
        val f = CashForecast.compute(
            409.90, listOf(rent(15_000.0, "2026-11-30", TxType.INCOME)), { "UAH" },
            LocalDate.parse("2026-11-27"), LocalDate.parse("2026-11-30"), SpendingHabit(796.31, 60), uah,
        )
        assertEquals(listOf("2026-11-28", "2026-11-29", "2026-11-30"), f.keyDays.map { it.date.toString() })
        assertEquals(-386.41, f.keyDays[0].balance, 0.01)
        assertEquals(-1_182.72, f.keyDays[1].balance, 0.01)
        assertEquals(LocalDate.parse("2026-11-30"), f.recoveredDate)
        assertEquals(13_020.97, f.endBalance, 0.01)
        assertEquals(4, f.path.size)
    }

    // A month-long horizon dips twice: before this salary and before the next.
    @Test fun everyZeroCrossingIsMarked() {
        val f = CashForecast.compute(
            409.90, listOf(rent(15_000.0, "2026-11-30", TxType.INCOME)), { "UAH" },
            LocalDate.parse("2026-11-27"), LocalDate.parse("2026-12-31"), SpendingHabit(796.31, 60), uah,
        )
        assertEquals(listOf(true, false, true, false), f.crossings.values.toList())
        assertEquals(LocalDate.parse("2026-11-28"), f.crossings.keys.first())
    }

    @Test fun noGapNoMarkedDays() {
        val f = forecast(10_000.0, emptyList(), 100.0)
        assertTrue(f.keyDays.isEmpty())
        assertNull(f.recoveredDate)
    }

    // On the 27th a month-end forecast covered three days.
    @Test fun horizonReachesNextMonthLate() {
        FinancialMonth.startDay = 1
        assertEquals(LocalDate.parse("2026-11-30"), CashForecast.horizonEnd(LocalDate.parse("2026-11-10")))
        assertEquals(LocalDate.parse("2026-11-30"), CashForecast.horizonEnd(LocalDate.parse("2026-11-16")))
        assertEquals(LocalDate.parse("2026-12-31"), CashForecast.horizonEnd(LocalDate.parse("2026-11-17")))
        assertEquals(LocalDate.parse("2026-12-31"), CashForecast.horizonEnd(LocalDate.parse("2026-11-27")))
    }

    @Test fun todayIsPlannedButNotChargedDailySpend() {
        val f = forecast(1_000.0, listOf(rent(100.0, "2026-11-10")), 50.0)
        assertEquals(900.0, f.events[0].balanceAfter, 0.01)
    }

    // Outside review 2026-12-06: «Пульс» splits the balance over today too, so
    // the forecast charges what is still to come today, not nothing.
    @Test fun todayRestIsTheDayLeftCappedByWhatWasSpent() {
        assertEquals(318.6, CashForecast.todayRest(637.19, 0.0, 0.5), 0.01)
        assertEquals(37.19, CashForecast.todayRest(637.19, 600.0, 0.9), 0.01)
        assertEquals(0.0, CashForecast.todayRest(637.19, 2_000.0, 1.0), 0.01)
        assertEquals(31.86, CashForecast.todayRest(637.19, 0.0, 0.05), 0.01)
        assertEquals(1.0, CashForecast.dayLeft(java.time.LocalTime.MIDNIGHT), 0.0)
        assertEquals(0.5, CashForecast.dayLeft(java.time.LocalTime.NOON), 0.0)
    }

    @Test fun todayRestIsChargedAndTheSheetStillAddsUp() {
        val f = CashForecast.compute(1_000.0, emptyList(), { "UAH" }, today, end, SpendingHabit(100.0, 60), uah, todayRest = 40.0)
        assertEquals(960.0, f.path.first().balance, 0.01)
        assertEquals(20 * 100.0 + 40.0, f.unplannedSpend, 0.01)
        assertEquals(f.startBalance + f.plannedIn - f.plannedOut - f.unplannedSpend, f.endBalance, 0.001)
    }

    // What went out today counts against today's rest; a rent paid by hand does not.
    @Test fun forProfileChargesTheRestOfTodayOnly() {
        val wallet = ua.rytm.app.ui.screens.finance.Wallet(id = "w", name = "Картка", colorHex = 0xFF3AA7BF)
        val history = (1..20).map { spent("t$it", today.minusDays(it.toLong()).toString(), 100.0) } +
            spent("now", today.toString(), 30.0)
        val f = CashForecast.forProfile(listOf(wallet), history, emptyList(), today, end, uah, dayLeft = 0.5)
        assertEquals(50.0, f.todayRest, 0.01)
        val late = CashForecast.forProfile(listOf(wallet), history, emptyList(), today, end, uah, dayLeft = 0.1)
        assertEquals(10.0, late.todayRest, 0.01)
    }

    // An expected income (ExpectedIncome): one paid early is not counted again,
    // one past its date is still awaited, on its window's last day.
    @Test fun forProfileWaitsForExpectedIncomeOnce() {
        val wallet = ua.rytm.app.ui.screens.finance.Wallet(id = "w", name = "Картка", colorHex = 0xFF3AA7BF)
        val salary = Recurring("s", TxType.INCOME, 15_000.0, "Зарплата", "w", "monthly", "2026-11-20", true, "", 20)
        val none = CashForecast.forProfile(listOf(wallet), emptyList(), listOf(salary), today, end, uah)
        assertEquals(listOf(LocalDate.parse("2026-11-20")), none.events.map { it.date })

        val paid = Transaction(id = "p", type = TxType.INCOME, amount = 15_000.0, date = "2026-11-05", walletId = "w", category = "Зарплата")
        val early = CashForecast.forProfile(listOf(wallet), listOf(paid), listOf(salary), today, end, uah)
        assertTrue(early.events.isEmpty())
        assertEquals(15_000.0, early.startBalance, 0.01)

        val late = CashForecast.forProfile(listOf(wallet), emptyList(), listOf(salary.copy(nextDate = "2026-11-08", anchorDay = 8)), today, end, uah)
        val awaited = late.events.single()
        assertEquals(LocalDate.parse("2026-11-17"), awaited.date)
        assertTrue(awaited.late)
    }

    @Test fun skipsInactivePastAndBeyondEnd() {
        val f = forecast(1_000.0, listOf(rent(1.0, "2026-11-12", active = false), rent(1.0, "2026-12-01")), null)
        assertEquals(0, f.events.size)
    }

    @Test fun shortHistoryGivesNoDailySpend() {
        assertNull(CashForecast.dailySpend(emptyList(), today, uah))
        assertNull(CashForecast.dailySpend(listOf(spent("a", "2026-11-01", 100.0)), today, uah))
    }

    @Test fun capsTheBiggestDayAndSkipsRecurringOccurrences() {
        val history = (1..20).map { spent("t$it", today.minusDays(it.toLong()).toString(), 100.0) } +
            spent("laptop", today.minusDays(3).toString(), 50_000.0) +
            spent("rec_r_2026-11-05", "2026-11-05", 7_000.0)
        assertEquals(100.0, CashForecast.dailySpend(history, today, uah)!!, 0.01)
    }

    // Rent paid by hand last month is a planned payment, not a habit.
    @Test fun skipsExpensesThatRepeatAPlannedPayment() {
        // Only the biggest day is cut, so the other rent days would count without the rule.
        val history = (1..20).map { spent("t$it", today.minusDays(it.toLong()).toString(), 100.0) } +
            listOf(3L, 9L, 15L).map { Transaction(id = "m$it", type = TxType.EXPENSE, amount = 10_500.0, date = today.minusDays(it).toString(), walletId = "w", category = "Оренда") }
        assertEquals(100.0, CashForecast.dailySpend(history, today, uah, listOf(rent(11_000.0, "2026-11-20")))!!, 0.01)
    }

    @Test fun unplannedSpendCoversDaysAfterToday() {
        assertEquals(2_000.0, forecast(0.0, emptyList(), 100.0).unplannedSpend, 0.01)
    }

    @Test fun eventLabelIsCategoryWithoutTheRecurringMark() {
        assertEquals("Оренда", CashForecast.eventLabel(rent(1.0, "2026-11-20").copy(comment = "повторювана")))
        assertEquals("Оренда · квартира", CashForecast.eventLabel(rent(1.0, "2026-11-20").copy(comment = "квартира · повторювана")))
    }

    // The sheet shows these lines as a sum; it must add up exactly.
    @Test fun sheetSumAddsUp() {
        val salary = rent(30_000.0, "2026-11-19", TxType.INCOME)
        val f = forecast(982.68, listOf(rent(11_000.0, "2026-11-20"), salary), 1_073.45)
        assertEquals(30_000.0, f.plannedIn, 0.001)
        assertEquals(11_000.0, f.plannedOut, 0.001)
        assertEquals(20, f.unplannedDays)
        assertEquals(f.startBalance + f.plannedIn - f.plannedOut - f.unplannedSpend, f.endBalance, 0.001)
    }

    @Test fun habitNamesTopCategoriesOfKeptDays() {
        val history = (1..20).map { Transaction(id = "t$it", type = TxType.EXPENSE, amount = if (it % 2 == 0) 300.0 else 100.0, date = today.minusDays(it.toLong()).toString(), walletId = "w", category = if (it % 2 == 0) "Кафе" else "Продукти") } +
            Transaction(id = "tv", type = TxType.EXPENSE, amount = 20_000.0, date = today.minusDays(4).toString(), walletId = "w", category = "Техніка")
        val h = CashForecast.habit(history, today, uah)!!
        assertEquals(20, h.windowDays)
        assertEquals(20_300.0, h.cappedFrom, 0.01)
        assertEquals(300.0, h.cappedTo, 0.01)
        assertEquals("Кафе", h.topCategories.first().first)
        assertTrue(h.topCategories.none { it.first == "Техніка" })
        assertEquals(h.perDay, kotlin.math.round(h.perDay * 100) / 100, 0.0)
    }

    @Test fun quietDaysCountAsZero() {
        val history = listOf(spent("a", today.minusDays(20).toString(), 100.0), spent("b", today.minusDays(1).toString(), 100.0))
        // 20 days, two of them 100: the plain average.
        assertEquals(10.0, CashForecast.dailySpend(history, today, uah)!!, 0.01)
    }

    // Owner, 2026-12-18: the card kept counting ~900 a day after he cut back.
    @Test fun recentPaceIsTheLastWeek() {
        val history = (1..30).map { spent("t$it", today.minusDays(it.toLong()).toString(), if (it <= 7) 200.0 else 1_000.0) }
        val h = CashForecast.habit(history, today, uah)!!
        assertEquals(200.0, h.recentPerDay!!, 0.01)
        assertEquals(200.0, h.savingPace!!, 0.01)
    }

    @Test fun recentPaceNeedsTwoDaysWithSpending() {
        val history = (8..30).map { spent("t$it", today.minusDays(it.toLong()).toString(), 1_000.0) } + spent("q", today.minusDays(2).toString(), 300.0)
        val h = CashForecast.habit(history, today, uah)!!
        assertNull(h.recentPerDay)
        assertNull(h.savingPace)
    }

    // Backtest 2026-12-18: a week above the usual is the payday week, it says nothing ahead.
    @Test fun aWeekAboveTheUsualKeepsTheUsual() {
        val f = CashForecast.compute(10_000.0, emptyList(), { "UAH" }, today, end, SpendingHabit(1_000.0, 60, recentPerDay = 1_500.0), uah)
        assertNull(f.pace)
        assertEquals(20 * 1_000.0, f.unplannedSpend, 0.01)
    }

    @Test fun savingPaceHoldsUntilPaydayThenTheUsualIsBack() {
        val salary = rent(5_000.0, "2026-11-15", TxType.INCOME)
        val f = CashForecast.compute(10_000.0, listOf(salary), { "UAH" }, today, end, SpendingHabit(1_000.0, 60, recentPerDay = 200.0), uah)
        assertEquals(200.0, f.pace!!, 0.0)
        assertEquals(LocalDate.parse("2026-11-15"), f.paceUntil)
        assertEquals(4, f.paceDays)
        assertEquals(200.0, f.spendOn(LocalDate.parse("2026-11-14")), 0.0)
        assertEquals(1_000.0, f.spendOn(LocalDate.parse("2026-11-15")), 0.0)
        assertEquals(4 * 200.0 + 16 * 1_000.0, f.unplannedSpend, 0.01)
        assertEquals(f.startBalance + f.plannedIn - f.plannedOut - f.unplannedSpend, f.endBalance, 0.001)
        assertEquals(10_000.0 - 4 * 200.0, f.path.first { it.date == LocalDate.parse("2026-11-14") }.balance, 0.01)
    }

    @Test fun savingPaceWithoutPaydayRunsToTheEnd() {
        val f = CashForecast.compute(10_000.0, emptyList(), { "UAH" }, today, end, SpendingHabit(1_000.0, 60, recentPerDay = 300.0), uah)
        assertEquals(end.plusDays(1), f.paceUntil)
        assertEquals(20, f.paceDays)
        assertEquals(20 * 300.0, f.unplannedSpend, 0.01)
    }

    // Backtest 2026-12-07: the owner's priciest days were big grocery runs,
    // not one-offs; dropping them put the habit 43 % below real spending.
    @Test fun bigUsualDaysStayInTheAverage() {
        val history = (1..20).map { spent("t$it", today.minusDays(it.toLong()).toString(), if (it % 4 == 0) 2_000.0 else 100.0) }
        assertEquals((15 * 100.0 + 5 * 2_000.0) / 20, CashForecast.dailySpend(history, today, uah)!!, 0.01)
    }

    private fun loan(dueDate: String = "2026-11-10", paidOn: String = "11.10.2026", owed: Boolean = false, monthly: Boolean = true, left: Double = 53_704.0) =
        ua.rytm.app.ui.screens.debt.Debt(
            id = 1, name = "Борг Роману", note = "", currency = "USD", startAmount = 75_000.0, dueDate = dueDate,
            entries = listOf(ua.rytm.app.ui.screens.debt.DebtEntry(1, "160", left, paidOn)),
            direction = if (owed) "owed" else "owe", dueMonthly = monthly,
        )
    private val usd = { amount: Double, currency: String -> if (currency == "USD") amount * 42 else amount }

    // Owner, 2026-12-07: the 10th's payment to Roman was smeared over the
    // month as usual spending, so the forecast showed no dip on the 10th.
    @Test fun loanPaymentIsAPlannedDayAndLeavesTheHabit() {
        val wallet = ua.rytm.app.ui.screens.finance.Wallet(id = "w", name = "Картка", colorHex = 0xFF3AA7BF)
        val history = (1..30).map { spent("t$it", today.minusDays(it.toLong()).toString(), 100.0) } +
            Transaction(id = "p", type = TxType.EXPENSE, amount = 7_500.8, date = "2026-10-11", walletId = "w", category = "Борг")
        val f = CashForecast.forProfile(listOf(wallet), history, emptyList(), today, LocalDate.parse("2026-12-15"), usd, dayLeft = 1.0, debts = listOf(loan()))
        assertEquals(100.0, f.habit!!.perDay, 0.01)
        assertEquals(listOf("2026-11-10" to -6_720.0, "2026-12-10" to -6_720.0), f.events.map { it.date.toString() to it.amountUah })
        assertEquals("Борг Роману", f.events[0].label)
    }

    // Audit 2026-12-22, MON-7: the loan's payment and the recurring one for it were both taken off.
    @Test fun aLoanAlsoKeptAsARecurringPaymentIsPlannedOnce() {
        val wallet = ua.rytm.app.ui.screens.finance.Wallet(id = "w", name = "Картка", colorHex = 0xFF3AA7BF, openingBalance = 50_000.0)
        val until = LocalDate.parse("2026-12-05")
        val debt = loan(dueDate = "2026-11-20", paidOn = "20.10.2026")
        fun planned(r: Recurring) = CashForecast.forProfile(listOf(wallet), emptyList(), listOf(r), today, until, usd, debts = listOf(debt)).events.map { it.amountUah }
        val same = Recurring("r", TxType.EXPENSE, 6_800.0, "Борги", "w", "monthly", "2026-11-21", true, "", 21)
        assertEquals(listOf(-6_800.0), planned(same))
        // A paused one, another day or another sum is a different payment.
        assertEquals(listOf(-6_720.0), planned(same.copy(active = false)))
        assertEquals(2, planned(same.copy(nextDate = "2026-11-28", anchorDay = 28)).size)
        assertEquals(2, planned(same.copy(amount = 3_000.0)).size)
    }

    @Test fun loanPlansSkipWhatIsNotAMonthlyPaymentIOwe() {
        assertTrue(CashForecast.loanPlans(listOf(loan(owed = true), loan(monthly = false), loan(left = 0.0)), today, usd).isEmpty())
        assertEquals(30.0, CashForecast.loanPlans(listOf(loan(left = 30.0)), today, usd).single().amount / 42, 0.001)
        assertEquals("2026-11-10", CashForecast.loanPlans(listOf(loan()), LocalDate.parse("2026-11-01"), usd).single().nextDate)
    }

    // Paid early (the 8th for the 10th): this month is done, plan the next.
    @Test fun loanPaidEarlyMovesToNextMonth() {
        assertEquals("2026-12-10", CashForecast.loanPlans(listOf(loan(paidOn = "08.11.2026")), LocalDate.parse("2026-11-09"), usd).single().nextDate)
    }
}
