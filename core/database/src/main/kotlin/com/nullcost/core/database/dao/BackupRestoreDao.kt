package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.CorrectionRuleEntity
import com.nullcost.core.database.entity.ImportBatchEntity
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.database.entity.SavingsPlanAccountCrossRef
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.entity.TransactionTagCrossRef

/**
 * Complete point-in-time snapshot of all 11 Room tables in deterministic primary-key order,
 * including soft-deleted recycle-bin transactions, soft-deleted loans, and archived records.
 */
data class FullDatabaseEntities(
    val categories: List<CategoryEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val accounts: List<AccountEntity> = emptyList(),
    val importBatches: List<ImportBatchEntity> = emptyList(),
    val transactions: List<TransactionEntity> = emptyList(),
    val transactionTagRefs: List<TransactionTagCrossRef> = emptyList(),
    val savingsPlans: List<SavingsPlanEntity> = emptyList(),
    val savingsPlanAccountRefs: List<SavingsPlanAccountCrossRef> = emptyList(),
    val loans: List<LoanEntity> = emptyList(),
    val loanRepayments: List<LoanRepaymentEntity> = emptyList(),
    val correctionRules: List<CorrectionRuleEntity> = emptyList(),
)

/**
 * Dedicated DAO for consistent full-database backup reads and atomic full migration restore
 * across all 11 Room tables without altering V1 schema.
 *
 * All table-clearing operations in this DAO are strictly reserved for **user-confirmed** full
 * migration restore AFTER creating an automatic pre-restore safety snapshot of the current database.
 */
@Dao
@Suppress("TooManyFunctions")
interface BackupRestoreDao {
    @Query("SELECT * FROM categories ORDER BY id ASC")
    suspend fun getAllCategories(): List<CategoryEntity>

    @Query("SELECT * FROM tags ORDER BY id ASC")
    suspend fun getAllTags(): List<TagEntity>

    @Query("SELECT * FROM accounts ORDER BY id ASC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM import_batches ORDER BY id ASC")
    suspend fun getAllImportBatches(): List<ImportBatchEntity>

    @Query("SELECT * FROM transactions ORDER BY id ASC")
    suspend fun getAllTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM transaction_tags ORDER BY transactionId ASC, tagId ASC")
    suspend fun getAllTransactionTagRefs(): List<TransactionTagCrossRef>

    @Query("SELECT * FROM savings_plans ORDER BY id ASC")
    suspend fun getAllSavingsPlans(): List<SavingsPlanEntity>

    @Query("SELECT * FROM plan_accounts ORDER BY planId ASC, accountId ASC")
    suspend fun getAllSavingsPlanAccountRefs(): List<SavingsPlanAccountCrossRef>

    @Query("SELECT * FROM loans ORDER BY id ASC")
    suspend fun getAllLoans(): List<LoanEntity>

    @Query("SELECT * FROM loan_repayments ORDER BY id ASC")
    suspend fun getAllLoanRepayments(): List<LoanRepaymentEntity>

    @Query("SELECT * FROM correction_rules ORDER BY id ASC")
    suspend fun getAllCorrectionRules(): List<CorrectionRuleEntity>

    /**
     * Reads all 11 tables inside a single SQLite read transaction to guarantee a consistent
     * point-in-time backup snapshot.
     */
    @Transaction
    suspend fun readAllForBackup(): FullDatabaseEntities = FullDatabaseEntities(
        categories = getAllCategories(),
        tags = getAllTags(),
        accounts = getAllAccounts(),
        importBatches = getAllImportBatches(),
        transactions = getAllTransactions(),
        transactionTagRefs = getAllTransactionTagRefs(),
        savingsPlans = getAllSavingsPlans(),
        savingsPlanAccountRefs = getAllSavingsPlanAccountRefs(),
        loans = getAllLoans(),
        loanRepayments = getAllLoanRepayments(),
        correctionRules = getAllCorrectionRules(),
    )

    // --- Confirmed full migration restore helpers (reverse FK clear order) ---

    /**
     * Clears `transaction_tags` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM transaction_tags")
    suspend fun clearTransactionTagRefsForConfirmedRestore()

    /**
     * Clears `loan_repayments` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM loan_repayments")
    suspend fun clearLoanRepaymentsForConfirmedRestore()

    /**
     * Clears `plan_accounts` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM plan_accounts")
    suspend fun clearSavingsPlanAccountRefsForConfirmedRestore()

    /**
     * Clears `correction_rules` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM correction_rules")
    suspend fun clearCorrectionRulesForConfirmedRestore()

    /**
     * Clears `transactions` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM transactions")
    suspend fun clearTransactionsForConfirmedRestore()

    /**
     * Clears `loans` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM loans")
    suspend fun clearLoansForConfirmedRestore()

    /**
     * Clears `savings_plans` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM savings_plans")
    suspend fun clearSavingsPlansForConfirmedRestore()

    /**
     * Clears `import_batches` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM import_batches")
    suspend fun clearImportBatchesForConfirmedRestore()

    /**
     * Clears `accounts` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM accounts")
    suspend fun clearAccountsForConfirmedRestore()

    /**
     * Clears `tags` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM tags")
    suspend fun clearTagsForConfirmedRestore()

    /**
     * Clears `categories` ONLY as part of a user-confirmed full migration restore after
     * a pre-restore safety snapshot has been persisted.
     */
    @Query("DELETE FROM categories")
    suspend fun clearCategoriesForConfirmedRestore()

    // --- Confirmed full migration restore helpers (forward FK insert order) ---

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCategoriesForRestore(entities: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTagsForRestore(entities: List<TagEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAccountsForRestore(entities: List<AccountEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertImportBatchesForRestore(entities: List<ImportBatchEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransactionsForRestore(entities: List<TransactionEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransactionTagRefsForRestore(entities: List<TransactionTagCrossRef>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSavingsPlansForRestore(entities: List<SavingsPlanEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSavingsPlanAccountRefsForRestore(entities: List<SavingsPlanAccountCrossRef>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLoansForRestore(entities: List<LoanEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLoanRepaymentsForRestore(entities: List<LoanRepaymentEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCorrectionRulesForRestore(entities: List<CorrectionRuleEntity>)

    /**
     * Atomically replaces all 11 tables inside a single SQLite transaction:
     * 1. Clears child tables before parent tables (reverse FK dependency order).
     * 2. Re-inserts parent tables before child tables (forward FK dependency order), inserting
     *    non-refund transactions before self-referencing `refundOfId` transactions.
     *
     * If any insert fails (e.g., FK or unique constraint), Room rolls back the entire transaction.
     */
    @Transaction
    suspend fun replaceAllForConfirmedMigrationRestore(data: FullDatabaseEntities) {
        clearTransactionTagRefsForConfirmedRestore()
        clearLoanRepaymentsForConfirmedRestore()
        clearSavingsPlanAccountRefsForConfirmedRestore()
        clearCorrectionRulesForConfirmedRestore()
        clearTransactionsForConfirmedRestore()
        clearLoansForConfirmedRestore()
        clearSavingsPlansForConfirmedRestore()
        clearImportBatchesForConfirmedRestore()
        clearAccountsForConfirmedRestore()
        clearTagsForConfirmedRestore()
        clearCategoriesForConfirmedRestore()

        if (data.categories.isNotEmpty()) {
            insertCategoriesForRestore(data.categories.sortedBy { it.id })
        }
        if (data.tags.isNotEmpty()) {
            insertTagsForRestore(data.tags.sortedBy { it.id })
        }
        if (data.accounts.isNotEmpty()) {
            insertAccountsForRestore(data.accounts.sortedBy { it.id })
        }
        if (data.importBatches.isNotEmpty()) {
            insertImportBatchesForRestore(data.importBatches.sortedBy { it.id })
        }
        if (data.transactions.isNotEmpty()) {
            insertTransactionsForRestore(orderTransactionsParentsFirst(data.transactions))
        }
        if (data.transactionTagRefs.isNotEmpty()) {
            insertTransactionTagRefsForRestore(
                data.transactionTagRefs.sortedWith(
                    compareBy<TransactionTagCrossRef> { it.transactionId }.thenBy { it.tagId },
                ),
            )
        }
        if (data.savingsPlans.isNotEmpty()) {
            insertSavingsPlansForRestore(data.savingsPlans.sortedBy { it.id })
        }
        if (data.savingsPlanAccountRefs.isNotEmpty()) {
            insertSavingsPlanAccountRefsForRestore(
                data.savingsPlanAccountRefs.sortedWith(
                    compareBy<SavingsPlanAccountCrossRef> { it.planId }.thenBy { it.accountId },
                ),
            )
        }
        if (data.loans.isNotEmpty()) {
            insertLoansForRestore(data.loans.sortedBy { it.id })
        }
        if (data.loanRepayments.isNotEmpty()) {
            insertLoanRepaymentsForRestore(data.loanRepayments.sortedBy { it.id })
        }
        if (data.correctionRules.isNotEmpty()) {
            insertCorrectionRulesForRestore(data.correctionRules.sortedBy { it.id })
        }
    }
}

/**
 * Orders transactions so that every referenced parent transaction (`refundOfId`) is inserted before
 * any child refund transaction referencing it.
 */
internal fun orderTransactionsParentsFirst(
    transactions: List<TransactionEntity>,
): List<TransactionEntity> {
    val sorted = transactions.sortedBy { it.id }
    val pending = LinkedHashMap<Long, TransactionEntity>(sorted.size)
    for (tx in sorted) {
        pending[tx.id] = tx
    }
    val ordered = ArrayList<TransactionEntity>(sorted.size)
    val insertedIds = HashSet<Long>(sorted.size)

    var progressed = true
    while (pending.isNotEmpty() && progressed) {
        progressed = false
        val iterator = pending.entries.iterator()
        while (iterator.hasNext()) {
            val (id, tx) = iterator.next()
            val parentId = tx.refundOfId
            if (parentId == null || parentId in insertedIds || parentId !in pending) {
                ordered.add(tx)
                insertedIds.add(id)
                iterator.remove()
                progressed = true
            }
        }
    }
    // Append any remaining items deterministically (e.g., if a malformed cycle ever reached DAO).
    ordered.addAll(pending.values)
    return ordered
}
