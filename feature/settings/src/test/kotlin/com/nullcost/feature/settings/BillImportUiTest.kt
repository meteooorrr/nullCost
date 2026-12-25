package com.nullcost.feature.settings

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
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
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.CONFIRM_ACTION_CONFIRM_TAG
import com.nullcost.core.ui.components.CONFIRM_ACTION_DIALOG_TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BillImportUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: BillImportRepository

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        CategoryTagRepository(database.categoryDao(), database.tagDao()).ensureDefaultCategoriesSeeded()
        repository = BillImportRepository(database = database, clock = { 1_780_000_000_000L })
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun sourceSelectionBannerCustomMappingPreviewDuplicateToggleAndUnknownCategoryCreateFlowWork() {
        val viewModel = BillImportViewModel(
            repository = repository,
            ioDispatcher = Dispatchers.Unconfined,
        )

        setBillImportContent(
            viewModel = viewModel,
            hideAmounts = false,
            onPickFile = {
                viewModel.loadFileBytes(
                    bytes = BillImportTestFixtures.SAMPLE_CUSTOM_CSV.toByteArray(Charsets.UTF_8),
                    fileName = "custom_may.csv",
                )
            },
        )

        // Step 1: No-balance banner & 3 source options visible
        composeRule.onNodeWithTag(BILL_IMPORT_NO_BALANCE_BANNER_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(BILL_IMPORT_SOURCE_WECHAT_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(BILL_IMPORT_SOURCE_ALIPAY_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(BILL_IMPORT_SOURCE_CUSTOM_TAG).performScrollTo().performClick()

        // Load custom CSV -> Step 2: Custom mapping
        composeRule.onNodeWithTag(BILL_IMPORT_PICK_FILE_BUTTON_TAG).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG)
            .performScrollToNode(hasTestTag(BILL_IMPORT_CUSTOM_PARSE_BUTTON_TAG))
        composeRule.onNodeWithTag(BILL_IMPORT_CUSTOM_PARSE_BUTTON_TAG).performClick()

        // Step 3: Preview with unknown categories & duplicate row default-checked to skip
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_PREVIEW_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // Toggle "一键新建" on unknown category "露营装备" and map "稿费收入" via existing category picker
        composeRule.onNodeWithTag(BILL_IMPORT_PREVIEW_LIST_TAG)
            .performScrollToNode(hasTestTag(billImportUnknownCreateTag("露营装备")))
        composeRule.onNodeWithTag(billImportUnknownCreateTag("露营装备")).performClick()
        composeRule.onNodeWithText("将一键新建「露营装备」").assertIsDisplayed()

        composeRule.onNodeWithTag(BILL_IMPORT_PREVIEW_LIST_TAG)
            .performScrollToNode(hasTestTag(billImportUnknownMapTag("稿费收入")))
        composeRule.onNodeWithTag(billImportUnknownMapTag("稿费收入")).performClick()
        composeRule.onNodeWithText("为「稿费收入」选择已有分类").assertIsDisplayed()
        composeRule.onNodeWithText("兼职副业").performClick()
        composeRule.onNodeWithText("映射到「兼职副业」").assertIsDisplayed()

        // Duplicate row #1 has skip checkbox checked by default; toggle off then re-skip
        composeRule.onNodeWithTag(BILL_IMPORT_PREVIEW_LIST_TAG)
            .performScrollToNode(hasTestTag(billImportRowTag(1)))
        composeRule.onNodeWithTag(billImportRowCheckboxTag(1)).assertIsOn()
        composeRule.onNodeWithTag(billImportRowCheckboxTag(1)).performClick()
        composeRule.onNodeWithTag(billImportRowCheckboxTag(1)).assertIsOff()
        composeRule.onNodeWithTag(BILL_IMPORT_PREVIEW_LIST_TAG)
            .performScrollToNode(hasTestTag(BILL_IMPORT_SKIP_ALL_DUP_BUTTON_TAG))
        composeRule.onNodeWithTag(BILL_IMPORT_SKIP_ALL_DUP_BUTTON_TAG).performClick()

        // Commit import -> Completed card -> History tab -> Confirm undo dialog -> Soft-deleted
        composeRule.onNodeWithTag(BILL_IMPORT_COMMIT_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_COMPLETED_CARD_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("已新建分类：露营装备", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag(BILL_IMPORT_VIEW_HISTORY_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_HISTORY_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        val batchId = runBlocking { database.importBatchDao().getAll().single().id }
        composeRule.onNodeWithTag(billImportBatchRevertButtonTag(batchId)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(CONFIRM_ACTION_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("撤销导入批次 #$batchId？").assertIsDisplayed()
        composeRule.onNodeWithTag(CONFIRM_ACTION_CONFIRM_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("已撤销").fetchSemanticsNodes().isNotEmpty()
        }
        val softDeletedCount = runBlocking {
            database.transactionDao().getAllForBackup().count { it.deletedAtEpochMillis != null }
        }
        assertEquals(3, softDeletedCount)
    }

    @Test
    fun previewScreenHonorsLocalHideAmountsPrivacyMasking() {
        val viewModel = BillImportViewModel(
            repository = repository,
            ioDispatcher = Dispatchers.Unconfined,
        )
        viewModel.selectSource(BillImportSourceOption.WECHAT)
        viewModel.loadFileBytes(
            bytes = BillImportTestFixtures.SAMPLE_WECHAT_CSV.toByteArray(Charsets.UTF_8),
            fileName = "wechat_masked.csv",
        )

        setBillImportContent(viewModel = viewModel, hideAmounts = true, onPickFile = {})

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_PREVIEW_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        // Summary card renders 2 masked totals ("****"); scrolling to row 0 also renders masked row amount
        assertTrue(composeRule.onAllNodesWithText("****").fetchSemanticsNodes().size >= 2)
        composeRule.onNodeWithTag(BILL_IMPORT_PREVIEW_LIST_TAG)
            .performScrollToNode(hasTestTag(billImportRowTag(0)))
        assertTrue(composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("18.50", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("32.00", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun customSampleTableMasksMappedAmountColumnWhenLocalHideAmountsEnabled() {
        val viewModel = BillImportViewModel(
            repository = repository,
            ioDispatcher = Dispatchers.Unconfined,
        )
        viewModel.selectSource(BillImportSourceOption.CUSTOM)
        viewModel.loadFileBytes(
            bytes = BillImportTestFixtures.SAMPLE_CUSTOM_CSV.toByteArray(Charsets.UTF_8),
            fileName = "custom_masked.csv",
        )

        setBillImportContent(viewModel = viewModel, hideAmounts = true, onPickFile = {})

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG)
            .performScrollToNode(hasTestTag(BILL_IMPORT_CUSTOM_PARSE_BUTTON_TAG))

        assertTrue(composeRule.onAllNodesWithText("****").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText("45.00", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("210.00", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("1200.00", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun systemBackHandlerUnwindsPreviewToCustomMappingToSelectFileToSettingsHub() {
        val viewModel = BillImportViewModel(
            repository = repository,
            ioDispatcher = Dispatchers.Unconfined,
        )
        var backDispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            NullCostTheme {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                var inBillImport by remember { mutableStateOf(true) }
                BackHandler(enabled = inBillImport) {
                    inBillImport = false
                }
                if (inBillImport) {
                    BillImportRoute(
                        repository = repository,
                        onBack = { inBillImport = false },
                        viewModel = viewModel,
                        onPickFileOverride = {
                            viewModel.loadFileBytes(
                                bytes = BillImportTestFixtures.SAMPLE_CUSTOM_CSV.toByteArray(Charsets.UTF_8),
                                fileName = "custom_back.csv",
                            )
                        },
                    )
                } else {
                    Text(text = "SETTINGS_HUB_RESTORED")
                }
            }
        }

        // Navigate SELECT_FILE -> CUSTOM_MAPPING -> PREVIEW
        composeRule.onNodeWithTag(BILL_IMPORT_SOURCE_CUSTOM_TAG).performScrollTo().performClick()
        composeRule.onNodeWithTag(BILL_IMPORT_PICK_FILE_BUTTON_TAG).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG)
            .performScrollToNode(hasTestTag(BILL_IMPORT_CUSTOM_PARSE_BUTTON_TAG))
        composeRule.onNodeWithTag(BILL_IMPORT_CUSTOM_PARSE_BUTTON_TAG).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_PREVIEW_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // 1st Back: PREVIEW -> CUSTOM_MAPPING
        composeRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // 2nd Back: CUSTOM_MAPPING -> SELECT_FILE
        composeRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(BILL_IMPORT_NO_BALANCE_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }

        // 3rd Back: SELECT_FILE -> Settings HUB
        composeRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("SETTINGS_HUB_RESTORED").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun setBillImportContent(
        viewModel: BillImportViewModel,
        hideAmounts: Boolean,
        onPickFile: () -> Unit,
    ) {
        composeRule.setContent {
            NullCostTheme {
                CompositionLocalProvider(LocalHideAmounts provides hideAmounts) {
                    val uiState by viewModel.uiState.collectAsState()
                    val snackbarHostState = remember { SnackbarHostState() }
                    BillImportScreen(
                        uiState = uiState,
                        snackbarHostState = snackbarHostState,
                        onBack = {},
                        onSelectTab = viewModel::selectTab,
                        onSelectSource = viewModel::selectSource,
                        onPickFile = onPickFile,
                        onSelectCustomSheet = viewModel::selectCustomSheet,
                        onUpdateCustomHeaderRow = viewModel::updateCustomHeaderRow,
                        onUpdateCustomMapping = viewModel::updateCustomMapping,
                        onToggleSplitAmountMode = viewModel::toggleSplitAmountMode,
                        onParseCustomMapping = viewModel::parseCustomMappingToPreview,
                        onToggleRowSkip = viewModel::toggleRowSkip,
                        onSkipAllDuplicates = viewModel::skipAllDuplicates,
                        onIncludeAllRows = viewModel::includeAllRows,
                        onSetDuplicateFilter = viewModel::setDuplicateFilter,
                        onMapUnknownCategory = viewModel::mapUnknownCategoryToExisting,
                        onCreateNewUnknownCategory = viewModel::setUnknownCategoryCreateNew,
                        onLeaveUnknownCategoryUncategorized = viewModel::setUnknownCategoryUncategorized,
                        onConfirmImport = viewModel::confirmImport,
                        onResetWizard = viewModel::resetWizard,
                        onRequestRevertBatch = viewModel::requestRevertBatch,
                        onConfirmRevertBatch = viewModel::confirmRevertBatch,
                        onDismissRevertDialog = viewModel::dismissRevertDialog,
                    )
                }
            }
        }
    }
}
