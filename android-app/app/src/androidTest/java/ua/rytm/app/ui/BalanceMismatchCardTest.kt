package ua.rytm.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ua.rytm.app.R
import ua.rytm.app.bank.BalanceMismatch
import ua.rytm.app.ui.screens.finance.BalanceMismatchCard
import ua.rytm.app.ui.screens.finance.Transaction
import ua.rytm.app.ui.screens.finance.TxType

class BalanceMismatchCardTest {
    @get:Rule val compose = createComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val push = Transaction(id = "t", type = TxType.EXPENSE, amount = 329.0, date = "2026-12-03", walletId = "pumb", category = "Інше")

    private fun show(m: BalanceMismatch, log: MutableList<String>) = compose.setContent {
        BalanceMismatchCard(
            listOf(m), walletName = { "ПУМБ" }, walletCurrency = { "UAH" },
            onFix = { log += "fix" }, onAddDifference = { _, comment -> log += "add:$comment" }, onDismiss = { log += "later" },
        )
    }

    @Test fun smallGapOffersTheRealAmount() {
        val log = mutableListOf<String>()
        show(BalanceMismatch("pumb", 460.13, 465.01, push, fixedAmount = 333.88, at = 0), log)
        compose.onNodeWithText(ctx.getString(R.string.bank_mismatch_title)).assertExists()
        // formatMoney follows the device locale (CI runs in English: 333.88).
        compose.onNodeWithText(ua.rytm.app.ui.screens.finance.formatMoney(333.88), substring = true).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.bank_mismatch_fix)).performClick()
        compose.onNodeWithText(ctx.getString(R.string.bank_mismatch_later)).performClick()
        assertEquals(listOf("fix", "later"), log)
    }

    @Test fun bigGapAddsTheDifference() {
        val log = mutableListOf<String>()
        show(BalanceMismatch("pumb", 264.01, 464.01, push, fixedAmount = null, at = 0), log)
        compose.onNodeWithText(ctx.getString(R.string.bank_mismatch_add)).performClick()
        assertEquals(listOf("add:" + ctx.getString(R.string.bank_mismatch_comment)), log)
    }
}
