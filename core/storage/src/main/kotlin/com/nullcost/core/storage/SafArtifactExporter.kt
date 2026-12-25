package com.nullcost.core.storage

import java.time.LocalDate
import java.util.Locale

/**
 * Append-only exporter for non-CSV user artifacts under the authorized SAF root (`Documents/NullCost/`):
 * - HD statistics PNG reports into `charts/` (`stats_YYYY_MM.png`, `stats_YYYY_Www.png`, `stats_YYYY.png`)
 * - User-retained receipt screenshots into `receipts/YYYY/MM/`
 *
 * Strictly append-only: existing files are never overwritten or deleted; duplicate filenames receive
 * numeric suffixes (`_1`, `_2`, ...) and all failures return structured results with [SafDirectoryHealth].
 */
class SafArtifactExporter(
    private val storageManager: SafStorageManager,
) {
    /**
     * Validates PNG bytes and [ChartExportRequest.period], then writes the chart PNG strictly
     * append-only into `charts/`.
     */
    fun exportChartPng(request: ChartExportRequest): SafArtifactExportResult {
        val validationError = validateChartRequest(request)
        if (validationError != null) {
            return failedArtifactResult(validationError)
        }

        val desiredFileName = ChartExportPeriod.toCanonicalFileName(request.period)
        val outcome = SafWriteHelper.writeAppendOnlyBytes(
            storageManager = storageManager,
            subdirectory = StorageSubdirectory.CHARTS,
            desiredFileName = desiredFileName,
            mimeType = ReceiptImageFormat.PNG.mimeType,
            bytes = request.pngBytes,
        )
        return outcome.toArtifactResult()
    }

    fun exportChartPng(
        period: ChartExportPeriod,
        pngBytes: ByteArray,
    ): SafArtifactExportResult = exportChartPng(ChartExportRequest(period = period, pngBytes = pngBytes))

    /**
     * Convenience entry point accepting `:feature:stats` `StatsPeriod.exportSlug`
     * (e.g. `stats_2026_05`, `stats_2026_W18`, `stats_2026`).
     */
    fun exportChartPngBySlug(
        exportSlug: String,
        pngBytes: ByteArray,
    ): SafArtifactExportResult {
        val period = ChartExportPeriod.fromExportSlug(exportSlug)
            ?: return failedArtifactResult("统计图表周期标识无效：$exportSlug")
        return exportChartPng(ChartExportRequest(period = period, pngBytes = pngBytes))
    }

    /**
     * Validates year/month, image payload, and image format, sanitizes the file name against path
     * traversal, and writes the receipt screenshot strictly append-only into `receipts/YYYY/MM/`.
     */
    fun exportReceipt(request: ReceiptExportRequest): SafArtifactExportResult {
        val dateError = validateReceiptDate(request.year, request.month)
        if (dateError != null) {
            return failedArtifactResult(dateError)
        }
        if (request.imageBytes.isEmpty()) {
            return failedArtifactResult("凭证图片内容不能为空。")
        }

        val resolvedFormat = resolveReceiptFormat(request)
        if (resolvedFormat.format == null) {
            return failedArtifactResult(resolvedFormat.errorMessage ?: "无法识别凭证图片格式。")
        }

        val safeFileName = normalizeReceiptFileName(
            rawFileName = request.fileName,
            format = resolvedFormat.format,
        )
        val nestedSegments = StorageDirectorySpec.receiptNestedSegments(request.year, request.month)
        val outcome = SafWriteHelper.writeAppendOnlyBytes(
            storageManager = storageManager,
            subdirectory = StorageSubdirectory.RECEIPTS,
            nestedSegments = nestedSegments,
            desiredFileName = safeFileName,
            mimeType = resolvedFormat.format.mimeType,
            bytes = request.imageBytes,
        )
        return outcome.toArtifactResult()
    }

    fun exportReceipt(
        date: LocalDate,
        fileName: String,
        imageBytes: ByteArray,
        format: ReceiptImageFormat? = null,
        mimeType: String? = null,
    ): SafArtifactExportResult = exportReceipt(
        ReceiptExportRequest.forDate(
            date = date,
            fileName = fileName,
            imageBytes = imageBytes,
            format = format,
            mimeType = mimeType,
        ),
    )

    private fun validateChartRequest(request: ChartExportRequest): String? = when {
        request.pngBytes.isEmpty() -> "统计图表 PNG 内容不能为空。"
        !ReceiptImageFormat.hasValidPngHeaderWithPayload(request.pngBytes) ->
            "统计图表内容不是有效的 PNG 图片数据。"
        else -> ChartExportPeriod.validatePeriod(request.period)
    }

    private fun validateReceiptDate(year: Int, month: Int): String? = when {
        year !in StorageDirectorySpec.MIN_SUPPORTED_YEAR..StorageDirectorySpec.MAX_SUPPORTED_YEAR ->
            "凭证归档年份超出支持范围：$year" +
                "（仅支持 ${StorageDirectorySpec.MIN_SUPPORTED_YEAR}..${StorageDirectorySpec.MAX_SUPPORTED_YEAR}）。"
        month !in 1..12 -> "凭证归档月份无效：$month（需在 1..12 之间）。"
        else -> null
    }

    private fun resolveReceiptFormat(request: ReceiptExportRequest): FormatResolution {
        if (request.format != null) {
            return FormatResolution(format = request.format)
        }
        val rawMime = request.mimeType?.trim().orEmpty()
        if (rawMime.isNotEmpty()) {
            val fromMime = ReceiptImageFormat.fromMimeType(rawMime)
            return if (fromMime != null) {
                FormatResolution(format = fromMime)
            } else {
                FormatResolution(
                    errorMessage = "不支持的凭证图片类型：$rawMime，仅支持 JPEG、PNG 或 WebP。",
                )
            }
        }
        val detected = ReceiptImageFormat.detectFromBytes(request.imageBytes)
            ?: ReceiptImageFormat.fromFileName(request.fileName)
        return if (detected != null) {
            FormatResolution(format = detected)
        } else {
            FormatResolution(
                errorMessage = "无法识别凭证图片格式，请提供 JPEG、PNG 或 WebP 图片。",
            )
        }
    }

    private fun failedArtifactResult(errorMessage: String): SafArtifactExportResult =
        SafArtifactExportResult(
            succeeded = false,
            document = null,
            relativePath = null,
            bytesWritten = 0L,
            health = storageManager.checkHealth(),
            errorMessage = errorMessage,
        )

    private fun SafWriteHelper.Outcome.toArtifactResult(): SafArtifactExportResult =
        SafArtifactExportResult(
            succeeded = succeeded,
            document = document,
            relativePath = if (succeeded) document?.relativePath else null,
            bytesWritten = bytesWritten,
            health = health,
            errorMessage = errorMessage,
        )

    private data class FormatResolution(
        val format: ReceiptImageFormat? = null,
        val errorMessage: String? = null,
    )

    companion object {
        private const val RECEIPT_FALLBACK_BASE_NAME: String = "receipt"
        private val KNOWN_IMAGE_EXTENSIONS: Set<String> = setOf(
            "jpg",
            "jpeg",
            "png",
            "webp",
            "gif",
            "bmp",
            "heic",
            "heif",
            "tif",
            "tiff",
        )

        /**
         * Sanitizes [rawFileName] against path traversal/illegal characters and normalizes the
         * trailing extension to match [format]'s canonical extension (`.jpg`, `.png`, `.webp`).
         */
        fun normalizeReceiptFileName(
            rawFileName: String,
            format: ReceiptImageFormat,
        ): String {
            val sanitized = StorageDirectorySpec.sanitizeFileName(
                rawName = rawFileName,
                fallbackBaseName = RECEIPT_FALLBACK_BASE_NAME,
            )
            val (base, extWithDot) = StorageDirectorySpec.splitFileName(sanitized)
            val extLower = extWithDot.removePrefix(".").lowercase(Locale.US)
            val normalizedBase = if (extLower.isNotEmpty() && extLower in KNOWN_IMAGE_EXTENSIONS) {
                base.ifBlank { RECEIPT_FALLBACK_BASE_NAME }
            } else {
                sanitized
            }
            val candidate = "$normalizedBase.${format.canonicalExtension}"
            return StorageDirectorySpec.sanitizeFileName(
                rawName = candidate,
                fallbackBaseName = "$RECEIPT_FALLBACK_BASE_NAME.${format.canonicalExtension}",
            )
        }
    }
}
