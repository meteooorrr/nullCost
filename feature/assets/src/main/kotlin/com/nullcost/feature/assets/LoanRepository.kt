package com.nullcost.feature.assets

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.dao.AccountDao
import com.nullcost.core.database.dao.LoanDao
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.Account
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.model.LoanRepayment
import com.nullcost.core.model.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Atomic outcome returned after recording a partial or final loan repayment installment.
 */
data class LoanRepaymentResult(
    val loanId: Long,
    val repaymentId: Long,
    val amount: Money,
    val newRepaidAmount: Money,
    val remainingAmount: Money,
    val settled: Boolean,
)

/**
 * Offline repository managing personal lending (`LEND`) and borrowing (`BORROW`) records,
 * incremental repayment settlement, optional atomic account cashflow linkage, and soft-delete/restore.
 */
class LoanRepository(
    private val database: NullCostDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val loanDao: LoanDao = database.loanDao()
    private val accountDao: AccountDao = database.accountDao()

    fun observeActiveLoans(): Flow<List<LoanRecord>> =
        loanDao.observeActiveLoans().map { entities -> entities.map { it.toDomain() } }

    fun observeDeletedLoans(): Flow<List<LoanRecord>> =
        loanDao.observeDeletedLoans().map { entities -> entities.map { it.toDomain() } }

    fun observeAllRepayments(): Flow<List<LoanRepayment>> =
        loanDao.observeAllRepayments().map { entities -> entities.map { it.toDomain() } }

    fun observeAllAccounts(): Flow<List<Account>> =
        accountDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    suspend fun getLoanById(id: Long): LoanRecord? =
        loanDao.getLoanById(id)?.toDomain()

    suspend fun getRepaymentsForLoan(loanId: Long): List<LoanRepayment> =
        loanDao.getRepaymentsForLoan(loanId).map { it.toDomain() }

    suspend fun createLoan(draft: LoanCreateDraft): Long {
        val trimmedCounterparty = validateCounterparty(draft.counterparty)
        val trimmedNote = validateNote(draft.note)
        require(draft.principal.cents > 0L) { "借支金额必须大于 0" }
        require(AccountFormValidator.isWithinMoneyCeiling(draft.principal)) { "借支金额超出支持范围" }
        validateDates(draft.occurredDateEpochDay, draft.dueDateEpochDay)

        return database.withTransaction {
            val now = clock()
            draft.accountId?.let { accountId ->
                val accountEntity = loadActiveAccount(accountId)
                val delta = LoanFormValidator.loanCashflowDeltaForAccount(
                    account = accountEntity.toDomain(),
                    direction = draft.direction,
                    amount = draft.principal,
                    isRepayment = false,
                )
                applyCheckedAccountBalanceDelta(accountEntity, delta.cents, now)
            }
            val entity = LoanEntity(
                direction = draft.direction,
                counterparty = trimmedCounterparty,
                principalCents = draft.principal.cents,
                repaidCents = 0L,
                occurredDateEpochDay = draft.occurredDateEpochDay,
                dueDateEpochDay = draft.dueDateEpochDay,
                accountId = draft.accountId,
                note = trimmedNote,
                settled = false,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                deletedAtEpochMillis = null,
            )
            loanDao.insertLoan(entity)
        }
    }

    suspend fun updateLoan(draft: LoanUpdateDraft) {
        val trimmedCounterparty = validateCounterparty(draft.counterparty)
        val trimmedNote = validateNote(draft.note)
        validateDates(draft.occurredDateEpochDay, draft.dueDateEpochDay)

        database.withTransaction {
            val existing = loanDao.getLoanById(draft.id)
                ?: throw IllegalArgumentException("未找到指定借支记录")
            require(existing.deletedAtEpochMillis == null) { "已移除的借支记录请先恢复后再编辑" }

            val updated = existing.copy(
                counterparty = trimmedCounterparty,
                occurredDateEpochDay = draft.occurredDateEpochDay,
                dueDateEpochDay = draft.dueDateEpochDay,
                note = trimmedNote,
                updatedAtEpochMillis = clock(),
            )
            val updatedRows = loanDao.updateLoan(updated)
            require(updatedRows == 1) { "更新借支记录失败" }
        }
    }

    suspend fun recordRepayment(draft: LoanRepaymentDraft): LoanRepaymentResult {
        val trimmedNote = validateNote(draft.note)
        require(LoanFormValidator.isValidDateEpochDay(draft.repaidDateEpochDay)) {
            "还款日期无效，请重新选择"
        }

        return database.withTransaction {
            val existing = loanDao.getLoanById(draft.loanId)
                ?: throw IllegalArgumentException("未找到指定借支记录")
            require(existing.deletedAtEpochMillis == null) { "已移除的借支记录无法登记核销" }
            require(!existing.settled) { "该借支已结清，无需继续核销" }

            val remainingCents = Math.subtractExact(existing.principalCents, existing.repaidCents)
            require(remainingCents > 0L) { "该借支已结清，无需继续核销" }

            val effectiveAmount = if (draft.settleInFull) {
                Money.ofCents(remainingCents)
            } else {
                draft.amount
            }
            require(effectiveAmount.cents > 0L) { "核销金额必须大于 0" }
            require(AccountFormValidator.isWithinMoneyCeiling(effectiveAmount)) { "核销金额超出支持范围" }
            require(effectiveAmount.cents <= remainingCents) { "核销金额不能超过未结清余额" }

            val newRepaidCents = Math.addExact(existing.repaidCents, effectiveAmount.cents)
            val newRemainingCents = Math.subtractExact(existing.principalCents, newRepaidCents)
                .coerceAtLeast(0L)
            val isNowSettled = newRepaidCents >= existing.principalCents
            val now = clock()

            draft.accountId?.let { accountId ->
                val accountEntity = loadActiveAccount(accountId)
                val delta = LoanFormValidator.loanCashflowDeltaForAccount(
                    account = accountEntity.toDomain(),
                    direction = existing.direction,
                    amount = effectiveAmount,
                    isRepayment = true,
                )
                applyCheckedAccountBalanceDelta(accountEntity, delta.cents, now)
            }

            val repaymentId = loanDao.insertRepayment(
                LoanRepaymentEntity(
                    loanId = existing.id,
                    amountCents = effectiveAmount.cents,
                    repaidDateEpochDay = draft.repaidDateEpochDay,
                    accountId = draft.accountId,
                    linkedTransactionId = null,
                    note = trimmedNote,
                    createdAtEpochMillis = now,
                ),
            )
            val updatedRows = loanDao.updateLoanRepaymentTotals(
                id = existing.id,
                repaidCents = newRepaidCents,
                settled = isNowSettled,
                updatedAtEpochMillis = now,
            )
            require(updatedRows == 1) { "更新借支结清状态失败" }

            LoanRepaymentResult(
                loanId = existing.id,
                repaymentId = repaymentId,
                amount = effectiveAmount,
                newRepaidAmount = Money.ofCents(newRepaidCents),
                remainingAmount = Money.ofCents(newRemainingCents),
                settled = isNowSettled,
            )
        }
    }

    suspend fun softDeleteLoan(loanId: Long) {
        database.withTransaction {
            val existing = loanDao.getLoanById(loanId)
                ?: throw IllegalArgumentException("未找到指定借支记录")
            require(existing.deletedAtEpochMillis == null) { "该借支记录已在已移除列表中" }
            val repayments = loanDao.getRepaymentsForLoan(existing.id)
            val now = clock()
            applyAggregatedLoanCashflows(
                loan = existing,
                repayments = repayments,
                reverse = true,
                now = now,
            )
            val affected = loanDao.softDeleteLoan(
                id = existing.id,
                deletedAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            require(affected == 1) { "移除借支记录失败" }
        }
    }

    suspend fun restoreLoan(loanId: Long) {
        database.withTransaction {
            val existing = loanDao.getLoanById(loanId)
                ?: throw IllegalArgumentException("未找到指定借支记录")
            require(existing.deletedAtEpochMillis != null) { "该借支记录当前未处于移除状态" }
            val repayments = loanDao.getRepaymentsForLoan(existing.id)
            val now = clock()
            applyAggregatedLoanCashflows(
                loan = existing,
                repayments = repayments,
                reverse = false,
                now = now,
            )
            val affected = loanDao.restoreLoan(
                id = existing.id,
                updatedAtEpochMillis = now,
            )
            require(affected == 1) { "恢复借支记录失败" }
        }
    }

    private suspend fun applyAggregatedLoanCashflows(
        loan: LoanEntity,
        repayments: List<LoanRepaymentEntity>,
        reverse: Boolean,
        now: Long,
    ) {
        val accountEntitiesById = linkedMapOf<Long, AccountEntity>()
        val deltaCentsByAccountId = linkedMapOf<Long, Long>()

        suspend fun accumulateDelta(
            accountId: Long,
            amount: Money,
            isRepayment: Boolean,
        ) {
            val accountEntity = accountEntitiesById[accountId]
                ?: accountDao.getById(accountId)?.also { accountEntitiesById[accountId] = it }
                ?: return
            val forwardDelta = LoanFormValidator.loanCashflowDeltaForAccount(
                account = accountEntity.toDomain(),
                direction = loan.direction,
                amount = amount,
                isRepayment = isRepayment,
            )
            val signedDelta = if (reverse) Math.negateExact(forwardDelta.cents) else forwardDelta.cents
            val previous = deltaCentsByAccountId[accountId] ?: 0L
            deltaCentsByAccountId[accountId] = runCatching {
                Math.addExact(previous, signedDelta)
            }.getOrElse {
                throw IllegalArgumentException("关联账户余额变更超出支持范围")
            }
        }

        loan.accountId?.let { accountId ->
            accumulateDelta(
                accountId = accountId,
                amount = Money.ofCents(loan.principalCents),
                isRepayment = false,
            )
        }
        repayments.forEach { repayment ->
            repayment.accountId?.let { accountId ->
                accumulateDelta(
                    accountId = accountId,
                    amount = Money.ofCents(repayment.amountCents),
                    isRepayment = true,
                )
            }
        }

        deltaCentsByAccountId.forEach { (accountId, totalDeltaCents) ->
            if (totalDeltaCents != 0L) {
                val accountEntity = accountEntitiesById.getValue(accountId)
                applyCheckedAccountBalanceDelta(accountEntity, totalDeltaCents, now)
            }
        }
    }

    private suspend fun loadActiveAccount(accountId: Long): AccountEntity {
        val account = accountDao.getById(accountId)
            ?: throw IllegalArgumentException("未找到指定的联动账户")
        require(!account.archived) { "已归档账户不支持资金联动，请先恢复账户" }
        return account
    }

    private suspend fun applyCheckedAccountBalanceDelta(
        account: AccountEntity,
        deltaCents: Long,
        now: Long,
    ) {
        val nextBalanceCents = runCatching {
            Math.addExact(account.balanceCents, deltaCents)
        }.getOrElse {
            throw IllegalArgumentException("联动后账户余额超出支持范围")
        }
        require(AccountFormValidator.isWithinMoneyCeiling(Money.ofCents(nextBalanceCents))) {
            "联动后账户余额超出支持范围"
        }
        val updatedRows = accountDao.updateBalance(
            id = account.id,
            balanceCents = nextBalanceCents,
            updatedAtEpochMillis = now,
        )
        require(updatedRows == 1) { "更新联动账户余额失败" }
    }

    private fun validateCounterparty(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotBlank()) { "往来人不能为空" }
        require(trimmed.length <= LoanFormValidator.MAX_COUNTERPARTY_LENGTH) {
            "往来人不能超过 ${LoanFormValidator.MAX_COUNTERPARTY_LENGTH} 个字"
        }
        return trimmed
    }

    private fun validateDates(occurredDateEpochDay: Long, dueDateEpochDay: Long?) {
        require(LoanFormValidator.isValidDateEpochDay(occurredDateEpochDay)) {
            "借支日期无效，请重新选择"
        }
        dueDateEpochDay?.let { due ->
            require(LoanFormValidator.isValidDateEpochDay(due)) { "约定还款日无效，请重新选择" }
            require(due >= occurredDateEpochDay) { "约定还款日不能早于借支日期" }
        }
    }

    private fun validateNote(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.length <= LoanFormValidator.MAX_NOTE_LENGTH) {
            "备注不能超过 ${LoanFormValidator.MAX_NOTE_LENGTH} 个字"
        }
        return trimmed
    }
}
