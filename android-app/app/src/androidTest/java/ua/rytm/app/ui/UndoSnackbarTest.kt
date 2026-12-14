package ua.rytm.app.ui

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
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

    /** Answers every timeout question with [recommendedMs], like TalkBack or «Час на дію». */
    private class FakeA11y(private val recommendedMs: Long) : AccessibilityManager {
        override fun calculateRecommendedTimeoutMillis(originalTimeoutMillis: Long, containsIcons: Boolean, containsText: Boolean, containsControls: Boolean): Long =
            maxOf(originalTimeoutMillis, recommendedMs)
    }

    private fun show(a11y: AccessibilityManager? = null, onResult: (Boolean) -> Unit) {
        val host = SnackbarHostState()
        compose.setContent {
            CompositionLocalProvider(LocalAccessibilityManager provides (a11y ?: LocalAccessibilityManager.current)) {
                RytmTheme {
                    SnackbarHost(host) { RytmSnackbar(it) }
                    LaunchedEffect(Unit) { onResult(host.showUndo("Payment deleted", "Undo")) }
                }
            }
        }
    }

    private fun ringShows(seconds: Int) = SemanticsMatcher.expectValue(UndoSecondsKey, seconds)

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

    // «Час на дію» = 2 хв: the ring starts at 120 and the bar waits that long.
    @Test fun accessibilityTimeoutStretchesTheCountdown() {
        compose.mainClock.autoAdvance = false
        show(FakeA11y(120_000)) {}
        compose.mainClock.advanceTimeBy(100)
        compose.onNode(ringShows(120), useUnmergedTree = true).assertExists()
        compose.mainClock.advanceTimeBy(60_000)
        compose.onNode(ringShows(60), useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Payment deleted").assertExists()
    }

    // Android 8–9 with TalkBack recommends «forever»: no ring stuck at «1»,
    // the bar stays until «Undo».
    @Test fun foreverTimeoutShowsNoRingAndWaitsForUndo() {
        var result: Boolean? = null
        compose.mainClock.autoAdvance = false
        show(FakeA11y(Long.MAX_VALUE)) { result = it }
        compose.mainClock.advanceTimeBy(30_000)
        compose.onNodeWithText("Payment deleted").assertExists()
        compose.onNode(SemanticsMatcher.keyIsDefined(UndoSecondsKey), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Undo").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle { assertEquals(true, result) }
    }
}
