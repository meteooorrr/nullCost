package com.nullcost.core.database.dao

/**
 * Exact integer-cent period aggregation projection from SQLite.
 */
data class PeriodSummaryRow(
    val totalIncomeCents: Long,
    val totalExpenseCents: Long,
    val transactionCount: Int,
)

/**
 * Exact integer-cent daily aggregation projection from SQLite.
 */
data class DailySummaryRow(
    val localDateEpochDay: Long,
    val totalIncomeCents: Long,
    val totalExpenseCents: Long,
    val transactionCount: Int,
)

/**
 * Exact integer-cent per-category aggregation projection from SQLite.
 */
data class CategorySummaryRow(
    val categoryId: Long?,
    val totalAmountCents: Long,
    val transactionCount: Int,
)

/**
 * Earliest and latest active transaction dates in the ledger.
 */
data class DateRangeRow(
    val minEpochDay: Long?,
    val maxEpochDay: Long?,
)
