package com.nullcost.feature.assets

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.dao.AccountDao
import com.nullcost.core.database.dao.LoanDao
import com.nullcost.core.database.dao.TransactionDao
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Validated payload for creating a new deposit or liability account.
 */
data class AccountCreateDraft(
    val name: String,
    val type: AccountType,
    val initialBalance: Money = Money.ZERO,
    val creditLimit: Money? = null,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val includeInNetWorth: Boolean = true,
    val iconKey: String = AccountTypeCatalog.specFor(type).iconKey,
    val colorArgb: Long = AccountTypeCatalog.specFor(type).defaultColorArgb,
    val note: String = "",
)

/**
 * Validated payload for updating an existing account's metadata while preserving balance & polarity.
 */
data class AccountUpdateDraft(
    val id: Long,
    val name: String,
    val type: AccountType,
    val creditLimit: Money? = null,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val includeInNetWorth: Boolean = true,
    val iconKey: String = AccountTypeCatalog.specFor(type).iconKey,
    val colorArgb: Long = AccountTypeCatalog.specFor(type).defaultColorArgb,
    val note: String = "",
)

/**
 * Validated payload for manually calibrating an account's live balance.
 */
data class BalanceCalibrationDraft(
    val accountId: Long,
    val targetBalance: Money,
    val note: String = "",
)

/**
 * Atomic outcome returned after calibrating an account balance and persisting its
 * standalone [TransactionType.BALANCE_ADJUSTMENT] audit record.
 */
data class BalanceCalibrationResult(
    val accountId: Long,
    val transactionId: Long,
    val previousBalance: Money,
    val targetBalance: Money,
    val delta: Money,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
)

/**
 * Breakdown of references pointing to an account across all database tables
 * (including soft-deleted/archived rows so restore and migration backups stay consistent).
 */
data class AccountReferenceSummary(
    val transactionCount: Int = 0,
    val savingsPlanCount: Int = 0,
    val loanCount: Int = 0,
    val loanRepaymentCount: Int = 0,
) {
    val totalLoanReferenceCount: Int
        get() = loanCount + loanRepaymentCount

    val totalCount: Int
        get() = transactionCount + savingsPlanCount + loanCount + loanRepaymentCount

    val hasAnyReference: Boolean
        get() = totalCount > 0

    fun formatBlockingReason(): String {
        val parts = buildList {
            if (transactionCount > 0) add("$transactionCount 笔流水（含回收站）")
            if (savingsPlanCount > 0) add("$savingsPlanCount 个存款计划")
            if (totalLoanReferenceCount > 0) add("$totalLoanReferenceCount 条借支/还款记录")
        }
        val detail = parts.joinToString("、")
        return "无法永久删除：该账户已被 ${detail}关联，请保留归档以维护历史账单与备份完整性"
    }
}

/**
 * Offline repository managing deposit/liability account details, loan observation for net worth,
 * and atomic manual balance calibration.
 * Active accounts are archived (`archived = true`); only zero-reference archived accounts may be
 * permanently deleted after explicit user confirmation.
 */
class AssetsRepository(
    private val database: NullCostDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: () -> ZoneId = ZoneId::systemDefault,
) {
    private val accountDao: AccountDao = database.accountDao()
    private val loanDao: LoanDao = database.loanDao()
    private val transactionDao: TransactionDao = database.transactionDao()

    internal fun createSavingsPlanRepository(): SavingsPlanRepository =
        SavingsPlanRepository(database = database, clock = clock)

    internal fun createLoanRepository(): LoanRepository =
        LoanRepository(database = database, clock = clock)

    fun observeAllAccounts(): Flow<List<Account>> =
        accountDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    fun observeActiveAccounts(): Flow<List<Account>> =
        accountDao.observeActive().map { entities -> entities.map { it.toDomain() } }

    fun observeActiveLoans(): Flow<List<LoanRecord>> =
        loanDao.observeActiveLoans().map { entities -> entities.map { it.toDomain() } }

    suspend fun getAccountById(id: Long): Account? =
        accountDao.getById(id)?.toDomain()

    suspend fun createAccount(draft: AccountCreateDraft): Long {
        val trimmedName = validateAccountName(draft.name)
        require(AccountFormValidator.isWithinMoneyCeiling(draft.initialBalance)) {
            "账户余额超出支持范围"
        }

        val isLiability = draft.type.defaultIsLiability
        val effectiveLimit = if (isLiability) draft.creditLimit else null
        val effectiveBillingDay = if (isLiability) draft.billingDay else null
        val effectiveDueDay = if (isLiability) draft.dueDay else null
        validateLiabilityMetadata(effectiveLimit, effectiveBillingDay, effectiveDueDay)

        val resolvedIconKey = draft.iconKey.trim().ifEmpty { AccountTypeCatalog.specFor(draft.type).iconKey }

        return database.withTransaction {
            val nextSortOrder = (
                accountDao.getAll()
                    .filter { it.isLiability == isLiability }
                    .maxOfOrNull { it.sortOrder } ?: -1
                ) + 1
            val now = clock()
            val entity = AccountEntity(
                name = trimmedName,
                type = draft.type,
                balanceCents = draft.initialBalance.cents,
                isLiability = isLiability,
                creditLimitCents = effectiveLimit?.cents,
                billingDay = effectiveBillingDay,
                dueDay = effectiveDueDay,
                includeInNetWorth = draft.includeInNetWorth,
                iconKey = resolvedIconKey,
                colorArgb = draft.colorArgb,
                sortOrder = nextSortOrder,
                note = draft.note.trim(),
                archived = false,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            accountDao.insert(entity)
        }
    }

    suspend fun updateAccount(draft: AccountUpdateDraft) {
        val trimmedName = validateAccountName(draft.name)
        val resolvedIconKey = draft.iconKey.trim().ifEmpty { AccountTypeCatalog.specFor(draft.type).iconKey }

        database.withTransaction {
            val existing = accountDao.getById(draft.id)
                ?: throw IllegalArgumentException("未找到指定账户")
            require(draft.type.defaultIsLiability == existing.isLiability) {
                "编辑账户不支持切换资产与负债类型"
            }

            val effectiveLimit = if (existing.isLiability) draft.creditLimit else null
            val effectiveBillingDay = if (existing.isLiability) draft.billingDay else null
            val effectiveDueDay = if (existing.isLiability) draft.dueDay else null
            validateLiabilityMetadata(effectiveLimit, effectiveBillingDay, effectiveDueDay)

            val updated = existing.copy(
                name = trimmedName,
                type = draft.type,
                creditLimitCents = effectiveLimit?.cents,
                billingDay = effectiveBillingDay,
                dueDay = effectiveDueDay,
                includeInNetWorth = draft.includeInNetWorth,
                iconKey = resolvedIconKey,
                colorArgb = draft.colorArgb,
                note = draft.note.trim(),
                updatedAtEpochMillis = clock(),
            )
            accountDao.update(updated)
        }
    }

    suspend fun archiveAccount(accountId: Long) {
        val existing = accountDao.getById(accountId)
            ?: throw IllegalArgumentException("未找到指定账户")
        accountDao.setArchived(
            id = existing.id,
            archived = true,
            updatedAtEpochMillis = clock(),
        )
    }

    suspend fun restoreAccount(accountId: Long) {
        val existing = accountDao.getById(accountId)
            ?: throw IllegalArgumentException("未找到指定账户")
        accountDao.setArchived(
            id = existing.id,
            archived = false,
            updatedAtEpochMillis = clock(),
        )
    }

    /**
     * Counts all references to [accountId] across transactions (including recycle bin),
     * savings plans, loans, and loan repayments in a single consistent transaction.
     */
    suspend fun getAccountReferenceSummary(accountId: Long): AccountReferenceSummary =
        database.withTransaction {
            readAccountReferenceSummary(accountId)
        }

    /**
     * Permanently deletes an ALREADY archived account only if it has zero references across
     * transactions (including recycle bin), savings plans, loans, and loan repayments.
     * MUST only be invoked after explicit user confirmation.
     */
    suspend fun deleteArchivedAccountPermanently(accountId: Long) {
        database.withTransaction {
            val existing = accountDao.getById(accountId)
                ?: throw IllegalArgumentException("未找到指定账户")
            require(existing.archived) {
                "仅支持永久删除已归档的账户，请先归档该账户"
            }
            val references = readAccountReferenceSummary(accountId)
            require(!references.hasAnyReference) {
                references.formatBlockingReason()
            }
            val deletedRows = accountDao.purgeArchivedById(accountId)
            require(deletedRows == 1) { "永久删除账户失败" }
        }
    }

    private suspend fun readAccountReferenceSummary(accountId: Long): AccountReferenceSummary =
        AccountReferenceSummary(
            transactionCount = accountDao.countTransactionsReferencingAccount(accountId),
            savingsPlanCount = accountDao.countSavingsPlansReferencingAccount(accountId),
            loanCount = accountDao.countLoansReferencingAccount(accountId),
            loanRepaymentCount = accountDao.countLoanRepaymentsReferencingAccount(accountId),
        )

    /**
     * Atomically calibrates an active account's live balance to [BalanceCalibrationDraft.targetBalance]
     * by inserting a standalone [TransactionType.BALANCE_ADJUSTMENT] audit record (excluded from daily stats)
     * without mutating any existing historical transaction rows.
     */
    suspend fun calibrateAccountBalance(draft: BalanceCalibrationDraft): BalanceCalibrationResult {
        require(AccountFormValidator.isWithinMoneyCeiling(draft.targetBalance)) {
            "目标余额超出支持范围"
        }
        val trimmedNote = draft.note.trim()
        require(trimmedNote.length <= BalanceCalibrationFormValidator.MAX_NOTE_LENGTH) {
            "校准备注不能超过 ${BalanceCalibrationFormValidator.MAX_NOTE_LENGTH} 个字"
        }

        return database.withTransaction {
            val existing = accountDao.getById(draft.accountId)
                ?: throw IllegalArgumentException("未找到指定账户")
            require(!existing.archived) {
                "已归档账户请先恢复后再校准余额"
            }

            val deltaCents = runCatching {
                Math.subtractExact(draft.targetBalance.cents, existing.balanceCents)
            }.getOrElse {
                throw IllegalArgumentException("校准差额超出支持范围")
            }
            require(deltaCents != 0L) {
                "目标余额与当前余额一致，无需校准"
            }

            val now = clock()
            val localDateEpochDay = Instant.ofEpochMilli(now)
                .atZone(zoneId())
                .toLocalDate()
                .toEpochDay()

            val adjustmentEntity = TransactionEntity(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amountCents = deltaCents,
                occurredAtEpochMillis = now,
                localDateEpochDay = localDateEpochDay,
                categoryId = null,
                accountId = existing.id,
                targetAccountId = null,
                note = trimmedNote,
                merchant = "",
                excludeFromStats = true,
                refundOfId = null,
                importBatchId = null,
                receiptRelativePath = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                deletedAtEpochMillis = null,
            )
            val txId = transactionDao.insert(adjustmentEntity)
            val updatedRows = accountDao.updateBalance(
                id = existing.id,
                balanceCents = draft.targetBalance.cents,
                updatedAtEpochMillis = now,
            )
            require(updatedRows == 1) { "更新账户余额失败" }

            BalanceCalibrationResult(
                accountId = existing.id,
                transactionId = txId,
                previousBalance = Money.ofCents(existing.balanceCents),
                targetBalance = draft.targetBalance,
                delta = Money.ofCents(deltaCents),
                occurredAtEpochMillis = now,
                localDateEpochDay = localDateEpochDay,
            )
        }
    }

    private fun validateAccountName(rawName: String): String {
        val trimmed = rawName.trim()
        require(trimmed.isNotBlank()) { "账户名称不能为空" }
        require(trimmed.length <= AccountFormValidator.MAX_NAME_LENGTH) {
            "账户名称不能超过 ${AccountFormValidator.MAX_NAME_LENGTH} 个字"
        }
        return trimmed
    }

    private fun validateLiabilityMetadata(
        creditLimit: Money?,
        billingDay: Int?,
        dueDay: Int?,
    ) {
        creditLimit?.let {
            require(it.cents >= 0L) { "信用额度不能为负数" }
            require(AccountFormValidator.isWithinMoneyCeiling(it)) { "信用额度超出支持范围" }
        }
        billingDay?.let {
            require(it in AccountFormValidator.MIN_MONTH_DAY..AccountFormValidator.MAX_MONTH_DAY) {
                "账单日必须在 1 到 31 之间"
            }
        }
        dueDay?.let {
            require(it in AccountFormValidator.MIN_MONTH_DAY..AccountFormValidator.MAX_MONTH_DAY) {
                "还款日必须在 1 到 31 之间"
            }
        }
    }
}
