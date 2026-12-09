package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import ua.rytm.app.ui.screens.finance.YearSummary
import java.time.LocalDate
import java.time.YearMonth

class YearSummaryTest {
    private var n = 0
    private fun tx(date: String, amount: Double, type: TxType = TxType.EXPENSE, category: String = "Продукти", comment: String? = null) =
        Transaction(id = "t${n++}", type = type, amount = amount, date = date, walletId = "w", category = category, comment = comment)

    private fun compute(txs: List<Transaction>, year: Int, today: LocalDate) = YearSummary.compute(txs, year, today) { it.amount }

    @Test fun finishedYearTotalsMonthsAndPlaces() {
        val txs = listOf(
            tx("2025-01-10", 30000.0, TxType.INCOME, "Зарплата"),
            tx("2025-01-12", 500.0, comment = "Коло"),
            tx("2025-03-02", 400.0, comment = "коло "),
            tx("2025-03-20", 300.0, comment = "Коло"),
            tx("2025-03-21", 9000.0, category = "Техніка", comment = "Ноутбук"),
            tx("2025-07-01", 1000.0, comment = "АТБ"),
            tx("2024-05-01", 5000.0),
            tx("2025-02-01", 700.0, TxType.TRANSFER, "Переказ"),
        )
        val s = compute(txs, 2025, LocalDate.of(2026, 1, 5))
        assertFalse(s.partial)
        assertEquals(30000.0, s.income, 0.001)
        assertEquals(11200.0, s.expense, 0.001)
        assertEquals(5000.0, s.previousExpense, 0.001)
        assertEquals(YearMonth.of(2025, 3), s.priciestMonth!!.month)
        assertEquals(YearMonth.of(2025, 1), s.cheapestMonth!!.month)
        assertEquals("Коло", s.favouritePlace!!.name)
        assertEquals(3, s.favouritePlace!!.count)
        assertEquals(1200.0, s.favouritePlace!!.amount, 0.001)
        assertEquals("Ноутбук", s.biggestExpense!!.comment)
        assertEquals(63, s.savedPercent)
        assertEquals("Техніка", s.categories.first().category)
        assertEquals(365, s.days) // counted from 1 Jan: the 2024 entry is earlier
        assertEquals(360, s.noSpendDays)
        assertEquals(6, s.transactionCount) // the 2024 one and the transfer are left out
    }

    @Test fun runningYearIsComparedWithTheSameDays() {
        val txs = listOf(
            tx("2026-03-01", 1000.0),
            tx("2025-03-01", 800.0),
            tx("2025-12-20", 5000.0), // after 9 Dec a year ago: not compared yet
        )
        val s = compute(txs, 2026, LocalDate.of(2026, 12, 9))
        assertTrue(s.partial)
        assertEquals(800.0, s.previousExpense, 0.001)
        assertEquals(25, s.expenseChangePercent)
        assertEquals(343, s.days)
        // December is still running: never «the thriftiest month».
        val run = compute(listOf(tx("2026-07-01", 900.0), tx("2026-08-01", 800.0), tx("2026-12-02", 10.0)), 2026, LocalDate.of(2026, 12, 9))
        assertEquals(YearMonth.of(2026, 8), run.cheapestMonth!!.month)
        // Days start at the first entry ever (1 July): 162 days to 9 Dec, 3 with spending.
        assertEquals(162, run.days)
        assertEquals(159, run.noSpendDays)
    }

    @Test fun aPlaceNeedsThreeVisitsAndOneMonthHasNoCheapest() {
        val s = compute(listOf(tx("2025-04-01", 10.0, comment = "Кава"), tx("2025-04-02", 10.0, comment = "Кава")), 2025, LocalDate.of(2026, 1, 1))
        assertNull(s.favouritePlace)
        assertNull(s.cheapestMonth)
        assertNull(s.savedPercent)
    }
}
