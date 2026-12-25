package com.nullcost.feature.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.parser.CustomColumnMapping
import com.nullcost.core.ui.LocalSuppressNextPrivacyRelock
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.ConfirmActionDialog

const val BILL_IMPORT_SCREEN_TAG: String = "bill_import_screen"
const val BILL_IMPORT_TAB_WIZARD_TAG: String = "bill_import_tab_wizard"
const val BILL_IMPORT_TAB_HISTORY_TAG: String = "bill_import_tab_history"
const val BILL_IMPORT_SOURCE_WECHAT_TAG: String = "bill_import_source_wechat"
const val BILL_IMPORT_SOURCE_ALIPAY_TAG: String = "bill_import_source_alipay"
const val BILL_IMPORT_SOURCE_CUSTOM_TAG: String = "bill_import_source_custom"
const val BILL_IMPORT_NO_BALANCE_BANNER_TAG: String = "bill_import_no_balance_banner"
const val BILL_IMPORT_PICK_FILE_BUTTON_TAG: String = "bill_import_pick_file_button"
const val BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG: String = "bill_import_custom_mapping_list"
const val BILL_IMPORT_CUSTOM_PARSE_BUTTON_TAG: String = "bill_import_custom_parse_button"
const val BILL_IMPORT_PREVIEW_LIST_TAG: String = "bill_import_preview_list"
const val BILL_IMPORT_COMMIT_BUTTON_TAG: String = "bill_import_commit_button"
const val BILL_IMPORT_SKIP_ALL_DUP_BUTTON_TAG: String = "bill_import_skip_all_dup_button"
const val BILL_IMPORT_INCLUDE_ALL_BUTTON_TAG: String = "bill_import_include_all_button"
const val BILL_IMPORT_COMPLETED_CARD_TAG: String = "bill_import_completed_card"
const val BILL_IMPORT_VIEW_HISTORY_BUTTON_TAG: String = "bill_import_view_history_button"
const val BILL_IMPORT_CONTINUE_BUTTON_TAG: String = "bill_import_continue_button"
const val BILL_IMPORT_HISTORY_LIST_TAG: String = "bill_import_history_list"

fun billImportFilterTag(filter: ImportDuplicateFilter): String = "bill_import_filter_${filter.name.lowercase()}"

fun billImportRowTag(sourceIndex: Int): String = "bill_import_row_$sourceIndex"

fun billImportRowCheckboxTag(sourceIndex: Int): String = "bill_import_row_skip_$sourceIndex"

fun billImportUnknownCategoryTag(sourceCategoryName: String): String =
    "bill_import_unknown_cat_${sourceCategoryName.trim()}"

fun billImportUnknownMapTag(sourceCategoryName: String): String =
    "bill_import_unknown_map_${sourceCategoryName.trim()}"

fun billImportUnknownCreateTag(sourceCategoryName: String): String =
    "bill_import_unknown_create_${sourceCategoryName.trim()}"

fun billImportUnknownUncategorizedTag(sourceCategoryName: String): String =
    "bill_import_unknown_uncat_${sourceCategoryName.trim()}"

fun billImportBatchCardTag(batchId: Long): String = "bill_import_batch_card_$batchId"

fun billImportBatchRevertButtonTag(batchId: Long): String = "bill_import_batch_revert_$batchId"

fun billImportCustomSheetChipTag(sheetIndex: Int): String = "bill_import_custom_sheet_$sheetIndex"

private const val MISSING_BILL_PICKER_ERROR: String =
    "未找到可用的系统文件选择器，请检查系统文档应用是否启用。"

private val BILL_IMPORT_MIME_TYPES: Array<String> = arrayOf(
    "text/csv",
    "text/comma-separated-values",
    "application/csv",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-excel",
    "text/plain",
    "*/*",
)

@Composable
private fun rememberBillImportFilePicker(
    viewModel: BillImportViewModel,
    onPickFileOverride: (() -> Unit)?,
): () -> Unit {
    val context = LocalContext.current
    val suppressNextPrivacyRelock = LocalSuppressNextPrivacyRelock.current
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.loadFileFromUri(context.contentResolver, uri)
        }
    }
    return {
        if (onPickFileOverride != null) {
            onPickFileOverride()
        } else {
            try {
                suppressNextPrivacyRelock()
                openDocumentLauncher.launch(BILL_IMPORT_MIME_TYPES)
            } catch (_: ActivityNotFoundException) {
                viewModel.reportError(MISSING_BILL_PICKER_ERROR)
            }
        }
    }
}

@Composable
fun BillImportRoute(
    repository: BillImportRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPickFileOverride: (() -> Unit)? = null,
    viewModel: BillImportViewModel = viewModel(
        factory = BillImportViewModel.factory(repository),
    ),
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val launchFilePicker = rememberBillImportFilePicker(
        viewModel = viewModel,
        onPickFileOverride = onPickFileOverride,
    )

    val isInsideWizardSubStep =
        uiState.activeTab == BillImportTab.WIZARD &&
            uiState.wizardStep != BillImportWizardStep.SELECT_FILE

    val handleNavigateBack: () -> Unit = {
        if (isInsideWizardSubStep) {
            when (uiState.wizardStep) {
                BillImportWizardStep.PREVIEW -> viewModel.backToCustomMapping()
                BillImportWizardStep.CUSTOM_MAPPING,
                BillImportWizardStep.COMPLETED,
                -> viewModel.resetWizard()
                BillImportWizardStep.SELECT_FILE -> {
                    viewModel.resetWizard()
                    onBack()
                }
            }
        } else {
            viewModel.resetWizard()
            onBack()
        }
    }

    BackHandler(enabled = isInsideWizardSubStep, onBack = handleNavigateBack)

    LaunchedEffect(uiState.feedbackMessageId, uiState.feedbackMessage) {
        val message = uiState.feedbackMessage
        if (message != null) {
            val id = uiState.feedbackMessageId
            snackbarHostState.showSnackbar(message = message)
            viewModel.clearFeedbackMessage(id)
        }
    }

    BillImportScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onBack = handleNavigateBack,
        onSelectTab = viewModel::selectTab,
        onSelectSource = viewModel::selectSource,
        onPickFile = launchFilePicker,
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
        onViewHistoryAfterCommit = viewModel::viewHistoryAfterCommit,
        onRequestRevertBatch = viewModel::requestRevertBatch,
        onConfirmRevertBatch = viewModel::confirmRevertBatch,
        onDismissRevertDialog = viewModel::dismissRevertDialog,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillImportScreen(
    uiState: BillImportUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectTab: (BillImportTab) -> Unit,
    onSelectSource: (BillImportSourceOption) -> Unit,
    onPickFile: () -> Unit,
    onSelectCustomSheet: (Int) -> Unit,
    onUpdateCustomHeaderRow: (Int) -> Unit,
    onUpdateCustomMapping: ((CustomColumnMapping) -> CustomColumnMapping) -> Unit,
    onToggleSplitAmountMode: (Boolean) -> Unit,
    onParseCustomMapping: () -> Unit,
    onToggleRowSkip: (Int) -> Unit,
    onSkipAllDuplicates: () -> Unit,
    onIncludeAllRows: () -> Unit,
    onSetDuplicateFilter: (ImportDuplicateFilter) -> Unit,
    onMapUnknownCategory: (UnknownCategoryKey, Long) -> Unit,
    onCreateNewUnknownCategory: (UnknownCategoryKey) -> Unit,
    onLeaveUnknownCategoryUncategorized: (UnknownCategoryKey) -> Unit,
    onConfirmImport: () -> Unit,
    onResetWizard: () -> Unit,
    onViewHistoryAfterCommit: () -> Unit = {
        onResetWizard()
        onSelectTab(BillImportTab.HISTORY)
    },
    onRequestRevertBatch: (ImportBatch) -> Unit,
    onConfirmRevertBatch: () -> Unit,
    onDismissRevertDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(BILL_IMPORT_SCREEN_TAG),
        topBar = { BillImportTopBar(onBack = onBack) },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            val preview = uiState.preview
            if (uiState.activeTab == BillImportTab.WIZARD &&
                uiState.wizardStep == BillImportWizardStep.PREVIEW &&
                preview != null
            ) {
                PreviewBottomActionBar(
                    preview = preview,
                    isBusy = uiState.isBusy,
                    onConfirmImport = onConfirmImport,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            BillImportTabSwitcher(
                activeTab = uiState.activeTab,
                batchCount = uiState.batches.size,
                onSelectTab = onSelectTab,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.lg, vertical = spacing.sm),
            )

            if (uiState.isBusy) {
                BillImportBusyIndicator(busyMessage = uiState.busyMessage)
            }

            BillImportTabBody(
                uiState = uiState,
                onSelectTab = onSelectTab,
                onSelectSource = onSelectSource,
                onPickFile = onPickFile,
                onSelectCustomSheet = onSelectCustomSheet,
                onUpdateCustomHeaderRow = onUpdateCustomHeaderRow,
                onUpdateCustomMapping = onUpdateCustomMapping,
                onToggleSplitAmountMode = onToggleSplitAmountMode,
                onParseCustomMapping = onParseCustomMapping,
                onToggleRowSkip = onToggleRowSkip,
                onSkipAllDuplicates = onSkipAllDuplicates,
                onIncludeAllRows = onIncludeAllRows,
                onSetDuplicateFilter = onSetDuplicateFilter,
                onMapUnknownCategory = onMapUnknownCategory,
                onCreateNewUnknownCategory = onCreateNewUnknownCategory,
                onLeaveUnknownCategoryUncategorized = onLeaveUnknownCategoryUncategorized,
                onResetWizard = onResetWizard,
                onViewHistoryAfterCommit = onViewHistoryAfterCommit,
                onRequestRevertBatch = onRequestRevertBatch,
                modifier = Modifier.weight(1f),
            )
        }
    }

    uiState.pendingRevertBatch?.let { batch ->
        RevertBatchConfirmDialog(
            batch = batch,
            onConfirm = onConfirmRevertBatch,
            onDismiss = onDismissRevertDialog,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BillImportTopBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text(text = "历史账单导入") },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag(SETTINGS_BACK_BUTTON_TAG),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                )
            }
        },
    )
}

@Composable
private fun BillImportBusyIndicator(busyMessage: String?) {
    val spacing = NullCostTheme.spacing
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    busyMessage?.let { message ->
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs),
        )
    }
}

@Composable
private fun RevertBatchConfirmDialog(
    batch: ImportBatch,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmActionDialog(
        title = "撤销导入批次 #${batch.id}？",
        message = "该批次（原导入 ${batch.importedCount} 笔）中仍有效的历史流水将全部软删除移入回收站，" +
            "可在回收站中恢复；未关联账户的历史流水绝不影响当前账户余额。",
        confirmLabel = "确认撤销整批",
        isDestructive = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun BillImportTabSwitcher(
    activeTab: BillImportTab,
    batchCount: Int,
    onSelectTab: (BillImportTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val historyLabel = if (batchCount > 0) "导入记录 ($batchCount)" else "导入记录"
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        SegmentedButton(
            selected = activeTab == BillImportTab.WIZARD,
            onClick = { onSelectTab(BillImportTab.WIZARD) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            modifier = Modifier.testTag(BILL_IMPORT_TAB_WIZARD_TAG),
        ) {
            Text(
                text = "导入向导",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SegmentedButton(
            selected = activeTab == BillImportTab.HISTORY,
            onClick = { onSelectTab(BillImportTab.HISTORY) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            modifier = Modifier.testTag(BILL_IMPORT_TAB_HISTORY_TAG),
        ) {
            Text(
                text = historyLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BillImportTabBody(
    uiState: BillImportUiState,
    onSelectTab: (BillImportTab) -> Unit,
    onSelectSource: (BillImportSourceOption) -> Unit,
    onPickFile: () -> Unit,
    onSelectCustomSheet: (Int) -> Unit,
    onUpdateCustomHeaderRow: (Int) -> Unit,
    onUpdateCustomMapping: ((CustomColumnMapping) -> CustomColumnMapping) -> Unit,
    onToggleSplitAmountMode: (Boolean) -> Unit,
    onParseCustomMapping: () -> Unit,
    onToggleRowSkip: (Int) -> Unit,
    onSkipAllDuplicates: () -> Unit,
    onIncludeAllRows: () -> Unit,
    onSetDuplicateFilter: (ImportDuplicateFilter) -> Unit,
    onMapUnknownCategory: (UnknownCategoryKey, Long) -> Unit,
    onCreateNewUnknownCategory: (UnknownCategoryKey) -> Unit,
    onLeaveUnknownCategoryUncategorized: (UnknownCategoryKey) -> Unit,
    onResetWizard: () -> Unit,
    onViewHistoryAfterCommit: () -> Unit,
    onRequestRevertBatch: (ImportBatch) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (uiState.activeTab) {
        BillImportTab.WIZARD -> when (uiState.wizardStep) {
            BillImportWizardStep.SELECT_FILE -> BillImportSourceStep(
                selectedSource = uiState.selectedSource,
                isBusy = uiState.isBusy,
                errorMessage = uiState.errorMessage,
                onSelectSource = onSelectSource,
                onPickFile = onPickFile,
                modifier = modifier,
            )

            BillImportWizardStep.CUSTOM_MAPPING -> {
                val tablePreview = uiState.customTablePreview
                val mappingDraft = uiState.customMappingDraft
                if (tablePreview != null && mappingDraft != null) {
                    BillImportCustomMappingStep(
                        fileName = uiState.fileName.orEmpty(),
                        tablePreview = tablePreview,
                        mapping = mappingDraft,
                        isBusy = uiState.isBusy,
                        errorMessage = uiState.errorMessage,
                        onSelectSheet = onSelectCustomSheet,
                        onUpdateHeaderRow = onUpdateCustomHeaderRow,
                        onUpdateMapping = onUpdateCustomMapping,
                        onToggleSplitAmountMode = onToggleSplitAmountMode,
                        onParsePreview = onParseCustomMapping,
                        modifier = modifier,
                    )
                } else {
                    BillImportSourceStep(
                        selectedSource = uiState.selectedSource,
                        isBusy = uiState.isBusy,
                        errorMessage = uiState.errorMessage,
                        onSelectSource = onSelectSource,
                        onPickFile = onPickFile,
                        modifier = modifier,
                    )
                }
            }

            BillImportWizardStep.PREVIEW -> {
                val preview = uiState.preview
                if (preview != null) {
                    BillImportPreviewStep(
                        preview = preview,
                        duplicateFilter = uiState.duplicateFilter,
                        activeCategories = uiState.activeCategories,
                        isBusy = uiState.isBusy,
                        onToggleRowSkip = onToggleRowSkip,
                        onSkipAllDuplicates = onSkipAllDuplicates,
                        onIncludeAllRows = onIncludeAllRows,
                        onSetDuplicateFilter = onSetDuplicateFilter,
                        onMapUnknownCategory = onMapUnknownCategory,
                        onCreateNewUnknownCategory = onCreateNewUnknownCategory,
                        onLeaveUnknownCategoryUncategorized = onLeaveUnknownCategoryUncategorized,
                        modifier = modifier,
                    )
                }
            }

            BillImportWizardStep.COMPLETED -> {
                val commitResult = uiState.lastCommitResult
                if (commitResult != null) {
                    BillImportCompletedStep(
                        result = commitResult,
                        onViewHistory = onViewHistoryAfterCommit,
                        onContinueImport = onResetWizard,
                        modifier = modifier,
                    )
                }
            }
        }

        BillImportTab.HISTORY -> BillImportHistoryTab(
            batches = uiState.batches,
            isBusy = uiState.isBusy,
            onRequestRevert = onRequestRevertBatch,
            onGoToWizard = { onSelectTab(BillImportTab.WIZARD) },
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BillImportUnavailableScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(BILL_IMPORT_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "历史账单导入") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag(SETTINGS_BACK_BUTTON_TAG),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                text = "历史账单导入服务尚未装配",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "当前入口未注入历史账单导入仓库，请在应用容器装配 BillImportRepository 后使用。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
