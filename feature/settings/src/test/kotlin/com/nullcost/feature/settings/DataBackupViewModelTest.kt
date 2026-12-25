package com.nullcost.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.dao.FullDatabaseEntities
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType
import com.nullcost.core.storage.MigrationBackupExporter
import com.nullcost.core.storage.SafHealthStatus
import com.nullcost.core.storage.SafStorageManager
import com.nullcost.core.storage.YearlyCsvExporter
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DataBackupViewModelTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val sampleTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost"

    private lateinit var database: NullCostDatabase
    private lateinit var gateway: TestSettingsSafGateway
    private lateinit var repository: MigrationBackupRepository
    private lateinit var viewModel: DataBackupViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        gateway = TestSettingsSafGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        val safManager = SafStorageManager(TestSettingsSafUriStore(), gateway)
        repository = MigrationBackupRepository(
            database = database,
            backupExporter = MigrationBackupExporter(safManager),
            yearlyCsvExporter = YearlyCsvExporter(safManager),
            safStorageManager = safManager,
            internalSnapshotDirProvider = { File(tempFolder.root, "snapshots") },
            clockMillis = { 1_766_651_445_000L },
            zoneId = ZoneId.of("Asia/Shanghai"),
            ioDispatcher = testDispatcher,
        )
        viewModel = DataBackupViewModel(
            repository = repository,
            ioDispatcher = testDispatcher,
            computeDispatcher = testDispatcher,
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun bindRepairBackupExportAndVerifiedRestoreLifecycleWorksEndToEnd() = runBlocking {
        // Initially unbound
        assertEquals(SafHealthStatus.NOT_BOUND, viewModel.uiState.value.safHealth.status)

        // Bind SAF directory
        viewModel.onSafDirectorySelected(sampleTreeUri)
        assertEquals(SafHealthStatus.HEALTHY, viewModel.uiState.value.safHealth.status)
        assertTrue(viewModel.uiState.value.feedbackMessage.orEmpty().contains("已绑定"))

        // Simulate missing subdirectory & repair
        gateway.removeSubdirectoryExternally(sampleTreeUri, "backups")
        viewModel.refreshSafStatus()
        assertEquals(SafHealthStatus.SUBDIRECTORIES_MISSING, viewModel.uiState.value.safHealth.status)
        viewModel.repairMissingSubdirectories()
        assertEquals(SafHealthStatus.HEALTHY, viewModel.uiState.value.safHealth.status)

        seedSingleTransaction()

        // Export yearly CSV
        viewModel.exportYearlyCsvs()
        awaitIdle()
        assertTrue(viewModel.uiState.value.lastCsvExportSummary.orEmpty().contains("2026.csv"))

        // Create SAF migration backup
        viewModel.createSafMigrationBackup()
        awaitIdle()
        assertFalse(viewModel.uiState.value.existingBackupFiles.isEmpty())
        val backupName = viewModel.uiState.value.existingBackupFiles.first()
        val backupBytes = requireNotNull(gateway.readFileBytes(sampleTreeUri, listOf("backups"), backupName))

        // Invalid backup fails verification cleanly without opening confirmation dialog
        viewModel.inspectBackupForRestore("broken".toByteArray(), "bad.zip")
        awaitIdle()
        assertNull(viewModel.uiState.value.pendingRestore)
        assertTrue(viewModel.uiState.value.feedbackMessage.orEmpty().contains("校验未通过"))

        // Clear DB, inspect valid backup, then confirm restore
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(FullDatabaseEntities())
        viewModel.inspectBackupForRestore(backupBytes, backupName)
        awaitIdle()
        assertNotNull(viewModel.uiState.value.pendingRestore)
        assertEquals(1, viewModel.uiState.value.pendingRestore?.preview?.recordCounts?.transactions)

        viewModel.confirmPendingRestore()
        awaitIdle()
        assertNull(viewModel.uiState.value.pendingRestore)
        assertTrue(viewModel.uiState.value.feedbackMessage.orEmpty().contains("已全量恢复"))
        assertEquals(1, database.backupRestoreDao().getAllTransactions().size)
        assertEquals("测试备份流水", database.backupRestoreDao().getAllTransactions().single().note)

        // Prepare manual Save-As bytes cached inside ViewModel (surviving config changes)
        var preparedName: String? = null
        viewModel.prepareBackupForManualSave { name ->
            preparedName = name
        }
        awaitIdle()
        assertTrue(preparedName.orEmpty().endsWith(".zip"))
        assertTrue(viewModel.hasPendingManualSave())
        viewModel.clearPendingManualBackupSave()
        assertFalse(viewModel.hasPendingManualSave())
    }

    @Test
    fun asyncFailureResetsIsBusyAndSurfacesFeedbackWithoutCrashing() = runBlocking {
        val badClockRepo = MigrationBackupRepository(
            database = database,
            backupExporter = MigrationBackupExporter(
                SafStorageManager(TestSettingsSafUriStore(), gateway),
            ),
            yearlyCsvExporter = YearlyCsvExporter(
                SafStorageManager(TestSettingsSafUriStore(), gateway),
            ),
            safStorageManager = SafStorageManager(TestSettingsSafUriStore(), gateway),
            // Year 1969 triggers IllegalArgumentException in backupBundleFileName
            clockMillis = { -86_400_000L },
            zoneId = ZoneId.of("UTC"),
            ioDispatcher = testDispatcher,
        )
        val failingVm = DataBackupViewModel(
            repository = badClockRepo,
            ioDispatcher = testDispatcher,
            computeDispatcher = testDispatcher,
        )
        failingVm.prepareBackupForManualSave { _ -> }
        withTimeout(5_000L) {
            failingVm.uiState.first { !it.isBusy }
        }
        assertFalse(failingVm.uiState.value.isBusy)
        assertFalse(failingVm.hasPendingManualSave())
        assertTrue(failingVm.uiState.value.feedbackMessage.orEmpty().contains("生成迁移备份失败"))
    }

    private suspend fun awaitIdle() {
        withTimeout(5_000L) {
            viewModel.uiState.first { !it.isBusy }
        }
    }

    private suspend fun seedSingleTransaction() {
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(
            FullDatabaseEntities(
                categories = listOf(
                    CategoryEntity(
                        id = 1L,
                        name = "餐饮",
                        type = CategoryType.EXPENSE,
                        iconKey = "restaurant",
                        colorArgb = 0xFFE53935L,
                    ),
                ),
                transactions = listOf(
                    TransactionEntity(
                        id = 1L,
                        type = TransactionType.EXPENSE,
                        amountCents = 2500L,
                        occurredAtEpochMillis = 1_766_651_000_000L,
                        localDateEpochDay = LocalDate.of(2026, 12, 25).toEpochDay(),
                        categoryId = 1L,
                        note = "测试备份流水",
                    ),
                ),
            ),
        )
    }
}
