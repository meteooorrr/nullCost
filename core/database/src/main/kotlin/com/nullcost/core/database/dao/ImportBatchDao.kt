package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.nullcost.core.database.entity.ImportBatchEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ImportBatchDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ImportBatchEntity): Long

    @Update
    suspend fun update(entity: ImportBatchEntity): Int

    @Query("SELECT * FROM import_batches WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ImportBatchEntity?

    @Query("SELECT * FROM import_batches ORDER BY createdAtEpochMillis DESC, id DESC")
    fun observeAll(): Flow<List<ImportBatchEntity>>

    @Query("SELECT * FROM import_batches ORDER BY id ASC")
    suspend fun getAll(): List<ImportBatchEntity>

    @Query(
        """
        UPDATE import_batches
        SET revertedAtEpochMillis = :revertedAtEpochMillis
        WHERE id = :id AND revertedAtEpochMillis IS NULL
        """,
    )
    suspend fun markReverted(id: Long, revertedAtEpochMillis: Long): Int
}
