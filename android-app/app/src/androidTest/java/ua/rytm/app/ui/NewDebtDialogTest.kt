package ua.rytm.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ua.rytm.app.R
import ua.rytm.app.ui.screens.NewDebtDialog
import ua.rytm.app.ui.theme.RytmTheme

class NewDebtDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun canRecordLoanInChosenCurrencyWithOptionalDueDate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var created: Triple<String, Double, String>? = null
        compose.setContent {
            RytmTheme {
                NewDebtDialog(
                    onCreate = { _, _, amount, currency, date -> created = Triple(currency, amount, date) },
                    onDismiss = {},
                )
            }
        }
        val add = compose.onNodeWithText(context.getString(R.string.action_add))
        add.assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.debt_due_date)).assertIsDisplayed()
        compose.onNodeWithText("UAH").performClick()
        compose.onNodeWithText("USD").performClick()
        compose.onNode(hasSetTextAction() and hasText(context.getString(R.string.debt_total_owe)))
            .performTextReplacement("250,50")
        add.performClick()
        compose.runOnIdle { assertEquals(Triple("USD", 250.50, ""), created) }
    }
}
