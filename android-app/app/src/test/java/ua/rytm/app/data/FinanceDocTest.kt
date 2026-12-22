package ua.rytm.app.data

import com.google.firebase.firestore.FirebaseFirestoreException.Code
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings lists edited on two devices (audit 2026-12-22, SYN-6). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FinanceDocTest {
    private val cloud = FakeFinanceCloud()
    private val p = DEFAULT_PROFILE_ID
    private fun item(id: String, n: Int) = mapOf("id" to id, "n" to n)
    private fun ids(v: Any?) = (v as List<*>).map { (it as Map<*, *>)["id"] to (it["n"] as Number).toInt() }

    private fun FinanceDoc.edit(vararg items: Map<String, Any?>) = save("u", p, mapOf("wallets" to items.toList()))

    @Test fun anEditJoinsAnotherDevicesOne() {
        val doc = cloud.financeDoc()
        doc.synced("u", p, "wallets", listOf(item("a", 1), item("b", 1)))
        cloud.doc = mutableMapOf("wallets" to listOf(item("a", 1), item("b", 5)), "goals" to "kept")
        doc.edit(item("a", 2), item("b", 1))
        assertEquals(listOf("a" to 2, "b" to 5), ids(cloud.doc!!["wallets"]))
        assertEquals(setOf("wallets", "updatedAt"), cloud.written.single().keys)
    }

    @Test fun anUnsentEditShowsInWhatASyncReads_andIsSentLater() = runTest {
        val doc = cloud.financeDoc()
        cloud.doc = mutableMapOf("wallets" to listOf(item("a", 1), item("b", 1)))
        doc.synced("u", p, "wallets", cloud.doc!!["wallets"])
        cloud.failure = Code.UNAVAILABLE
        doc.edit(item("a", 2), item("b", 1))
        doc.edit(item("a", 2)) // b deleted
        cloud.doc!!["wallets"] = listOf(item("a", 1), item("b", 1), item("c", 1))
        assertEquals(listOf("a" to 2, "c" to 1), ids(doc.read("u", p)["wallets"]))
        assertTrue(cloud.written.isEmpty())

        cloud.failure = null
        doc.flushAll()
        assertEquals(listOf("a" to 2, "c" to 1), ids(cloud.doc!!["wallets"]))
        doc.flushAll()
        assertEquals(1, cloud.written.size)
    }

    @Test fun anUnsentEditSurvivesARestart() = runTest {
        val storage = MemoryOutboxStorage()
        cloud.doc = mutableMapOf("wallets" to listOf(item("a", 1), item("b", 1)))
        cloud.failure = Code.UNAVAILABLE
        cloud.financeDoc(storage).apply { synced("u", p, "wallets", cloud.doc!!["wallets"]); edit(item("a", 2), item("b", 1)) }

        val restarted = cloud.financeDoc(storage)
        // Room still holds what the first run left; a deletion made before the first sync must stay one.
        restarted.prime("u", p, mapOf("wallets" to listOf(item("a", 2), item("b", 1))))
        restarted.edit(item("a", 2))
        cloud.failure = null
        restarted.flushAll()
        assertEquals(listOf("a" to 2), ids(cloud.doc!!["wallets"]))
        assertTrue(storage.load().isEmpty())
    }

    @Test fun nothingChangedSendsNothing_aNewOrderDoes() {
        val doc = cloud.financeDoc()
        cloud.doc = mutableMapOf("wallets" to listOf(item("a", 1), item("b", 1)))
        doc.synced("u", p, "wallets", cloud.doc!!["wallets"])
        doc.edit(item("a", 1), item("b", 1))
        assertTrue(cloud.written.isEmpty())
        doc.edit(item("b", 1), item("a", 1))
        assertEquals(listOf("b" to 1, "a" to 1), ids(cloud.doc!!["wallets"]))
    }

    @Test fun aNewProfileIsCreated_aResetOneIsNotBroughtBack() {
        cloud.doc = null
        val doc = cloud.financeDoc()
        cloud.failure = Code.UNAVAILABLE
        doc.seed("u", p, mapOf("wallets" to listOf(item("a", 1))))
        assertTrue(doc.isNew("u", p))
        cloud.failure = null
        doc.flushAll()
        assertEquals(listOf("a" to 1), ids(cloud.doc!!["wallets"]))
        assertFalse(doc.isNew("u", p))

        cloud.doc = null // reset on another device
        doc.edit(item("a", 2))
        assertNull(cloud.doc)
    }

    @Test fun aRefusedEditIsDroppedAndReported() = runTest {
        var rejected = 0
        val doc = cloud.financeDoc(onRejected = { rejected++ })
        cloud.doc = mutableMapOf("wallets" to listOf(item("a", 1)))
        doc.synced("u", p, "wallets", cloud.doc!!["wallets"])
        cloud.failure = Code.PERMISSION_DENIED
        doc.edit(item("a", 2))
        assertEquals(1, rejected)
        assertEquals(listOf("a" to 1), ids(doc.read("u", p)["wallets"]))
    }

    // A viewer's phone starting a missing field: retrying it after every sync would never end.
    @Test fun aRefusedSeedIsDroppedQuietly_andAnEqualOneWritesNothing() {
        var rejected = 0
        val doc = cloud.financeDoc(onRejected = { rejected++ })
        cloud.failure = Code.PERMISSION_DENIED
        doc.seed("u", p, mapOf("wallets" to emptyList<Any>()))
        assertEquals(0, rejected)
        cloud.failure = null
        doc.seed("u", p, mapOf("wallets" to emptyList<Any>()))
        doc.seed("u", p, mapOf("wallets" to emptyList<Any>()))
        assertEquals(1, cloud.written.size)
    }

    @Test fun editsBeforeARestoreAreForgotten() {
        val doc = cloud.financeDoc()
        cloud.doc = mutableMapOf("wallets" to listOf(item("a", 1)))
        doc.synced("u", p, "wallets", cloud.doc!!["wallets"])
        cloud.failure = Code.UNAVAILABLE
        doc.edit(item("a", 2))
        doc.forget("u", p)
        cloud.failure = null
        doc.flushAll()
        assertTrue(cloud.written.isEmpty())
    }
}
