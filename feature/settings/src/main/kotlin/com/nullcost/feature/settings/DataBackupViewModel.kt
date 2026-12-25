package com.nullcost.feature.settings

import android.content.ContentResolver
import android.content.Intent
import android.database.SQLException
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.storage.MigrationBackupSecurityLimits
import com.nullcost.core.storage.SafDirectoryHealth
import com.nullcost.core.storage.SafHealthStatus
import com.nullcost.core.storage.SafReauthorizationGuidance
import com.nullcost.core.storage.StorageSubdirectory
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Verified incoming backup bundle waiting for explicit user confirmation before full restore.
 */
data class PendingBackupRestore(
    val sourceDisplayName: String,
    val preview: MigrationBackupPreview,
    val zipBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PendingBackupRestore) return false
        return sourceDisplayName == other.sourceDisplayName &&
            preview == other.preview &&
            zipBytes.contentEquals(other.zipBytes)
    }

    override fun hashCode(): Int {
        var result = sourceDisplayName.hashCode()
        result = 31 * result + preview.hashCode()
        result = 31 * result + zipBytes.contentHashCode()
        return result
    }
}

/**
 * In-memory backup ZIP held in [DataBackupViewModel] across configuration changes while the
 * system `ACTION_CREATE_DOCUMENT` picker is open.
 */
internal data class PendingManualBackupSave(
    val suggestedFileName: String,
    val zipBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PendingManualBackupSave) return false
        return suggestedFileName == other.suggestedFileName && zipBytes.contentEquals(other.zipBytes)
    }

    override fun hashCode(): Int = 31 * suggestedFileName.hashCode() + zipBytes.contentHashCode()
}

/**
 * Immutable UI state for the Data Storage, Yearly CSV Export & Migration Backup/Restore screen.
 */
data class DataBackupUiState(
    val safHealth: SafDirectoryHealth,
    val existingBackupFiles: List<String> = emptyList(),
    val isBusy: Boolean = false,
    val lastBackupSummary: String? = null,
    val lastCsvExportSummary: String? = null,
    val pendingRestore: PendingBackupRestore? = null,
    val feedbackMessage: String? = null,
    val feedbackMessageId: Long = 0L,
)

/**
 * Pure-Kotlin DI ViewModel driving SAF directory health/binding, yearly CSV exports,
 * one-click append-only migration backups, and verified full restores.
 *
 * All SAF Binder IPC, document URI reads/writes, and ZIP/SHA-256 verification execute strictly
 * off the Main thread on [ioDispatcher] / [computeDispatcher] with `isBusy` reset guaranteed in
 * `finally`.
 */
class DataBackupViewModel(
    private val repository: MigrationBackupRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DataBackupUiState(safHealth = initialLoadingHealth()))
    val uiState: StateFlow<DataBackupUiState> = _uiState.asStateFlow()

    private var nextMessageId: Long = 0L
    private var pendingManualSave: PendingManualBackupSave? = null

    init {
        refreshSafStatus()
    }

    internal fun hasPendingManualSave(): Boolean = pendingManualSave != null

    fun buildOpenDocumentTreeIntent(): Intent = repository.buildOpenDocumentTreeIntent()

    fun refreshSafStatus() {
        launchGuarded(errorPrefix = "刷新目录状态失败") {
            val (health, backups) = withContext(ioDispatcher) {
                repository.checkSafHealth() to repository.listSafBackups()
            }
            _uiState.update { state ->
                state.copy(safHealth = health, existingBackupFiles = backups)
            }
        }
    }

    fun onSafDirectorySelected(treeUriString: String) {
        launchGuarded(errorPrefix = "绑定公开目录失败") {
            val (result, backups) = withContext(ioDispatcher) {
                val bindResult = repository.bindSafDirectory(treeUriString)
                bindResult to repository.listSafBackups()
            }
            val message = if (result.succeeded) {
                val createdInfo = if (result.createdSubdirectories.isNotEmpty()) {
                    "（已自动补建 ${result.createdSubdirectories.size} 个规范子目录）"
                } else {
                    ""
                }
                "已绑定公开目录「${result.health.rootDisplayName ?: "NullCost"}」$createdInfo"
            } else {
                result.errorMessage ?: result.health.guidance.reason
            }
            _uiState.update { state ->
                state.copy(
                    safHealth = result.health,
                    existingBackupFiles = backups,
                    feedbackMessage = message,
                    feedbackMessageId = nextFeedbackId(),
                )
            }
        }
    }

    fun repairMissingSubdirectories() {
        launchGuarded(errorPrefix = "修复规范子目录失败") {
            val (updated, backups) = withContext(ioDispatcher) {
                repository.repairSafSubdirectories() to repository.listSafBackups()
            }
            val message = if (updated.isHealthy) {
                "规范子目录已全部补建就绪"
            } else {
                updated.guidance.reason
            }
            _uiState.update { state ->
                state.copy(
                    safHealth = updated,
                    existingBackupFiles = backups,
                    feedbackMessage = message,
                    feedbackMessageId = nextFeedbackId(),
                )
            }
        }
    }

    fun exportYearlyCsvs() {
        launchGuarded(errorPrefix = "导出年度 CSV 失败") {
            val result = repository.exportYearlyCsvs()
            val summary = when {
                !result.succeeded -> null
                result.files.isEmpty() -> "当前没有可导出的有效账目记录"
                else ->
                    "已导出 ${result.files.size} 个年度文件（共 ${result.totalRecordCount} 笔流水）：" +
                        result.files.mapNotNull { it.actualFileName }.joinToString("、")
            }
            val message = if (result.succeeded) {
                summary ?: "年度 CSV 导出完成"
            } else {
                result.errorMessage ?: result.health.guidance.reason
            }
            _uiState.update { state ->
                state.copy(
                    safHealth = result.health,
                    lastCsvExportSummary = summary ?: state.lastCsvExportSummary,
                    feedbackMessage = message,
                    feedbackMessageId = nextFeedbackId(),
                )
            }
        }
    }

    fun createSafMigrationBackup() {
        launchGuarded(errorPrefix = "生成迁移备份失败") {
            val result = repository.createMigrationBackup()
            val backups = withContext(ioDispatcher) { repository.listSafBackups() }
            val counts = result.manifest?.recordCounts
            val summary = if (result.succeeded && counts != null) {
                "已写入 backups/${result.suggestedFileName}" +
                    "（${counts.transactions} 笔流水含回收站 ${counts.deletedTransactions} 笔，共 ${counts.totalTableRows} 条记录）"
            } else {
                null
            }
            val message = if (result.succeeded) {
                "迁移备份已生成：${result.suggestedFileName}"
            } else {
                result.errorMessage ?: result.health.guidance.reason
            }
            _uiState.update { state ->
                state.copy(
                    safHealth = result.health,
                    existingBackupFiles = backups,
                    lastBackupSummary = summary ?: state.lastBackupSummary,
                    feedbackMessage = message,
                    feedbackMessageId = nextFeedbackId(),
                )
            }
        }
    }

    /**
     * Captures and encodes a backup ZIP off-main, caches it inside the ViewModel so it survives
     * configuration changes while the system Save-As dialog is open, and invokes [onReady] with
     * the suggested filename to launch `CreateDocument`.
     */
    fun prepareBackupForManualSave(
        onReady: (suggestedFileName: String) -> Unit,
    ) {
        var readyFileName: String? = null
        launchGuarded(
            errorPrefix = "生成迁移备份失败",
            onAfterResetBusy = { readyFileName?.let(onReady) },
        ) {
            val prepared = repository.prepareManualSaveBackup()
            pendingManualSave = PendingManualBackupSave(
                suggestedFileName = prepared.suggestedFileName,
                zipBytes = prepared.encoded.zipBytes,
            )
            readyFileName = prepared.suggestedFileName
        }
    }

    /**
     * Writes the ViewModel-cached manual backup ZIP to [uri] on [ioDispatcher] and clears the cache.
     */
    fun writePendingManualBackupToUri(
        contentResolver: ContentResolver,
        uri: Uri,
    ) {
        val pending = pendingManualSave ?: return
        pendingManualSave = null
        launchGuarded(errorPrefix = "另存为迁移备份失败") {
            val (saved, resolvedName) = withContext(ioDispatcher) {
                val ok = DataBackupUriIo.writeBytes(contentResolver, uri, pending.zipBytes)
                val name = DataBackupUriIo.queryDisplayName(contentResolver, uri) ?: pending.suggestedFileName
                ok to name
            }
            val message = if (saved) {
                "迁移备份已另存为：$resolvedName"
            } else {
                "另存为迁移备份失败，请重试"
            }
            _uiState.update { state ->
                state.copy(
                    lastBackupSummary = if (saved) message else state.lastBackupSummary,
                    feedbackMessage = message,
                    feedbackMessageId = nextFeedbackId(),
                )
            }
        }
    }

    fun clearPendingManualBackupSave() {
        pendingManualSave = null
    }

    /**
     * Reads [uri] with a strict byte cap on [ioDispatcher], then runs full ZIP/SHA-256/integrity
     * verification on [computeDispatcher] before presenting the confirmation dialog.
     */
    fun inspectBackupFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
    ) {
        launchGuarded(errorPrefix = "读取备份包失败") {
            val (displayName, readOutcome) = withContext(ioDispatcher) {
                val name = DataBackupUriIo.queryDisplayName(contentResolver, uri) ?: "backup.zip"
                val outcome = DataBackupUriIo.readBoundedBytes(
                    contentResolver = contentResolver,
                    uri = uri,
                    maxBytes = MigrationBackupSecurityLimits.DEFAULT_MAX_ZIP_BYTES,
                )
                name to outcome
            }
            val bytes = readOutcome.bytes
            if (bytes == null) {
                reportError(readOutcome.errorMessage ?: "无法读取所选备份包")
                return@launchGuarded
            }
            verifyAndPresentBackup(zipBytes = bytes, sourceDisplayName = displayName)
        }
    }

    fun inspectBackupForRestore(zipBytes: ByteArray, sourceDisplayName: String) {
        launchGuarded(errorPrefix = "校验备份包失败") {
            verifyAndPresentBackup(zipBytes = zipBytes, sourceDisplayName = sourceDisplayName)
        }
    }

    fun dismissPendingRestore() {
        _uiState.update { it.copy(pendingRestore = null) }
    }

    fun confirmPendingRestore() {
        val pending = _uiState.value.pendingRestore ?: return
        launchGuarded(errorPrefix = "迁移备份恢复失败") {
            _uiState.update { it.copy(pendingRestore = null) }
            val result = repository.restoreMigrationBackup(pending.zipBytes)
            val (updatedHealth, backups) = withContext(ioDispatcher) {
                repository.checkSafHealth() to repository.listSafBackups()
            }
            val message = if (result.succeeded) {
                val restored = result.restoredCounts
                val safetyNote = if (result.safetySnapshot?.created == true) {
                    "（已自动保存恢复前安全快照）"
                } else {
                    ""
                }
                "已全量恢复 ${restored?.transactions ?: 0} 笔流水与 " +
                    "${restored?.accounts ?: 0} 个账户$safetyNote"
            } else {
                result.errorMessage ?: "迁移备份恢复失败"
            }
            _uiState.update { state ->
                state.copy(
                    safHealth = updatedHealth,
                    existingBackupFiles = backups,
                    feedbackMessage = message,
                    feedbackMessageId = nextFeedbackId(),
                )
            }
        }
    }

    fun reportError(message: String) {
        _uiState.update { state ->
            state.copy(
                feedbackMessage = message,
                feedbackMessageId = ++nextMessageId,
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

    private suspend fun verifyAndPresentBackup(
        zipBytes: ByteArray,
        sourceDisplayName: String,
    ) {
        val displayName = sourceDisplayName.ifBlank { "所选备份包.zip" }
        val result = withContext(computeDispatcher) {
            repository.inspectBackup(zipBytes)
        }
        when (result) {
            is MigrationBackupInspectResult.Verified -> {
                _uiState.update { state ->
                    state.copy(
                        pendingRestore = PendingBackupRestore(
                            sourceDisplayName = displayName,
                            preview = result.preview,
                            zipBytes = zipBytes,
                        ),
                    )
                }
            }

            is MigrationBackupInspectResult.Invalid -> {
                _uiState.update { state ->
                    state.copy(
                        pendingRestore = null,
                        feedbackMessage = "备份校验未通过：${result.message}",
                        feedbackMessageId = ++nextMessageId,
                    )
                }
            }
        }
    }

    private fun launchGuarded(
        errorPrefix: String,
        onAfterResetBusy: () -> Unit = {},
        block: suspend () -> Unit,
    ) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                block()
            } catch (error: IllegalArgumentException) {
                reportError("$errorPrefix：${error.message ?: "参数异常"}")
            } catch (error: IllegalStateException) {
                reportError("$errorPrefix：${error.message ?: "状态异常"}")
            } catch (error: IOException) {
                reportError("$errorPrefix：${error.message ?: "读写异常"}")
            } catch (error: SecurityException) {
                reportError("$errorPrefix：${error.message ?: "权限受限"}")
            } catch (error: SQLException) {
                reportError("$errorPrefix：${error.message ?: "数据库异常"}")
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
            onAfterResetBusy()
        }
    }

    private fun nextFeedbackId(): Long {
        nextMessageId += 1L
        return nextMessageId
    }

    companion object {
        fun factory(
            repository: MigrationBackupRepository,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(DataBackupViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return DataBackupViewModel(
                        repository = repository,
                        ioDispatcher = ioDispatcher,
                        computeDispatcher = computeDispatcher,
                    ) as T
                }
            }

        private fun initialLoadingHealth(): SafDirectoryHealth = SafDirectoryHealth(
            status = SafHealthStatus.NOT_BOUND,
            binding = null,
            rootDisplayName = null,
            existingSubdirectories = emptyList(),
            missingSubdirectories = StorageSubdirectory.entries,
            guidance = SafReauthorizationGuidance(
                title = "正在检查公开目录状态",
                reason = "正在读取 SAF 目录授权与规范子目录状态…",
                actionLabel = "选择并绑定目录",
                requiresReauthorization = false,
                canAutoRepairSubdirectories = false,
            ),
        )
    }
}
