package ua.rytm.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class UndoCountdownTest {
    @Test fun countsFiveDownToOneAndNeverShowsZero() {
        assertEquals(5, undoSecondsLeft(5_000))
        assertEquals(5, undoSecondsLeft(4_001))
        assertEquals(4, undoSecondsLeft(4_000))
        assertEquals(2, undoSecondsLeft(1_500))
        assertEquals(1, undoSecondsLeft(1))
        assertEquals(1, undoSecondsLeft(0))
    }

    @Test fun undoBarIsFiveSecondsAndHasNoCloseButton() {
        val visuals = UndoSnackbarVisuals("Deleted", "Undo")
        assertEquals(UNDO_SECONDS, visuals.seconds)
        assertEquals(5, UNDO_SECONDS)
        assertEquals(false, visuals.withDismissAction)
    }

    @Test fun hugeRemainingTimeDoesNotOverflow() {
        assertEquals(Int.MAX_VALUE, undoSecondsLeft(Long.MAX_VALUE))
        assertEquals(120, undoSecondsLeft(120_000))
    }

    @Test fun accessibilityTimeoutStretchesOrDropsTheTimer() {
        assertEquals(5_000L, undoTotalMs(5_000, null))
        assertEquals(5_000L, undoTotalMs(5_000, 5_000))
        // «Час на дію» = 2 хв.
        assertEquals(120_000L, undoTotalMs(5_000, 120_000))
        // Android 8–9 with TalkBack: «forever» → no countdown at all.
        assertEquals(null, undoTotalMs(5_000, Long.MAX_VALUE))
    }
}
