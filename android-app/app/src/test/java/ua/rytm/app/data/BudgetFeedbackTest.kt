package ua.rytm.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType
import ua.rytm.app.ui.screens.finance.brokenLimit
import ua.rytm.app.ui.screens.finance.budgetExceededFeedback

class BudgetFeedbackTest {
    @Test fun noBudgetProducesNoWarning() = assertNull(budgetExceededFeedback("Food", null, listOf(90.0), 20.0))
    @Test fun equalToLimitDoesNotWarn() = assertNull(budgetExceededFeedback("Food", 100.0, listOf(80.0), 20.0))
    @Test fun crossingLimitReturnsExactTotals() {
        val feedback = budgetExceededFeedback("Food", 100.0, listOf(50.0, 40.0), 20.0)!!
        assertEquals("Food", feedback.category)
        assertEquals(110.0, feedback.spent, 0.0)
        assertEquals(100.0, feedback.limit, 0.0)
    }

    private fun spent(id: String, amount: Double, category: String, sub: String? = null, wallet: String = "w") =
        Transaction(id = id, type = TxType.EXPENSE, amount = amount, date = "2026-12-20", walletId = wallet, category = category, subcategory = sub)

    private fun broken(saved: List<Transaction>, before: List<Transaction>, vararg limits: Pair<String, Double>) =
        brokenLimit(saved, before, mapOf(*limits), countsIn = { it.walletId != "hidden" }, inMonth = { it.startsWith("2026-12") }, toUah = { a, _ -> a })

    // Audit 2026-12-22, MON-2: the subcategory check never ran.
    @Test fun aSubcategoryLimitWarnsToo() {
        val before = listOf(spent("1", 90.0, "Їжа", "Кава"), spent("2", 500.0, "Їжа"))
        val hit = broken(listOf(spent("n", 20.0, "Їжа", "Кава")), before, "Їжа" to 1000.0, subBudgetKey("Їжа", "Кава") to 100.0)!!
        assertEquals("Їжа: Кава", hit.category)
        assertEquals(110.0, hit.spent, 0.001)
        // The whole category is the wider news when both are over.
        assertEquals("Їжа", broken(listOf(spent("n", 20.0, "Їжа", "Кава")), before, "Їжа" to 600.0, subBudgetKey("Їжа", "Кава") to 100.0)!!.category)
    }

    @Test fun everyPartOfASplitCounts() {
        val parts = listOf(spent("n", 10.0, "Дім"), spent("p", 120.0, "Їжа"))
        assertEquals(120.0, broken(parts, emptyList(), "Їжа" to 100.0)!!.spent, 0.001)
        // Two parts of one category are one sum.
        assertEquals(130.0, broken(listOf(spent("n", 60.0, "Їжа"), spent("p", 70.0, "Їжа")), emptyList(), "Їжа" to 100.0)!!.spent, 0.001)
    }

    @Test fun anEditCountsOnceAndOtherMonthsAndHiddenWalletsDoNot() {
        assertNull(broken(listOf(spent("1", 95.0, "Їжа")), listOf(spent("1", 90.0, "Їжа")), "Їжа" to 100.0))
        assertNull(broken(listOf(spent("1", 500.0, "Їжа").copy(date = "2026-11-30")), emptyList(), "Їжа" to 100.0))
        assertNull(broken(listOf(spent("1", 500.0, "Їжа", wallet = "hidden")), emptyList(), "Їжа" to 100.0))
    }

    // AUDIT_2026-10 P1-05: float sums exactly at the limit are not over it.
    @Test fun exactlyAtLimitIsNotOver() {
        assertNull(budgetExceededFeedback("Їжа", 86.3, listOf(16.1), 70.2))
        assertEquals(86.31, budgetExceededFeedback("Їжа", 86.3, listOf(16.1), 70.21)!!.spent, 0.0001)
    }
}
