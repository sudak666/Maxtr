package ua.rytm.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.rytm.app.ui.screens.finance.Passthrough

class PassthroughTest {
    @Test fun tenPercentOf600() = assertEquals(60.0 to 540.0, Passthrough.split(600.0, 10.0))

    @Test fun partsAlwaysAddUp() {
        val (mine, rest) = Passthrough.split(333.33, 7.5)
        assertEquals(25.0, mine, 0.0)
        assertEquals(333.33, mine + rest, 1e-9)
    }

    @Test fun zeroPercentIsAllOwed() = assertEquals(0.0 to 250.0, Passthrough.split(250.0, 0.0))

    @Test fun percentBounds() {
        assertEquals(12.5, Passthrough.parsePercent("12,5")!!, 0.0)
        assertNull(Passthrough.parsePercent("100"))
        assertNull(Passthrough.parsePercent("-1"))
        assertNull(Passthrough.parsePercent(""))
    }

    @Test fun lastFallsBackToDefault() {
        assertEquals("15" to "w1", Passthrough.parseLast("15|w1"))
        assertEquals(Passthrough.DEFAULT_PERCENT to "", Passthrough.parseLast(""))
    }
}
