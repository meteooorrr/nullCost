package com.nullcost.feature.stats

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.storage.SafHealthStatus
import com.nullcost.core.ui.theme.NullCostThemePreset
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates offscreen HD PNG rendering on [renderDispatcher] and dual-path export on
 * [ioDispatcher]:
 * 1. Primary append-only SAF `charts/` path via [SafArtifactExporter.exportChartPngBySlug].
 * 2. System Save fallback via an injectable [StatsReportSystemSaveSink] (or Android
 *    `CreateDocument("image/png")` URI writer).
 */
class StatsReportExportCoordinator(
    private val renderer: StatsReportPngRenderer = StatsReportPngRenderer(),
    private val safArtifactExporter: SafArtifactExporter? = null,
    private val renderDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val hasSafExporter: Boolean
        get() = safArtifactExporter != null

    suspend fun renderReport(request: StatsReportRenderRequest): StatsReportRenderedPng =
        withContext(renderDispatcher) {
            renderer.render(request)
        }

    suspend fun exportToSafCharts(request: StatsReportRenderRequest): StatsReportExportOutcome {
        val exporter = safArtifactExporter
            ?: return StatsReportExportOutcome(
                succeeded = false,
                target = StatsReportExportTarget.SAF_CHARTS,
                fileName = request.exportSpec.fileName,
                hideAmounts = request.hideAmounts,
                message = "尚未连接公开存储目录，请使用「另存为 PNG」保存到本地文件。",
            )

        val rendered = runCatching { renderReport(request) }.getOrElse { error ->
            return StatsReportExportOutcome(
                succeeded = false,
                target = StatsReportExportTarget.SAF_CHARTS,
                fileName = request.exportSpec.fileName,
                hideAmounts = request.hideAmounts,
                message = "生成报表图片失败：${error.message ?: "渲染异常"}",
            )
        }

        val result = withContext(ioDispatcher) {
            exporter.exportChartPngBySlug(
                exportSlug = rendered.spec.exportSlug,
                pngBytes = rendered.pngBytes,
            )
        }

        return if (result.succeeded) {
            val savedPath = result.relativePath ?: rendered.spec.safRelativePath
            val savedName = result.actualFileName ?: rendered.spec.fileName
            val suffix = if (request.hideAmounts) "（已隐藏金额）" else ""
            StatsReportExportOutcome(
                succeeded = true,
                target = StatsReportExportTarget.SAF_CHARTS,
                fileName = savedName,
                relativePath = savedPath,
                bytesWritten = result.bytesWritten,
                hideAmounts = request.hideAmounts,
                message = "已导出报表$suffix：$savedPath",
                safHealth = result.health,
            )
        } else {
            val health = result.health
            val detail = result.errorMessage ?: health.guidance.reason
            val message = if (health.status != SafHealthStatus.HEALTHY) {
                "${health.guidance.title}：$detail"
            } else {
                "导出报表失败：$detail"
            }
            StatsReportExportOutcome(
                succeeded = false,
                target = StatsReportExportTarget.SAF_CHARTS,
                fileName = rendered.spec.fileName,
                bytesWritten = 0L,
                hideAmounts = request.hideAmounts,
                message = message,
                safHealth = health,
            )
        }
    }

    suspend fun exportToSystemSave(
        request: StatsReportRenderRequest,
        sink: StatsReportSystemSaveSink,
    ): StatsReportExportOutcome {
        val rendered = runCatching { renderReport(request) }.getOrElse { error ->
            return StatsReportExportOutcome(
                succeeded = false,
                target = StatsReportExportTarget.SYSTEM_SAVE,
                fileName = request.exportSpec.fileName,
                hideAmounts = request.hideAmounts,
                message = "生成报表图片失败：${error.message ?: "渲染异常"}",
            )
        }

        val saveResult = withContext(ioDispatcher) {
            runCatching { sink.save(rendered.spec, rendered.pngBytes) }
                .fold(onSuccess = { it }, onFailure = { Result.failure(it) })
        }

        return saveResult.fold(
            onSuccess = { rawLabel ->
                val savedLabel = rawLabel.trim().ifEmpty { rendered.spec.fileName }
                val suffix = if (request.hideAmounts) "（已隐藏金额）" else ""
                StatsReportExportOutcome(
                    succeeded = true,
                    target = StatsReportExportTarget.SYSTEM_SAVE,
                    fileName = savedLabel,
                    relativePath = null,
                    bytesWritten = rendered.pngBytes.size.toLong(),
                    hideAmounts = request.hideAmounts,
                    message = "已保存报表$suffix：$savedLabel",
                )
            },
            onFailure = { error ->
                StatsReportExportOutcome(
                    succeeded = false,
                    target = StatsReportExportTarget.SYSTEM_SAVE,
                    fileName = rendered.spec.fileName,
                    bytesWritten = 0L,
                    hideAmounts = request.hideAmounts,
                    message = "保存报表失败：${error.message ?: "无法写入目标文件"}",
                )
            },
        )
    }

    companion object {
        /**
         * Writes rendered PNG bytes to a user-selected `CreateDocument("image/png")` [uri]
         * via [Context.getContentResolver].
         */
        fun writePngBytesToUri(
            context: Context,
            uri: Uri,
            spec: StatsReportExportSpec,
            pngBytes: ByteArray,
        ): Result<String> {
            val resolver = context.contentResolver
            return try {
                val outputStream = openTruncatedOutputStream(resolver = resolver, uri = uri)
                    ?: return Result.failure(IOException("无法打开系统保存输出流"))
                outputStream.use { stream ->
                    stream.write(pngBytes)
                    stream.flush()
                }
                val displayName = resolveDocumentDisplayName(context = context, uri = uri)
                    ?: spec.fileName
                Result.success(displayName)
            } catch (error: IOException) {
                Result.failure(IOException(error.message ?: "文件写入失败", error))
            } catch (error: SecurityException) {
                Result.failure(SecurityException(error.message ?: "缺少目标文件写入权限", error))
            }
        }

        private fun openTruncatedOutputStream(
            resolver: ContentResolver,
            uri: Uri,
        ): OutputStream? {
            val truncated = try {
                resolver.openOutputStream(uri, "wt")
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: UnsupportedOperationException) {
                null
            } catch (_: IOException) {
                null
            }
            return truncated ?: resolver.openOutputStream(uri)
        }

        private fun resolveDocumentDisplayName(
            context: Context,
            uri: Uri,
        ): String? = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val colIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (colIndex >= 0) cursor.getString(colIndex)?.trim()?.takeIf { it.isNotEmpty() } else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}

/**
 * User actions targeting the HD PNG report export dialog and dual-path export pipeline.
 */
sealed interface StatsExportAction {
    data class OpenDialog(
        val defaultMaskAmounts: Boolean,
        val themePreset: NullCostThemePreset = NullCostThemePreset.DEFAULT,
    ) : StatsExportAction
    data object DismissDialog : StatsExportAction
    data class SetMaskAmounts(val maskAmounts: Boolean) : StatsExportAction
    data object ExportToSafCharts : StatsExportAction
    data class ExportToSystemSave(
        val sink: StatsReportSystemSaveSink,
        val requestOverride: StatsReportRenderRequest? = null,
    ) : StatsExportAction
    data class BeginSystemSavePicker(
        val onLaunchPicker: (StatsReportExportSpec) -> Unit,
    ) : StatsExportAction
    data class CompleteSystemSavePicker(
        val sink: StatsReportSystemSaveSink,
    ) : StatsExportAction
    data class CancelSystemSavePicker(
        val errorMessage: String? = null,
    ) : StatsExportAction
    data class ReportMessage(
        val message: String,
        val succeeded: Boolean = false,
    ) : StatsExportAction
    data class ConsumeStatusMessage(val messageId: Long) : StatsExportAction
}

/**
 * Stateful export controller owned by [StatsViewModel] with CAS double-tap protection,
 * configuration-change-safe pending system-save snapshot storage, and monotonic Snackbar IDs.
 */
internal class StatsReportExportController(
    private val scope: CoroutineScope,
    private val coordinator: StatsReportExportCoordinator,
    private val generatedAtProvider: () -> LocalDateTime = LocalDateTime::now,
) {
    private val exportInFlight = AtomicBoolean(false)
    private val messageIdGenerator = AtomicLong(0L)
    private var pendingSystemSaveRequest: StatsReportRenderRequest? = null
    private val _state = MutableStateFlow(StatsReportExportUiState())
    val state: StateFlow<StatsReportExportUiState> = _state.asStateFlow()

    fun handle(
        action: StatsExportAction,
        uiState: StatsUiState,
    ) {
        when (action) {
            is StatsExportAction.OpenDialog -> handleOpenDialog(action, uiState)
            StatsExportAction.DismissDialog -> handleDismissDialog()
            is StatsExportAction.SetMaskAmounts -> handleSetMaskAmounts(action)
            StatsExportAction.ExportToSafCharts -> handleExportToSafCharts(uiState)
            is StatsExportAction.ExportToSystemSave -> handleExportToSystemSave(action, uiState)
            is StatsExportAction.BeginSystemSavePicker -> handleBeginSystemSavePicker(action, uiState)
            is StatsExportAction.CompleteSystemSavePicker -> handleCompleteSystemSavePicker(action)
            is StatsExportAction.CancelSystemSavePicker -> handleCancelSystemSavePicker(action)
            is StatsExportAction.ReportMessage -> publishStatusMessage(action.message, action.succeeded)
            is StatsExportAction.ConsumeStatusMessage -> handleConsumeStatusMessage(action)
        }
    }

    private fun handleOpenDialog(
        action: StatsExportAction.OpenDialog,
        uiState: StatsUiState,
    ) {
        if (!uiState.isLoading && !exportInFlight.get()) {
            _state.update {
                it.copy(
                    isDialogOpen = true,
                    maskAmounts = action.defaultMaskAmounts,
                    themePreset = action.themePreset,
                )
            }
        }
    }

    private fun handleDismissDialog() {
        if (!exportInFlight.get()) {
            pendingSystemSaveRequest = null
            _state.update {
                it.copy(
                    isDialogOpen = false,
                    isAwaitingSystemSavePicker = false,
                )
            }
        }
    }

    private fun handleSetMaskAmounts(action: StatsExportAction.SetMaskAmounts) {
        if (!exportInFlight.get() && pendingSystemSaveRequest == null) {
            _state.update { it.copy(maskAmounts = action.maskAmounts) }
        }
    }

    private fun handleExportToSafCharts(uiState: StatsUiState) {
        val request = StatsReportRenderRequest.fromUiState(
            uiState = uiState,
            hideAmounts = _state.value.maskAmounts,
            generatedAt = generatedAtProvider(),
            themePreset = _state.value.themePreset,
        )
        launchExport(target = StatsReportExportTarget.SAF_CHARTS) {
            coordinator.exportToSafCharts(request)
        }
    }

    private fun handleExportToSystemSave(
        action: StatsExportAction.ExportToSystemSave,
        uiState: StatsUiState,
    ) {
        val request = action.requestOverride ?: StatsReportRenderRequest.fromUiState(
            uiState = uiState,
            hideAmounts = _state.value.maskAmounts,
            generatedAt = generatedAtProvider(),
            themePreset = _state.value.themePreset,
        )
        launchExport(target = StatsReportExportTarget.SYSTEM_SAVE) {
            coordinator.exportToSystemSave(request = request, sink = action.sink)
        }
    }

    private fun handleBeginSystemSavePicker(
        action: StatsExportAction.BeginSystemSavePicker,
        uiState: StatsUiState,
    ) {
        if (exportInFlight.get() || pendingSystemSaveRequest != null) return
        val snapshot = StatsReportRenderRequest.fromUiState(
            uiState = uiState,
            hideAmounts = _state.value.maskAmounts,
            generatedAt = generatedAtProvider(),
            themePreset = _state.value.themePreset,
        )
        pendingSystemSaveRequest = snapshot
        _state.update { it.copy(isAwaitingSystemSavePicker = true) }
        action.onLaunchPicker(snapshot.exportSpec)
    }

    private fun handleCompleteSystemSavePicker(action: StatsExportAction.CompleteSystemSavePicker) {
        val pending = pendingSystemSaveRequest
        pendingSystemSaveRequest = null
        _state.update { it.copy(isAwaitingSystemSavePicker = false) }
        if (pending != null) {
            launchExport(target = StatsReportExportTarget.SYSTEM_SAVE) {
                coordinator.exportToSystemSave(request = pending, sink = action.sink)
            }
        }
    }

    private fun handleCancelSystemSavePicker(action: StatsExportAction.CancelSystemSavePicker) {
        pendingSystemSaveRequest = null
        _state.update { it.copy(isAwaitingSystemSavePicker = false) }
        action.errorMessage?.let { message ->
            publishStatusMessage(message = message, succeeded = false)
        }
    }

    private fun publishStatusMessage(
        message: String,
        succeeded: Boolean,
    ) {
        val nextId = messageIdGenerator.incrementAndGet()
        _state.update {
            it.copy(
                isDialogOpen = false,
                isAwaitingSystemSavePicker = false,
                statusMessageId = nextId,
                statusMessage = message,
                lastExportSucceeded = succeeded,
            )
        }
    }

    private fun handleConsumeStatusMessage(action: StatsExportAction.ConsumeStatusMessage) {
        _state.update { current ->
            if (current.statusMessageId == action.messageId) {
                current.copy(statusMessage = null)
            } else {
                current
            }
        }
    }

    private fun launchExport(
        target: StatsReportExportTarget,
        block: suspend () -> StatsReportExportOutcome,
    ) {
        if (!exportInFlight.compareAndSet(false, true)) return
        _state.update {
            it.copy(
                isExporting = true,
                activeTarget = target,
            )
        }
        scope.launch {
            try {
                val outcome = block()
                val nextId = messageIdGenerator.incrementAndGet()
                _state.update { current ->
                    current.copy(
                        isDialogOpen = false,
                        isExporting = false,
                        activeTarget = null,
                        safHealth = outcome.safHealth ?: current.safHealth,
                        statusMessageId = nextId,
                        statusMessage = outcome.message,
                        lastExportSucceeded = outcome.succeeded,
                    )
                }
            } finally {
                exportInFlight.set(false)
                _state.update { current ->
                    if (current.isExporting) {
                        current.copy(isExporting = false, activeTarget = null)
                    } else {
                        current
                    }
                }
            }
        }
    }
}
