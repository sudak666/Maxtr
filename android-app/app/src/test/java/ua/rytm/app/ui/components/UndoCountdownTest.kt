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
}
