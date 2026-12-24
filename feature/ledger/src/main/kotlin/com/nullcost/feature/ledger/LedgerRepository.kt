package com.nullcost.feature.ledger

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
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
    val tagIds: List<Long> = emptyList(),
)

/**
 * Repository for manual quick bookkeeping, daily-grouped ledger queries, transaction editing,
 * and atomic hybrid account balance linkage.
 */
class LedgerRepository(
    private val database: NullCostDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val transactionDao = database.transactionDao()
    private val categoryDao = database.categoryDao()
    private val tagDao = database.tagDao()
    private val accountDao = database.accountDao()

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
            .map { entities -> attachTags(entities.take(limit)) }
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
        .map { entities -> attachTags(entities) }

    suspend fun getTransactionById(id: Long): Transaction? {
        val entity = transactionDao.getById(id) ?: return null
        val tagIds = tagDao.getTagIdsForTransaction(id)
        return entity.toDomain(tagIds = tagIds)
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
            validateDraft(draft = draft, existing = null)
            validateTags(tagIds = distinctTagIds, allowedArchivedTagIds = emptySet())

            val now = clock()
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
                tagIds = distinctTagIds,
                excludeFromStats = false,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )

            val insertedId = transactionDao.insert(domainTx.toEntity())
            if (distinctTagIds.isNotEmpty()) {
                tagDao.replaceTransactionTags(transactionId = insertedId, tagIds = distinctTagIds)
            }

            applyNetBalanceDeltas(
                oldTx = null,
                newTx = domainTx.copy(id = insertedId),
                now = now,
            )
            insertedId
        }
    }

    /**
     * Atomically updates an existing active transaction: reverts its prior account balance delta(s),
     * updates fields & tags while preserving immutable/system metadata, and applies the new delta(s).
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

            validateDraft(draft = draft, existing = existingTx)
            validateTags(tagIds = distinctTagIds, allowedArchivedTagIds = existingTagIds.toSet())

            val now = clock()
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
                updatedAtEpochMillis = now,
            )

            transactionDao.update(updatedTx.toEntity())
            tagDao.replaceTransactionTags(transactionId = transactionId, tagIds = distinctTagIds)
            applyNetBalanceDeltas(oldTx = existingTx, newTx = updatedTx, now = now)
            updatedTx
        }
    }

    private suspend fun attachTags(entities: List<TransactionEntity>): List<Transaction> {
        if (entities.isEmpty()) return emptyList()
        val tagMap = mutableMapOf<Long, MutableList<Long>>()
        for (chunk in entities.map { it.id }.chunked(SQLITE_IN_CLAUSE_CHUNK)) {
            for (ref in tagDao.getTransactionTagsForTransactions(chunk)) {
                tagMap.getOrPut(ref.transactionId) { mutableListOf() }.add(ref.tagId)
            }
        }
        return entities.map { entity -> entity.toDomain(tagIds = tagMap[entity.id].orEmpty()) }
    }

    private suspend fun validateDraft(
        draft: QuickTransactionDraft,
        existing: Transaction?,
    ) {
        if (existing != null && existing.type !in SUPPORTED_MANUAL_TYPES) {
            validateSpecialTransactionEdit(draft = draft, existing = existing)
            return
        }
        require(draft.type in SUPPORTED_MANUAL_TYPES) {
            "不支持的手动快捷记账类型: ${draft.type}"
        }
        require(draft.amount.isPositive) { "记账金额必须大于 0" }
        val allowedArchivedAccounts = existing
            ?.let { setOfNotNull(it.accountId, it.targetAccountId) }
            .orEmpty()
        when (draft.type) {
            TransactionType.EXPENSE,
            TransactionType.INCOME,
            -> validateStandardEntry(
                draft = draft,
                allowedArchivedCategoryId = existing?.categoryId,
                allowedArchivedAccountIds = allowedArchivedAccounts,
            )
            TransactionType.TRANSFER,
            TransactionType.DEBT_REPAYMENT,
            -> validateTransferEntry(
                draft = draft,
                allowedArchivedAccountIds = allowedArchivedAccounts,
            )
            TransactionType.REFUND,
            TransactionType.BALANCE_ADJUSTMENT,
            -> throw IllegalArgumentException("不支持的手动快捷记账类型: ${draft.type}")
        }
    }

    private suspend fun validateSpecialTransactionEdit(
        draft: QuickTransactionDraft,
        existing: Transaction,
    ) {
        require(draft.type == existing.type) { "当前流水类型不支持更改" }
        require(draft.targetAccountId == null) { "当前流水类型不能指定目标账户" }
        when (existing.type) {
            TransactionType.REFUND -> {
                require(draft.amount.isPositive) { "退款金额必须大于 0" }
                draft.categoryId?.let { categoryId ->
                    val category = requireNotNull(categoryDao.getById(categoryId)) { "所选分类不存在" }
                    require(category.type == CategoryType.EXPENSE) { "退款只能关联支出分类" }
                    require(!category.archived || category.id == existing.categoryId) { "所选分类已停用" }
                }
                draft.accountId?.let { accountId ->
                    val account = requireNotNull(accountDao.getById(accountId)) { "所选账户不存在" }
                    require(!account.archived || account.id == existing.accountId) { "所选账户已归档" }
                }
            }
            TransactionType.BALANCE_ADJUSTMENT -> {
                require(draft.categoryId == null) { "余额校准不能选择收支分类" }
                require(draft.amount == existing.amount) { "余额校准金额不支持修改" }
                require(draft.accountId == existing.accountId) { "余额校准关联账户不支持修改" }
                val accountId = requireNotNull(draft.accountId) { "余额校准必须关联账户" }
                val account = requireNotNull(accountDao.getById(accountId)) { "所选账户不存在" }
                require(!account.archived || account.id == existing.accountId) { "所选账户已归档" }
            }
            else -> throw IllegalArgumentException("不支持的流水类型: ${existing.type}")
        }
    }

    private suspend fun validateStandardEntry(
        draft: QuickTransactionDraft,
        allowedArchivedCategoryId: Long?,
        allowedArchivedAccountIds: Set<Long>,
    ) {
        val categoryId = requireNotNull(draft.categoryId) { "请选择分类" }
        val category = requireNotNull(categoryDao.getById(categoryId)) { "所选分类不存在" }
        val expectedType = if (draft.type == TransactionType.EXPENSE) CategoryType.EXPENSE else CategoryType.INCOME
        require(category.type == expectedType) { "所选分类与记账类型不匹配" }
        require(!category.archived || category.id == allowedArchivedCategoryId) { "所选分类已停用" }
        require(draft.targetAccountId == null) { "日常收支不能指定目标账户" }

        val accountId = draft.accountId ?: return
        val account = requireNotNull(accountDao.getById(accountId)) { "所选账户不存在" }
        require(!account.archived || account.id in allowedArchivedAccountIds) { "所选账户已归档" }
    }

    private suspend fun validateTransferEntry(
        draft: QuickTransactionDraft,
        allowedArchivedAccountIds: Set<Long>,
    ) {
        require(draft.categoryId == null) { "转账或还款不能选择收支分类" }
        val sourceId = requireNotNull(draft.accountId) { "请选择转出账户" }
        val targetId = requireNotNull(draft.targetAccountId) {
            if (draft.type == TransactionType.DEBT_REPAYMENT) "请选择待还负债账户" else "请选择转入账户"
        }
        require(sourceId != targetId) { "转出账户与转入账户不能相同" }

        val source = requireNotNull(accountDao.getById(sourceId)) { "转出账户不存在" }
        val target = requireNotNull(accountDao.getById(targetId)) { "转入账户不存在" }
        require(!source.archived || source.id in allowedArchivedAccountIds) { "所选账户已归档" }
        require(!target.archived || target.id in allowedArchivedAccountIds) { "所选账户已归档" }
    }

    private suspend fun validateTags(
        tagIds: List<Long>,
        allowedArchivedTagIds: Set<Long>,
    ) {
        for (tagId in tagIds) {
            val tag = requireNotNull(tagDao.getById(tagId)) { "所选标签不存在" }
            require(!tag.archived || tag.id in allowedArchivedTagIds) { "所选标签已停用" }
        }
    }

    private suspend fun applyNetBalanceDeltas(
        oldTx: Transaction?,
        newTx: Transaction,
        now: Long,
    ) {
        val involvedIds = buildSet {
            oldTx?.accountId?.let(::add)
            oldTx?.targetAccountId?.let(::add)
            newTx.accountId?.let(::add)
            newTx.targetAccountId?.let(::add)
        }
        for (accountId in involvedIds) {
            val account = accountDao.getById(accountId)?.toDomain() ?: continue
            val oldDelta = if (oldTx != null) {
                LedgerCalculator.balanceDeltaForAccount(account, oldTx)
            } else {
                Money.ZERO
            }
            val newDelta = LedgerCalculator.balanceDeltaForAccount(account, newTx)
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

    companion object {
        const val DEFAULT_RECENT_LIMIT: Int = 5
        private const val SQLITE_IN_CLAUSE_CHUNK: Int = 500

        val SUPPORTED_MANUAL_TYPES: Set<TransactionType> = setOf(
            TransactionType.EXPENSE,
            TransactionType.INCOME,
            TransactionType.TRANSFER,
            TransactionType.DEBT_REPAYMENT,
        )
    }
}
