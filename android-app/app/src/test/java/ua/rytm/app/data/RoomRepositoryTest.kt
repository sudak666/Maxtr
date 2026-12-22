package ua.rytm.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ua.rytm.app.data.local.RecurringEntity
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.data.local.clearAllProfileScopedTables
import java.time.LocalDate

/** Real Room (in-memory) under Robolectric — covers repository logic, not just pure helpers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RoomRepositoryTest {
    private lateinit var db: RytmDatabase
    private lateinit var repo: FinanceRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RytmDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = FinanceRepository(db)
    }

    @After fun tearDown() = db.close()

    private fun recurring(id: String, next: LocalDate, amount: Double = 50.0, active: Boolean = true, frequency: String = "daily") =
        RecurringEntity(id, "EXPENSE", amount, "Food", "w1", frequency, next.toString(), active, "")

    /** Online with nothing on the server yet: everything planned is confirmed. */
    private suspend fun runRecurring() = repo.planRecurring().also { repo.applyRecurring(it, it.created) }

    // Audit 2026-12-22, SYN-3: a stale date must not write over an occurrence
    // that is already here with an edited amount.
    @Test fun anOccurrenceAlreadyHereIsPassedNotRecreated() = runTest {
        val today = LocalDate.now()
        db.recurringDao().insert(recurring("r1", today))
        val edited = runRecurring().created.single().copy(amount = 77.0)
        db.transactionDao().upsert(edited)
        db.recurringDao().update(recurring("r1", today))
        val run = runRecurring()
        assertTrue(run.created.isEmpty())
        assertEquals(77.0, db.transactionDao().getAllOnce().single().amount, 0.001)
        assertEquals(today.plusDays(1).toString(), db.recurringDao().getAllOnce().single().nextDate)
    }

    @Test fun nothingNewIsKeptWhileTheCloudCannotConfirm() = runTest {
        val today = LocalDate.now()
        db.recurringDao().insert(recurring("r1", today))
        assertFalse(repo.applyRecurring(repo.planRecurring(), null))
        assertTrue(db.transactionDao().getAllOnce().isEmpty())
        assertEquals(today.toString(), db.recurringDao().getAllOnce().single().nextDate)
        assertEquals(1, runRecurring().created.size)
    }

    // Deleted on another device: the cloud returns nothing for it, the date still moves on.
    @Test fun anOccurrenceDeletedElsewhereStaysDeleted() = runTest {
        val today = LocalDate.now()
        db.recurringDao().insert(recurring("r1", today))
        assertTrue(repo.applyRecurring(repo.planRecurring(), emptyList()))
        assertTrue(db.transactionDao().getAllOnce().isEmpty())
        assertTrue(runRecurring().created.isEmpty())
    }

    @Test fun processRecurringMaterializesEachDueDateOnceAndAdvances() = runTest {
        val today = LocalDate.now()
        db.recurringDao().insert(recurring("r1", today.minusDays(2)))
        val created = runRecurring().created
        assertEquals(3, created.size) // today-2, today-1, today
        assertEquals(listOf(today.minusDays(2), today.minusDays(1), today).map { it.toString() }, created.map { it.date })
        assertEquals(today.plusDays(1).toString(), db.recurringDao().getAllOnce().single().nextDate)
        assertEquals(3, db.transactionDao().getAllOnce().size)
        // Regression (2026-09-28): the caller now pushes `created`; a second
        // pass must not create anything again.
        assertTrue(runRecurring().created.isEmpty())
        assertEquals(3, db.transactionDao().getAllOnce().size)
    }

    @Test fun inactiveAndZeroAmountRecurringAreSkipped() = runTest {
        val today = LocalDate.now()
        db.recurringDao().insert(recurring("off", today, active = false))
        db.recurringDao().insert(recurring("zero", today, amount = 0.0))
        assertTrue(runRecurring().created.isEmpty())
        assertEquals(today.toString(), db.recurringDao().getAllOnce().first { it.id == "zero" }.nextDate)
    }

    @Test fun monthlyRecurringAdvancesOneMonth() = runTest {
        val today = LocalDate.now()
        db.recurringDao().insert(recurring("m", today, frequency = "monthly"))
        assertEquals(1, runRecurring().created.size)
        assertEquals(today.plusMonths(1).toString(), db.recurringDao().getAllOnce().single().nextDate)
    }

    // A recurring income is expected (ExpectedIncome): never recorded, and its
    // date moves only past an occurrence whose window has closed.
    @Test fun expectedIncomeIsNeverRecordedAndOnlyClosedWindowsMoveOn() = runTest {
        val today = LocalDate.now()
        val closed = today.minusDays(20)
        val late = today.minusDays(2)
        db.recurringDao().insert(RecurringEntity("closed", "INCOME", 30_000.0, "Зарплата", "w1", "monthly", closed.toString(), true, "", closed.dayOfMonth))
        db.recurringDao().insert(RecurringEntity("late", "INCOME", 15_000.0, "Зарплата", "w1", "monthly", late.toString(), true, "", late.dayOfMonth))
        val run = runRecurring()
        assertTrue(run.created.isEmpty())
        assertTrue(run.advances.isNotEmpty())
        val byId = db.recurringDao().getAllOnce().associateBy { it.id }
        assertEquals(nextRecurringDate(closed, "monthly", closed.dayOfMonth).toString(), byId.getValue("closed").nextDate)
        assertEquals(late.toString(), byId.getValue("late").nextDate)
        assertTrue(db.transactionDao().getAllOnce().isEmpty())
    }

    // The cross-account leak fix relies on this wiping every profile-scoped table.
    @Test fun clearAllProfileScopedTablesLeavesNothingBehind() = runTest {
        repo.addTag("trip", 0xFF00FF00)
        db.recurringDao().insert(recurring("r", LocalDate.now()))
        runRecurring().created
        db.clearAllProfileScopedTables()
        assertTrue(db.tagDao().getAllOnce().isEmpty())
        assertTrue(db.recurringDao().getAllOnce().isEmpty())
        assertTrue(db.transactionDao().getAllOnce().isEmpty())
    }
}
