package com.nullcost.feature.settings

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.dao.FullDatabaseEntities
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType
import com.nullcost.core.storage.MigrationBackupExporter
import com.nullcost.core.storage.SafStorageManager
import com.nullcost.core.storage.YearlyCsvExporter
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DataBackupUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private val sampleTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNullCost"

    private lateinit var database: NullCostDatabase
    private lateinit var categoryTagRepository: CategoryTagRepository
    private lateinit var gateway: TestSettingsSafGateway
    private lateinit var safManager: SafStorageManager
    private lateinit var migrationBackupRepository: MigrationBackupRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        categoryTagRepository = CategoryTagRepository(
            categoryDao = database.categoryDao(),
            tagDao = database.tagDao(),
        )
        gateway = TestSettingsSafGateway().apply {
            registerRoot(sampleTreeUri, displayName = "NullCost")
        }
        safManager = SafStorageManager(TestSettingsSafUriStore(), gateway)
        assertTrue(safManager.bindDirectory(sampleTreeUri).succeeded)
        migrationBackupRepository = MigrationBackupRepository(
            database = database,
            backupExporter = MigrationBackupExporter(safManager),
            yearlyCsvExporter = YearlyCsvExporter(safManager),
            safStorageManager = safManager,
            internalSnapshotDirProvider = { File(tempFolder.root, "pre_restore") },
            clockMillis = { 1_766_651_445_000L },
            zoneId = ZoneId.of("Asia/Shanghai"),
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun settingsHubNavigatesToDataBackupScreenAndCreatesSafBackup() {
        composeRule.setContent {
            NullCostTheme {
                SettingsRoute(
                    repository = categoryTagRepository,
                    migrationBackupRepository = migrationBackupRepository,
                )
            }
        }

        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_ENTRY_BACKUP_TAG).performScrollTo().performClick()

        composeRule.onNodeWithTag(DATA_BACKUP_SCREEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(DATA_BACKUP_SAF_STATUS_CARD_TAG).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("目录正常").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("目录正常").assertIsDisplayed()

        composeRule.onNodeWithTag(DATA_BACKUP_LIST_TAG)
            .performScrollToNode(hasTestTag(DATA_BACKUP_CREATE_BACKUP_BUTTON_TAG))
        composeRule.onNodeWithTag(DATA_BACKUP_CREATE_BACKUP_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("backups/ 现有备份包（共 1 个）").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(SETTINGS_BACK_BUTTON_TAG).performClick()
        composeRule.onNodeWithTag(SETTINGS_HUB_TAG).assertIsDisplayed()
    }

    @Test
    fun dataBackupScreenShowsVerifiedRestoreConfirmDialogAndExecutesFullRestore() {
        val backupBytes = createSampleBackupAndClearDatabase()
        val viewModel = DataBackupViewModel(
            repository = migrationBackupRepository,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        composeRule.setContent {
            NullCostTheme {
                val uiState by viewModel.uiState.collectAsState()
                val snackbarHostState = remember { SnackbarHostState() }
                DataBackupScreen(
                    uiState = uiState,
                    snackbarHostState = snackbarHostState,
                    onBack = {},
                    onBindSafDirectory = {},
                    onRepairSubdirectories = viewModel::repairMissingSubdirectories,
                    onExportYearlyCsvs = viewModel::exportYearlyCsvs,
                    onCreateSafBackup = viewModel::createSafMigrationBackup,
                    onSaveBackupAs = {},
                    onPickRestoreBackup = {
                        viewModel.inspectBackupForRestore(
                            zipBytes = backupBytes,
                            sourceDisplayName = "nullcost_backup_20261225_163045.zip",
                        )
                    },
                    onConfirmRestore = viewModel::confirmPendingRestore,
                    onDismissRestore = viewModel::dismissPendingRestore,
                )
            }
        }

        composeRule.onNodeWithTag(DATA_BACKUP_LIST_TAG)
            .performScrollToNode(hasTestTag(DATA_BACKUP_RESTORE_BUTTON_TAG))
        composeRule.onNodeWithTag(DATA_BACKUP_RESTORE_BUTTON_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(CONFIRM_ACTION_DIALOG_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("确认恢复迁移备份？").assertIsDisplayed()
        composeRule.onNodeWithText("恢复前将自动备份当前数据快照", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("SHA-256 校验通过", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("回收站 1 笔", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isEmpty() &&
                runBlocking { database.backupRestoreDao().getAllTransactions().size == 2 }
        }

        val restored = runBlocking { database.backupRestoreDao().getAllTransactions() }
        assertEquals(2, restored.size)
        assertTrue(restored.any { it.note == "待恢复的流水" && it.deletedAtEpochMillis == null })
        assertTrue(restored.any { it.note == "回收站条目" && it.deletedAtEpochMillis != null })
    }

    private fun createSampleBackupAndClearDatabase(): ByteArray = runBlocking {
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
                        id = 10L,
                        type = TransactionType.EXPENSE,
                        amountCents = 1990L,
                        occurredAtEpochMillis = 1_766_651_000_000L,
                        localDateEpochDay = LocalDate.of(2026, 12, 25).toEpochDay(),
                        categoryId = 1L,
                        note = "待恢复的流水",
                    ),
                    TransactionEntity(
                        id = 11L,
                        type = TransactionType.EXPENSE,
                        amountCents = 500L,
                        occurredAtEpochMillis = 1_766_651_100_000L,
                        localDateEpochDay = LocalDate.of(2026, 12, 25).toEpochDay(),
                        categoryId = 1L,
                        note = "回收站条目",
                        deletedAtEpochMillis = 1_766_651_200_000L,
                    ),
                ),
            ),
        )
        val created = migrationBackupRepository.createMigrationBackup()
        database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(FullDatabaseEntities())
        requireNotNull(created.zipBytes)
    }
}
