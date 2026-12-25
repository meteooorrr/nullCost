package com.nullcost.core.storage

import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.model.Money
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import java.time.ZoneId

/**
 * Lookup tables mapping `:core:model` entity IDs to human-readable display names for CSV export.
 * Keeps `:core:storage` decoupled from `:core:database`.
 */
data class CsvReferenceNames(
    val categoryNamesById: Map<Long, String> = emptyMap(),
    val accountNamesById: Map<Long, String> = emptyMap(),
    val tagNamesById: Map<Long, String> = emptyMap(),
) {
    companion object {
        fun fromModels(
            categories: Iterable<Category> = emptyList(),
            accounts: Iterable<Account> = emptyList(),
            tags: Iterable<Tag> = emptyList(),
        ): CsvReferenceNames = CsvReferenceNames(
            categoryNamesById = categories.associate { it.id to it.name },
            accountNamesById = accounts.associate { it.id to it.name },
            tagNamesById = tags.associate { it.id to it.name },
        )
    }
}

/**
 * Resolved transaction row ready for yearly plain-text UTF-8 BOM CSV formatting and export.
 *
 * Monetary [amount] strictly uses `:core:model`'s integer-cent [Money] value class.
 */
data class CsvTransactionRecord(
    val id: Long,
    val localDate: LocalDate,
    val occurredAtEpochMillis: Long,
    val type: TransactionType,
    val amount: Money,
    val categoryName: String = "",
    val accountName: String = "",
    val targetAccountName: String = "",
    val merchant: String = "",
    val tagNames: List<String> = emptyList(),
    val note: String = "",
    val excludeFromStats: Boolean = false,
    val refundOfId: Long? = null,
    val receiptRelativePath: String? = null,
    val isDeleted: Boolean = false,
) {
    val year: Int
        get() = localDate.year

    companion object {
        fun fromTransaction(
            transaction: Transaction,
            references: CsvReferenceNames = CsvReferenceNames(),
        ): CsvTransactionRecord {
            val resolvedTags = transaction.tagIds
                .mapNotNull { tagId -> references.tagNamesById[tagId]?.trim()?.takeIf(String::isNotEmpty) }
                .distinct()
            return CsvTransactionRecord(
                id = transaction.id,
                localDate = LocalDate.ofEpochDay(transaction.localDateEpochDay),
                occurredAtEpochMillis = transaction.occurredAtEpochMillis,
                type = transaction.type,
                amount = transaction.amount,
                categoryName = transaction.categoryId?.let { references.categoryNamesById[it] }.orEmpty(),
                accountName = transaction.accountId?.let { references.accountNamesById[it] }.orEmpty(),
                targetAccountName = transaction.targetAccountId?.let { references.accountNamesById[it] }.orEmpty(),
                merchant = transaction.merchant,
                tagNames = resolvedTags,
                note = transaction.note,
                excludeFromStats = transaction.excludeFromStats,
                refundOfId = transaction.refundOfId,
                receiptRelativePath = transaction.receiptRelativePath,
                isDeleted = transaction.isDeleted,
            )
        }
    }
}

/**
 * Deterministic intra-year row ordering for yearly CSV files.
 */
enum class CsvRecordSortOrder {
    CHRONOLOGICAL_ASC,
    CHRONOLOGICAL_DESC,
}

/**
 * Configuration controlling yearly CSV filtering, time formatting, ordering, and formula defense.
 *
 * - [includeDeleted] defaults to `false`, excluding soft-deleted recycle-bin transactions unless
 *   explicitly requested by the caller.
 * - [zoneId] affects ONLY the `时间` (`HH:mm:ss`) column; date and yearly grouping always follow
 *   [CsvTransactionRecord.localDate] (`Transaction.localDateEpochDay`).
 * - [neutralizeFormulaInjection] prefixes spreadsheet formula trigger characters (`=`, `+`, `-`, `@`,
 *   `\t`, `\r`) with a leading apostrophe `'` on free-text columns ONLY, leaving numeric money values
 *   (such as negative balance adjustments like `-12.05`) completely untouched.
 */
data class YearlyCsvExportOptions(
    val includeDeleted: Boolean = false,
    val zoneId: ZoneId = ZoneId.systemDefault(),
    val sortOrder: CsvRecordSortOrder = CsvRecordSortOrder.CHRONOLOGICAL_ASC,
    val targetYears: Set<Int>? = null,
    val neutralizeFormulaInjection: Boolean = true,
)

/**
 * Per-year write result for a single `records/YYYY.csv` (or append-only suffixed) export file.
 */
data class YearlyCsvFileResult(
    val year: Int,
    val recordCount: Int,
    val succeeded: Boolean,
    val document: SafDocumentHandle? = null,
    val bytesWritten: Long = 0L,
    val errorMessage: String? = null,
) {
    val actualFileName: String?
        get() = document?.displayName

    val relativePath: String?
        get() = document?.relativePath
}

/**
 * Aggregated outcome of exporting multi-year transactions into `records/YYYY.csv` files.
 */
data class YearlyCsvExportResult(
    val succeeded: Boolean,
    val files: List<YearlyCsvFileResult>,
    val totalRecordCount: Int,
    val skippedDeletedCount: Int = 0,
    val health: SafDirectoryHealth,
    val errorMessage: String? = null,
) {
    val exportedYears: List<Int>
        get() = files.filter { it.succeeded }.map { it.year }
}
