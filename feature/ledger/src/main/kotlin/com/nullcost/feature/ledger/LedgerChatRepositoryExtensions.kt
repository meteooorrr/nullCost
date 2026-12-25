package com.nullcost.feature.ledger

import androidx.room.withTransaction
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.database.mapper.toEntity
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Observes all persisted local correction rules ordered by user priority, hit count, and recency.
 */
fun LedgerRepository.observeCorrectionRules(): Flow<List<CorrectionRule>> =
    database.correctionRuleDao().observeAll().map { list -> list.map { it.toDomain() } }

/**
 * Loads a consistent snapshot of all persisted local correction rules for offline parsing/learning.
 */
suspend fun LedgerRepository.getCorrectionRules(): List<CorrectionRule> =
    database.correctionRuleDao().getAll().map { it.toDomain() }

/**
 * Atomically inserts or updates local [CorrectionRule] entries respecting the unique key
 * `(matchType, pattern, isUserDefined)` while preserving existing row IDs on update.
 */
suspend fun LedgerRepository.upsertCorrectionRules(
    rules: List<CorrectionRule>,
): List<CorrectionRule> {
    if (rules.isEmpty()) return emptyList()
    val dao = database.correctionRuleDao()
    val categoryDao = database.categoryDao()

    return database.withTransaction {
        val now = clock()
        rules.map { incoming ->
            val targetCategory = requireNotNull(categoryDao.getById(incoming.targetCategoryId)) {
                "纠偏目标分类不存在"
            }
            require(!targetCategory.archived) { "纠偏目标分类已停用" }

            val existing = dao.findByPattern(
                matchType = incoming.matchType,
                pattern = incoming.pattern,
                isUserDefined = incoming.isUserDefined,
            ) ?: incoming.id.takeIf { it > 0L }?.let { dao.getById(it) }
            if (existing != null) {
                val updated = existing.copy(
                    pattern = incoming.pattern,
                    matchType = incoming.matchType,
                    targetCategoryId = incoming.targetCategoryId,
                    targetTransactionType = incoming.targetTransactionType,
                    isUserDefined = incoming.isUserDefined,
                    hitCount = incoming.hitCount,
                    updatedAtEpochMillis = if (incoming.updatedAtEpochMillis > 0L) {
                        incoming.updatedAtEpochMillis
                    } else {
                        now
                    },
                )
                dao.update(updated)
                updated.toDomain()
            } else {
                val createdAt = if (incoming.createdAtEpochMillis > 0L) incoming.createdAtEpochMillis else now
                val updatedAt = if (incoming.updatedAtEpochMillis > 0L) incoming.updatedAtEpochMillis else createdAt
                val entity = incoming.copy(
                    id = 0L,
                    createdAtEpochMillis = createdAt,
                    updatedAtEpochMillis = updatedAt,
                ).toEntity()
                val insertedId = dao.insertOrReplace(entity)
                entity.copy(id = insertedId).toDomain()
            }
        }
    }
}

/**
 * Atomically validates and persists a batch of quick-entry [drafts] inside a single Room
 * transaction, updating linked account balances and incrementing hit counts for any confirmed
 * [matchedRuleIds]. If any draft fails validation, the entire batch rolls back cleanly.
 */
suspend fun LedgerRepository.recordTransactionsBatch(
    drafts: List<QuickTransactionDraft>,
    matchedRuleIds: List<Long> = emptyList(),
): List<Long> {
    require(drafts.isNotEmpty()) { "请至少保留一条待确认的记账记录" }
    val transactionDao = database.transactionDao()
    val tagDao = database.tagDao()
    val accountDao = database.accountDao()
    val correctionRuleDao = database.correctionRuleDao()

    return database.withTransaction {
        val now = clock()
        val insertedIds = mutableListOf<Long>()
        for (draft in drafts) {
            require(draft.type in LedgerRepository.SUPPORTED_MANUAL_TYPES) {
                "不支持的手动快捷记账类型: ${draft.type}"
            }
            require(draft.amount.isPositive) { "记账金额必须大于 0" }

            val distinctTagIds = draft.tagIds.distinct()
            val trimmedNote = draft.note.trim()

            validator.validateDraft(draft = draft, existing = null)
            validator.validateTags(tagIds = distinctTagIds, allowedArchivedTagIds = emptySet())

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
            insertedIds.add(insertedId)
        }

        for (ruleId in matchedRuleIds) {
            if (ruleId > 0L) {
                correctionRuleDao.incrementHitCount(id = ruleId, updatedAtEpochMillis = now)
            }
        }
        insertedIds
    }
}
