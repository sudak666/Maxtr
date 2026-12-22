package ua.rytm.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ua.rytm.app.data.local.AutoRuleEntity
import ua.rytm.app.data.local.BudgetEntity
import ua.rytm.app.data.local.CategoryEntity
import ua.rytm.app.data.local.CategoryIconEntity
import ua.rytm.app.data.local.RecurringEntity
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.TransactionEntity
import ua.rytm.app.ui.screens.finance.TxType

/** Audit 2026-12-22: SYN-1, SYN-2, MON-3, MON-4. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CategoryChangeTest {
    private lateinit var db: RytmDatabase
    private lateinit var repo: FinanceRepository
    private lateinit var sync: CategoriesSyncRepository

    private val firestore = mockk<FirebaseFirestore>()
    private val finance = mockk<DocumentReference>(relaxed = true)
    private val txDocs = mutableMapOf<String, DocumentReference>()
    private val written = mutableListOf<Map<String, Any?>>()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RytmDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = FinanceRepository(db)
        sync = CategoriesSyncRepository(db, firestore)
        val transactions = mockk<CollectionReference>()
        every { transactions.document(any()) } answers { txDocs.getOrPut(firstArg()) { mockk(relaxed = true) } }
        every { firestore.collection("users").document("u").collection("max_tracker").document("finance") } returns finance
        every { finance.collection("transactions") } returns transactions
        every { finance.set(any(), any<SetOptions>()) } answers {
            @Suppress("UNCHECKED_CAST")
            written += firstArg<Any>() as Map<String, Any?>
            mockk(relaxed = true)
        }
    }

    @After fun tearDown() = db.close()

    private fun tx(id: String, type: String, category: String) = TransactionEntity(
        id = id, type = type, amount = 10.0, currency = "UAH", date = "2026-12-20", walletId = "w",
        targetWalletId = null, targetAmount = null, targetCurrency = null, category = category, subcategory = null, comment = null, tags = "", createdAt = 0L,
    )

    private suspend fun seed() {
        db.categoryDao().insert(CategoryEntity("e", "EXPENSE", "Інше"))
        db.categoryDao().insert(CategoryEntity("i", "INCOME", "Інше"))
        db.categoryDao().insert(CategoryEntity("f", "EXPENSE", "Їжа"))
        db.budgetDao().insertAll(listOf(BudgetEntity("Інше", 500.0), BudgetEntity("Інше › Кава", 100.0), BudgetEntity("Їжа", 900.0)))
        db.categoryIconDao().insert(CategoryIconEntity("Інше", "gift"))
        db.recurringDao().insert(RecurringEntity("r", "EXPENSE", 50.0, "Їжа", "w", "monthly", "2027-01-05", true, ""))
        db.autoRuleDao().upsert(AutoRuleEntity("a", "expense", "атб", "Їжа", 0))
        db.transactionDao().insertAll(listOf(tx("t1", "EXPENSE", "Їжа"), tx("t2", "EXPENSE", "Інше"), tx("t3", "INCOME", "Інше")))
    }

    private suspend fun limits() = db.budgetDao().getAllOnce().associate { it.category to it.amount }
    private suspend fun icons() = db.categoryIconDao().getAllOnce().associate { it.categoryName to it.iconName }

    @Test fun renamingWritesOnlyTheCategoryOfItsOwnOperations() = runTest {
        seed()
        sync.saveCategoryChange("u", DEFAULT_PROFILE_ID, repo.renameCategory("f", TxType.EXPENSE, "Продукти"))
        assertEquals(setOf("t1"), txDocs.keys)
        verify(exactly = 1) { txDocs.getValue("t1").update(match<Map<String, Any?>> { it.keys == setOf("category", "updatedAt") && it["category"] == "Продукти" }) }
        verify(exactly = 0) { txDocs.getValue("t1").set(any()) }
        verify(exactly = 0) { firestore.batch() }
    }

    @Test fun renamingSendsLimitsRecurringAndRules() = runTest {
        seed()
        sync.saveCategoryChange("u", DEFAULT_PROFILE_ID, repo.renameCategory("f", TxType.EXPENSE, "Продукти"))
        val fields = written.single()
        assertEquals(900.0, (fields["budgets"] as Map<*, *>)["Продукти"])
        assertNull((fields["budgets"] as Map<*, *>)["Їжа"])
        assertEquals("Продукти", ((fields["recurring"] as List<*>).single() as Map<*, *>)["category"])
        assertEquals("Продукти", ((fields["autoRules"] as List<*>).single() as Map<*, *>)["category"])
    }

    @Test fun deletingTouchesNoOperation() = runTest {
        seed()
        sync.saveCategoryChange("u", DEFAULT_PROFILE_ID, repo.deleteCategory("f"))
        assertTrue(txDocs.isEmpty())
        verify(exactly = 0) { firestore.batch() }
        assertFalse("recurring" in written.single())
        assertFalse("Їжа" in (written.single()["budgets"] as Map<*, *>))
    }

    @Test fun anIncomeCategoryLeavesItsExpenseNamesakeAlone() = runTest {
        seed()
        repo.renameCategory("i", TxType.INCOME, "Різне")
        assertEquals(500.0, limits()["Інше"]!!, 0.001)
        assertEquals(100.0, limits()["Інше › Кава"]!!, 0.001)
        assertFalse("Різне" in limits())
        assertEquals(mapOf("Інше" to "gift", "Різне" to "gift"), icons())
        assertEquals("Інше", db.transactionDao().getAllOnce().single { it.id == "t2" }.category)
        assertEquals("Різне", db.transactionDao().getAllOnce().single { it.id == "t3" }.category)
    }

    @Test fun deletingAnIncomeCategoryKeepsTheExpenseLimitAndIcon() = runTest {
        seed()
        repo.deleteCategory("i")
        assertEquals(500.0, limits()["Інше"]!!, 0.001)
        assertEquals("gift", icons()["Інше"])
        repo.deleteCategory("e")
        assertFalse("Інше" in limits())
        assertFalse("Інше › Кава" in limits())
        assertTrue(icons().isEmpty())
    }

    // A limit left over from a category that no longer exists used to break the rename.
    @Test fun aLeftoverLimitUnderTheNewNameIsReplaced() = runTest {
        seed()
        db.budgetDao().upsert(BudgetEntity("Продукти", 1.0))
        repo.renameCategory("f", TxType.EXPENSE, "Продукти")
        assertEquals(900.0, limits()["Продукти"]!!, 0.001)
    }
}
