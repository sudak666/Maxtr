package ua.rytm.app.data

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Transaction
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher

/** One `finance` doc of user «u» held in memory: transactions run against it, or fail with [failure]. */
class FakeFinanceCloud {
    /** Null = the doc does not exist. */
    var doc: MutableMap<String, Any?>? = mutableMapOf()
    var failure: FirebaseFirestoreException.Code? = null
    val written = mutableListOf<Map<String, Any?>>()
    val txDocs = mutableMapOf<String, DocumentReference>()
    val firestore = mockk<FirebaseFirestore>()
    private val ref = mockk<DocumentReference>()

    init {
        val snapshot = mockk<DocumentSnapshot>()
        every { snapshot.exists() } answers { doc != null }
        every { snapshot.get(any<String>()) } answers { doc?.get(firstArg()) }
        every { ref.get() } answers { Tasks.forResult(snapshot) }
        val transactions = mockk<CollectionReference>()
        every { transactions.document(any()) } answers { txDocs.getOrPut(firstArg()) { mockk(relaxed = true) } }
        every { ref.collection("transactions") } returns transactions
        every { firestore.collection("users").document("u").collection("max_tracker").document("finance") } returns ref
        val transaction = mockk<Transaction>()
        every { transaction.get(ref) } returns snapshot
        every { transaction.set(ref, any(), any<SetOptions>()) } answers {
            @Suppress("UNCHECKED_CAST")
            val fields = secondArg<Any>() as Map<String, Any?>
            written += fields
            doc = (doc ?: mutableMapOf()).apply { putAll(fields) }
            transaction
        }
        every { firestore.runTransaction(any<Transaction.Function<Any?>>()) } answers {
            failure?.let { Tasks.forException(FirebaseFirestoreException("test", it)) }
                ?: Tasks.forResult(firstArg<Transaction.Function<Any?>>().apply(transaction))
        }
    }

    fun financeDoc(storage: FinanceOutboxStorage = MemoryOutboxStorage(), onRejected: () -> Unit = {}) =
        // Its delayed retry never runs: the tests flush themselves.
        FinanceDoc(firestore, storage, CoroutineScope(StandardTestDispatcher()), { "u" }) { _, _ -> onRejected() }
}
