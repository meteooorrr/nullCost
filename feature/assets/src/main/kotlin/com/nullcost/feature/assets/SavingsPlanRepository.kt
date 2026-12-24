package com.nullcost.feature.assets

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.dao.AccountDao
import com.nullcost.core.database.dao.SavingsPlanDao
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.Account
import com.nullcost.core.model.Money
import com.nullcost.core.model.SavingsPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Offline repository managing multiple dedicated savings plans and their linked accounts.
 * Savings plans are strictly archived (`archived = true`) and never physically deleted.
 */
class SavingsPlanRepository(
    private val database: NullCostDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val savingsPlanDao: SavingsPlanDao = database.savingsPlanDao()
    private val accountDao: AccountDao = database.accountDao()

    fun observeAllPlans(): Flow<List<SavingsPlan>> =
        savingsPlanDao.observeAllWithAccounts().map { plans -> plans.map { it.toDomain() } }

    fun observeActivePlans(): Flow<List<SavingsPlan>> =
        savingsPlanDao.observeActiveWithAccounts().map { plans -> plans.map { it.toDomain() } }

    fun observeAllAccounts(): Flow<List<Account>> =
        accountDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    suspend fun getPlanById(id: Long): SavingsPlan? = database.withTransaction {
        val entity = savingsPlanDao.getById(id) ?: return@withTransaction null
        val accountIds = savingsPlanDao.getAccountIdsForPlan(id)
        SavingsPlan(
            id = entity.id,
            name = entity.name,
            targetAmount = Money.ofCents(entity.targetCents),
            targetDateEpochDay = entity.targetDateEpochDay,
            linkedAccountIds = accountIds,
            note = entity.note,
            archived = entity.archived,
            createdAtEpochMillis = entity.createdAtEpochMillis,
            updatedAtEpochMillis = entity.updatedAtEpochMillis,
        )
    }

    suspend fun createPlan(draft: SavingsPlanCreateDraft): Long {
        val trimmedName = validatePlanFields(
            name = draft.name,
            targetAmount = draft.targetAmount,
            targetDateEpochDay = draft.targetDateEpochDay,
            note = draft.note,
        )
        val normalizedAccountIds = draft.linkedAccountIds.distinct().sorted()

        return database.withTransaction {
            verifyAccountsExist(normalizedAccountIds)
            val now = clock()
            val entity = SavingsPlanEntity(
                name = trimmedName,
                targetCents = draft.targetAmount.cents,
                targetDateEpochDay = draft.targetDateEpochDay,
                note = draft.note.trim(),
                archived = false,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            val planId = savingsPlanDao.insert(entity)
            savingsPlanDao.replacePlanAccounts(planId = planId, accountIds = normalizedAccountIds)
            planId
        }
    }

    suspend fun updatePlan(draft: SavingsPlanUpdateDraft) {
        val trimmedName = validatePlanFields(
            name = draft.name,
            targetAmount = draft.targetAmount,
            targetDateEpochDay = draft.targetDateEpochDay,
            note = draft.note,
        )
        val normalizedAccountIds = draft.linkedAccountIds.distinct().sorted()

        database.withTransaction {
            val existing = savingsPlanDao.getById(draft.id)
                ?: throw IllegalArgumentException("未找到指定存款计划")
            verifyAccountsExist(normalizedAccountIds)
            val updated = existing.copy(
                name = trimmedName,
                targetCents = draft.targetAmount.cents,
                targetDateEpochDay = draft.targetDateEpochDay,
                note = draft.note.trim(),
                updatedAtEpochMillis = clock(),
            )
            savingsPlanDao.update(updated)
            savingsPlanDao.replacePlanAccounts(planId = existing.id, accountIds = normalizedAccountIds)
        }
    }

    suspend fun archivePlan(planId: Long) {
        val existing = savingsPlanDao.getById(planId)
            ?: throw IllegalArgumentException("未找到指定存款计划")
        savingsPlanDao.setArchived(
            id = existing.id,
            archived = true,
            updatedAtEpochMillis = clock(),
        )
    }

    suspend fun restorePlan(planId: Long) {
        val existing = savingsPlanDao.getById(planId)
            ?: throw IllegalArgumentException("未找到指定存款计划")
        savingsPlanDao.setArchived(
            id = existing.id,
            archived = false,
            updatedAtEpochMillis = clock(),
        )
    }

    private fun validatePlanFields(
        name: String,
        targetAmount: Money,
        targetDateEpochDay: Long?,
        note: String,
    ): String {
        val trimmedName = name.trim()
        require(trimmedName.isNotBlank()) { "计划名称不能为空" }
        require(trimmedName.length <= SavingsPlanFormValidator.MAX_NAME_LENGTH) {
            "计划名称不能超过 ${SavingsPlanFormValidator.MAX_NAME_LENGTH} 个字"
        }
        require(targetAmount.cents > 0L) { "目标金额必须大于 0" }
        require(AccountFormValidator.isWithinMoneyCeiling(targetAmount)) { "目标金额超出支持范围" }
        targetDateEpochDay?.let {
            require(SavingsPlanFormValidator.isValidTargetDateEpochDay(it)) { "目标日期无效，请重新选择" }
        }
        require(note.trim().length <= SavingsPlanFormValidator.MAX_NOTE_LENGTH) {
            "备注不能超过 ${SavingsPlanFormValidator.MAX_NOTE_LENGTH} 个字"
        }
        return trimmedName
    }

    private suspend fun verifyAccountsExist(accountIds: List<Long>) {
        if (accountIds.isEmpty()) return
        val existingIds = accountDao.getAll().mapTo(HashSet()) { it.id }
        val missing = accountIds.firstOrNull { it !in existingIds }
        require(missing == null) { "所选关联账户不存在，请刷新后重试" }
    }
}
