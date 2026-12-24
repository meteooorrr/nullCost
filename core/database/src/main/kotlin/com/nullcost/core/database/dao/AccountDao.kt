package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.nullcost.core.database.entity.AccountEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: AccountEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entities: List<AccountEntity>): List<Long>

    @Update
    suspend fun update(entity: AccountEntity): Int

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): AccountEntity?

    @Query(
        """
        SELECT * FROM accounts
        WHERE archived = 0
        ORDER BY isLiability ASC, sortOrder ASC, id ASC
        """,
    )
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY archived ASC, isLiability ASC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY id ASC")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id IN (:ids) ORDER BY sortOrder ASC, id ASC")
    suspend fun getByIds(ids: List<Long>): List<AccountEntity>

    @Query(
        """
        UPDATE accounts
        SET balanceCents = balanceCents + :deltaCents,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id
        """,
    )
    suspend fun adjustBalance(id: Long, deltaCents: Long, updatedAtEpochMillis: Long): Int

    @Query(
        """
        UPDATE accounts
        SET balanceCents = :balanceCents,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id
        """,
    )
    suspend fun updateBalance(id: Long, balanceCents: Long, updatedAtEpochMillis: Long): Int

    @Query(
        """
        UPDATE accounts
        SET archived = :archived,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id
        """,
    )
    suspend fun setArchived(id: Long, archived: Boolean, updatedAtEpochMillis: Long): Int
}
