package ua.rytm.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.rytm.app.data.local.TransactionEntity

class OccurrenceSettledTest {
    private fun tx(date: String) = TransactionEntity(
        id = recurringOccurrenceId("r1", date), type = "EXPENSE", amount = 10.0, currency = "UAH", date = date, walletId = "w",
        targetWalletId = null, targetAmount = null, targetCurrency = null, category = "c", subcategory = null, comment = null, tags = "", createdAt = 0L,
    )
    private fun schedule(id: String, next: String) = listOf(mapOf("id" to id, "nextDate" to next))

    @Test fun theCloudPastTheDateMeansItWasDeletedThere() {
        assertTrue(occurrenceSettledRemotely(tx("2026-12-20"), schedule("r1", "2027-01-20")))
    }

    @Test fun stillDueOrUnknownToTheCloudIsCreated() {
        assertFalse(occurrenceSettledRemotely(tx("2026-12-20"), schedule("r1", "2026-12-20")))
        assertFalse(occurrenceSettledRemotely(tx("2026-12-20"), schedule("other", "2027-01-20")))
        assertFalse(occurrenceSettledRemotely(tx("2026-12-20"), null))
    }
}
