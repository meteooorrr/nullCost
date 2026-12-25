package com.nullcost.feature.ledger

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.dao.AccountDao
import com.nullcost.core.database.dao.TagDao
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.database.mapper.toEntity
import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Validated input draft for recording or editing a ledger transaction.
 */
data class QuickTransactionDraft(
    val type: TransactionType,
    val amount: Money,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val targetAccountId: Long? = null,
    val note: String = "",
    val merchant: String = "",
    val tagIds: List<Long> = emptyList(),
    val excludeFromStats: Boolean = false,
    val receiptRelativePath: String? = null,
)

/**
 * Input draft for registering a full or partial refund against an existing expense transaction.
 */
data class RefundDraft(
    val originalTransactionId: Long,
    val amount: Money,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val accountId: Long? = null,
    val note: String = "",
    val tagIds: List<Long> = emptyList(),
    val excludeFromStats: Boolean? = null,
)

/**
 * Exact integer-cent refund summary computed for an expense transaction.
 */
data class ExpenseRefundSummary(
    val originalTransactionId: Long,
    val originalAmount: Money,
    val refundedAmount: Money,
    val remainingRefundableAmount: Money,
    val netExpenseAmount: Money,
    val refundCount: Int,
) {
    val isFullyRefunded: Boolean
        get() = remainingRefundableAmount.isZero
}

/**
 * Repository for manual quick bookkeeping, daily-grouped ledger queries, transaction editing,
 * refund offset registration, and atomic hybrid account balance linkage.
 */
class LedgerRepository(
    internal val database: NullCostDatabase,
    internal val clock: () -> Long = System::currentTimeMillis,
) {
    private val transactionDao = database.transactionDao()
    private val categoryDao = database.categoryDao()
    private val tagDao = database.tagDao()
    private val accountDao = database.accountDao()
    internal val validator = LedgerTransactionValidator(database)

    fun observeActiveCategories(type: CategoryType): Flow<List<Category>> =
        categoryDao.observeActiveByType(type).map { list -> list.map { it.toDomain() } }

    fun observeAllCategories(): Flow<List<Category>> = combine(
        categoryDao.observeAllByType(CategoryType.EXPENSE),
        categoryDao.observeAllByType(CategoryType.INCOME),
    ) { expenseEntities, incomeEntities ->
        (expenseEntities + incomeEntities).map { it.toDomain() }
    }

    fun observeActiveTags(): Flow<List<Tag>> =
        tagDao.observeActive().map { list -> list.map { it.toDomain() } }

    fun observeAllTags(): Flow<List<Tag>> =
        tagDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeActiveAccounts(): Flow<List<Account>> =
        accountDao.observeActive().map { list -> list.map { it.toDomain() } }

    fun observeAllAccounts(): Flow<List<Account>> =
        accountDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeRecentTransactions(limit: Int = DEFAULT_RECENT_LIMIT): Flow<List<Transaction>> {
        require(limit > 0) { "Recent transaction limit must be positive" }
        return transactionDao
            .observeByDateRange(startEpochDay = Long.MIN_VALUE, endEpochDay = Long.MAX_VALUE)
            .map { entities -> attachTags(tagDao, entities.take(limit)) }
    }

    /**
     * Observes active (non-deleted) transactions in the inclusive [startEpochDay]..[endEpochDay]
     * range, ordered by `localDateEpochDay DESC, occurredAtEpochMillis DESC, id DESC`, with tags.
     */
    fun observeTransactionsByDateRange(
        startEpochDay: Long,
        endEpochDay: Long,
    ): Flow<List<Transaction>> = transactionDao
        .observeByDateRange(startEpochDay = startEpochDay, endEpochDay = endEpochDay)
        .map { entities -> attachTags(tagDao, entities) }

    /**
     * Observes soft-deleted transactions currently in the recycle bin, ordered by
     * `deletedAtEpochMillis DESC, id DESC`, with their tags attached.
     */
    fun observeDeletedTransactions(): Flow<List<Transaction>> =
        transactionDao.observeDeleted().map { entities -> attachTags(tagDao, entities) }

    /**
     * Observes the count of soft-deleted transactions in the recycle bin without hydrating tags.
     */
    fun observeDeletedTransactionCount(): Flow<Int> =
        transactionDao.observeDeleted().map { it.size }.distinctUntilChanged()

    suspend fun getTransactionById(id: Long): Transaction? {
        val entity = transactionDao.getById(id) ?: return null
        val tagIds = tagDao.getTagIdsForTransaction(id)
        return entity.toDomain(tagIds = tagIds)
    }

    /**
     * Returns all active (non-deleted) refund transactions linked to [originalTransactionId],
     * with their tags attached, ordered chronologically.
     */
    suspend fun getRefundsForTransaction(originalTransactionId: Long): List<Transaction> =
        attachTags(tagDao, transactionDao.getRefundsForTransaction(originalTransactionId))

    /**
     * Computes an exact integer-cent refund summary for an existing active expense transaction.
     * Returns `null` if the transaction does not exist, is soft-deleted, or is not an expense.
     */
    suspend fun getExpenseRefundSummary(originalTransactionId: Long): ExpenseRefundSummary? {
        val original = transactionDao.getById(originalTransactionId) ?: return null
        if (original.deletedAtEpochMillis != null || original.type != TransactionType.EXPENSE) {
            return null
        }
        val refunds = transactionDao.getRefundsForTransaction(original.id)
        val refundedCents = refunds.fold(0L) { acc, entity -> Math.addExact(acc, entity.amountCents) }
        val remainingCents = (original.amountCents - refundedCents).coerceAtLeast(0L)
        val originalMoney = Money.ofCents(original.amountCents)
        val refundedMoney = Money.ofCents(refundedCents)
        return ExpenseRefundSummary(
            originalTransactionId = original.id,
            originalAmount = originalMoney,
            refundedAmount = refundedMoney,
            remainingRefundableAmount = Money.ofCents(remainingCents),
            netExpenseAmount = originalMoney - refundedMoney,
            refundCount = refunds.size,
        )
    }

    /**
     * Atomically validates, persists, links tags, and applies exact integer-cent account balance
     * deltas for a manual quick-entry transaction.
     */
    suspend fun recordTransaction(draft: QuickTransactionDraft): Long {
        require(draft.type in SUPPORTED_MANUAL_TYPES) {
            "不支持的手动快捷记账类型: ${draft.type}"
        }
        require(draft.amount.isPositive) { "记账金额必须大于 0" }

        val distinctTagIds = draft.tagIds.distinct()
        val trimmedNote = draft.note.trim()

        return database.withTransaction {
            validator.validateDraft(draft = draft, existing = null)
            validator.validateTags(tagIds = distinctTagIds, allowedArchivedTagIds = emptySet())

            val now = clock()
            val resolvedExclude = if (draft.type.affectsDailyStatsByDefault) draft.excludeFromStats else false
            val domainTx = Transaction(
                id = 0L,
                type = draft.type,
                amount = draft.amount,
                occurredAtEpochMillis = draft.occurredAtEpochMillis,
                localDateEpochDay = draft.localDateEpochDay,
                categoryId = draft.categoryId,
                accountId = draft.accountId,
                targetAccountId = draft.targetAccountId,
                note = trimmedNote,
                merchant = draft.merchant.trim(),
                tagIds = distinctTagIds,
                excludeFromStats = resolvedExclude,
                receiptRelativePath = draft.receiptRelativePath,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )

            val insertedId = transactionDao.insert(domainTx.toEntity())
            if (distinctTagIds.isNotEmpty()) {
                tagDao.replaceTransactionTags(transactionId = insertedId, tagIds = distinctTagIds)
            }

            applyNetBalanceDeltas(
                accountDao = accountDao,
                oldTx = null,
                newTx = domainTx.copy(id = insertedId),
                now = now,
            )
            insertedId
        }
    }

    /**
     * Atomically validates and records a full or partial [TransactionType.REFUND] offsetting an
     * existing active [TransactionType.EXPENSE], inheriting its category and default
     * `excludeFromStats` flag, and syncing the linked account balance (asset +, liability -).
     */
    suspend fun recordRefund(draft: RefundDraft): Long {
        val distinctTagIds = draft.tagIds.distinct()
        val trimmedNote = draft.note.trim()

        return database.withTransaction {
            val context = validator.validateRefundDraft(draft)
            validator.validateTags(tagIds = distinctTagIds, allowedArchivedTagIds = emptySet())

            val now = clock()
            val resolvedExclude = draft.excludeFromStats ?: context.original.excludeFromStats
            val domainTx = Transaction(
                id = 0L,
                type = TransactionType.REFUND,
                amount = draft.amount,
                occurredAtEpochMillis = draft.occurredAtEpochMillis,
                localDateEpochDay = draft.localDateEpochDay,
                categoryId = context.original.categoryId,
                accountId = draft.accountId,
                targetAccountId = null,
                note = trimmedNote,
                tagIds = distinctTagIds,
                excludeFromStats = resolvedExclude,
                refundOfId = context.original.id,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )

            val insertedId = transactionDao.insert(domainTx.toEntity())
            if (distinctTagIds.isNotEmpty()) {
                tagDao.replaceTransactionTags(transactionId = insertedId, tagIds = distinctTagIds)
            }

            applyNetBalanceDeltas(
                accountDao = accountDao,
                oldTx = null,
                newTx = domainTx.copy(id = insertedId),
                now = now,
            )
            insertedId
        }
    }

    /**
     * Atomically updates an existing active transaction: reverts its prior account balance delta(s),
     * updates fields & tags while preserving immutable/system metadata, enforces refund integrity
     * guardrails, and applies the new delta(s).
     */
    suspend fun updateTransaction(
        transactionId: Long,
        draft: QuickTransactionDraft,
    ): Transaction {
        val distinctTagIds = draft.tagIds.distinct()
        val trimmedNote = draft.note.trim()

        return database.withTransaction {
            val existingEntity = requireNotNull(transactionDao.getById(transactionId)) {
                "流水记录不存在"
            }
            require(existingEntity.deletedAtEpochMillis == null) {
                "回收站中的流水记录不能直接编辑"
            }
            val existingTagIds = tagDao.getTagIdsForTransaction(transactionId)
            val existingTx = existingEntity.toDomain(tagIds = existingTagIds)

            validator.validateDraft(draft = draft, existing = existingTx)
            validator.validateTags(tagIds = distinctTagIds, allowedArchivedTagIds = existingTagIds.toSet())

            val now = clock()
            val resolvedExclude = when {
                draft.type.affectsDailyStatsByDefault -> draft.excludeFromStats
                draft.type == TransactionType.BALANCE_ADJUSTMENT -> existingTx.excludeFromStats
                else -> false
            }
            val updatedTx = existingTx.copy(
                type = draft.type,
                amount = draft.amount,
                occurredAtEpochMillis = draft.occurredAtEpochMillis,
                localDateEpochDay = draft.localDateEpochDay,
                categoryId = draft.categoryId,
                accountId = draft.accountId,
                targetAccountId = draft.targetAccountId,
                note = trimmedNote,
                tagIds = distinctTagIds,
                excludeFromStats = resolvedExclude,
                updatedAtEpochMillis = now,
            )

            transactionDao.update(updatedTx.toEntity())
            if (existingTx.type == TransactionType.EXPENSE &&
                existingTx.excludeFromStats != updatedTx.excludeFromStats
            ) {
                val linkedRefunds = transactionDao.getRefundsForTransaction(existingTx.id)
                for (refundEntity in linkedRefunds) {
                    if (refundEntity.excludeFromStats == existingTx.excludeFromStats) {
                        transactionDao.update(
                            refundEntity.copy(
                                excludeFromStats = updatedTx.excludeFromStats,
                                updatedAtEpochMillis = now,
                            ),
                        )
                    }
                }
            }
            tagDao.replaceTransactionTags(transactionId = transactionId, tagIds = distinctTagIds)
            applyNetBalanceDeltas(
                accountDao = accountDao,
                oldTx = existingTx,
                newTx = updatedTx,
                now = now,
            )
            updatedTx
        }
    }

    /**
     * Soft-deletes an active transaction into the recycle bin and atomically rolls back its
     * exact integer-cent balance delta(s) on any linked account(s).
     */
    suspend fun softDeleteTransaction(transactionId: Long): Transaction =
        database.withTransaction {
            val existingEntity = requireNotNull(transactionDao.getById(transactionId)) {
                "流水记录不存在"
            }
            validator.validateSoftDelete(existingEntity)

            val existingTagIds = tagDao.getTagIdsForTransaction(transactionId)
            val existingTx = existingEntity.toDomain(tagIds = existingTagIds)
            val now = clock()
            val rowsUpdated = transactionDao.softDelete(
                id = transactionId,
                deletedAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            require(rowsUpdated == 1) { "该流水已在回收站中" }

            applyNetBalanceDeltas(
                accountDao = accountDao,
                oldTx = existingTx,
                newTx = null,
                now = now,
            )
            existingTx.copy(
                deletedAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
        }

    /**
     * Restores a soft-deleted transaction from the recycle bin and atomically re-applies its
     * exact integer-cent balance delta(s) to any linked account(s).
     */
    suspend fun restoreTransaction(transactionId: Long): Transaction =
        database.withTransaction {
            val existingEntity = requireNotNull(transactionDao.getById(transactionId)) {
                "流水记录不存在"
            }
            validator.validateRestore(existingEntity)

            val existingTagIds = tagDao.getTagIdsForTransaction(transactionId)
            val now = clock()
            val rowsUpdated = transactionDao.restore(
                id = transactionId,
                updatedAtEpochMillis = now,
            )
            require(rowsUpdated == 1) { "该流水不在回收站中" }

            val restoredTx = existingEntity
                .toDomain(tagIds = existingTagIds)
                .copy(
                    deletedAtEpochMillis = null,
                    updatedAtEpochMillis = now,
                )
            applyNetBalanceDeltas(
                accountDao = accountDao,
                oldTx = null,
                newTx = restoredTx,
                now = now,
            )
            restoredTx
        }

    /**
     * Permanently deletes a transaction that is ALREADY in the recycle bin.
     * MUST only be invoked after explicit user confirmation in the recycle bin UI.
     * Linked account balances are untouched because they were already rolled back on soft-delete.
     */
    suspend fun purgeDeletedTransaction(transactionId: Long) {
        database.withTransaction {
            val existingEntity = requireNotNull(transactionDao.getById(transactionId)) {
                "流水记录不存在"
            }
            require(existingEntity.deletedAtEpochMillis != null) {
                "仅回收站内的流水支持彻底删除"
            }
            val rowsDeleted = transactionDao.purgeDeletedById(transactionId)
            require(rowsDeleted == 1) { "仅回收站内的流水支持彻底删除" }
        }
    }

    companion object {
        const val DEFAULT_RECENT_LIMIT: Int = 5

        val SUPPORTED_MANUAL_TYPES: Set<TransactionType> = setOf(
            TransactionType.EXPENSE,
            TransactionType.INCOME,
            TransactionType.TRANSFER,
            TransactionType.DEBT_REPAYMENT,
        )
    }
}

private const val SQLITE_IN_CLAUSE_CHUNK: Int = 500

private suspend fun attachTags(
    tagDao: TagDao,
    entities: List<TransactionEntity>,
): List<Transaction> {
    if (entities.isEmpty()) return emptyList()
    val tagMap = mutableMapOf<Long, MutableList<Long>>()
    for (chunk in entities.map { it.id }.chunked(SQLITE_IN_CLAUSE_CHUNK)) {
        for (ref in tagDao.getTransactionTagsForTransactions(chunk)) {
            tagMap.getOrPut(ref.transactionId) { mutableListOf() }.add(ref.tagId)
        }
    }
    return entities.map { entity -> entity.toDomain(tagIds = tagMap[entity.id].orEmpty()) }
}

internal suspend fun applyNetBalanceDeltas(
    accountDao: AccountDao,
    oldTx: Transaction?,
    newTx: Transaction?,
    now: Long,
) {
    val involvedIds = buildSet {
        oldTx?.accountId?.let(::add)
        oldTx?.targetAccountId?.let(::add)
        newTx?.accountId?.let(::add)
        newTx?.targetAccountId?.let(::add)
    }
    for (accountId in involvedIds) {
        val account = accountDao.getById(accountId)?.toDomain() ?: continue
        val oldDelta = if (oldTx != null) {
            LedgerCalculator.balanceDeltaForAccount(account, oldTx)
        } else {
            Money.ZERO
        }
        val newDelta = if (newTx != null) {
            LedgerCalculator.balanceDeltaForAccount(account, newTx)
        } else {
            Money.ZERO
        }
        val netDelta = newDelta - oldDelta
        if (!netDelta.isZero) {
            accountDao.adjustBalance(
                id = accountId,
                deltaCents = netDelta.cents,
                updatedAtEpochMillis = now,
            )
        }
    }
}
