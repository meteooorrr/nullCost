package com.nullcost.feature.ledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
class LedgerRepositoryRecycleBinTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private var currentNow: Long = 1_735_000_000_000L

    private var foodCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var workTagId: Long = 0L
    private var travelTagId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { currentNow })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF2E7D32L),
        )
        workTagId = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        travelTagId = database.tagDao().insert(TagEntity(name = "出差", sortOrder = 1))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun softDeleteAndRestorePreserveExactBalancesTagsAndSummariesAcrossAllTransactionTypes() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val wechatId = insertAccount("微信零钱", AccountType.WECHAT, balanceCents = 20_000L)
        val huabeiId = insertAccount("花呗", AccountType.HUABEI, balanceCents = 30_000L)

        val allIds = seedAllTransactionTypes(bankId = bankId, wechatId = wechatId, huabeiId = huabeiId)
        val expenseId = allIds.first()

        assertEquals(88_450L, balanceOf(bankId))
        assertEquals(30_000L, balanceOf(wechatId))
        assertEquals(26_000L, balanceOf(huabeiId))

        // Soft-delete all 7 transactions in sequence with ascending timestamps
        for (id in allIds) {
            currentNow += 1_000L
            val deleted = repository.softDeleteTransaction(id)
            assertTrue(deleted.isDeleted)
            assertEquals(currentNow, deleted.deletedAtEpochMillis)
        }

        // All balances rolled back to exact starting cents; active list & SQL summary are empty
        assertEquals(100_000L, balanceOf(bankId))
        assertEquals(20_000L, balanceOf(wechatId))
        assertEquals(30_000L, balanceOf(huabeiId))
        assertTrue(repository.observeTransactionsByDateRange(TEST_EPOCH_DAY, TEST_EPOCH_DAY).first().isEmpty())
        val zeroSummary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(0L, zeroSummary.totalExpenseCents)
        assertEquals(0L, zeroSummary.totalIncomeCents)

        // Recycle bin lists newest-deleted first and retains tags on expenseId
        val deletedList = repository.observeDeletedTransactions().first()
        assertEquals(allIds.reversed(), deletedList.map { it.id })
        assertEquals(listOf(workTagId, travelTagId), deletedList.first { it.id == expenseId }.tagIds)

        // Restore all 7 transactions -> balances, tags, and summaries restored identically
        for (id in allIds) {
            currentNow += 1_000L
            val restored = repository.restoreTransaction(id)
            assertFalse(restored.isDeleted)
            assertNull(restored.deletedAtEpochMillis)
        }

        assertEquals(88_450L, balanceOf(bankId))
        assertEquals(30_000L, balanceOf(wechatId))
        assertEquals(26_000L, balanceOf(huabeiId))
        assertTrue(repository.observeDeletedTransactions().first().isEmpty())
        assertEquals(listOf(workTagId, travelTagId), repository.getTransactionById(expenseId)!!.tagIds)

        // Active SQL period summary: income 50.00, expense 35.50 + 40.00 + 12.00 = 87.50
        val restoredSummary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(5_000L, restoredSummary.totalIncomeCents)
        assertEquals(8_750L, restoredSummary.totalExpenseCents)
    }

    private suspend fun seedAllTransactionTypes(
        bankId: Long,
        wechatId: Long,
        huabeiId: Long,
    ): List<Long> {
        val expenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(3_550L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "午饭",
                tagIds = listOf(workTagId, travelTagId),
            ),
        )
        val incomeId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(5_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = salaryCategoryId,
                accountId = bankId,
            ),
        )
        val transferId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                targetAccountId = wechatId,
            ),
        )
        val repaymentId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.DEBT_REPAYMENT,
                amount = Money.ofCents(8_000L),
                occurredAtEpochMillis = currentNow + 3_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                targetAccountId = huabeiId,
            ),
        )
        val liabilityExpenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow + 4_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = huabeiId,
            ),
        )
        val unlinkedId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_200L),
                occurredAtEpochMillis = currentNow + 5_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = null,
            ),
        )
        val adjustId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amountCents = 5_000L,
                occurredAtEpochMillis = currentNow + 6_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                createdAtEpochMillis = currentNow,
                updatedAtEpochMillis = currentNow,
            ),
        )
        database.accountDao().adjustBalance(bankId, 5_000L, currentNow)
        return listOf(expenseId, incomeId, transferId, repaymentId, liabilityExpenseId, unlinkedId, adjustId)
    }

    @Test
    fun enforcesRefundIntegrityGuardrailsOnSoftDeleteAndRestore() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val expenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        val refundId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(3_500L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        assertEquals(93_500L, balanceOf(bankId))

        // 1. Soft-deleting original expense while active refund exists is rejected
        val blockedDelete = runCatching { repository.softDeleteTransaction(expenseId) }
        assertTrue(blockedDelete.isFailure)
        assertEquals(
            "该笔支出存在关联退款记录，请先删除关联退款后再删除原支出",
            blockedDelete.exceptionOrNull()?.message,
        )
        assertEquals(93_500L, balanceOf(bankId))
        assertFalse(repository.getTransactionById(expenseId)!!.isDeleted)

        // 2. Soft-delete refund first (bank drops 935 -> 900), then soft-delete expense (bank restores -> 1000)
        currentNow += 1_000L
        repository.softDeleteTransaction(refundId)
        assertEquals(90_000L, balanceOf(bankId))

        currentNow += 1_000L
        repository.softDeleteTransaction(expenseId)
        assertEquals(100_000L, balanceOf(bankId))

        // 3. Restoring refund while original expense is still in recycle bin is rejected
        val blockedRestore = runCatching { repository.restoreTransaction(refundId) }
        assertTrue(blockedRestore.isFailure)
        assertEquals(
            "原支出记录仍在回收站中，请先恢复原支出后再恢复退款",
            blockedRestore.exceptionOrNull()?.message,
        )
        assertEquals(100_000L, balanceOf(bankId))
        assertTrue(repository.getTransactionById(refundId)!!.isDeleted)

        // 4. Restore original expense first (bank -> 900), then restore refund (bank -> 935, net expense -> 65)
        currentNow += 1_000L
        repository.restoreTransaction(expenseId)
        assertEquals(90_000L, balanceOf(bankId))

        currentNow += 1_000L
        repository.restoreTransaction(refundId)
        assertEquals(93_500L, balanceOf(bankId))
        val summary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(6_500L, summary.totalExpenseCents)
    }

    @Test
    fun rejectsRestoringDeletedRefundWhenRemainingRefundableCapacityIsExceeded() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val expenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        val refund1Id = repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(6_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        // Soft-delete refund1 -> remaining refundable becomes 100.00 again
        currentNow += 1_000L
        repository.softDeleteTransaction(refund1Id)
        assertEquals(90_000L, balanceOf(bankId))

        // Record a new refund2 of 50.00 -> only 50.00 remains refundable
        repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(5_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        assertEquals(95_000L, balanceOf(bankId))

        // Attempting to restore refund1 (60.00) would push total refunds to 110.00 > 100.00 -> rejected!
        val overRestore = runCatching { repository.restoreTransaction(refund1Id) }
        assertTrue(overRestore.isFailure)
        assertEquals("恢复该退款将超出原支出剩余可退金额", overRestore.exceptionOrNull()?.message)
        assertEquals(95_000L, balanceOf(bankId))
        assertTrue(repository.getTransactionById(refund1Id)!!.isDeleted)
    }

    @Test
    fun rejectsDoubleSoftDeleteDoubleRestoreAndPurgingActiveTransactionWithoutBalanceCorruption() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(2_500L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        assertEquals(97_500L, balanceOf(bankId))

        // Purging an active (non-deleted) transaction is strictly blocked
        val purgeActive = runCatching { repository.purgeDeletedTransaction(txId) }
        assertTrue(purgeActive.isFailure)
        assertEquals("仅回收站内的流水支持彻底删除", purgeActive.exceptionOrNull()?.message)
        assertNotNull(repository.getTransactionById(txId))
        assertEquals(97_500L, balanceOf(bankId))

        // Restoring an active transaction is blocked
        val restoreActive = runCatching { repository.restoreTransaction(txId) }
        assertTrue(restoreActive.isFailure)
        assertEquals(97_500L, balanceOf(bankId))

        // Soft-delete once -> balance returns to 1000.00; second soft-delete fails cleanly
        repository.softDeleteTransaction(txId)
        assertEquals(100_000L, balanceOf(bankId))
        val secondDelete = runCatching { repository.softDeleteTransaction(txId) }
        assertTrue(secondDelete.isFailure)
        assertEquals(100_000L, balanceOf(bankId))

        // Restore once -> balance returns to 975.00; second restore fails cleanly
        repository.restoreTransaction(txId)
        assertEquals(97_500L, balanceOf(bankId))
        val secondRestore = runCatching { repository.restoreTransaction(txId) }
        assertTrue(secondRestore.isFailure)
        assertEquals(97_500L, balanceOf(bankId))

        // Missing ID fails cleanly across all three operations
        assertTrue(runCatching { repository.softDeleteTransaction(99_999L) }.isFailure)
        assertTrue(runCatching { repository.restoreTransaction(99_999L) }.isFailure)
        assertTrue(runCatching { repository.purgeDeletedTransaction(99_999L) }.isFailure)
    }

    @Test
    fun purgeDeletedTransactionPhysicallyRemovesRowAndCascadesTagsWithoutDoubleBalanceRollback() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_200L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                tagIds = listOf(workTagId, travelTagId),
            ),
        )
        assertEquals(95_800L, balanceOf(bankId))
        assertEquals(listOf(workTagId, travelTagId), database.tagDao().getTagIdsForTransaction(txId))

        // Soft-delete rolls back balance to 1000.00 while keeping transaction_tags intact for potential restore
        repository.softDeleteTransaction(txId)
        assertEquals(100_000L, balanceOf(bankId))
        assertEquals(listOf(workTagId, travelTagId), database.tagDao().getTagIdsForTransaction(txId))

        // Purge physically removes transaction and cascades transaction_tags without altering balance again
        repository.purgeDeletedTransaction(txId)
        assertNull(repository.getTransactionById(txId))
        assertTrue(repository.observeDeletedTransactions().first().isEmpty())
        assertTrue(database.tagDao().getTagIdsForTransaction(txId).isEmpty())
        assertTrue(database.tagDao().getAllTransactionTags().none { it.transactionId == txId })
        assertEquals(100_000L, balanceOf(bankId))
    }

    @Test
    fun softDeleteAndRestorePreserveBalancesAndTagsForArchivedCategoryAccountAndTag() = runBlocking {
        val archivedAccountId = insertAccount("已停用旧卡", AccountType.BANK_CARD, balanceCents = 80_000L)
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(6_500L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = archivedAccountId,
                note = "归档前历史消费",
                tagIds = listOf(workTagId, travelTagId),
            ),
        )
        assertEquals(73_500L, balanceOf(archivedAccountId))

        // Archive category, account, and both tags after recording
        database.categoryDao().setArchived(foodCategoryId, true)
        database.accountDao().setArchived(archivedAccountId, true, currentNow)
        database.tagDao().setArchived(workTagId, true)
        database.tagDao().setArchived(travelTagId, true)

        // Soft-delete still rolls back archived account balance cleanly and retains tags
        currentNow += 1_000L
        val deleted = repository.softDeleteTransaction(txId)
        assertTrue(deleted.isDeleted)
        assertEquals(80_000L, balanceOf(archivedAccountId))
        assertEquals(listOf(workTagId, travelTagId), deleted.tagIds)

        // Restore still succeeds with archived category/account/tags and re-applies exact balance
        currentNow += 1_000L
        val restored = repository.restoreTransaction(txId)
        assertFalse(restored.isDeleted)
        assertEquals(foodCategoryId, restored.categoryId)
        assertEquals(archivedAccountId, restored.accountId)
        assertEquals(listOf(workTagId, travelTagId), restored.tagIds)
        assertEquals(73_500L, balanceOf(archivedAccountId))
    }

    @Test
    fun softDeleteAndRestoreHandleNegativeBalanceAdjustmentAndLiabilityRefund() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val huabeiId = insertAccount("花呗", AccountType.HUABEI, balanceCents = 20_000L)

        // 1. Negative BALANCE_ADJUSTMENT (-50.00) on asset account -> bank 950.00
        val negAdjustId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amountCents = -5_000L,
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                createdAtEpochMillis = currentNow,
                updatedAtEpochMillis = currentNow,
            ),
        )
        database.accountDao().adjustBalance(bankId, -5_000L, currentNow)
        assertEquals(95_000L, balanceOf(bankId))

        repository.softDeleteTransaction(negAdjustId)
        assertEquals(100_000L, balanceOf(bankId))
        repository.restoreTransaction(negAdjustId)
        assertEquals(95_000L, balanceOf(bankId))

        // 2. Liability-account EXPENSE (100.00 -> huabei 300.00) + REFUND (35.50 -> huabei 264.50)
        val huabeiExpenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = huabeiId,
            ),
        )
        val huabeiRefundId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = huabeiExpenseId,
                amount = Money.ofCents(3_550L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = huabeiId,
            ),
        )
        assertEquals(26_450L, balanceOf(huabeiId))

        // Soft-delete liability refund -> debt increases back to 300.00; restore -> drops to 264.50
        repository.softDeleteTransaction(huabeiRefundId)
        assertEquals(30_000L, balanceOf(huabeiId))
        repository.restoreTransaction(huabeiRefundId)
        assertEquals(26_450L, balanceOf(huabeiId))
    }

    @Test
    fun rejectsRestoringDeletedRefundWhenOriginalWasPurgedOrChangedType() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)

        // Case A: Original expense was permanently purged
        val expAId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(5_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        val refundAId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = expAId,
                amount = Money.ofCents(2_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        repository.softDeleteTransaction(refundAId)
        repository.softDeleteTransaction(expAId)
        repository.purgeDeletedTransaction(expAId)

        val purgedParentResult = runCatching { repository.restoreTransaction(refundAId) }
        assertTrue(purgedParentResult.isFailure)
        assertEquals(
            "原支出记录已被彻底删除，无法恢复该关联退款",
            purgedParentResult.exceptionOrNull()?.message,
        )
        assertEquals(100_000L, balanceOf(bankId))

        // Case B: Original expense was edited to INCOME while refund was in recycle bin
        val expBId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        val refundBId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = expBId,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow + 3_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        repository.softDeleteTransaction(refundBId)
        repository.updateTransaction(
            transactionId = expBId,
            draft = QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = salaryCategoryId,
                accountId = bankId,
            ),
        )
        assertEquals(104_000L, balanceOf(bankId))

        val typeChangedResult = runCatching { repository.restoreTransaction(refundBId) }
        assertTrue(typeChangedResult.isFailure)
        assertEquals(
            "原关联记录已不再是支出类型，无法恢复该退款",
            typeChangedResult.exceptionOrNull()?.message,
        )
        assertEquals(104_000L, balanceOf(bankId))
    }

    private suspend fun balanceOf(accountId: Long): Long =
        database.accountDao().getById(accountId)!!.balanceCents

    private suspend fun insertAccount(
        name: String,
        type: AccountType,
        balanceCents: Long,
    ): Long = database.accountDao().insert(
        AccountEntity(
            name = name,
            type = type,
            balanceCents = balanceCents,
            isLiability = type.defaultIsLiability,
            createdAtEpochMillis = currentNow,
            updatedAtEpochMillis = currentNow,
        ),
    )

    companion object {
        private const val TEST_EPOCH_DAY: Long = 20_081L
    }
}
