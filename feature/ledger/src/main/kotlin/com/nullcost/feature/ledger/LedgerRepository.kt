package com.nullcost.feature.ledger

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.entity.AccountEntity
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
 * Validated input draft for recording a manual quick-entry ledger transaction.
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
 * Repository for manual quick bookkeeping and atomic hybrid account balance linkage.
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

    fun observeActiveAccounts(): Flow<List<Account>> =
        accountDao.observeActive().map { list -> list.map { it.toDomain() } }

    fun observeAllAccounts(): Flow<List<Account>> =
        accountDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeRecentTransactions(limit: Int = DEFAULT_RECENT_LIMIT): Flow<List<Transaction>> {
        require(limit > 0) { "Recent transaction limit must be positive" }
        return transactionDao
            .observeByDateRange(startEpochDay = Long.MIN_VALUE, endEpochDay = Long.MAX_VALUE)
            .map { entities ->
                val sliced = entities.take(limit)
                if (sliced.isEmpty()) {
                    emptyList()
                } else {
                    val tagMap = tagDao
                        .getTransactionTagsForTransactions(sliced.map { it.id })
                        .groupBy(keySelector = { it.transactionId }, valueTransform = { it.tagId })
                    sliced.map { entity -> entity.toDomain(tagIds = tagMap[entity.id].orEmpty()) }
                }
            }
    }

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
            val linkedAccounts = validateAndResolveAccounts(draft)
            validateTags(distinctTagIds)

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

            val persistedTx = domainTx.copy(id = insertedId)
            for (accountEntity in linkedAccounts) {
                val delta = LedgerCalculator.balanceDeltaForAccount(accountEntity.toDomain(), persistedTx)
                if (!delta.isZero) {
                    accountDao.adjustBalance(
                        id = accountEntity.id,
                        deltaCents = delta.cents,
                        updatedAtEpochMillis = now,
                    )
                }
            }

            insertedId
        }
    }

    private suspend fun validateAndResolveAccounts(draft: QuickTransactionDraft): List<AccountEntity> =
        when (draft.type) {
            TransactionType.EXPENSE,
            TransactionType.INCOME,
            -> validateStandardEntry(draft)
            TransactionType.TRANSFER,
            TransactionType.DEBT_REPAYMENT,
            -> validateTransferEntry(draft)
            TransactionType.REFUND,
            TransactionType.BALANCE_ADJUSTMENT,
            -> throw IllegalArgumentException("不支持的手动快捷记账类型: ${draft.type}")
        }

    private suspend fun validateStandardEntry(draft: QuickTransactionDraft): List<AccountEntity> {
        val categoryId = requireNotNull(draft.categoryId) { "请选择分类" }
        val category = requireNotNull(categoryDao.getById(categoryId)) { "所选分类不存在" }
        val expectedType = if (draft.type == TransactionType.EXPENSE) CategoryType.EXPENSE else CategoryType.INCOME
        require(category.type == expectedType) { "所选分类与记账类型不匹配" }
        require(!category.archived) { "所选分类已停用" }
        require(draft.targetAccountId == null) { "日常收支不能指定目标账户" }

        val accountId = draft.accountId ?: return emptyList()
        val account = requireNotNull(accountDao.getById(accountId)) { "所选账户不存在" }
        require(!account.archived) { "所选账户已归档" }
        return listOf(account)
    }

    private suspend fun validateTransferEntry(draft: QuickTransactionDraft): List<AccountEntity> {
        require(draft.categoryId == null) { "转账或还款不能选择收支分类" }
        val sourceId = requireNotNull(draft.accountId) { "请选择转出账户" }
        val targetId = requireNotNull(draft.targetAccountId) {
            if (draft.type == TransactionType.DEBT_REPAYMENT) "请选择待还负债账户" else "请选择转入账户"
        }
        require(sourceId != targetId) { "转出账户与转入账户不能相同" }

        val source = requireNotNull(accountDao.getById(sourceId)) { "转出账户不存在" }
        val target = requireNotNull(accountDao.getById(targetId)) { "转入账户不存在" }
        require(!source.archived && !target.archived) { "所选账户已归档" }
        return listOf(source, target)
    }

    private suspend fun validateTags(tagIds: List<Long>) {
        for (tagId in tagIds) {
            val tag = requireNotNull(tagDao.getById(tagId)) { "所选标签不存在" }
            require(!tag.archived) { "所选标签已停用" }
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
