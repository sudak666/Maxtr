package ua.rytm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ua.rytm.app.ui.screens.finance.MonthPlan

class MonthPlanTest {
    @Test fun categoryLimitsOnlyClosestToRunningOutFirst() {
        val budgets = mapOf("Їжа" to 1000.0, "Таксі" to 200.0, "Їжа › Кава" to 100.0, "Кіно" to 0.0, "Дім" to 500.0)
        val spent = mapOf("Їжа" to 500.0, "Таксі" to 190.0, "Їжа › Кава" to 99.0, "Кіно" to 50.0)
        val lines = MonthPlan.lines(budgets, spent)
        assertEquals(listOf("Таксі", "Їжа", "Дім"), lines.map { it.category })
        assertEquals(0.0, lines.last().spent, 0.0)
    }
}
