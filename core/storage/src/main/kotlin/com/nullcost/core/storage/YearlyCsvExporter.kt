package com.nullcost.core.storage

import com.nullcost.core.model.Transaction
import java.time.DateTimeException

/**
 * Exports ledger transactions grouped by occurrence year into UTF-8 BOM plain-text CSV files
 * (`records/2024.csv`, `records/2025.csv`, ...) inside the user-authorized SAF directory.
 *
 * Strictly append-only: existing files are never overwritten or deleted; collisions automatically
 * receive numeric suffixes (`2025_1.csv`, `2025_2.csv`, ...).
 */
class YearlyCsvExporter(
    private val storageManager: SafStorageManager,
) {
    /**
     * Resolves `:core:model` [Transaction] instances with [references] and writes one UTF-8 BOM CSV
     * per calendar year (`Transaction.localDateEpochDay`) into `records/`.
     */
    fun exportTransactions(
        transactions: List<Transaction>,
        references: CsvReferenceNames = CsvReferenceNames(),
        options: YearlyCsvExportOptions = YearlyCsvExportOptions(),
    ): YearlyCsvExportResult {
        val resolved = try {
            transactions.map { CsvTransactionRecord.fromTransaction(it, references) }
        } catch (error: DateTimeException) {
            return YearlyCsvExportResult(
                succeeded = false,
                files = emptyList(),
                totalRecordCount = 0,
                health = storageManager.checkHealth(),
                errorMessage = "存在非法交易日期，无法按年份拆分导出：${error.message ?: "日期超出范围"}",
            )
        }
        return exportRecords(resolved, options)
    }

    /**
     * Groups [records] by year in ascending order and writes each year's UTF-8 BOM CSV to `records/`
     * via [SafStorageManager.createAppendOnlyFile].
     */
    fun exportRecords(
        records: List<CsvTransactionRecord>,
        options: YearlyCsvExportOptions = YearlyCsvExportOptions(),
    ): YearlyCsvExportResult {
        val skippedDeletedCount = if (options.includeDeleted) 0 else records.count { it.isDeleted }
        val validationError = validateOptionsAndYears(records, options)
        if (validationError != null) {
            return YearlyCsvExportResult(
                succeeded = false,
                files = emptyList(),
                totalRecordCount = 0,
                skippedDeletedCount = skippedDeletedCount,
                health = storageManager.checkHealth(),
                errorMessage = validationError,
            )
        }

        val initialHealth = storageManager.checkHealth()
        if (!initialHealth.isWritableRootAvailable) {
            return YearlyCsvExportResult(
                succeeded = false,
                files = emptyList(),
                totalRecordCount = 0,
                skippedDeletedCount = skippedDeletedCount,
                health = initialHealth,
                errorMessage = initialHealth.guidance.reason,
            )
        }

        val grouped = YearlyCsvFormatter.groupByYear(records, options)
        if (grouped.isEmpty()) {
            return YearlyCsvExportResult(
                succeeded = true,
                files = emptyList(),
                totalRecordCount = 0,
                skippedDeletedCount = skippedDeletedCount,
                health = initialHealth,
            )
        }

        return writeGroupedYears(
            grouped = grouped,
            options = options,
            skippedDeletedCount = skippedDeletedCount,
            fallbackHealth = initialHealth,
        )
    }

    private fun validateOptionsAndYears(
        records: List<CsvTransactionRecord>,
        options: YearlyCsvExportOptions,
    ): String? {
        val invalidTargetYear = options.targetYears?.firstOrNull { !isSupportedYear(it) }
        if (invalidTargetYear != null) {
            return "导出目标年份超出支持范围：$invalidTargetYear" +
                "（仅支持 ${StorageDirectorySpec.MIN_SUPPORTED_YEAR}..${StorageDirectorySpec.MAX_SUPPORTED_YEAR}）。"
        }
        val invalidRecordYear = records
            .asSequence()
            .filter { options.includeDeleted || !it.isDeleted }
            .filter { options.targetYears == null || it.year in options.targetYears }
            .map { it.year }
            .firstOrNull { !isSupportedYear(it) }
        return if (invalidRecordYear != null) {
            "存在超出支持范围的交易年份：$invalidRecordYear" +
                "（仅支持 ${StorageDirectorySpec.MIN_SUPPORTED_YEAR}..${StorageDirectorySpec.MAX_SUPPORTED_YEAR}）。"
        } else {
            null
        }
    }

    private fun writeGroupedYears(
        grouped: Map<Int, List<CsvTransactionRecord>>,
        options: YearlyCsvExportOptions,
        skippedDeletedCount: Int,
        fallbackHealth: SafDirectoryHealth,
    ): YearlyCsvExportResult {
        val fileResults = mutableListOf<YearlyCsvFileResult>()
        var latestHealth = fallbackHealth

        for ((year, yearRecords) in grouped) {
            val csvBytes = YearlyCsvFormatter.formatToUtf8BomBytes(yearRecords, options)
            val outcome = SafWriteHelper.writeAppendOnlyBytes(
                storageManager = storageManager,
                subdirectory = StorageSubdirectory.RECORDS,
                desiredFileName = StorageDirectorySpec.yearlyCsvFileName(year),
                mimeType = YearlyCsvFormatter.MIME_TYPE_CSV,
                bytes = csvBytes,
            )
            latestHealth = outcome.health
            fileResults.add(
                YearlyCsvFileResult(
                    year = year,
                    recordCount = yearRecords.size,
                    succeeded = outcome.succeeded,
                    document = outcome.document,
                    bytesWritten = outcome.bytesWritten,
                    errorMessage = outcome.errorMessage,
                ),
            )
        }

        val firstError = fileResults.firstOrNull { !it.succeeded }?.errorMessage
        val exportedRecordCount = fileResults.filter { it.succeeded }.sumOf { it.recordCount }
        return YearlyCsvExportResult(
            succeeded = firstError == null,
            files = fileResults,
            totalRecordCount = exportedRecordCount,
            skippedDeletedCount = skippedDeletedCount,
            health = latestHealth,
            errorMessage = firstError,
        )
    }

    private fun isSupportedYear(year: Int): Boolean =
        year in StorageDirectorySpec.MIN_SUPPORTED_YEAR..StorageDirectorySpec.MAX_SUPPORTED_YEAR
}
