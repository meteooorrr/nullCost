package com.nullcost.core.storage

import java.time.LocalDate
import java.util.Locale

/**
 * Period specification for exporting HD statistics PNG reports into `charts/`.
 *
 * Naming strictly aligns with `:feature:stats` (`StatsPeriod.exportSlug`) and [StorageDirectorySpec]:
 * - [Weekly]  -> `stats_YYYY_Www.png`
 * - [Monthly] -> `stats_YYYY_MM.png`
 * - [Yearly]  -> `stats_YYYY.png`
 */
sealed interface ChartExportPeriod {
    data class Weekly(
        val isoWeekYear: Int,
        val isoWeek: Int,
    ) : ChartExportPeriod

    data class Monthly(
        val year: Int,
        val month: Int,
    ) : ChartExportPeriod

    data class Yearly(
        val year: Int,
    ) : ChartExportPeriod

    companion object {
        private val YEARLY_SLUG_REGEX: Regex = Regex("""^stats_(\d{4})$""")
        private val MONTHLY_SLUG_REGEX: Regex = Regex("""^stats_(\d{4})_(\d{2})$""")
        private val WEEKLY_SLUG_REGEX: Regex = Regex("""^stats_(\d{4})_[Ww](\d{2})$""")

        /**
         * Parses a canonical `StatsPeriod.exportSlug` (e.g. `stats_2026_05`, `stats_2026_W18`,
         * `stats_2026`, with optional trailing `.png`) into a validated [ChartExportPeriod].
         * Returns `null` if the slug does not match or contains an out-of-range year/month/week.
         */
        fun fromExportSlug(exportSlug: String): ChartExportPeriod? {
            val trimmed = exportSlug.trim()
            val normalized = if (trimmed.endsWith(".png", ignoreCase = true)) {
                trimmed.dropLast(4)
            } else {
                trimmed
            }
            val candidate = parseRawSlug(normalized) ?: return null
            return candidate.takeIf { validatePeriod(it) == null }
        }

        internal fun validatePeriod(period: ChartExportPeriod): String? = when (period) {
            is Yearly -> validateYear(period.year)
            is Monthly -> validateYear(period.year) ?: validateMonth(period.month)
            is Weekly -> validateYear(period.isoWeekYear) ?: validateIsoWeek(period.isoWeek)
        }

        internal fun toCanonicalFileName(period: ChartExportPeriod): String = when (period) {
            is Yearly -> StorageDirectorySpec.yearlyChartFileName(period.year)
            is Monthly -> StorageDirectorySpec.monthlyChartFileName(period.year, period.month)
            is Weekly -> StorageDirectorySpec.weeklyChartFileName(period.isoWeekYear, period.isoWeek)
        }

        private fun parseRawSlug(normalized: String): ChartExportPeriod? {
            WEEKLY_SLUG_REGEX.matchEntire(normalized)?.let { match ->
                return Weekly(
                    isoWeekYear = match.groupValues[1].toInt(),
                    isoWeek = match.groupValues[2].toInt(),
                )
            }
            MONTHLY_SLUG_REGEX.matchEntire(normalized)?.let { match ->
                return Monthly(
                    year = match.groupValues[1].toInt(),
                    month = match.groupValues[2].toInt(),
                )
            }
            YEARLY_SLUG_REGEX.matchEntire(normalized)?.let { match ->
                return Yearly(year = match.groupValues[1].toInt())
            }
            return null
        }

        private fun validateYear(year: Int): String? =
            if (year in StorageDirectorySpec.MIN_SUPPORTED_YEAR..StorageDirectorySpec.MAX_SUPPORTED_YEAR) {
                null
            } else {
                "统计图表年份超出支持范围：$year" +
                    "（仅支持 ${StorageDirectorySpec.MIN_SUPPORTED_YEAR}..${StorageDirectorySpec.MAX_SUPPORTED_YEAR}）。"
            }

        private fun validateMonth(month: Int): String? =
            if (month in 1..12) null else "统计图表月份无效：$month（需在 1..12 之间）。"

        private fun validateIsoWeek(isoWeek: Int): String? =
            if (isoWeek in 1..53) null else "统计图表 ISO 周数无效：$isoWeek（需在 1..53 之间）。"
    }
}

/**
 * Request payload to export a rendered statistics chart PNG into `charts/`.
 */
class ChartExportRequest(
    val period: ChartExportPeriod,
    val pngBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChartExportRequest) return false
        return period == other.period && pngBytes.contentEquals(other.pngBytes)
    }

    override fun hashCode(): Int = 31 * period.hashCode() + pngBytes.contentHashCode()

    override fun toString(): String =
        "ChartExportRequest(period=$period, pngBytesSize=${pngBytes.size})"
}

/**
 * Supported image formats for user-retained receipt screenshots under `receipts/YYYY/MM/`.
 */
enum class ReceiptImageFormat(
    val mimeType: String,
    val canonicalExtension: String,
    val acceptedExtensions: Set<String>,
) {
    JPEG(
        mimeType = "image/jpeg",
        canonicalExtension = "jpg",
        acceptedExtensions = setOf("jpg", "jpeg"),
    ),
    PNG(
        mimeType = "image/png",
        canonicalExtension = "png",
        acceptedExtensions = setOf("png"),
    ),
    WEBP(
        mimeType = "image/webp",
        canonicalExtension = "webp",
        acceptedExtensions = setOf("webp"),
    ),
    ;

    companion object {
        private val PNG_SIGNATURE: ByteArray = byteArrayOf(
            0x89.toByte(),
            0x50,
            0x4E,
            0x47,
            0x0D,
            0x0A,
            0x1A,
            0x0A,
        )

        fun fromMimeType(mimeType: String?): ReceiptImageFormat? {
            val normalized = mimeType?.trim()?.lowercase(Locale.US)?.substringBefore(';')?.trim()
                ?: return null
            return when (normalized) {
                "image/jpeg", "image/jpg" -> JPEG
                "image/png" -> PNG
                "image/webp" -> WEBP
                else -> null
            }
        }

        fun fromFileName(fileName: String?): ReceiptImageFormat? {
            val trimmed = fileName?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val (_, extWithDot) = StorageDirectorySpec.splitFileName(trimmed)
            if (extWithDot.isEmpty()) return null
            val extLower = extWithDot.removePrefix(".").lowercase(Locale.US)
            return entries.firstOrNull { extLower in it.acceptedExtensions }
        }

        fun detectFromBytes(bytes: ByteArray): ReceiptImageFormat? = when {
            isPngMagic(bytes) -> PNG
            isJpegMagic(bytes) -> JPEG
            isWebpMagic(bytes) -> WEBP
            else -> null
        }

        internal fun hasValidPngHeaderWithPayload(bytes: ByteArray): Boolean =
            bytes.size > PNG_SIGNATURE.size && isPngMagic(bytes)

        private fun isPngMagic(bytes: ByteArray): Boolean {
            if (bytes.size < PNG_SIGNATURE.size) return false
            for (i in PNG_SIGNATURE.indices) {
                if (bytes[i] != PNG_SIGNATURE[i]) return false
            }
            return true
        }

        private fun isJpegMagic(bytes: ByteArray): Boolean =
            bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()

        private fun isWebpMagic(bytes: ByteArray): Boolean =
            bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
    }
}

/**
 * Request payload to archive a user-retained receipt screenshot under `receipts/YYYY/MM/`.
 */
class ReceiptExportRequest(
    val year: Int,
    val month: Int,
    val fileName: String,
    val imageBytes: ByteArray,
    val format: ReceiptImageFormat? = null,
    val mimeType: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReceiptExportRequest) return false
        return year == other.year &&
            month == other.month &&
            fileName == other.fileName &&
            format == other.format &&
            mimeType == other.mimeType &&
            imageBytes.contentEquals(other.imageBytes)
    }

    override fun hashCode(): Int {
        var result = year
        result = 31 * result + month
        result = 31 * result + fileName.hashCode()
        result = 31 * result + imageBytes.contentHashCode()
        result = 31 * result + (format?.hashCode() ?: 0)
        result = 31 * result + (mimeType?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "ReceiptExportRequest(year=$year, month=$month, fileName=$fileName, " +
            "format=$format, mimeType=$mimeType, imageBytesSize=${imageBytes.size})"

    companion object {
        fun forDate(
            date: LocalDate,
            fileName: String,
            imageBytes: ByteArray,
            format: ReceiptImageFormat? = null,
            mimeType: String? = null,
        ): ReceiptExportRequest = ReceiptExportRequest(
            year = date.year,
            month = date.monthValue,
            fileName = fileName,
            imageBytes = imageBytes,
            format = format,
            mimeType = mimeType,
        )
    }
}

/**
 * Outcome of exporting a single append-only artifact (chart PNG or receipt screenshot) to SAF.
 *
 * For receipts, [relativePath] (e.g. `receipts/2026/05/receipt_xxx.jpg`) can be persisted directly
 * into `Transaction.receiptRelativePath`.
 */
data class SafArtifactExportResult(
    val succeeded: Boolean,
    val document: SafDocumentHandle? = null,
    val relativePath: String? = document?.relativePath,
    val bytesWritten: Long = 0L,
    val health: SafDirectoryHealth,
    val errorMessage: String? = null,
) {
    val actualFileName: String?
        get() = document?.displayName
}
