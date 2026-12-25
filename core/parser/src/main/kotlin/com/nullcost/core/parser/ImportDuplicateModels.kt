package com.nullcost.core.parser

import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType

/**
 * Duplicate classification assigned to each import candidate row.
 */
enum class DuplicateStatus {
    /** High-certainty duplicate (default checked to skip on import). */
    EXACT_DUPLICATE,

    /** Probable duplicate needing user review (default checked to skip on import). */
    LIKELY_DUPLICATE,

    /** No duplicate detected (default selected to import). */
    UNIQUE,
}

/**
 * Indicates whether a duplicate matched an existing ledger transaction or an earlier row
 * inside the same import batch.
 */
enum class DuplicateOrigin {
    EXISTING_LEDGER,
    INTRA_BATCH,
}

/**
 * Normalized candidate transaction submitted to [ImportDuplicateDetector] from WeChat, Alipay,
 * or custom CSV/XLSX parsers.
 */
data class ImportCandidateRecord(
    val sourceIndex: Int,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val hasExplicitTime: Boolean = true,
    val amount: Money,
    val type: TransactionType,
    val counterparty: String = "",
    val note: String = "",
    val categoryHint: String? = null,
    val accountHint: String? = null,
) {
    init {
        require(sourceIndex >= 0) { "sourceIndex must be >= 0, got $sourceIndex" }
        require(amount.cents > 0L) { "Import candidate amount must be strictly positive, got ${amount.cents}" }
    }

    companion object {
        fun fromCustomEntry(
            sourceIndex: Int,
            entry: CustomBillEntry,
        ): ImportCandidateRecord = ImportCandidateRecord(
            sourceIndex = sourceIndex,
            occurredAtEpochMillis = entry.occurredAtEpochMillis,
            localDateEpochDay = entry.localDateEpochDay,
            hasExplicitTime = entry.hasExplicitTime,
            amount = entry.amount,
            type = entry.transactionType,
            counterparty = entry.counterparty,
            note = entry.note,
            categoryHint = entry.categoryName.ifBlank { null },
            accountHint = entry.accountName.ifBlank { null },
        )

        fun fromWeChatEntry(
            sourceIndex: Int,
            entry: WeChatBillEntry,
        ): ImportCandidateRecord = ImportCandidateRecord(
            sourceIndex = sourceIndex,
            occurredAtEpochMillis = entry.occurredAtEpochMillis,
            localDateEpochDay = entry.localDateEpochDay,
            hasExplicitTime = true,
            amount = entry.amount,
            type = entry.transactionType,
            counterparty = entry.counterparty,
            note = listOf(entry.product, entry.remark).filter { it.isNotBlank() }.joinToString(" "),
            categoryHint = entry.tradeType.ifBlank { null },
            accountHint = entry.paymentMethod.ifBlank { null },
        )

        fun fromAlipayEntry(
            sourceIndex: Int,
            entry: AlipayBillEntry,
        ): ImportCandidateRecord = ImportCandidateRecord(
            sourceIndex = sourceIndex,
            occurredAtEpochMillis = entry.occurredAtEpochMillis,
            localDateEpochDay = entry.localDateEpochDay,
            hasExplicitTime = true,
            amount = entry.amount,
            type = entry.transactionType,
            counterparty = entry.counterparty,
            note = listOf(entry.product, entry.remark).filter { it.isNotBlank() }.joinToString(" "),
            categoryHint = entry.categoryName.ifBlank { null },
            accountHint = entry.paymentMethod.ifBlank { null },
        )
    }
}

/**
 * Existing historical ledger transaction projection used by [ImportDuplicateDetector].
 */
data class ExistingLedgerRecord(
    val transactionId: Long,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val hasExplicitTime: Boolean = true,
    val amount: Money,
    val type: TransactionType,
    val merchant: String = "",
    val note: String = "",
    val categoryName: String? = null,
    val accountName: String? = null,
) {
    companion object {
        fun fromTransaction(
            transaction: Transaction,
            categoryName: String? = null,
            accountName: String? = null,
            hasExplicitTime: Boolean = true,
        ): ExistingLedgerRecord = ExistingLedgerRecord(
            transactionId = transaction.id,
            occurredAtEpochMillis = transaction.occurredAtEpochMillis,
            localDateEpochDay = transaction.localDateEpochDay,
            hasExplicitTime = hasExplicitTime,
            amount = transaction.amount,
            type = transaction.type,
            merchant = transaction.merchant,
            note = transaction.note,
            categoryName = categoryName,
            accountName = accountName,
        )
    }
}

/**
 * Pure-integer configuration for [ImportDuplicateDetector].
 *
 * Similarity thresholds use integer basis points (`0..10_000`, where `10_000` = 100.00%).
 */
data class DuplicateDetectionConfig(
    val exactTimestampToleranceMillis: Long = DEFAULT_EXACT_TIMESTAMP_TOLERANCE_MILLIS,
    val closeTimestampToleranceMillis: Long = DEFAULT_CLOSE_TIMESTAMP_TOLERANCE_MILLIS,
    val maxTimeWindowMillis: Long = DEFAULT_MAX_TIME_WINDOW_MILLIS,
    val maxDayWindow: Long = DEFAULT_MAX_DAY_WINDOW,
    val exactSimilarityThresholdBps: Int = DEFAULT_EXACT_SIMILARITY_BPS,
    val likelySimilarityThresholdBps: Int = DEFAULT_LIKELY_SIMILARITY_BPS,
    val detectIntraBatchDuplicates: Boolean = true,
    val allowRefundIncomeCrossMatch: Boolean = false,
) {
    init {
        require(exactTimestampToleranceMillis >= 0L) { "exactTimestampToleranceMillis must be >= 0" }
        require(closeTimestampToleranceMillis >= exactTimestampToleranceMillis) {
            "closeTimestampToleranceMillis must be >= exactTimestampToleranceMillis"
        }
        require(maxTimeWindowMillis >= closeTimestampToleranceMillis) {
            "maxTimeWindowMillis must be >= closeTimestampToleranceMillis"
        }
        require(maxDayWindow >= 0L) { "maxDayWindow must be >= 0" }
        require(likelySimilarityThresholdBps in 0..MAX_SIMILARITY_BPS) {
            "likelySimilarityThresholdBps must be in 0..$MAX_SIMILARITY_BPS"
        }
        require(exactSimilarityThresholdBps in likelySimilarityThresholdBps..MAX_SIMILARITY_BPS) {
            "exactSimilarityThresholdBps must be in $likelySimilarityThresholdBps..$MAX_SIMILARITY_BPS"
        }
    }

    companion object {
        const val MAX_SIMILARITY_BPS: Int = 10_000
        const val DEFAULT_EXACT_TIMESTAMP_TOLERANCE_MILLIS: Long = 5L * 60L * 1000L
        const val DEFAULT_CLOSE_TIMESTAMP_TOLERANCE_MILLIS: Long = 2L * 60L * 60L * 1000L
        const val DEFAULT_MAX_TIME_WINDOW_MILLIS: Long = 24L * 60L * 60L * 1000L
        const val DEFAULT_MAX_DAY_WINDOW: Long = 1L
        const val DEFAULT_EXACT_SIMILARITY_BPS: Int = 8_000
        const val DEFAULT_LIKELY_SIMILARITY_BPS: Int = 4_500
    }
}

/**
 * Detailed evidence explaining why a single existing or intra-batch record matched a candidate.
 */
data class DuplicateMatchEvidence(
    val origin: DuplicateOrigin,
    val status: DuplicateStatus,
    val confidence: Int,
    val summarySimilarityBps: Int,
    val timeDeltaMillis: Long?,
    val dayDelta: Long,
    val existingTransactionId: Long? = null,
    val batchSourceIndex: Int? = null,
    val reasons: List<String> = emptyList(),
)

/**
 * Duplicate assessment for one candidate record, ready for F-024's import preview UI.
 */
data class ImportDuplicateAssessment(
    val sourceIndex: Int,
    val status: DuplicateStatus,
    val confidence: Int,
    val defaultSkip: Boolean,
    val origins: Set<DuplicateOrigin> = emptySet(),
    val matchedExistingTransactionIds: List<Long> = emptyList(),
    val matchedBatchIndices: List<Int> = emptyList(),
    val bestMatch: DuplicateMatchEvidence? = null,
    val reasons: List<String> = emptyList(),
)

/**
 * Batch duplicate detection summary and per-candidate assessments (in input order).
 */
data class ImportDuplicateReport(
    val assessments: List<ImportDuplicateAssessment>,
    val exactDuplicateCount: Int,
    val likelyDuplicateCount: Int,
    val uniqueCount: Int,
    val intraBatchDuplicateCount: Int,
)
