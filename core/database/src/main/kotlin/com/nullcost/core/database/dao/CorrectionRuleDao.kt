package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.nullcost.core.database.entity.CorrectionRuleEntity
import com.nullcost.core.model.CorrectionMatchType
import kotlinx.coroutines.flow.Flow

@Dao
interface CorrectionRuleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplace(entity: CorrectionRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entities: List<CorrectionRuleEntity>): List<Long>

    @Update
    suspend fun update(entity: CorrectionRuleEntity): Int

    @Query("SELECT * FROM correction_rules WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CorrectionRuleEntity?

    @Query(
        """
        SELECT * FROM correction_rules
        WHERE matchType = :matchType
          AND pattern = :pattern
          AND isUserDefined = :isUserDefined
        LIMIT 1
        """,
    )
    suspend fun findByPattern(
        matchType: CorrectionMatchType,
        pattern: String,
        isUserDefined: Boolean,
    ): CorrectionRuleEntity?

    @Query(
        """
        SELECT * FROM correction_rules
        ORDER BY isUserDefined DESC, hitCount DESC, updatedAtEpochMillis DESC, id ASC
        """,
    )
    fun observeAll(): Flow<List<CorrectionRuleEntity>>

    @Query(
        """
        SELECT * FROM correction_rules
        ORDER BY isUserDefined DESC, hitCount DESC, updatedAtEpochMillis DESC, id ASC
        """,
    )
    suspend fun getAll(): List<CorrectionRuleEntity>

    @Query(
        """
        UPDATE correction_rules
        SET hitCount = hitCount + 1,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id
        """,
    )
    suspend fun incrementHitCount(id: Long, updatedAtEpochMillis: Long): Int

    @Query("DELETE FROM correction_rules WHERE id = :id AND isUserDefined = 1")
    suspend fun deleteUserRuleById(id: Long): Int
}
