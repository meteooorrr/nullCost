package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.nullcost.core.database.entity.SavingsPlanAccountCrossRef
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.entity.SavingsPlanWithAccountRefs
import kotlinx.coroutines.flow.Flow

@Dao
interface SavingsPlanDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: SavingsPlanEntity): Long

    @Update
    suspend fun update(entity: SavingsPlanEntity): Int

    @Query("SELECT * FROM savings_plans WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SavingsPlanEntity?

    @Transaction
    @Query(
        """
        SELECT * FROM savings_plans
        WHERE archived = 0
        ORDER BY CASE WHEN targetDateEpochDay IS NULL THEN 1 ELSE 0 END ASC,
                 targetDateEpochDay ASC,
                 id ASC
        """,
    )
    fun observeActiveWithAccounts(): Flow<List<SavingsPlanWithAccountRefs>>

    @Transaction
    @Query(
        """
        SELECT * FROM savings_plans
        ORDER BY archived ASC,
                 CASE WHEN targetDateEpochDay IS NULL THEN 1 ELSE 0 END ASC,
                 targetDateEpochDay ASC,
                 id ASC
        """,
    )
    fun observeAllWithAccounts(): Flow<List<SavingsPlanWithAccountRefs>>

    @Transaction
    @Query("SELECT * FROM savings_plans ORDER BY archived ASC, id ASC")
    suspend fun getAllWithAccounts(): List<SavingsPlanWithAccountRefs>

    @Query(
        """
        UPDATE savings_plans
        SET archived = :archived,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id
        """,
    )
    suspend fun setArchived(id: Long, archived: Boolean, updatedAtEpochMillis: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlanAccountRefs(refs: List<SavingsPlanAccountCrossRef>)

    @Query("DELETE FROM plan_accounts WHERE planId = :planId")
    suspend fun clearPlanAccountRefs(planId: Long): Int

    @Query("SELECT accountId FROM plan_accounts WHERE planId = :planId ORDER BY accountId ASC")
    suspend fun getAccountIdsForPlan(planId: Long): List<Long>

    @Transaction
    suspend fun replacePlanAccounts(planId: Long, accountIds: List<Long>) {
        clearPlanAccountRefs(planId)
        if (accountIds.isNotEmpty()) {
            insertPlanAccountRefs(
                accountIds.distinct().map { accountId ->
                    SavingsPlanAccountCrossRef(planId = planId, accountId = accountId)
                },
            )
        }
    }
}
