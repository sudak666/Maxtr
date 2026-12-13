package ua.rytm.app.ui

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ua.rytm.app.ui.components.RytmSnackbar
import ua.rytm.app.ui.components.UndoSecondsKey
import ua.rytm.app.ui.components.showUndo
import ua.rytm.app.ui.theme.RytmTheme

class UndoSnackbarTest {
    @get:Rule val compose = createComposeRule()

    private fun show(onResult: (Boolean) -> Unit) {
        val host = SnackbarHostState()
        compose.setContent {
            RytmTheme {
                SnackbarHost(host) { RytmSnackbar(it) }
                LaunchedEffect(Unit) { onResult(host.showUndo("Payment deleted", "Undo")) }
            }
        }
    }

    // The countdown asks for a frame every frame, so with the clock left on
    // auto-advance the rule idles straight through all five seconds and the
    // bar is gone before the first lookup: drive the clock by hand.
    @Test fun undoTapReturnsTrue() {
        var result: Boolean? = null
        compose.mainClock.autoAdvance = false
        show { result = it }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Payment deleted").assertExists()
        compose.onNodeWithText("Undo").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle { assertEquals(true, result) }
    }

    @Test fun countsDownFromFiveAndClosesByItself() {
        var result: Boolean? = null
        compose.mainClock.autoAdvance = false
        show { result = it }
        compose.mainClock.advanceTimeBy(100)
        compose.onNode(SemanticsMatcher.expectValue(UndoSecondsKey, 5), useUnmergedTree = true).assertExists()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNode(SemanticsMatcher.expectValue(UndoSecondsKey, 3), useUnmergedTree = true).assertExists()
        compose.mainClock.advanceTimeBy(4_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Payment deleted").assertDoesNotExist()
        assertEquals(false, result)
    }
}
