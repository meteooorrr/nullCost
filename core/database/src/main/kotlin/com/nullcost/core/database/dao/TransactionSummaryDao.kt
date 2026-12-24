package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * SQL-level exact integer-cent aggregation DAO for period, daily, and category summaries.
 * Consistently filters soft-deleted records, excludes `excludeFromStats` and internal flows,
 * and offsets REFUND entries against EXPENSE entries.
 */
@Dao
interface TransactionSummaryDao {
    @Query(
        """
        SELECT
            COALESCE(
                SUM(CASE WHEN excludeFromStats = 0 AND type = 'INCOME' THEN amountCents ELSE 0 END),
                0
            ) AS totalIncomeCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type = 'EXPENSE' THEN amountCents
                        WHEN excludeFromStats = 0 AND type = 'REFUND' THEN -amountCents
                        ELSE 0
                    END
                ),
                0
            ) AS totalExpenseCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type IN ('EXPENSE', 'INCOME', 'REFUND') THEN 1
                        ELSE 0
                    END
                ),
                0
            ) AS transactionCount
        FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        """,
    )
    fun observePeriodSummary(startEpochDay: Long, endEpochDay: Long): Flow<PeriodSummaryRow>

    @Query(
        """
        SELECT
            COALESCE(
                SUM(CASE WHEN excludeFromStats = 0 AND type = 'INCOME' THEN amountCents ELSE 0 END),
                0
            ) AS totalIncomeCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type = 'EXPENSE' THEN amountCents
                        WHEN excludeFromStats = 0 AND type = 'REFUND' THEN -amountCents
                        ELSE 0
                    END
                ),
                0
            ) AS totalExpenseCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type IN ('EXPENSE', 'INCOME', 'REFUND') THEN 1
                        ELSE 0
                    END
                ),
                0
            ) AS transactionCount
        FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        """,
    )
    suspend fun getPeriodSummary(startEpochDay: Long, endEpochDay: Long): PeriodSummaryRow

    @Query(
        """
        SELECT
            localDateEpochDay,
            COALESCE(
                SUM(CASE WHEN excludeFromStats = 0 AND type = 'INCOME' THEN amountCents ELSE 0 END),
                0
            ) AS totalIncomeCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type = 'EXPENSE' THEN amountCents
                        WHEN excludeFromStats = 0 AND type = 'REFUND' THEN -amountCents
                        ELSE 0
                    END
                ),
                0
            ) AS totalExpenseCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type IN ('EXPENSE', 'INCOME', 'REFUND') THEN 1
                        ELSE 0
                    END
                ),
                0
            ) AS transactionCount
        FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        GROUP BY localDateEpochDay
        ORDER BY localDateEpochDay DESC
        """,
    )
    fun observeDailySummaries(startEpochDay: Long, endEpochDay: Long): Flow<List<DailySummaryRow>>

    @Query(
        """
        SELECT
            localDateEpochDay,
            COALESCE(
                SUM(CASE WHEN excludeFromStats = 0 AND type = 'INCOME' THEN amountCents ELSE 0 END),
                0
            ) AS totalIncomeCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type = 'EXPENSE' THEN amountCents
                        WHEN excludeFromStats = 0 AND type = 'REFUND' THEN -amountCents
                        ELSE 0
                    END
                ),
                0
            ) AS totalExpenseCents,
            COALESCE(
                SUM(
                    CASE
                        WHEN excludeFromStats = 0 AND type IN ('EXPENSE', 'INCOME', 'REFUND') THEN 1
                        ELSE 0
                    END
                ),
                0
            ) AS transactionCount
        FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        GROUP BY localDateEpochDay
        ORDER BY localDateEpochDay DESC
        """,
    )
    suspend fun getDailySummaries(startEpochDay: Long, endEpochDay: Long): List<DailySummaryRow>

    @Query(
        """
        SELECT
            categoryId,
            COALESCE(
                SUM(
                    CASE
                        WHEN type = 'EXPENSE' THEN amountCents
                        WHEN type = 'REFUND' THEN -amountCents
                        ELSE 0
                    END
                ),
                0
            ) AS totalAmountCents,
            COUNT(*) AS transactionCount
        FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND excludeFromStats = 0
          AND type IN ('EXPENSE', 'REFUND')
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        GROUP BY categoryId
        ORDER BY totalAmountCents DESC, categoryId ASC
        """,
    )
    fun observeCategoryExpenseSummaries(startEpochDay: Long, endEpochDay: Long): Flow<List<CategorySummaryRow>>

    @Query(
        """
        SELECT
            categoryId,
            COALESCE(SUM(amountCents), 0) AS totalAmountCents,
            COUNT(*) AS transactionCount
        FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND excludeFromStats = 0
          AND type = 'INCOME'
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        GROUP BY categoryId
        ORDER BY totalAmountCents DESC, categoryId ASC
        """,
    )
    fun observeCategoryIncomeSummaries(startEpochDay: Long, endEpochDay: Long): Flow<List<CategorySummaryRow>>

    @Query(
        """
        SELECT
            MIN(localDateEpochDay) AS minEpochDay,
            MAX(localDateEpochDay) AS maxEpochDay
        FROM transactions
        WHERE deletedAtEpochMillis IS NULL
        """,
    )
    suspend fun getActiveDateBounds(): DateRangeRow
}
