package com.nullcost.core.storage

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Canonical fixed subdirectories under the user-authorized SAF root (`Documents/NullCost/`).
 */
enum class StorageSubdirectory(
    val directoryName: String,
    val displayLabel: String,
    val purposeDescription: String,
) {
    RECORDS(
        directoryName = StorageDirectorySpec.RECORDS_DIR,
        displayLabel = "年度账单 CSV",
        purposeDescription = "按年份同步的 UTF-8 BOM 明文 CSV（如 2026.csv）",
    ),
    BACKUPS(
        directoryName = StorageDirectorySpec.BACKUPS_DIR,
        displayLabel = "完整迁移备份",
        purposeDescription = "换机迁移一键完整备份包（nullcost_backup_YYYYMMDD_HHMMSS.zip）",
    ),
    CHARTS(
        directoryName = StorageDirectorySpec.CHARTS_DIR,
        displayLabel = "统计图表",
        purposeDescription = "导出的周/月/年统计高清 PNG 图片",
    ),
    IMPORTS(
        directoryName = StorageDirectorySpec.IMPORTS_DIR,
        displayLabel = "待导入账单",
        purposeDescription = "存放待导入的微信、支付宝或自定义历史账单",
    ),
    RECEIPTS(
        directoryName = StorageDirectorySpec.RECEIPTS_DIR,
        displayLabel = "凭证截图",
        purposeDescription = "主动留存的记账截图附件，按 receipts/YYYY/MM/ 分层存放",
    ),
    ;

    companion object {
        fun fromDirectoryName(name: String): StorageSubdirectory? =
            entries.firstOrNull { it.directoryName == name }
    }
}

/**
 * Canonical subdirectories and append-only file naming specification under the user-authorized SAF root
 * (recommended: `Documents/NullCost/`).
 *
 * All directories are strictly append-only: nullCost never auto-deletes historical records, backups, charts,
 * or receipt attachments.
 */
object StorageDirectorySpec {
    const val RECOMMENDED_ROOT_NAME: String = "NullCost"
    const val RECOMMENDED_ROOT_RELATIVE_PATH: String = "Documents/NullCost"
    const val RECORDS_DIR: String = "records"
    const val BACKUPS_DIR: String = "backups"
    const val CHARTS_DIR: String = "charts"
    const val IMPORTS_DIR: String = "imports"
    const val RECEIPTS_DIR: String = "receipts"

    const val MIN_SUPPORTED_YEAR: Int = 1970
    const val MAX_SUPPORTED_YEAR: Int = 2100

    private const val MIN_ISO_WEEK: Int = 1
    private const val MAX_ISO_WEEK: Int = 53
    private const val MAX_SANITIZED_NAME_LENGTH: Int = 120
    private const val DEFAULT_FALLBACK_NAME: String = "file"
    private const val RECEIPT_FALLBACK_NAME: String = "receipt"

    private val BACKUP_TIMESTAMP_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
    private val INVALID_FILENAME_CHAR_REGEX: Regex = Regex("""[/\\:*?"<>|]""")
    private val MULTIPLE_UNDERSCORES_REGEX: Regex = Regex("""_{2,}""")

    val REQUIRED_SUBDIRECTORIES: List<String> = listOf(
        RECORDS_DIR,
        BACKUPS_DIR,
        CHARTS_DIR,
        IMPORTS_DIR,
        RECEIPTS_DIR,
    )

    fun yearlyCsvFileName(year: Int): String {
        requireValidYear(year)
        return "$year.csv"
    }

    fun backupBundleFileName(timestamp: LocalDateTime): String {
        requireValidYear(timestamp.year)
        return "nullcost_backup_${timestamp.format(BACKUP_TIMESTAMP_FORMATTER)}.zip"
    }

    fun monthlyChartFileName(year: Int, month: Int): String {
        requireValidYear(year)
        requireValidMonth(month)
        return String.format(Locale.US, "stats_%04d_%02d.png", year, month)
    }

    fun yearlyChartFileName(year: Int): String {
        requireValidYear(year)
        return String.format(Locale.US, "stats_%04d.png", year)
    }

    fun weeklyChartFileName(isoWeekYear: Int, isoWeek: Int): String {
        requireValidYear(isoWeekYear)
        require(isoWeek in MIN_ISO_WEEK..MAX_ISO_WEEK) {
            "ISO week must be in $MIN_ISO_WEEK..$MAX_ISO_WEEK, got $isoWeek."
        }
        return String.format(Locale.US, "stats_%04d_W%02d.png", isoWeekYear, isoWeek)
    }

    fun receiptDirectorySegments(year: Int, month: Int): List<String> =
        listOf(RECEIPTS_DIR) + receiptNestedSegments(year, month)

    fun receiptNestedSegments(year: Int, month: Int): List<String> {
        requireValidYear(year)
        requireValidMonth(month)
        return listOf(
            String.format(Locale.US, "%04d", year),
            String.format(Locale.US, "%02d", month),
        )
    }

    fun receiptRelativePath(year: Int, month: Int, fileName: String): String {
        val segments = receiptDirectorySegments(year, month)
        val safeName = sanitizeFileName(fileName, fallbackBaseName = RECEIPT_FALLBACK_NAME)
        return (segments + safeName).joinToString("/")
    }

    fun sanitizeFileName(rawName: String, fallbackBaseName: String = DEFAULT_FALLBACK_NAME): String {
        val safeFallback = sanitizeRawSegment(fallbackBaseName).ifEmpty { DEFAULT_FALLBACK_NAME }
        val cleaned = sanitizeRawSegment(rawName).ifEmpty { safeFallback }
        return truncatePreservingExtension(cleaned, MAX_SANITIZED_NAME_LENGTH)
    }

    fun resolveUniqueAppendOnlyFileName(
        desiredFileName: String,
        existingFileNames: Set<String>,
    ): String {
        val safeDesired = sanitizeFileName(desiredFileName)
        val existingLower = existingFileNames.mapTo(HashSet(existingFileNames.size)) {
            it.lowercase(Locale.US)
        }
        if (safeDesired.lowercase(Locale.US) !in existingLower) {
            return safeDesired
        }

        val (baseName, extensionWithDot) = splitFileName(safeDesired)
        var suffix = 1
        while (true) {
            val candidate = "${baseName}_$suffix$extensionWithDot"
            if (candidate.lowercase(Locale.US) !in existingLower) {
                return candidate
            }
            suffix += 1
        }
    }

    internal fun splitFileName(fileName: String): Pair<String, String> {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot > 0 && lastDot < fileName.lastIndex) {
            fileName.substring(0, lastDot) to fileName.substring(lastDot)
        } else {
            fileName to ""
        }
    }

    private fun sanitizeRawSegment(raw: String): String {
        val withoutControlChars = buildString(raw.length) {
            for (ch in raw) {
                if (ch.code >= 0x20 && ch.code != 0x7F) {
                    append(ch)
                }
            }
        }
        var normalized = INVALID_FILENAME_CHAR_REGEX.replace(withoutControlChars, "_")
        while (normalized.contains("..")) {
            normalized = normalized.replace("..", "")
        }
        normalized = MULTIPLE_UNDERSCORES_REGEX.replace(normalized, "_")
        return normalized.trim { ch -> ch.isWhitespace() || ch == '.' || ch == '_' }
    }

    private fun truncatePreservingExtension(fileName: String, maxLength: Int): String {
        if (fileName.length <= maxLength) {
            return fileName
        }
        val (base, ext) = splitFileName(fileName)
        if (ext.length >= maxLength) {
            return fileName.take(maxLength)
                .trimEnd { ch -> ch.isWhitespace() || ch == '.' || ch == '_' }
                .ifEmpty { DEFAULT_FALLBACK_NAME.take(maxLength) }
        }
        val allowedBaseLength = maxLength - ext.length
        val trimmedBase = base.take(allowedBaseLength)
            .trimEnd { ch -> ch.isWhitespace() || ch == '.' || ch == '_' }
            .ifEmpty { DEFAULT_FALLBACK_NAME.take(allowedBaseLength) }
        return "$trimmedBase$ext"
    }
}

private fun requireValidYear(year: Int) {
    require(year in StorageDirectorySpec.MIN_SUPPORTED_YEAR..StorageDirectorySpec.MAX_SUPPORTED_YEAR) {
        "Year must be in ${StorageDirectorySpec.MIN_SUPPORTED_YEAR}..${StorageDirectorySpec.MAX_SUPPORTED_YEAR}, " +
            "got $year."
    }
}

private fun requireValidMonth(month: Int) {
    require(month in 1..12) {
        "Month must be in 1..12, got $month."
    }
}
