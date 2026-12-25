package com.nullcost.core.database

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.dao.FullDatabaseEntities
import com.nullcost.core.database.dao.orderTransactionsParentsFirst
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
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.TransactionType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupRestoreDaoTest {
    private lateinit var database: NullCostDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun readAllAndReplaceAllPreservesAllElevenTablesIncludingSoftDeletedAndRefundLinks() = runBlocking {
        val dao = database.backupRestoreDao()
        val original = sampleFullEntities()

        dao.replaceAllForConfirmedMigrationRestore(original)
        val firstRead = dao.readAllForBackup()
        assertEquals(original, firstRead)

        // Overwrite with completely empty DB, then restore back
        dao.replaceAllForConfirmedMigrationRestore(FullDatabaseEntities())
        val emptyRead = dao.readAllForBackup()
        assertEquals(FullDatabaseEntities(), emptyRead)

        dao.replaceAllForConfirmedMigrationRestore(firstRead)
        val restoredRead = dao.readAllForBackup()
        assertEquals(original, restoredRead)

        // Confirm soft-deleted recycle-bin transaction & loan were preserved
        assertTrue(restoredRead.transactions.any { it.id == 102L && it.deletedAtEpochMillis != null })
        assertTrue(restoredRead.loans.any { it.id == 2L && it.deletedAtEpochMillis != null })
    }

    @Test
    fun orderTransactionsParentsFirstHandlesChildWithLowerIdThanParent() {
        val childRefund = TransactionEntity(
            id = 5L,
            type = TransactionType.REFUND,
            amountCents = 500L,
            occurredAtEpochMillis = 2000L,
            localDateEpochDay = 20_000L,
            refundOfId = 50L,
        )
        val parentExpense = TransactionEntity(
            id = 50L,
            type = TransactionType.EXPENSE,
            amountCents = 1000L,
            occurredAtEpochMillis = 1000L,
            localDateEpochDay = 20_000L,
        )
        val ordered = orderTransactionsParentsFirst(listOf(childRefund, parentExpense))
        assertEquals(listOf(50L, 5L), ordered.map { it.id })
    }

    @Test
    fun replaceAllRollsBackAtomicallyOnForeignKeyConstraintFailure() = runBlocking {
        val dao = database.backupRestoreDao()
        val original = sampleFullEntities()
        dao.replaceAllForConfirmedMigrationRestore(original)

        val broken = FullDatabaseEntities(
            loanRepayments = listOf(
                LoanRepaymentEntity(
                    id = 999L,
                    // Non-existent parent loan violates FK
                    loanId = 888L,
                    amountCents = 100L,
                    repaidDateEpochDay = 20_000L,
                ),
            ),
        )
        try {
            dao.replaceAllForConfirmedMigrationRestore(broken)
            fail("Expected SQLiteConstraintException on broken FK")
        } catch (_: SQLiteConstraintException) {
            // Expected rollback
        }

        // Original DB state MUST remain 100% intact after rollback
        assertEquals(original, dao.readAllForBackup())
    }

    private fun sampleFullEntities(): FullDatabaseEntities = FullDatabaseEntities(
        categories = sampleCategories(),
        tags = sampleTags(),
        accounts = sampleAccounts(),
        importBatches = sampleImportBatches(),
        transactions = sampleTransactions(),
        transactionTagRefs = listOf(
            TransactionTagCrossRef(transactionId = 100L, tagId = 10L),
            TransactionTagCrossRef(transactionId = 102L, tagId = 11L),
        ),
        savingsPlans = listOf(
            SavingsPlanEntity(
                id = 1L,
                name = "旅游基金",
                targetCents = 1_000_000L,
                targetDateEpochDay = 20_900L,
                archived = false,
            ),
        ),
        savingsPlanAccountRefs = listOf(
            SavingsPlanAccountCrossRef(planId = 1L, accountId = 20L),
        ),
        loans = sampleLoans(),
        loanRepayments = listOf(
            LoanRepaymentEntity(
                id = 1L,
                loanId = 1L,
                amountCents = 50_000L,
                repaidDateEpochDay = 20_250L,
                accountId = 20L,
                linkedTransactionId = 100L,
            ),
        ),
        correctionRules = listOf(
            CorrectionRuleEntity(
                id = 1L,
                pattern = "盒马",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 1L,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = true,
                hitCount = 4,
            ),
        ),
    )

    private fun sampleCategories(): List<CategoryEntity> = listOf(
        CategoryEntity(
            id = 1L,
            name = "餐饮",
            type = CategoryType.EXPENSE,
            iconKey = "restaurant",
            colorArgb = 0xFFE53935L,
            sortOrder = 0,
            isBuiltIn = true,
            archived = false,
            createdAtEpochMillis = 1000L,
        ),
        CategoryEntity(
            id = 2L,
            name = "归档收入",
            type = CategoryType.INCOME,
            iconKey = "salary",
            colorArgb = 0xFF43A047L,
            sortOrder = 1,
            isBuiltIn = false,
            archived = true,
            createdAtEpochMillis = 2000L,
        ),
    )

    private fun sampleTags(): List<TagEntity> = listOf(
        TagEntity(id = 10L, name = "报销", colorArgb = 0xFF1E88E5L, sortOrder = 0, archived = false),
        TagEntity(id = 11L, name = "历史标签", colorArgb = 0xFF8E24AAL, sortOrder = 1, archived = true),
    )

    private fun sampleAccounts(): List<AccountEntity> = listOf(
        AccountEntity(
            id = 20L,
            name = "微信零钱",
            type = AccountType.WECHAT,
            balanceCents = 99_999L,
            isLiability = false,
        ),
        AccountEntity(
            id = 21L,
            name = "信用卡",
            type = AccountType.CREDIT_CARD,
            balanceCents = -1_500L,
            isLiability = true,
            creditLimitCents = 5_000_000L,
            billingDay = 5,
            dueDay = 25,
            archived = true,
        ),
    )

    private fun sampleImportBatches(): List<ImportBatchEntity> = listOf(
        ImportBatchEntity(
            id = 30L,
            source = ImportSource.WECHAT,
            fileName = "wechat_2025.xlsx",
            importedCount = 20,
            skippedDuplicateCount = 3,
            createdAtEpochMillis = 5000L,
            revertedAtEpochMillis = 6000L,
        ),
    )

    private fun sampleTransactions(): List<TransactionEntity> = listOf(
        TransactionEntity(
            id = 100L,
            type = TransactionType.EXPENSE,
            amountCents = 4250L,
            occurredAtEpochMillis = 10_000L,
            localDateEpochDay = 20_300L,
            categoryId = 1L,
            accountId = 20L,
            note = "原支出",
            merchant = "盒马",
            importBatchId = 30L,
        ),
        TransactionEntity(
            id = 101L,
            type = TransactionType.REFUND,
            amountCents = 1250L,
            occurredAtEpochMillis = 11_000L,
            localDateEpochDay = 20_300L,
            categoryId = 1L,
            accountId = 20L,
            refundOfId = 100L,
            note = "部分退款",
        ),
        TransactionEntity(
            id = 102L,
            type = TransactionType.BALANCE_ADJUSTMENT,
            amountCents = -888L,
            occurredAtEpochMillis = 12_000L,
            localDateEpochDay = 20_301L,
            accountId = 20L,
            excludeFromStats = true,
            deletedAtEpochMillis = 13_000L,
        ),
    )

    private fun sampleLoans(): List<LoanEntity> = listOf(
        LoanEntity(
            id = 1L,
            direction = LoanDirection.LEND,
            counterparty = "王五",
            principalCents = 200_000L,
            repaidCents = 50_000L,
            occurredDateEpochDay = 20_200L,
            accountId = 20L,
            settled = false,
        ),
        LoanEntity(
            id = 2L,
            direction = LoanDirection.BORROW,
            counterparty = "赵六",
            principalCents = 100_000L,
            repaidCents = 100_000L,
            occurredDateEpochDay = 20_210L,
            settled = true,
            deletedAtEpochMillis = 20_000L,
        ),
    )
}
