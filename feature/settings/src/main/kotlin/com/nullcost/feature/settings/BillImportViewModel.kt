package com.nullcost.feature.settings

import android.content.ContentResolver
import android.database.SQLException
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.parser.CustomBillTablePreview
import com.nullcost.core.parser.CustomColumnMapping
import com.nullcost.core.parser.DuplicateStatus
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure-Kotlin DI ViewModel driving the Historical Bill Import Wizard (WeChat / Alipay / Custom)
 * and the Import Batch History & Manual Soft-Revert screen.
 *
 * All URI I/O, CSV/XLSX parsing, duplicate detection, and Room writes execute strictly off the
 * Main thread on [ioDispatcher], protected by a synchronous CAS busy guard against double-taps.
 */
@Suppress("TooManyFunctions")
class BillImportViewModel(
    private val repository: BillImportRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _uiState = MutableStateFlow(BillImportUiState())
    val uiState: StateFlow<BillImportUiState> = _uiState.asStateFlow()

    private val busyGuard = AtomicBoolean(false)
    private var nextMessageId: Long = 0L
    private var rawCustomFileBytes: ByteArray? = null
    private var rawCustomFileName: String? = null

    init {
        viewModelScope.launch {
            combine(
                repository.observeImportBatches(),
                repository.observeActiveCategories(),
            ) { batches, activeCategories ->
                batches to activeCategories
            }.collect { (batches, activeCategories) ->
                _uiState.update { state ->
                    state.copy(
                        batches = batches,
                        activeCategories = activeCategories,
                    )
                }
            }
        }
    }

    fun selectTab(tab: BillImportTab) {
        _uiState.update { state ->
            if (tab == BillImportTab.WIZARD && state.wizardStep == BillImportWizardStep.COMPLETED) {
                rawCustomFileBytes = null
                rawCustomFileName = null
                state.copy(
                    activeTab = tab,
                    wizardStep = BillImportWizardStep.SELECT_FILE,
                    fileName = null,
                    lastCommitResult = null,
                    errorMessage = null,
                )
            } else {
                state.copy(activeTab = tab)
            }
        }
    }

    fun viewHistoryAfterCommit() {
        rawCustomFileBytes = null
        rawCustomFileName = null
        _uiState.update { state ->
            state.copy(
                activeTab = BillImportTab.HISTORY,
                wizardStep = BillImportWizardStep.SELECT_FILE,
                fileName = null,
                customTablePreview = null,
                customMappingDraft = null,
                preview = null,
                errorMessage = null,
                duplicateFilter = ImportDuplicateFilter.ALL,
                lastCommitResult = null,
            )
        }
    }

    fun clearRawFileCache() {
        rawCustomFileBytes = null
        rawCustomFileName = null
    }

    override fun onCleared() {
        clearRawFileCache()
        super.onCleared()
    }

    fun selectSource(source: BillImportSourceOption) {
        if (busyGuard.get()) return
        rawCustomFileBytes = null
        rawCustomFileName = null
        _uiState.update { state ->
            state.copy(
                selectedSource = source,
                wizardStep = BillImportWizardStep.SELECT_FILE,
                errorMessage = null,
                fileName = null,
                customTablePreview = null,
                customMappingDraft = null,
                preview = null,
                duplicateFilter = ImportDuplicateFilter.ALL,
            )
        }
    }

    fun loadFileFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
    ) {
        val source = _uiState.value.selectedSource
        launchGuarded(busyMessage = "正在读取并解析账单文件…", errorPrefix = "读取账单文件失败") {
            val (displayName, readOutcome) = withContext(ioDispatcher) {
                val name = DataBackupUriIo.queryDisplayName(contentResolver, uri) ?: defaultFileNameFor(source)
                val outcome = DataBackupUriIo.readBoundedBytes(
                    contentResolver = contentResolver,
                    uri = uri,
                    maxBytes = MAX_IMPORT_FILE_BYTES,
                    fileLabel = "账单文件",
                )
                name to outcome
            }
            val bytes = readOutcome.bytes
            if (bytes == null) {
                setWizardError(readOutcome.errorMessage ?: "无法读取所选账单文件")
                return@launchGuarded
            }
            processLoadedFileBytes(source = source, bytes = bytes, fileName = displayName)
        }
    }

    fun loadFileBytes(
        bytes: ByteArray,
        fileName: String,
    ) {
        val source = _uiState.value.selectedSource
        if (bytes.size > MAX_IMPORT_FILE_BYTES) {
            setWizardError("账单文件超出 20 MB 安全体积上限，请拆分后导入")
            return
        }
        launchGuarded(busyMessage = "正在解析账单内容…", errorPrefix = "解析账单失败") {
            val safeName = fileName.trim().ifBlank { defaultFileNameFor(source) }
            processLoadedFileBytes(source = source, bytes = bytes, fileName = safeName)
        }
    }

    fun selectCustomSheet(sheetIndex: Int) {
        val bytes = rawCustomFileBytes ?: return
        val fileName = rawCustomFileName ?: defaultFileNameFor(BillImportSourceOption.CUSTOM)
        launchGuarded(busyMessage = "正在切换工作表…", errorPrefix = "读取工作表失败") {
            inspectCustomBytes(
                bytes = bytes,
                fileName = fileName,
                sheetIndex = sheetIndex,
                headerRowIndexOverride = null,
            )
        }
    }

    fun updateCustomHeaderRow(headerRowIndex: Int) {
        val bytes = rawCustomFileBytes ?: return
        val fileName = rawCustomFileName ?: defaultFileNameFor(BillImportSourceOption.CUSTOM)
        val currentSheetIndex = _uiState.value.customTablePreview?.sheetIndex ?: 0
        val safeHeaderRow = headerRowIndex.coerceAtLeast(0)
        launchGuarded(busyMessage = "正在更新表头行预览…", errorPrefix = "更新表头行失败") {
            inspectCustomBytes(
                bytes = bytes,
                fileName = fileName,
                sheetIndex = currentSheetIndex,
                headerRowIndexOverride = safeHeaderRow,
            )
        }
    }

    fun updateCustomMapping(transform: (CustomColumnMapping) -> CustomColumnMapping) {
        if (busyGuard.get()) return
        _uiState.update { state ->
            val current = state.customMappingDraft ?: return@update state
            state.copy(
                customMappingDraft = transform(current),
                errorMessage = null,
            )
        }
    }

    fun toggleSplitAmountMode(useSplit: Boolean) {
        if (busyGuard.get()) return
        _uiState.update { state ->
            val current = state.customMappingDraft ?: return@update state
            val columnCount = state.customTablePreview?.columnCount ?: 2
            val updated = if (useSplit) {
                val expenseCol = current.expenseAmountColumnIndex
                    ?: current.amountColumnIndex
                    ?: 1.coerceAtMost((columnCount - 1).coerceAtLeast(0))
                val fallbackIncomeCol = if (expenseCol + 1 < columnCount) {
                    expenseCol + 1
                } else if (expenseCol > 0) {
                    expenseCol - 1
                } else {
                    1
                }
                val incomeCol = current.incomeAmountColumnIndex ?: fallbackIncomeCol
                current.copy(
                    amountColumnIndex = null,
                    expenseAmountColumnIndex = expenseCol,
                    incomeAmountColumnIndex = incomeCol,
                )
            } else {
                val amountCol = current.amountColumnIndex
                    ?: current.expenseAmountColumnIndex
                    ?: 1.coerceAtMost((columnCount - 1).coerceAtLeast(0))
                current.copy(
                    amountColumnIndex = amountCol,
                    expenseAmountColumnIndex = null,
                    incomeAmountColumnIndex = null,
                )
            }
            state.copy(customMappingDraft = updated, errorMessage = null)
        }
    }

    fun parseCustomMappingToPreview() {
        val bytes = rawCustomFileBytes
        val fileName = rawCustomFileName
        val mapping = _uiState.value.customMappingDraft
        if (bytes == null || fileName == null || mapping == null) {
            setWizardError("请先选择自定义表格文件并完成列映射配置")
            return
        }
        val issues = mapping.validate()
        if (issues.isNotEmpty()) {
            setWizardError(issues.joinToString("；"))
            return
        }
        launchGuarded(busyMessage = "正在解析自定义表格并检测重复…", errorPrefix = "解析自定义表格失败") {
            val result = withContext(ioDispatcher) {
                repository.prepareCustomPreview(bytes = bytes, fileName = fileName, mapping = mapping)
            }
            applyPreviewResult(fileName = fileName, result = result)
        }
    }

    fun toggleRowSkip(sourceIndex: Int) {
        if (busyGuard.get()) return
        _uiState.update { state ->
            val currentPreview = state.preview ?: return@update state
            val updatedRows = currentPreview.rows.map { row ->
                if (row.sourceIndex == sourceIndex) row.copy(skipImport = !row.skipImport) else row
            }
            state.copy(preview = currentPreview.copy(rows = updatedRows), errorMessage = null)
        }
    }

    fun skipAllDuplicates() {
        if (busyGuard.get()) return
        _uiState.update { state ->
            val currentPreview = state.preview ?: return@update state
            val updatedRows = currentPreview.rows.map { row ->
                if (row.duplicateAssessment.status != DuplicateStatus.UNIQUE) {
                    row.copy(skipImport = true)
                } else {
                    row
                }
            }
            state.copy(preview = currentPreview.copy(rows = updatedRows))
        }
    }

    fun includeAllRows() {
        if (busyGuard.get()) return
        _uiState.update { state ->
            val currentPreview = state.preview ?: return@update state
            val updatedRows = currentPreview.rows.map { row -> row.copy(skipImport = false) }
            state.copy(preview = currentPreview.copy(rows = updatedRows))
        }
    }

    fun setDuplicateFilter(filter: ImportDuplicateFilter) {
        _uiState.update { it.copy(duplicateFilter = filter) }
    }

    fun mapUnknownCategoryToExisting(key: UnknownCategoryKey, categoryId: Long) {
        if (busyGuard.get()) return
        updateUnknownCategoryResolution(key) {
            CategoryResolutionAction.MapToExisting(categoryId)
        }
    }

    fun setUnknownCategoryCreateNew(key: UnknownCategoryKey) {
        if (busyGuard.get()) return
        updateUnknownCategoryResolution(key) { group ->
            CategoryResolutionAction.CreateNew(
                name = group.sourceCategoryName,
                type = group.targetCategoryType,
                iconKey = group.suggestedIconKey,
                colorArgb = group.suggestedColorArgb,
            )
        }
    }

    fun setUnknownCategoryUncategorized(key: UnknownCategoryKey) {
        if (busyGuard.get()) return
        updateUnknownCategoryResolution(key) {
            CategoryResolutionAction.LeaveUncategorized
        }
    }

    fun backToCustomMapping() {
        if (busyGuard.get()) return
        _uiState.update { state ->
            if (state.customTablePreview != null) {
                state.copy(
                    wizardStep = BillImportWizardStep.CUSTOM_MAPPING,
                    preview = null,
                    errorMessage = null,
                    duplicateFilter = ImportDuplicateFilter.ALL,
                )
            } else {
                state.copy(
                    wizardStep = BillImportWizardStep.SELECT_FILE,
                    preview = null,
                    errorMessage = null,
                    duplicateFilter = ImportDuplicateFilter.ALL,
                )
            }
        }
    }

    fun resetWizard() {
        if (busyGuard.get()) return
        rawCustomFileBytes = null
        rawCustomFileName = null
        _uiState.update { state ->
            state.copy(
                wizardStep = BillImportWizardStep.SELECT_FILE,
                errorMessage = null,
                fileName = null,
                customTablePreview = null,
                customMappingDraft = null,
                preview = null,
                duplicateFilter = ImportDuplicateFilter.ALL,
                lastCommitResult = null,
            )
        }
    }

    fun confirmImport() {
        val preview = _uiState.value.preview ?: return
        if (preview.selectedImportCount <= 0) {
            reportError("请至少保留 1 笔待导入流水")
            return
        }
        launchGuarded(busyMessage = "正在写入历史流水…", errorPrefix = "历史账单导入失败") {
            val result = withContext(ioDispatcher) {
                repository.commitImport(preview)
            }
            result.fold(
                onSuccess = { commitResult ->
                    rawCustomFileBytes = null
                    rawCustomFileName = null
                    val createdSummary = if (commitResult.createdCategoryNames.isNotEmpty()) {
                        "，并新建分类 ${commitResult.createdCategoryNames.size} 个"
                    } else {
                        ""
                    }
                    val message = "批次 #${commitResult.batchId} 已导入 ${commitResult.importedCount} 笔历史流水" +
                        "（跳过重复 ${commitResult.skippedDuplicateCount} 笔$createdSummary）"
                    _uiState.update { state ->
                        state.copy(
                            wizardStep = BillImportWizardStep.COMPLETED,
                            preview = null,
                            customTablePreview = null,
                            customMappingDraft = null,
                            errorMessage = null,
                            lastCommitResult = commitResult,
                            feedbackMessage = message,
                            feedbackMessageId = nextFeedbackId(),
                        )
                    }
                },
                onFailure = { error ->
                    setWizardError(error.message ?: "历史账单导入失败")
                },
            )
        }
    }

    fun requestRevertBatch(batch: ImportBatch) {
        if (batch.isReverted || busyGuard.get()) return
        _uiState.update { it.copy(pendingRevertBatch = batch) }
    }

    fun dismissRevertDialog() {
        _uiState.update { it.copy(pendingRevertBatch = null) }
    }

    fun confirmRevertBatch() {
        val pending = _uiState.value.pendingRevertBatch ?: return
        launchGuarded(busyMessage = "正在撤销导入批次…", errorPrefix = "撤销导入批次失败") {
            _uiState.update { it.copy(pendingRevertBatch = null) }
            val result = withContext(ioDispatcher) {
                repository.revertImportBatch(pending.id)
            }
            result.fold(
                onSuccess = { revertResult ->
                    val message = "已撤销批次 #${revertResult.batchId}，" +
                        "共软删除 ${revertResult.softDeletedCount} 笔流水至回收站（不影响当前账户余额）"
                    _uiState.update { state ->
                        state.copy(
                            feedbackMessage = message,
                            feedbackMessageId = nextFeedbackId(),
                        )
                    }
                },
                onFailure = { error ->
                    reportError(error.message ?: "撤销导入批次失败")
                },
            )
        }
    }

    fun reportError(message: String) {
        _uiState.update { state ->
            state.copy(
                feedbackMessage = message,
                feedbackMessageId = nextFeedbackId(),
            )
        }
    }

    fun clearFeedbackMessage(messageId: Long) {
        _uiState.update { state ->
            if (state.feedbackMessageId == messageId) {
                state.copy(feedbackMessage = null)
            } else {
                state
            }
        }
    }

    private suspend fun processLoadedFileBytes(
        source: BillImportSourceOption,
        bytes: ByteArray,
        fileName: String,
    ) {
        when (source) {
            BillImportSourceOption.WECHAT -> {
                val result = withContext(ioDispatcher) {
                    repository.prepareWeChatPreview(bytes = bytes, fileName = fileName)
                }
                applyPreviewResult(fileName = fileName, result = result)
            }

            BillImportSourceOption.ALIPAY -> {
                val result = withContext(ioDispatcher) {
                    repository.prepareAlipayPreview(bytes = bytes, fileName = fileName)
                }
                applyPreviewResult(fileName = fileName, result = result)
            }

            BillImportSourceOption.CUSTOM -> {
                inspectCustomBytes(
                    bytes = bytes,
                    fileName = fileName,
                    sheetIndex = 0,
                    headerRowIndexOverride = null,
                )
            }
        }
    }

    private suspend fun inspectCustomBytes(
        bytes: ByteArray,
        fileName: String,
        sheetIndex: Int,
        headerRowIndexOverride: Int?,
    ) {
        val result = withContext(ioDispatcher) {
            repository.inspectCustomTable(
                bytes = bytes,
                fileName = fileName,
                sheetIndex = sheetIndex,
                headerRowIndexOverride = headerRowIndexOverride,
            )
        }
        result.fold(
            onSuccess = { tablePreview ->
                rawCustomFileBytes = bytes
                rawCustomFileName = fileName
                val draft = tablePreview.suggestedMapping ?: buildFallbackCustomMapping(tablePreview)
                _uiState.update { state ->
                    state.copy(
                        fileName = fileName,
                        wizardStep = BillImportWizardStep.CUSTOM_MAPPING,
                        customTablePreview = tablePreview,
                        customMappingDraft = draft,
                        preview = null,
                        errorMessage = null,
                    )
                }
            },
            onFailure = { error ->
                setWizardError(error.message ?: "无法解析自定义表格文件")
            },
        )
    }

    private fun applyPreviewResult(
        fileName: String,
        result: Result<BillImportSessionPreview>,
    ) {
        result.fold(
            onSuccess = { sessionPreview ->
                _uiState.update { state ->
                    state.copy(
                        fileName = fileName,
                        wizardStep = BillImportWizardStep.PREVIEW,
                        preview = sessionPreview,
                        duplicateFilter = ImportDuplicateFilter.ALL,
                        errorMessage = null,
                    )
                }
            },
            onFailure = { error ->
                setWizardError(error.message ?: "账单解析失败")
            },
        )
    }

    private fun updateUnknownCategoryResolution(
        key: UnknownCategoryKey,
        resolver: (UnknownCategoryGroup) -> CategoryResolutionAction,
    ) {
        _uiState.update { state ->
            val currentPreview = state.preview ?: return@update state
            val updatedGroups = currentPreview.unknownCategories.map { group ->
                if (group.key == key) group.copy(resolution = resolver(group)) else group
            }
            state.copy(preview = currentPreview.copy(unknownCategories = updatedGroups))
        }
    }

    private fun setWizardError(message: String) {
        _uiState.update { state ->
            state.copy(
                errorMessage = message,
                feedbackMessage = message,
                feedbackMessageId = nextFeedbackId(),
            )
        }
    }

    private fun launchGuarded(
        busyMessage: String,
        errorPrefix: String,
        block: suspend () -> Unit,
    ) {
        if (!busyGuard.compareAndSet(false, true)) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = busyMessage, errorMessage = null) }
            try {
                block()
            } catch (error: IllegalArgumentException) {
                setWizardError("$errorPrefix：${error.message ?: "参数异常"}")
            } catch (error: IllegalStateException) {
                setWizardError("$errorPrefix：${error.message ?: "状态异常"}")
            } catch (error: IOException) {
                setWizardError("$errorPrefix：${error.message ?: "文件读写异常"}")
            } catch (error: SecurityException) {
                setWizardError("$errorPrefix：${error.message ?: "文件访问受限"}")
            } catch (error: SQLException) {
                setWizardError("$errorPrefix：${error.message ?: "数据库写入异常"}")
            } finally {
                busyGuard.set(false)
                _uiState.update { it.copy(isBusy = false, busyMessage = null) }
            }
        }
    }

    private fun nextFeedbackId(): Long {
        nextMessageId += 1L
        return nextMessageId
    }

    private fun buildFallbackCustomMapping(tablePreview: CustomBillTablePreview): CustomColumnMapping {
        val lastCol = (tablePreview.columnCount - 1).coerceAtLeast(0)
        return CustomColumnMapping(
            dateColumnIndex = 0,
            amountColumnIndex = 1.coerceAtMost(lastCol),
            headerRowIndex = tablePreview.suggestedHeaderRowIndex,
            dataStartRowIndex = tablePreview.suggestedHeaderRowIndex + 1,
            sheetIndex = tablePreview.sheetIndex,
        )
    }

    private fun defaultFileNameFor(source: BillImportSourceOption): String = when (source) {
        BillImportSourceOption.WECHAT -> "wechat_bill.csv"
        BillImportSourceOption.ALIPAY -> "alipay_bill.csv"
        BillImportSourceOption.CUSTOM -> "custom_bill.csv"
    }

    companion object {
        fun factory(
            repository: BillImportRepository,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(BillImportViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return BillImportViewModel(
                    repository = repository,
                    ioDispatcher = ioDispatcher,
                ) as T
            }
        }
    }
}
