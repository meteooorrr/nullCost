package com.nullcost.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.CorrectionRuleEntity
import com.nullcost.core.database.entity.ImportBatchEntity
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.entity.TransactionTagCrossRef
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.database.mapper.toEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SupportingDaosTest {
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
    fun categoryDaoHandlesOrderingArchivingAndCounts() = runTest {
        val dao = database.categoryDao()
        assertEquals(0, dao.count())

        val foodId = dao.insert(
            CategoryEntity(
                name = "餐饮",
                type = CategoryType.EXPENSE,
                iconKey = "restaurant",
                colorArgb = 0xFFE57373L,
                sortOrder = 2,
                isBuiltIn = true,
            ),
        )
        val commuteId = dao.insert(
            CategoryEntity(
                name = "交通",
                type = CategoryType.EXPENSE,
                iconKey = "directions_bus",
                colorArgb = 0xFF64B5F6L,
                sortOrder = 1,
                isBuiltIn = true,
            ),
        )
        dao.insert(
            CategoryEntity(
                name = "工资",
                type = CategoryType.INCOME,
                iconKey = "payments",
                colorArgb = 0xFF81C784L,
                sortOrder = 0,
                isBuiltIn = true,
            ),
        )

        assertEquals(3, dao.count())
        val activeExpense = dao.observeActiveByType(CategoryType.EXPENSE).first()
        assertEquals(listOf(commuteId, foodId), activeExpense.map { it.id })

        dao.updateSortOrder(foodId, 0)
        dao.setArchived(commuteId, true)
        assertEquals(listOf(foodId), dao.observeActiveByType(CategoryType.EXPENSE).first().map { it.id })
        assertEquals(2, dao.observeAllByType(CategoryType.EXPENSE).first().size)
        assertEquals("餐饮", dao.getById(foodId)!!.toDomain().name)
    }

    @Test
    fun accountDaoAdjustsBalancesAndGroupsAssetsBeforeLiabilities() = runTest {
        val dao = database.accountDao()
        val creditId = dao.insert(
            AccountEntity(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                balanceCents = 120_000L,
                creditLimitCents = 2_000_000L,
                billingDay = 5,
                dueDay = 23,
                sortOrder = 0,
            ),
        )
        val cashId = dao.insert(
            AccountEntity(
                name = "支付宝余额",
                type = AccountType.ALIPAY,
                balanceCents = 500_000L,
                sortOrder = 1,
            ),
        )

        val active = dao.observeActive().first()
        assertEquals(listOf(cashId, creditId), active.map { it.id })

        dao.adjustBalance(cashId, deltaCents = -3_550L, updatedAtEpochMillis = 100L)
        dao.adjustBalance(creditId, deltaCents = 3_550L, updatedAtEpochMillis = 100L)

        assertEquals(Money.ofCents(496_450L), dao.getById(cashId)!!.toDomain().balance)
        assertEquals(Money.ofCents(123_550L), dao.getById(creditId)!!.toDomain().balance)

        dao.setArchived(creditId, archived = true, updatedAtEpochMillis = 200L)
        assertEquals(listOf(cashId), dao.observeActive().first().map { it.id })
    }

    @Test
    fun savingsPlanDaoPersistsLinkedAccountsRelation() = runTest {
        val accountDao = database.accountDao()
        val planDao = database.savingsPlanDao()

        val acc1 = accountDao.insert(AccountEntity(name = "应急卡", type = AccountType.BANK_CARD, balanceCents = 100_000L))
        val acc2 = accountDao.insert(AccountEntity(name = "活期宝", type = AccountType.ALIPAY, balanceCents = 200_000L))
        val acc3 = accountDao.insert(AccountEntity(name = "备用现金", type = AccountType.CASH, balanceCents = 50_000L))

        val planId = planDao.insert(
            SavingsPlanEntity(
                name = "买车基金",
                targetCents = 10_000_000L,
                targetDateEpochDay = 21_000L,
            ),
        )
        planDao.replacePlanAccounts(planId, listOf(acc2, acc1, acc2))

        val plans = planDao.observeActiveWithAccounts().first()
        assertEquals(1, plans.size)
        val domainPlan = plans.single().toDomain()
        assertEquals("买车基金", domainPlan.name)
        assertEquals(listOf(acc1, acc2).sorted(), domainPlan.linkedAccountIds)

        planDao.replacePlanAccounts(planId, listOf(acc3))
        assertEquals(listOf(acc3), planDao.getAccountIdsForPlan(planId))

        planDao.setArchived(planId, archived = true, updatedAtEpochMillis = 500L)
        assertEquals(0, planDao.observeActiveWithAccounts().first().size)
        assertEquals(1, planDao.getAllWithAccounts().size)

        val undatedPlanId = planDao.insert(
            SavingsPlanEntity(
                name = "应急金",
                targetCents = 500_000L,
                targetDateEpochDay = null,
            ),
        )
        val earlierDatedPlanId = planDao.insert(
            SavingsPlanEntity(
                name = "旅行基金",
                targetCents = 200_000L,
                targetDateEpochDay = 20_500L,
            ),
        )
        val laterDatedPlanId = planDao.insert(
            SavingsPlanEntity(
                name = "数码升级",
                targetCents = 300_000L,
                targetDateEpochDay = 20_800L,
            ),
        )
        planDao.replacePlanAccounts(earlierDatedPlanId, listOf(acc1))

        val observedAll = planDao.observeAllWithAccounts().first()
        assertEquals(
            listOf(earlierDatedPlanId, laterDatedPlanId, undatedPlanId, planId),
            observedAll.map { it.plan.id },
        )
        assertEquals(listOf(acc1), observedAll.first().toDomain().linkedAccountIds)
    }

    @Test
    fun loanDaoHandlesInstallmentsSoftDeleteAndPurgeCascade() = runTest {
        val dao = database.loanDao()
        val loanId = dao.insertLoan(
            LoanEntity(
                direction = LoanDirection.LEND,
                counterparty = "张三",
                principalCents = 100_000L,
                occurredDateEpochDay = 20_200L,
            ),
        )
        dao.insertRepayment(
            LoanRepaymentEntity(
                loanId = loanId,
                amountCents = 40_000L,
                repaidDateEpochDay = 20_210L,
            ),
        )
        dao.updateLoanRepaymentTotals(
            id = loanId,
            repaidCents = 40_000L,
            settled = false,
            updatedAtEpochMillis = 1_000L,
        )

        val partial = dao.getLoanById(loanId)!!.toDomain()
        assertFalse(partial.settled)
        assertEquals(Money.ofCents(60_000L), partial.remainingAmount)
        assertEquals(1, dao.getRepaymentsForLoan(loanId).size)
        assertEquals(1, dao.observeActiveLoansByDirection(LoanDirection.LEND).first().size)
        assertEquals(0, dao.observeActiveLoansByDirection(LoanDirection.BORROW).first().size)

        // Active loan cannot be physically purged directly.
        assertEquals(0, dao.purgeDeletedLoanById(loanId))

        // Soft delete and restore work cleanly.
        assertEquals(1, dao.softDeleteLoan(loanId, deletedAtEpochMillis = 2_000L, updatedAtEpochMillis = 2_000L))
        assertEquals(0, dao.observeActiveLoans().first().size)
        assertEquals(1, dao.getAllLoansForBackup().size)

        assertEquals(1, dao.restoreLoan(loanId, updatedAtEpochMillis = 3_000L))
        assertEquals(1, dao.observeActiveLoans().first().size)

        // Confirmed purge after soft delete also cascades loan_repayments.
        assertEquals(1, dao.softDeleteLoan(loanId, deletedAtEpochMillis = 4_000L, updatedAtEpochMillis = 4_000L))
        assertEquals(1, dao.purgeDeletedLoanById(loanId))
        assertNull(dao.getLoanById(loanId))
        assertEquals(0, dao.getAllRepaymentsForBackup().size)
    }

    @Test
    fun loanDaoObservesAllRepaymentsAndDeletedLoansInDescendingOrder() = runTest {
        val dao = database.loanDao()
        val loanA = dao.insertLoan(
            LoanEntity(
                direction = LoanDirection.LEND,
                counterparty = "张三",
                principalCents = 100_000L,
                occurredDateEpochDay = 20_200L,
            ),
        )
        val loanB = dao.insertLoan(
            LoanEntity(
                direction = LoanDirection.BORROW,
                counterparty = "李四",
                principalCents = 80_000L,
                occurredDateEpochDay = 20_201L,
            ),
        )
        val loanC = dao.insertLoan(
            LoanEntity(
                direction = LoanDirection.LEND,
                counterparty = "王五",
                principalCents = 50_000L,
                occurredDateEpochDay = 20_202L,
            ),
        )

        val repEarly = dao.insertRepayment(
            LoanRepaymentEntity(
                loanId = loanA,
                amountCents = 20_000L,
                repaidDateEpochDay = 20_205L,
            ),
        )
        val repSameDayFirst = dao.insertRepayment(
            LoanRepaymentEntity(
                loanId = loanB,
                amountCents = 30_000L,
                repaidDateEpochDay = 20_210L,
            ),
        )
        val repSameDaySecond = dao.insertRepayment(
            LoanRepaymentEntity(
                loanId = loanA,
                amountCents = 25_000L,
                repaidDateEpochDay = 20_210L,
            ),
        )

        val allRepayments = dao.observeAllRepayments().first()
        assertEquals(listOf(repSameDaySecond, repSameDayFirst, repEarly), allRepayments.map { it.id })

        assertTrue(dao.observeDeletedLoans().first().isEmpty())
        dao.softDeleteLoan(loanA, deletedAtEpochMillis = 1_000L, updatedAtEpochMillis = 1_000L)
        dao.softDeleteLoan(loanB, deletedAtEpochMillis = 2_000L, updatedAtEpochMillis = 2_000L)
        dao.softDeleteLoan(loanC, deletedAtEpochMillis = 2_000L, updatedAtEpochMillis = 2_000L)

        // Ordered by deletedAtEpochMillis DESC, id DESC
        val deleted = dao.observeDeletedLoans().first()
        assertEquals(listOf(loanC, loanB, loanA), deleted.map { it.id })

        // Restoring loanB removes it from observeDeletedLoans
        dao.restoreLoan(loanB, updatedAtEpochMillis = 3_000L)
        assertEquals(listOf(loanC, loanA), dao.observeDeletedLoans().first().map { it.id })

        // Defense-in-depth: updateLoanRepaymentTotals refuses soft-deleted or already-settled loans
        assertEquals(
            0,
            dao.updateLoanRepaymentTotals(loanA, repaidCents = 50_000L, settled = false, updatedAtEpochMillis = 4_000L),
        )
        assertEquals(
            1,
            dao.updateLoanRepaymentTotals(loanB, repaidCents = 80_000L, settled = true, updatedAtEpochMillis = 4_000L),
        )
        assertEquals(
            0,
            dao.updateLoanRepaymentTotals(loanB, repaidCents = 80_000L, settled = true, updatedAtEpochMillis = 5_000L),
        )
    }

    @Test
    fun correctionRuleAndImportBatchDaosPersistMetadata() = runTest {
        val ruleDao = database.correctionRuleDao()
        val builtInId = ruleDao.insertOrReplace(
            CorrectionRuleEntity(
                pattern = "星巴克",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 1L,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = false,
                hitCount = 10,
            ),
        )
        val userId = ruleDao.insertOrReplace(
            CorrectionRuleEntity(
                pattern = "星巴克",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 5L,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = true,
                hitCount = 1,
            ),
        )
        ruleDao.incrementHitCount(userId, updatedAtEpochMillis = 100L)

        // User-defined rule ranks ahead of built-in rule despite lower hitCount.
        val allRules = ruleDao.observeAll().first()
        assertEquals(2, allRules.size)
        assertTrue(allRules[0].isUserDefined)
        assertEquals(5L, allRules[0].targetCategoryId)
        assertEquals(2, allRules[0].hitCount)
        assertNotNull(ruleDao.findByPattern(CorrectionMatchType.MERCHANT, "星巴克", isUserDefined = true))

        // Built-in rule cannot be deleted via deleteUserRuleById.
        assertEquals(0, ruleDao.deleteUserRuleById(builtInId))
        assertEquals(1, ruleDao.deleteUserRuleById(userId))

        // Import batch audit + idempotent revert marking.
        val batchDao = database.importBatchDao()
        val batchId = batchDao.insert(
            ImportBatchEntity(
                source = ImportSource.WECHAT,
                fileName = "wechat_2025.csv",
                importedCount = 120,
                skippedDuplicateCount = 4,
                createdAtEpochMillis = 5_000L,
            ),
        )
        val loadedBatch = batchDao.getById(batchId)!!.toDomain()
        assertFalse(loadedBatch.isReverted)
        assertEquals(ImportSource.WECHAT, loadedBatch.source)

        assertEquals(1, batchDao.markReverted(batchId, revertedAtEpochMillis = 9_000L))
        assertEquals(0, batchDao.markReverted(batchId, revertedAtEpochMillis = 9_500L))
        val revertedBatch = batchDao.getById(batchId)!!.toDomain()
        assertTrue(revertedBatch.isReverted)
        assertEquals(9_000L, revertedBatch.revertedAtEpochMillis)
        assertEquals(revertedBatch, revertedBatch.toEntity().toDomain())
    }

    @Test
    fun accountDaoCountsAllReferencesAndPurgesOnlyArchivedAccounts() = runTest {
        val accountDao = database.accountDao()
        val accId = accountDao.insert(AccountEntity(name = "测试卡", type = AccountType.BANK_CARD))
        val otherAccId = accountDao.insert(AccountEntity(name = "备用卡", type = AccountType.CASH))

        // Active account cannot be purged even with zero references.
        assertEquals(0, accountDao.purgeArchivedById(accId))
        assertNotNull(accountDao.getById(accId))

        // Source transaction + target transfer + soft-deleted transaction all count.
        database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 1_000L,
                occurredAtEpochMillis = 100L,
                localDateEpochDay = 20_000L,
                accountId = accId,
            ),
        )
        database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.TRANSFER,
                amountCents = 2_000L,
                occurredAtEpochMillis = 200L,
                localDateEpochDay = 20_000L,
                accountId = otherAccId,
                targetAccountId = accId,
                deletedAtEpochMillis = 300L,
            ),
        )
        assertEquals(2, accountDao.countTransactionsReferencingAccount(accId))

        val planId = database.savingsPlanDao().insert(
            SavingsPlanEntity(name = "存钱", targetCents = 100_000L),
        )
        database.savingsPlanDao().replacePlanAccounts(planId, listOf(accId))
        assertEquals(1, accountDao.countSavingsPlansReferencingAccount(accId))

        val loanId = database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.LEND,
                counterparty = "小王",
                principalCents = 10_000L,
                occurredDateEpochDay = 20_000L,
                accountId = accId,
            ),
        )
        database.loanDao().insertRepayment(
            LoanRepaymentEntity(
                loanId = loanId,
                amountCents = 5_000L,
                repaidDateEpochDay = 20_001L,
                accountId = accId,
            ),
        )
        assertEquals(1, accountDao.countLoansReferencingAccount(accId))
        assertEquals(1, accountDao.countLoanRepaymentsReferencingAccount(accId))

        // Archived unreferenced account is purged cleanly.
        val unusedId = accountDao.insert(
            AccountEntity(name = "误建账户", type = AccountType.CASH, archived = true),
        )
        assertEquals(1, accountDao.purgeArchivedById(unusedId))
        assertNull(accountDao.getById(unusedId))
    }

    @Test
    fun tagDaoPurgesOnlyArchivedTagAndAtomicallyDetachesTransactionLinks() = runTest {
        val tagDao = database.tagDao()
        val txDao = database.transactionDao()
        val tagId = tagDao.insert(TagEntity(name = "出差"))
        val txId = txDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 5_000L,
                occurredAtEpochMillis = 100L,
                localDateEpochDay = 20_000L,
            ),
        )
        tagDao.insertTransactionTags(listOf(TransactionTagCrossRef(transactionId = txId, tagId = tagId)))
        assertEquals(1, tagDao.countTransactionsForTag(tagId))

        // Active tag must NOT be purged and its associations must stay intact.
        assertEquals(0, tagDao.purgeArchivedTagAtomically(tagId))
        assertNotNull(tagDao.getById(tagId))
        assertEquals(1, tagDao.countTransactionsForTag(tagId))

        // Once archived, atomic purge removes tag & cross-refs while keeping transaction intact.
        tagDao.setArchived(tagId, archived = true)
        assertEquals(1, tagDao.purgeArchivedTagAtomically(tagId))
        assertNull(tagDao.getById(tagId))
        assertEquals(0, tagDao.countTransactionsForTag(tagId))
        assertNotNull(txDao.getById(txId))
    }
}
