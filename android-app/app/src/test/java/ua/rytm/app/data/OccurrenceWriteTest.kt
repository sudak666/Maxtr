package ua.rytm.app.data

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Transaction
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ua.rytm.app.data.local.TransactionEntity

/** createMissingOccurrences() must never write over what another device did (audit 2026-12-22, SYN-3). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OccurrenceWriteTest {
    private val firestore = mockk<FirebaseFirestore>()
    private val transaction = mockk<Transaction>()
    private val finance = mockk<DocumentReference>()
    private val written = mutableListOf<Any>()
    private val sync = TransactionsSyncRepository(mockk(), firestore)

    private val planned = TransactionEntity(
        id = recurringOccurrenceId("r1", "2026-12-20"), type = "EXPENSE", amount = 100.0, currency = "UAH", date = "2026-12-20", walletId = "w",
        targetWalletId = null, targetAmount = null, targetCurrency = null, category = "c", subcategory = null, comment = null, tags = "", createdAt = 0L,
    )

    private fun cloud(existing: Map<String, Any?>?, nextDate: String) {
        val doc = mockk<DocumentReference>()
        val col = mockk<CollectionReference>()
        every { firestore.collection("users").document("u").collection("max_tracker").document("finance") } returns finance
        every { finance.collection("transactions") } returns col
        every { col.parent } returns finance
        every { col.document(planned.id) } returns doc
        val financeSnap = mockk<DocumentSnapshot>()
        every { financeSnap.get("recurring") } returns listOf(mapOf("id" to "r1", "nextDate" to nextDate))
        val docSnap = mockk<DocumentSnapshot>()
        every { docSnap.exists() } returns (existing != null)
        every { docSnap.data } returns existing
        every { docSnap.reference } returns doc
        every { transaction.get(finance) } returns financeSnap
        every { transaction.get(doc) } returns docSnap
        every { transaction.set(doc, any()) } answers { written += secondArg<Any>(); transaction }
        every { firestore.runTransaction(any<Transaction.Function<List<TransactionEntity>>>()) } answers {
            Tasks.forResult(firstArg<Transaction.Function<List<TransactionEntity>>>().apply(transaction))
        }
    }

    @Test fun aMissingOccurrenceIsCreated() = runTest {
        cloud(existing = null, nextDate = "2026-12-20")
        assertEquals(listOf(planned), sync.createMissingOccurrences("u", DEFAULT_PROFILE_ID, listOf(planned)))
        assertEquals(1, written.size)
    }

    @Test fun anEditedOneWinsOverThePlan() = runTest {
        cloud(existing = planned.copy(amount = 77.0).toRemoteMap(), nextDate = "2026-12-20")
        assertEquals(77.0, sync.createMissingOccurrences("u", DEFAULT_PROFILE_ID, listOf(planned))!!.single().amount, 0.001)
        assertTrue(written.isEmpty())
    }

    @Test fun oneDeletedElsewhereIsNotBroughtBack() = runTest {
        cloud(existing = null, nextDate = "2027-01-20")
        assertEquals(emptyList<TransactionEntity>(), sync.createMissingOccurrences("u", DEFAULT_PROFILE_ID, listOf(planned)))
        assertTrue(written.isEmpty())
    }

    @Test fun aRefusedOrUnreachableServerConfirmsNothing() = runTest {
        cloud(existing = null, nextDate = "2026-12-20")
        every { firestore.runTransaction(any<Transaction.Function<List<TransactionEntity>>>()) } returns Tasks.forException(IllegalStateException("offline"))
        assertNull(sync.createMissingOccurrences("u", DEFAULT_PROFILE_ID, listOf(planned)))
    }
}
