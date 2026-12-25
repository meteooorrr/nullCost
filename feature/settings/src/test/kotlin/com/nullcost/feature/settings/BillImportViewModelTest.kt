package com.nullcost.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.CategoryType
import com.nullcost.core.parser.DuplicateStatus
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BillImportViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: NullCostDatabase
    private lateinit var repository: BillImportRepository
    private lateinit var viewModel: BillImportViewModel

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        CategoryTagRepository(database.categoryDao(), database.tagDao()).ensureDefaultCategoriesSeeded()
        repository = BillImportRepository(database = database, clock = { 1_780_000_000_000L })
        viewModel = BillImportViewModel(repository = repository, ioDispatcher = testDispatcher)
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun weChatMalformedRowToleranceAndCommitThenRevertFlowWorksEndToEnd() = runBlocking {
        viewModel.selectSource(BillImportSourceOption.WECHAT)
        viewModel.loadFileBytes(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_WITH_MALFORMED_CSV.toByteArray(Charsets.UTF_8),
            fileName = "wechat_mixed.csv",
        )
        awaitIdle(viewModel)

        val state = viewModel.uiState.value
        assertEquals(BillImportWizardStep.PREVIEW, state.wizardStep)
        val preview = requireNotNull(state.preview)
        assertEquals(1, preview.totalParsedCount)
        assertEquals(2, preview.malformedRows.size)

        viewModel.confirmImport()
        awaitIdle(viewModel)

        val afterCommit = viewModel.uiState.value
        assertEquals(BillImportWizardStep.COMPLETED, afterCommit.wizardStep)
        val commitResult = requireNotNull(afterCommit.lastCommitResult)
        assertEquals(1, commitResult.importedCount)

        // Switch to history tab and revert batch
        viewModel.selectTab(BillImportTab.HISTORY)
        val batch = viewModel.uiState.first { it.batches.isNotEmpty() }.batches.single()
        assertFalse(batch.isReverted)

        viewModel.requestRevertBatch(batch)
        assertNotNull(viewModel.uiState.value.pendingRevertBatch)

        viewModel.confirmRevertBatch()
        awaitIdle(viewModel)
        assertNull(viewModel.uiState.value.pendingRevertBatch)
        val revertedBatch = viewModel.uiState.first { it.batches.single().isReverted }.batches.single()
        assertTrue(revertedBatch.isReverted)
        assertTrue(viewModel.uiState.value.feedbackMessage.orEmpty().contains("已撤销批次"))
    }

    @Test
    fun customMultiSheetInspectionColumnEditingDuplicateBulkToggleAndCategoryActionsWork() = runBlocking {
        viewModel.selectSource(BillImportSourceOption.CUSTOM)
        viewModel.loadFileBytes(
            bytes = BillImportTestFixtures.buildTwoSheetCustomXlsx(),
            fileName = "multi_sheet.xlsx",
        )
        awaitIdle(viewModel)

        assertEquals(BillImportWizardStep.CUSTOM_MAPPING, viewModel.uiState.value.wizardStep)
        assertEquals(listOf("封面", "明细表"), viewModel.uiState.value.customTablePreview?.sheetNames)

        // Switch to Sheet 1 ("明细表")
        viewModel.selectCustomSheet(1)
        awaitIdle(viewModel)
        assertEquals(1, viewModel.uiState.value.customTablePreview?.sheetIndex)
        assertEquals("明细表", viewModel.uiState.value.customTablePreview?.sheetName)

        // Toggle split amount mode on and back off cleanly
        viewModel.toggleSplitAmountMode(true)
        assertTrue(viewModel.uiState.value.customMappingDraft!!.usesSplitAmountColumns)
        viewModel.toggleSplitAmountMode(false)
        assertFalse(viewModel.uiState.value.customMappingDraft!!.usesSplitAmountColumns)

        // Re-inspect header row 0
        viewModel.updateCustomHeaderRow(0)
        awaitIdle(viewModel)
        assertEquals(0, viewModel.uiState.value.customMappingDraft?.headerRowIndex)

        // Parse into preview
        viewModel.parseCustomMappingToPreview()
        awaitIdle(viewModel)
        assertEquals(BillImportWizardStep.PREVIEW, viewModel.uiState.value.wizardStep)

        val preview = requireNotNull(viewModel.uiState.value.preview)
        assertEquals(2, preview.totalParsedCount)
        val boardGameGroup = preview.unknownCategories.single { it.sourceCategoryName == "桌游聚会" }
        val expenseCatId = database.categoryDao().getAll()
            .first { it.type == CategoryType.EXPENSE && it.name == "娱乐" }.id

        // Unknown category resolution transitions
        viewModel.setUnknownCategoryCreateNew(boardGameGroup.key)
        assertTrue(
            viewModel.uiState.value.preview!!.unknownCategoryFor(boardGameGroup.key)!!.resolution
                is CategoryResolutionAction.CreateNew,
        )
        viewModel.mapUnknownCategoryToExisting(boardGameGroup.key, expenseCatId)
        assertEquals(
            CategoryResolutionAction.MapToExisting(expenseCatId),
            viewModel.uiState.value.preview!!.unknownCategoryFor(boardGameGroup.key)!!.resolution,
        )
        viewModel.setUnknownCategoryUncategorized(boardGameGroup.key)
        assertEquals(
            CategoryResolutionAction.LeaveUncategorized,
            viewModel.uiState.value.preview!!.unknownCategoryFor(boardGameGroup.key)!!.resolution,
        )

        // Back to custom mapping preserves table preview
        viewModel.backToCustomMapping()
        assertEquals(BillImportWizardStep.CUSTOM_MAPPING, viewModel.uiState.value.wizardStep)
        assertNull(viewModel.uiState.value.preview)
    }

    @Test
    fun duplicateSkipToggleBulkActionsAndFilterStateUpdatePreviewCountsAccurately() = runBlocking {
        viewModel.selectSource(BillImportSourceOption.CUSTOM)
        viewModel.loadFileBytes(
            bytes = BillImportTestFixtures.SAMPLE_CUSTOM_CSV.toByteArray(Charsets.UTF_8),
            fileName = "dup_test.csv",
        )
        awaitIdle(viewModel)
        viewModel.parseCustomMappingToPreview()
        awaitIdle(viewModel)

        val initialPreview = requireNotNull(viewModel.uiState.value.preview)
        assertEquals(3, initialPreview.selectedImportCount)
        assertEquals(1, initialPreview.skippedDuplicateCount)
        assertEquals(DuplicateStatus.EXACT_DUPLICATE, initialPreview.rows[1].duplicateAssessment.status)
        assertTrue(initialPreview.rows[1].skipImport)

        // Include all rows overrides duplicate skip
        viewModel.includeAllRows()
        assertEquals(4, viewModel.uiState.value.preview!!.selectedImportCount)
        assertEquals(0, viewModel.uiState.value.preview!!.skippedDuplicateCount)

        // Skip all duplicates restores skip on duplicate rows only
        viewModel.skipAllDuplicates()
        assertEquals(3, viewModel.uiState.value.preview!!.selectedImportCount)
        assertEquals(1, viewModel.uiState.value.preview!!.skippedDuplicateCount)

        // Single row toggle
        viewModel.toggleRowSkip(0)
        assertEquals(2, viewModel.uiState.value.preview!!.selectedImportCount)

        // Filter switching
        viewModel.setDuplicateFilter(ImportDuplicateFilter.DUPLICATES)
        assertEquals(ImportDuplicateFilter.DUPLICATES, viewModel.uiState.value.duplicateFilter)
    }

    @Test
    fun casBusyGuardBlocksDoubleTapCommitFromCreatingDuplicateBatches() = runBlocking {
        val gateDispatcher = PausableTestDispatcher()
        val guardedVm = BillImportViewModel(
            repository = repository,
            ioDispatcher = gateDispatcher,
        )
        guardedVm.selectSource(BillImportSourceOption.WECHAT)
        guardedVm.loadFileBytes(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_CSV.toByteArray(Charsets.UTF_8),
            fileName = "wechat_cas.csv",
        )
        awaitIdle(guardedVm)
        assertEquals(BillImportWizardStep.PREVIEW, guardedVm.uiState.value.wizardStep)

        // Pause IO dispatcher, fire two rapid confirmImport() calls, then release
        gateDispatcher.paused = true
        guardedVm.confirmImport()
        assertTrue(guardedVm.uiState.value.isBusy)
        guardedVm.confirmImport()
        assertEquals(1, gateDispatcher.queuedCount())

        gateDispatcher.releaseAll()
        awaitIdle(guardedVm)
        assertEquals(BillImportWizardStep.COMPLETED, guardedVm.uiState.value.wizardStep)

        val batches = database.importBatchDao().getAll()
        assertEquals(1, batches.size)
        assertEquals(5, database.transactionDao().getAllForBackup().size)
    }

    private suspend fun awaitIdle(vm: BillImportViewModel) {
        withTimeout(5_000L) {
            vm.uiState.first { !it.isBusy }
        }
    }

    private class PausableTestDispatcher : CoroutineDispatcher() {
        @Volatile
        var paused: Boolean = false
        private val queue = ConcurrentLinkedQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (paused) {
                queue.add(block)
            } else {
                block.run()
            }
        }

        fun queuedCount(): Int = queue.size

        fun releaseAll() {
            paused = false
            while (true) {
                val next = queue.poll() ?: break
                next.run()
            }
        }
    }
}
