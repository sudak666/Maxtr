package ua.rytm.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ua.rytm.app.R
import ua.rytm.app.data.FinanceRepository
import ua.rytm.app.data.TagsSyncRepository
import ua.rytm.app.data.local.RytmDatabase
import ua.rytm.app.ui.screens.finance.TagsManagerViewModel

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TagsManagerViewModelTest {
    private lateinit var db: RytmDatabase
    private lateinit var repo: FinanceRepository
    private val sync = mockk<TagsSyncRepository>(relaxed = true)

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), RytmDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = FinanceRepository(db)
    }

    @After fun tearDown() { db.close(); Dispatchers.resetMain() }

    // Joins the ViewModel's own write instead of polling Room with a timeout:
    // polling (1 s, then 10 s) still failed now and then on a loaded CI runner
    // (#589; again on #1026, 2026-12-09).
    private suspend fun TagsManagerViewModel.settle() { lastMutation?.join() }

    @Test fun addRenameDeleteSyncEachTime() = runTest {
        val vm = TagsManagerViewModel(repo, sync, "u", "default")
        vm.addTag("  trip  ")
        vm.settle()
        val tag = db.tagDao().getAllOnce().single()
        assertEquals("trip", tag.name)

        vm.renameTag(ua.rytm.app.ui.screens.finance.Tag(tag.id, tag.name, tag.colorHex), "travel")
        vm.settle()
        assertEquals("travel", db.tagDao().getAllOnce().single().name)

        vm.requestDelete(tag.id); vm.confirmDelete()
        vm.settle()
        assertTrue(db.tagDao().getAllOnce().isEmpty())
        coVerify(atLeast = 3) { sync.saveTagsSnapshot("u", "default") }
    }

    @Test fun failedSyncRollsBackAndReportsError() = runTest {
        coEvery { sync.saveTagsSnapshot(any(), any()) } throws RuntimeException("offline")
        val vm = TagsManagerViewModel(repo, sync, "u", "default")
        vm.addTag("trip")
        vm.settle()
        assertEquals(R.string.tags_save_failed, vm.errorMessageRes)
        assertTrue(db.tagDao().getAllOnce().isEmpty())
    }

    @Test fun blankNameIsIgnored() = runTest {
        val vm = TagsManagerViewModel(repo, sync, "u", "default")
        vm.addTag("   ")
        assertTrue(db.tagDao().getAllOnce().isEmpty())
        coVerify(exactly = 0) { sync.saveTagsSnapshot(any(), any()) }
    }
}
