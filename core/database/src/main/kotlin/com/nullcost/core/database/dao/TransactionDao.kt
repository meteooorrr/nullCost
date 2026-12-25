package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.nullcost.core.database.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions")
interface TransactionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entities: List<TransactionEntity>): List<Long>

    @Update
    suspend fun update(entity: TransactionEntity): Int

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TransactionEntity?

    @Query(
        """
        SELECT * FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        ORDER BY localDateEpochDay DESC, occurredAtEpochMillis DESC, id DESC
        """,
    )
    fun observeByDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND localDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        ORDER BY localDateEpochDay DESC, occurredAtEpochMillis DESC, id DESC
        """,
    )
    suspend fun getByDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity>

    @Query(
        """
        SELECT * FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND (accountId = :accountId OR targetAccountId = :accountId)
        ORDER BY localDateEpochDay DESC, occurredAtEpochMillis DESC, id DESC
        """,
    )
    suspend fun getByAccountId(accountId: Long): List<TransactionEntity>

    @Query(
        """
        SELECT * FROM transactions
        WHERE deletedAtEpochMillis IS NULL
          AND refundOfId = :originalTransactionId
        ORDER BY occurredAtEpochMillis ASC, id ASC
        """,
    )
    suspend fun getRefundsForTransaction(originalTransactionId: Long): List<TransactionEntity>

    @Query(
        """
        SELECT * FROM transactions
        WHERE deletedAtEpochMillis IS NOT NULL
        ORDER BY deletedAtEpochMillis DESC, id DESC
        """,
    )
    fun observeDeleted(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY id ASC")
    suspend fun getAllForBackup(): List<TransactionEntity>

    @Query(
        """
        UPDATE transactions
        SET deletedAtEpochMillis = :deletedAtEpochMillis,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id AND deletedAtEpochMillis IS NULL
        """,
    )
    suspend fun softDelete(id: Long, deletedAtEpochMillis: Long, updatedAtEpochMillis: Long): Int

    @Query(
        """
        UPDATE transactions
        SET deletedAtEpochMillis = NULL,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id AND deletedAtEpochMillis IS NOT NULL
        """,
    )
    suspend fun restore(id: Long, updatedAtEpochMillis: Long): Int

    @Query(
        """
        SELECT * FROM transactions
        WHERE importBatchId = :importBatchId AND deletedAtEpochMillis IS NULL
        ORDER BY id ASC
        """,
    )
    suspend fun getActiveByImportBatch(importBatchId: Long): List<TransactionEntity>

    @Query(
        """
        UPDATE transactions
        SET deletedAtEpochMillis = :deletedAtEpochMillis,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE importBatchId = :importBatchId AND deletedAtEpochMillis IS NULL
        """,
    )
    suspend fun softDeleteByImportBatch(
        importBatchId: Long,
        deletedAtEpochMillis: Long,
        updatedAtEpochMillis: Long,
    ): Int

    /**
     * Permanently deletes a single transaction that is ALREADY in the recycle bin.
     * MUST only be invoked after explicit user confirmation in the recycle bin UI.
     */
    @Query("DELETE FROM transactions WHERE id = :id AND deletedAtEpochMillis IS NOT NULL")
    suspend fun purgeDeletedById(id: Long): Int
}
