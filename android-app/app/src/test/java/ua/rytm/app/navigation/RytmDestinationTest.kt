package ua.rytm.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RytmDestinationTest {
    // Rytm 3.0 step 7: «Ні» to «Ти працюєш змінами?» leaves three tabs, in the same order.
    @Test fun shiftsTabOnlyForShiftWorkers() {
        assertEquals(
            listOf(RytmDestination.Finance, RytmDestination.Analytics, RytmDestination.Shifts, RytmDestination.Debt),
            RytmDestination.bar(showShifts = true),
        )
        assertEquals(
            listOf(RytmDestination.Finance, RytmDestination.Analytics, RytmDestination.Debt),
            RytmDestination.bar(showShifts = false),
        )
    }

    @Test fun settingsAndDetailsHideTheBar() {
        assertTrue(hidesTabBar(RytmDestination.Settings.route))
        assertTrue(hidesTabBar(FinanceRoutes.CAPITAL))
        assertFalse(hidesTabBar(RytmDestination.Shifts.route))
    }
}
