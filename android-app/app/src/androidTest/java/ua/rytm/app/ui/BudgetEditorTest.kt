package ua.rytm.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ua.rytm.app.ui.screens.finance.BudgetRow
import ua.rytm.app.ui.theme.RytmTheme

class BudgetEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun openingAndInvalidDraftDoNotSaveButExplicitClearDoes() {
        val expanded = mutableStateOf(false)
        val limit = mutableStateOf(5000.0)
        val saves = mutableListOf<Double>()
        compose.setContent {
            RytmTheme {
                BudgetRow(
                    category = "Продукти",
                    limit = limit.value,
                    iconOverride = null,
                    expanded = expanded.value,
                    onToggleEdit = { expanded.value = !expanded.value },
                    onLimitChange = { saves += it; limit.value = it },
                    subcategories = emptyList(),
                    subLimits = emptyMap(),
                    spent = 0.0,
                    onSubLimitChange = { _, _ -> },
                )
            }
        }

        compose.runOnIdle { expanded.value = true }
        val amount = compose.onNode(hasSetTextAction())
        fun afterDebounce() {
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(500)
        }

        afterDebounce()
        compose.runOnIdle { assertEquals(emptyList<Double>(), saves) }
        amount.performTextReplacement("12,")
        afterDebounce()
        compose.runOnIdle { assertEquals(emptyList<Double>(), saves) }
        amount.performTextReplacement("1234,56")
        afterDebounce()
        compose.runOnIdle { assertEquals(listOf(1234.56), saves) }
        amount.performTextReplacement("")
        afterDebounce()
        compose.runOnIdle { assertEquals(listOf(1234.56), saves) }
        amount.performImeAction()
        compose.runOnIdle { assertEquals(listOf(1234.56, 0.0), saves) }
    }
}
