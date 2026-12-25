package com.nullcost.core.storage

import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.Transaction

/**
 * Validates primary-key uniqueness, unique-index constraints, and cross-table foreign-key
 * consistency across all 11 tables in a [MigrationBackupSnapshot].
 */
internal object MigrationSnapshotIntegrityValidator {
    fun validate(snapshot: MigrationBackupSnapshot): String? {
        val pks = collectPrimaryKeys(snapshot)
        if (pks.error != null) {
            return pks.error
        }
        return validateTransactions(snapshot, pks)
            ?: validateTransactionTagLinks(snapshot, pks)
            ?: validateSavingsPlans(snapshot, pks)
            ?: validateLoansAndRepayments(snapshot, pks)
            ?: validateCorrectionRules(snapshot, pks)
    }

    private data class SnapshotPrimaryKeys(
        val categoryIds: Set<Long> = emptySet(),
        val tagIds: Set<Long> = emptySet(),
        val accountIds: Set<Long> = emptySet(),
        val importBatchIds: Set<Long> = emptySet(),
        val transactionIds: Set<Long> = emptySet(),
        val savingsPlanIds: Set<Long> = emptySet(),
        val loanIds: Set<Long> = emptySet(),
        val loanRepaymentIds: Set<Long> = emptySet(),
        val correctionRuleIds: Set<Long> = emptySet(),
        val error: String? = null,
    )

    private fun collectPrimaryKeys(snapshot: MigrationBackupSnapshot): SnapshotPrimaryKeys {
        val tableSpecs = listOf(
            "分类表" to snapshot.categories.map { it.id },
            "标签表" to snapshot.tags.map { it.id },
            "账户表" to snapshot.accounts.map { it.id },
            "导入批次表" to snapshot.importBatches.map { it.id },
            "流水表" to snapshot.transactions.map { it.id },
            "存款计划表" to snapshot.savingsPlans.map { it.id },
            "借支表" to snapshot.loans.map { it.id },
            "借支还款表" to snapshot.loanRepayments.map { it.id },
            "纠偏规则表" to snapshot.correctionRules.map { it.id },
        )
        val resolved = ArrayList<Set<Long>>(tableSpecs.size)
        for ((label, ids) in tableSpecs) {
            val unique = extractUniquePositiveIds(ids)
                ?: return SnapshotPrimaryKeys(error = "${label}存在重复或非法主键 ID。")
            resolved.add(unique)
        }
        return SnapshotPrimaryKeys(
            categoryIds = resolved[0],
            tagIds = resolved[1],
            accountIds = resolved[2],
            importBatchIds = resolved[3],
            transactionIds = resolved[4],
            savingsPlanIds = resolved[5],
            loanIds = resolved[6],
            loanRepaymentIds = resolved[7],
            correctionRuleIds = resolved[8],
        )
    }

    private fun validateTransactions(
        snapshot: MigrationBackupSnapshot,
        pks: SnapshotPrimaryKeys,
    ): String? {
        val txById = snapshot.transactions.associateBy { it.id }
        return snapshot.transactions
            .asSequence()
            .mapNotNull { tx ->
                validateTransactionEntityLinks(tx, pks) ?: validateTransactionRefundAndTags(tx, txById, pks)
            }
            .firstOrNull()
    }

    private fun validateTransactionEntityLinks(
        tx: Transaction,
        pks: SnapshotPrimaryKeys,
    ): String? = when {
        tx.categoryId != null && tx.categoryId !in pks.categoryIds ->
            "流水 #${tx.id} 引用了不存在的分类 ID：${tx.categoryId}。"
        tx.accountId != null && tx.accountId !in pks.accountIds ->
            "流水 #${tx.id} 引用了不存在的账户 ID：${tx.accountId}。"
        tx.targetAccountId != null && tx.targetAccountId !in pks.accountIds ->
            "流水 #${tx.id} 引用了不存在的目标账户 ID：${tx.targetAccountId}。"
        tx.importBatchId != null && tx.importBatchId !in pks.importBatchIds ->
            "流水 #${tx.id} 引用了不存在的导入批次 ID：${tx.importBatchId}。"
        else -> null
    }

    private fun validateTransactionRefundAndTags(
        tx: Transaction,
        txById: Map<Long, Transaction>,
        pks: SnapshotPrimaryKeys,
    ): String? {
        val refundOfId = tx.refundOfId
        return when {
            // Note: `transactions.refundOfId` has no SQLite FK; a soft-deleted parent expense may be
            // legally purged from the recycle bin while leaving the refund row intact. We still guard
            // against invalid non-positive IDs, self-references, and cycles.
            refundOfId != null && (refundOfId <= 0L || refundOfId == tx.id) ->
                "流水 #${tx.id} 引用了非法的原支出 ID：$refundOfId。"
            tx.tagIds.any { it !in pks.tagIds } ->
                "流水 #${tx.id} 包含不存在的标签引用。"
            hasRefundCycle(tx.id, txById) ->
                "流水 #${tx.id} 的退款引用链存在循环依赖。"
            else -> null
        }
    }

    private fun validateTransactionTagLinks(
        snapshot: MigrationBackupSnapshot,
        pks: SnapshotPrimaryKeys,
    ): String? {
        val seenTxLinks = HashSet<TransactionTagLink>(snapshot.transactionTagLinks.size)
        val linksByTxId = HashMap<Long, MutableSet<Long>>()
        for (link in snapshot.transactionTagLinks) {
            if (!seenTxLinks.add(link)) {
                return "交易标签关联存在重复记录：(${link.transactionId}, ${link.tagId})。"
            }
            if (link.transactionId !in pks.transactionIds || link.tagId !in pks.tagIds) {
                return "交易标签关联引用了不存在的流水或标签：(${link.transactionId}, ${link.tagId})。"
            }
            linksByTxId.getOrPut(link.transactionId) { HashSet() }.add(link.tagId)
        }
        return validateEmbeddedTransactionTagsConsistency(snapshot.transactions, linksByTxId)
    }

    private fun validateEmbeddedTransactionTagsConsistency(
        transactions: List<Transaction>,
        linksByTxId: Map<Long, Set<Long>>,
    ): String? {
        for (tx in transactions) {
            val expected = linksByTxId[tx.id].orEmpty()
            if (tx.tagIds.toSet() != expected) {
                return "流水 #${tx.id} 内嵌标签列表与交易标签关联表不一致。"
            }
        }
        return null
    }

    private fun validateSavingsPlans(
        snapshot: MigrationBackupSnapshot,
        pks: SnapshotPrimaryKeys,
    ): String? {
        for (plan in snapshot.savingsPlans) {
            if (plan.linkedAccountIds.any { it !in pks.accountIds }) {
                return "存款计划 #${plan.id} 引用了不存在的账户。"
            }
        }
        val seenPlanLinks = HashSet<SavingsPlanAccountLink>(snapshot.savingsPlanAccountLinks.size)
        val linksByPlanId = HashMap<Long, MutableSet<Long>>()
        for (link in snapshot.savingsPlanAccountLinks) {
            if (!seenPlanLinks.add(link)) {
                return "计划账户关联存在重复记录：(${link.planId}, ${link.accountId})。"
            }
            if (link.planId !in pks.savingsPlanIds || link.accountId !in pks.accountIds) {
                return "计划账户关联引用了不存在的存款计划或账户：(${link.planId}, ${link.accountId})。"
            }
            linksByPlanId.getOrPut(link.planId) { HashSet() }.add(link.accountId)
        }
        return validateEmbeddedPlanAccountsConsistency(snapshot.savingsPlans, linksByPlanId)
    }

    private fun validateEmbeddedPlanAccountsConsistency(
        savingsPlans: List<com.nullcost.core.model.SavingsPlan>,
        linksByPlanId: Map<Long, Set<Long>>,
    ): String? {
        for (plan in savingsPlans) {
            val expected = linksByPlanId[plan.id].orEmpty()
            if (plan.linkedAccountIds.toSet() != expected) {
                return "存款计划 #${plan.id} 内嵌账户列表与计划账户关联表不一致。"
            }
        }
        return null
    }

    private fun validateLoansAndRepayments(
        snapshot: MigrationBackupSnapshot,
        pks: SnapshotPrimaryKeys,
    ): String? {
        for (loan in snapshot.loans) {
            if (loan.accountId != null && loan.accountId !in pks.accountIds) {
                return "借支记录 #${loan.id} 引用了不存在的账户 ID：${loan.accountId}。"
            }
        }
        for (repayment in snapshot.loanRepayments) {
            // Note: `loan_repayments.linkedTransactionId` has no SQLite FK; a linked transaction
            // may be legally purged from the recycle bin without clearing this nullable column.
            val linkedTxId = repayment.linkedTransactionId
            val error = when {
                repayment.loanId !in pks.loanIds ->
                    "借支还款 #${repayment.id} 引用了不存在的借支记录 ID：${repayment.loanId}。"
                repayment.accountId != null && repayment.accountId !in pks.accountIds ->
                    "借支还款 #${repayment.id} 引用了不存在的账户 ID：${repayment.accountId}。"
                linkedTxId != null && linkedTxId <= 0L ->
                    "借支还款 #${repayment.id} 引用了非法的关联流水 ID：$linkedTxId。"
                else -> null
            }
            if (error != null) return error
        }
        return null
    }

    private fun validateCorrectionRules(
        snapshot: MigrationBackupSnapshot,
        pks: SnapshotPrimaryKeys,
    ): String? {
        data class RuleUniqueKey(
            val matchType: CorrectionMatchType,
            val pattern: String,
            val isUserDefined: Boolean,
        )

        val uniqueKeys = HashSet<RuleUniqueKey>(snapshot.correctionRules.size)
        for (rule in snapshot.correctionRules) {
            if (rule.targetCategoryId !in pks.categoryIds) {
                return "纠偏规则 #${rule.id} 引用了不存在的目标分类 ID：${rule.targetCategoryId}。"
            }
            val key = RuleUniqueKey(rule.matchType, rule.pattern, rule.isUserDefined)
            if (!uniqueKeys.add(key)) {
                return "纠偏规则存在重复唯一键：(${rule.matchType}, ${rule.pattern}, ${rule.isUserDefined})。"
            }
        }
        return null
    }

    private fun extractUniquePositiveIds(ids: List<Long>): Set<Long>? {
        val result = HashSet<Long>(ids.size)
        for (id in ids) {
            if (id <= 0L || !result.add(id)) {
                return null
            }
        }
        return result
    }

    private fun hasRefundCycle(
        startId: Long,
        txById: Map<Long, Transaction>,
    ): Boolean {
        val visited = HashSet<Long>()
        var currentId: Long? = startId
        while (currentId != null) {
            if (!visited.add(currentId)) {
                return true
            }
            currentId = txById[currentId]?.refundOfId
        }
        return false
    }
}
