package ua.rytm.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ua.rytm.app.data.local.BudgetEntity
import ua.rytm.app.data.local.GoalEntity
import ua.rytm.app.data.local.RecurringEntity
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.SubcategoryEntity
import ua.rytm.app.data.local.TagEntity
import ua.rytm.app.data.local.TransactionEntity
import ua.rytm.app.data.local.WalletEntity
import ua.rytm.app.ui.screens.finance.TxType

/** Audit 2026-12-22: MON-6, P3-1, P3-4. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class WalletMoveTest {
    private lateinit var db: RytmDatabase
    private lateinit var repo: FinanceRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RytmDatabase::class.java).allowMainThreadQueries().build()
        repo = FinanceRepository(db)
    }

    @After fun tearDown() = db.close()

    private fun tx(id: String, type: String, amount: Double, wallet: String, target: String? = null) = TransactionEntity(
        id = id, type = type, amount = amount, currency = "UAH", date = "2026-12-20", walletId = wallet,
        targetWalletId = target, targetAmount = target?.let { amount }, targetCurrency = target?.let { "UAH" }, category = "Інше", subcategory = null, comment = null, tags = "t", createdAt = 0L,
    )

    private suspend fun capital(): Double {
        val txs = db.transactionDao().getAllOnce().map { it.toDomain() }
        return db.walletDao().getAllOnce().sumOf { FinanceRepository.walletBalance(txs, it.id, it.openingBalance) }
    }

    @Test fun movingAWalletKeepsTheCapitalAndItsGoal() = runTest {
        db.walletDao().insertAll(listOf(WalletEntity("a", "Стара", 0L, "UAH", openingBalance = 1000.0), WalletEntity("b", "Нова", 0L, "UAH", openingBalance = 50.0)))
        db.transactionDao().insertAll(listOf(tx("1", "EXPENSE", 200.0, "a"), tx("2", "TRANSFER", 100.0, "b", "a"), tx("3", "INCOME", 10.0, "b")))
        db.goalDao().insert(GoalEntity("g", "a", 5000.0, ""))
        db.recurringDao().insert(RecurringEntity("r", "EXPENSE", 50.0, "Інше", "a", "monthly", "2027-01-05", true, ""))
        val before = capital()

        repo.moveWalletAndDelete("a", "b")

        assertEquals(listOf("b"), db.walletDao().getAllOnce().map { it.id })
        assertEquals(before, capital(), 0.001)
        assertEquals("b", db.goalDao().getAllOnce().single().walletId)
        assertEquals("b", db.recurringDao().getAllOnce().single().walletId)
    }

    @Test fun aDeletedSubcategoryTakesItsLimitAlong() = runTest {
        db.subcategoryDao().insert(SubcategoryEntity("EXPENSE", "Їжа", "Кава"))
        db.budgetDao().insertAll(listOf(BudgetEntity("Їжа", 900.0), BudgetEntity(subBudgetKey("Їжа", "Кава"), 100.0)))
        repo.deleteSubcategory(TxType.EXPENSE, "Їжа", "Кава")
        assertEquals(listOf("Їжа"), db.budgetDao().getAllOnce().map { it.category })
    }

    @Test fun aTagOnManyOperationsIsWrittenFieldByField() = runTest {
        val cloud = FakeFinanceCloud()
        db.tagDao().insertAll(listOf(TagEntity("t", "дім", 0L)))
        TagsSyncRepository(db, cloud.financeDoc()).saveTagsAndChangedTransactions("u", DEFAULT_PROFILE_ID, List(600) { tx("$it", "EXPENSE", 1.0, "a").copy(tags = "") })
        assertEquals(600, cloud.txDocs.size)
        cloud.txDocs.values.forEach { doc ->
            verify(exactly = 1) { doc.update(match<Map<String, Any?>> { it.keys == setOf("tags", "updatedAt") }) }
            verify(exactly = 0) { doc.set(any()) }
        }
    }
}
