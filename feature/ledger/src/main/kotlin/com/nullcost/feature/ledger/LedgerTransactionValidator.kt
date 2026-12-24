package com.nullcost.feature.ledger

import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType

internal data class ValidatedRefundContext(
    val original: TransactionEntity,
    val alreadyRefundedCents: Long,
    val remainingRefundableCents: Long,
)

/**
 * Package-internal validation helpers for [LedgerRepository], enforcing category/account/tag
 * integrity and exact integer-cent refund guardrails inside Room transactions.
 */
internal class LedgerTransactionValidator(
    database: NullCostDatabase,
) {
    private val transactionDao = database.transactionDao()
    private val categoryDao = database.categoryDao()
    private val tagDao = database.tagDao()
    private val accountDao = database.accountDao()

    suspend fun validateDraft(
        draft: QuickTransactionDraft,
        existing: Transaction?,
    ) {
        if (existing != null && existing.type !in LedgerRepository.SUPPORTED_MANUAL_TYPES) {
            validateSpecialTransactionEdit(draft = draft, existing = existing)
            return
        }
        require(draft.type in LedgerRepository.SUPPORTED_MANUAL_TYPES) {
            "不支持的手动快捷记账类型: ${draft.type}"
        }
        require(draft.amount.isPositive) { "记账金额必须大于 0" }
        if (existing != null && existing.type == TransactionType.EXPENSE) {
            validateExpenseEditAgainstRefunds(draft = draft, existing = existing)
        }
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

    suspend fun validateRefundDraft(draft: RefundDraft): ValidatedRefundContext {
        require(draft.amount.isPositive) { "退款金额必须大于 0" }
        val original = requireNotNull(transactionDao.getById(draft.originalTransactionId)) {
            "原支出记录不存在"
        }
        require(original.deletedAtEpochMillis == null) {
            "原支出已在回收站，无法登记退款"
        }
        require(original.type == TransactionType.EXPENSE) {
            "仅支出记录支持登记退款"
        }

        val alreadyRefundedCents = transactionDao
            .getRefundsForTransaction(original.id)
            .fold(0L) { acc, entity -> Math.addExact(acc, entity.amountCents) }
        val remainingRefundableCents = original.amountCents - alreadyRefundedCents
        require(remainingRefundableCents > 0L) { "该笔支出已全额退款" }
        require(draft.amount.cents <= remainingRefundableCents) { "退款金额不能超过剩余可退金额" }

        draft.accountId?.let { accountId ->
            val account = requireNotNull(accountDao.getById(accountId)) { "所选账户不存在" }
            require(!account.archived || account.id == original.accountId) { "所选账户已归档" }
        }

        return ValidatedRefundContext(
            original = original,
            alreadyRefundedCents = alreadyRefundedCents,
            remainingRefundableCents = remainingRefundableCents,
        )
    }

    suspend fun validateTags(
        tagIds: List<Long>,
        allowedArchivedTagIds: Set<Long>,
    ) {
        for (tagId in tagIds) {
            val tag = requireNotNull(tagDao.getById(tagId)) { "所选标签不存在" }
            require(!tag.archived || tag.id in allowedArchivedTagIds) { "所选标签已停用" }
        }
    }

    suspend fun validateSoftDelete(entity: TransactionEntity) {
        require(entity.deletedAtEpochMillis == null) { "该流水已在回收站中" }
        if (entity.type == TransactionType.EXPENSE) {
            val activeRefunds = transactionDao.getRefundsForTransaction(entity.id)
            require(activeRefunds.isEmpty()) {
                "该笔支出存在关联退款记录，请先删除关联退款后再删除原支出"
            }
        }
    }

    suspend fun validateRestore(entity: TransactionEntity) {
        require(entity.deletedAtEpochMillis != null) { "该流水不在回收站中" }
        val refundOfId = entity.refundOfId
        if (entity.type == TransactionType.REFUND && refundOfId != null) {
            val original = requireNotNull(transactionDao.getById(refundOfId)) {
                "原支出记录已被彻底删除，无法恢复该关联退款"
            }
            require(original.deletedAtEpochMillis == null) {
                "原支出记录仍在回收站中，请先恢复原支出后再恢复退款"
            }
            require(original.type == TransactionType.EXPENSE) {
                "原关联记录已不再是支出类型，无法恢复该退款"
            }
            val activeRefundsCents = transactionDao
                .getRefundsForTransaction(original.id)
                .fold(0L) { acc, refund -> Math.addExact(acc, refund.amountCents) }
            val remainingRefundableCents = original.amountCents - activeRefundsCents
            require(entity.amountCents <= remainingRefundableCents) {
                "恢复该退款将超出原支出剩余可退金额"
            }
        }
    }

    private suspend fun validateExpenseEditAgainstRefunds(
        draft: QuickTransactionDraft,
        existing: Transaction,
    ) {
        val linkedRefunds = transactionDao.getRefundsForTransaction(existing.id)
        if (linkedRefunds.isEmpty()) return
        require(draft.type == TransactionType.EXPENSE) {
            "该笔支出已关联退款记录，不能更改流水类型"
        }
        val alreadyRefundedCents = linkedRefunds.fold(0L) { acc, entity ->
            Math.addExact(acc, entity.amountCents)
        }
        require(draft.amount.cents >= alreadyRefundedCents) {
            "支出金额不能小于已退款总额"
        }
    }

    private suspend fun validateSpecialTransactionEdit(
        draft: QuickTransactionDraft,
        existing: Transaction,
    ) {
        require(draft.type == existing.type) { "当前流水类型不支持更改" }
        require(draft.targetAccountId == null) { "当前流水类型不能指定目标账户" }
        when (existing.type) {
            TransactionType.REFUND -> validateRefundEdit(draft = draft, existing = existing)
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

    private suspend fun validateRefundEdit(
        draft: QuickTransactionDraft,
        existing: Transaction,
    ) {
        require(draft.amount.isPositive) { "退款金额必须大于 0" }
        val original = existing.refundOfId?.let { transactionDao.getById(it) }
        if (original != null &&
            original.deletedAtEpochMillis == null &&
            original.type == TransactionType.EXPENSE
        ) {
            val otherRefundsCents = transactionDao
                .getRefundsForTransaction(original.id)
                .filter { it.id != existing.id }
                .fold(0L) { acc, entity -> Math.addExact(acc, entity.amountCents) }
            val remainingForThisRefund = original.amountCents - otherRefundsCents
            require(draft.amount.cents <= remainingForThisRefund) {
                "退款金额不能超过原支出剩余可退金额"
            }
        }
        draft.categoryId?.let { categoryId ->
            val category = requireNotNull(categoryDao.getById(categoryId)) { "所选分类不存在" }
            require(category.type == CategoryType.EXPENSE) { "退款只能关联支出分类" }
            require(!category.archived || category.id == existing.categoryId) { "所选分类已停用" }
        }
        draft.accountId?.let { accountId ->
            val account = requireNotNull(accountDao.getById(accountId)) { "所选账户不存在" }
            val allowedArchivedIds = setOfNotNull(existing.accountId, original?.accountId)
            require(!account.archived || account.id in allowedArchivedIds) { "所选账户已归档" }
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
}
