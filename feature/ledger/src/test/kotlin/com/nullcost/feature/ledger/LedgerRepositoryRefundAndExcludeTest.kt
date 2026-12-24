package com.nullcost.feature.ledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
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
class LedgerRepositoryRefundAndExcludeTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private var currentNow: Long = 1_735_000_000_000L

    private var foodCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var workTagId: Long = 0L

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
        workTagId = database.tagDao().insert(TagEntity(name = "报销", sortOrder = 0))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun partialRefundCreatesLinkedRefundInheritsCategoryAndSyncsAssetLiabilityAndUnlinkedBalances() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val huabeiId = insertAccount("花呗", AccountType.HUABEI, balanceCents = 20_000L)

        // 1. Asset account expense 100.00 -> bank 900.00; partial refund 35.50 -> bank 935.50
        val bankExpenseId = recordExpense(10_000L, accountId = bankId)
        assertEquals(90_000L, balanceOf(bankId))
        val bankRefundId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = bankExpenseId,
                amount = Money.ofCents(3_550L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                note = "部分退款",
                tagIds = listOf(workTagId, workTagId),
            ),
        )
        assertEquals(93_550L, balanceOf(bankId))

        val savedBankRefund = repository.getTransactionById(bankRefundId)!!
        assertEquals(TransactionType.REFUND, savedBankRefund.type)
        assertEquals(bankExpenseId, savedBankRefund.refundOfId)
        assertEquals(foodCategoryId, savedBankRefund.categoryId)
        assertEquals(bankId, savedBankRefund.accountId)
        assertEquals(listOf(workTagId), savedBankRefund.tagIds)
        assertFalse(savedBankRefund.excludeFromStats)

        // 2. Liability account expense 80.00 -> huabei 280.00; partial refund 25.00 -> huabei 255.00
        val huabeiExpenseId = recordExpense(8_000L, accountId = huabeiId)
        assertEquals(28_000L, balanceOf(huabeiId))
        repository.recordRefund(
            RefundDraft(
                originalTransactionId = huabeiExpenseId,
                amount = Money.ofCents(2_500L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = huabeiId,
            ),
        )
        assertEquals(25_500L, balanceOf(huabeiId))

        // 3. Unlinked expense + unlinked refund does not modify any account balance
        val unlinkedExpenseId = recordExpense(5_000L, accountId = null)
        repository.recordRefund(
            RefundDraft(
                originalTransactionId = unlinkedExpenseId,
                amount = Money.ofCents(2_000L),
                occurredAtEpochMillis = currentNow + 3_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = null,
            ),
        )
        assertEquals(93_550L, balanceOf(bankId))
        assertEquals(25_500L, balanceOf(huabeiId))
    }

    @Test
    fun multiplePartialRefundsReachExactFullRefundAndRejectOverOrInvalidRefunds() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 50_000L)
        val expenseId = recordExpense(10_000L, accountId = bankId)
        assertEquals(40_000L, balanceOf(bankId))

        recordRefund(expenseId, 3_000L, bankId, offsetMillis = 1_000L)
        // Attempting to over-refund remaining 70.00 with 70.01 fails atomically
        val overResult = runCatching { recordRefund(expenseId, 7_001L, bankId, offsetMillis = 2_000L) }
        assertTrue(overResult.isFailure)
        assertTrue(overResult.exceptionOrNull()?.message?.contains("超过剩余可退金额") == true)
        assertEquals(43_000L, balanceOf(bankId))

        // Complete exact remaining 70.00 -> full refund
        recordRefund(expenseId, 7_000L, bankId, offsetMillis = 3_000L)
        assertEquals(50_000L, balanceOf(bankId))

        val summary = repository.getExpenseRefundSummary(expenseId)
        assertNotNull(summary)
        assertEquals(Money.ofCents(10_000L), summary!!.refundedAmount)
        assertEquals(Money.ZERO, summary.remainingRefundableAmount)
        assertEquals(Money.ZERO, summary.netExpenseAmount)
        assertEquals(2, summary.refundCount)
        assertTrue(summary.isFullyRefunded)
        assertEquals(2, repository.getRefundsForTransaction(expenseId).size)

        // Further refund rejected as already fully refunded
        val dupResult = runCatching { recordRefund(expenseId, 1L, bankId, offsetMillis = 4_000L) }
        assertTrue(dupResult.isFailure)
        assertTrue(dupResult.exceptionOrNull()?.message?.contains("已全额退款") == true)

        // Income cannot be refunded
        val incomeId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(5_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = salaryCategoryId,
            ),
        )
        assertNull(repository.getExpenseRefundSummary(incomeId))
        assertTrue(runCatching { recordRefund(incomeId, 1_000L, null) }.isFailure)
    }

    @Test
    fun refundAllowsOriginalArchivedAccountButRejectsOtherArchivedAccount() = runBlocking {
        val originalAccountId = insertAccount("旧卡A", AccountType.BANK_CARD, balanceCents = 20_000L)
        val otherArchivedId = insertAccount("旧卡B", AccountType.BANK_CARD, balanceCents = 10_000L, archived = true)
        val expenseId = recordExpense(5_000L, accountId = originalAccountId)
        database.accountDao().setArchived(originalAccountId, true, currentNow)

        // Other archived account rejected
        assertTrue(
            runCatching {
                repository.recordRefund(
                    RefundDraft(
                        originalTransactionId = expenseId,
                        amount = Money.ofCents(2_000L),
                        occurredAtEpochMillis = currentNow + 1_000L,
                        localDateEpochDay = TEST_EPOCH_DAY,
                        accountId = otherArchivedId,
                    ),
                )
            }.isFailure,
        )

        // Refund back to original archived account succeeds
        repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(2_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = originalAccountId,
            ),
        )
        assertEquals(17_000L, balanceOf(originalAccountId))
    }

    @Test
    fun editingExpenseWithLinkedRefundsBlocksTypeChangeAndUnderRefundAmount() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val expenseId = recordExpense(10_000L, accountId = bankId)
        repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        assertEquals(94_000L, balanceOf(bankId))

        // Reject changing type from EXPENSE to INCOME
        val typeChangeResult = runCatching {
            repository.updateTransaction(
                transactionId = expenseId,
                draft = QuickTransactionDraft(
                    type = TransactionType.INCOME,
                    amount = Money.ofCents(10_000L),
                    occurredAtEpochMillis = currentNow,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    categoryId = salaryCategoryId,
                    accountId = bankId,
                ),
            )
        }
        assertTrue(typeChangeResult.isFailure)
        assertTrue(typeChangeResult.exceptionOrNull()?.message?.contains("不能更改流水类型") == true)

        // Reject reducing expense amount below already refunded 40.00
        val reduceResult = runCatching {
            repository.updateTransaction(
                transactionId = expenseId,
                draft = QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(3_999L),
                    occurredAtEpochMillis = currentNow,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    categoryId = foodCategoryId,
                    accountId = bankId,
                ),
            )
        }
        assertTrue(reduceResult.isFailure)
        assertTrue(reduceResult.exceptionOrNull()?.message?.contains("不能小于已退款总额") == true)

        // Increasing expense to 120.00 succeeds and adjusts bank by -20.00 -> 920.00
        val updated = repository.updateTransaction(
            transactionId = expenseId,
            draft = QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(12_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "加单后金额",
            ),
        )
        assertEquals(Money.ofCents(12_000L), updated.amount)
        assertEquals(92_000L, balanceOf(bankId))
    }

    @Test
    fun editingLinkedRefundEnforcesRemainingCapacityAndSyncsBalance() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val expenseId = recordExpense(10_000L, accountId = bankId)
        repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        val refund2Id = repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(3_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )
        assertEquals(97_000L, balanceOf(bankId))

        // Exceeding remaining 60.00 (40 + 60.01 > 100) is rejected
        val overEdit = runCatching {
            repository.updateTransaction(
                transactionId = refund2Id,
                draft = QuickTransactionDraft(
                    type = TransactionType.REFUND,
                    amount = Money.ofCents(6_001L),
                    occurredAtEpochMillis = currentNow + 2_000L,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    categoryId = foodCategoryId,
                    accountId = bankId,
                ),
            )
        }
        assertTrue(overEdit.isFailure)
        assertTrue(overEdit.exceptionOrNull()?.message?.contains("剩余可退金额") == true)
        assertEquals(97_000L, balanceOf(bankId))

        // Raising refund2 to exact 60.00 succeeds and restores bank to 1000.00
        repository.updateTransaction(
            transactionId = refund2Id,
            draft = QuickTransactionDraft(
                type = TransactionType.REFUND,
                amount = Money.ofCents(6_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        assertEquals(100_000L, balanceOf(bankId))

        // Extreme Long.MAX_VALUE refund edit fails cleanly with IllegalArgumentException (no Long overflow)
        val overflowEdit = runCatching {
            repository.updateTransaction(
                transactionId = refund2Id,
                draft = QuickTransactionDraft(
                    type = TransactionType.REFUND,
                    amount = Money.ofCents(Long.MAX_VALUE),
                    occurredAtEpochMillis = currentNow + 2_000L,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    categoryId = foodCategoryId,
                    accountId = bankId,
                ),
            )
        }
        assertTrue(overflowEdit.exceptionOrNull() is IllegalArgumentException)
        assertTrue(overflowEdit.exceptionOrNull()?.message?.contains("剩余可退金额") == true)
    }

    @Test
    fun excludeFromStatsPersistsOnRecordUpdateAndInheritedByRefund() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val wechatId = insertAccount("微信零钱", AccountType.WECHAT, balanceCents = 20_000L)

        // Excluded reimbursement expense
        val excludedExpenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(20_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "公司垫付团建",
                excludeFromStats = true,
            ),
        )
        assertTrue(repository.getTransactionById(excludedExpenseId)!!.excludeFromStats)

        // Refund against excluded expense inherits excludeFromStats = true by default
        val inheritedRefundId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = excludedExpenseId,
                amount = Money.ofCents(5_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                excludeFromStats = null,
            ),
        )
        assertTrue(repository.getTransactionById(inheritedRefundId)!!.excludeFromStats)

        // SQL stats stay strictly 0 (no inflated expense, no bogus negative expense!)
        val sqlSummary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(0L, sqlSummary.totalExpenseCents)
        assertEquals(0L, sqlSummary.totalIncomeCents)
        assertEquals(0, sqlSummary.transactionCount)

        // Transfer forces excludeFromStats = false (already excluded by TransactionType)
        val transferId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                targetAccountId = wechatId,
                excludeFromStats = true,
            ),
        )
        assertFalse(repository.getTransactionById(transferId)!!.excludeFromStats)

        // Toggling excludeFromStats false on expense syncs inherited refund -> net expense = 150.00
        val updated = repository.updateTransaction(
            transactionId = excludedExpenseId,
            draft = QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(20_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                excludeFromStats = false,
            ),
        )
        assertFalse(updated.excludeFromStats)
        assertFalse(repository.getTransactionById(inheritedRefundId)!!.excludeFromStats)
        val afterToggle = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(15_000L, afterToggle.totalExpenseCents)
    }

    @Test
    fun togglingExpenseExcludeFromStatsSyncsInheritedRefundAndPreservesOverriddenRefund() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val expenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                excludeFromStats = false,
            ),
        )
        // Refund1 inherits excludeFromStats = false; Refund2 explicitly overrides to true
        val inheritedRefundId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(3_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                excludeFromStats = null,
            ),
        )
        val overriddenRefundId = repository.recordRefund(
            RefundDraft(
                originalTransactionId = expenseId,
                amount = Money.ofCents(2_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                excludeFromStats = true,
            ),
        )
        val overriddenBefore = repository.getTransactionById(overriddenRefundId)!!
        assertFalse(repository.getTransactionById(inheritedRefundId)!!.excludeFromStats)
        assertTrue(overriddenBefore.excludeFromStats)

        // Toggle expense false -> true at a later timestamp:
        // Refund1 syncs to true (no phantom -30.00); Refund2 (explicitly true != false) is untouched.
        currentNow += 10_000L
        repository.updateTransaction(
            transactionId = expenseId,
            draft = QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                excludeFromStats = true,
            ),
        )
        assertTrue(repository.getTransactionById(inheritedRefundId)!!.excludeFromStats)
        val overriddenAfter = repository.getTransactionById(overriddenRefundId)!!
        assertTrue(overriddenAfter.excludeFromStats)
        assertEquals(overriddenBefore.updatedAtEpochMillis, overriddenAfter.updatedAtEpochMillis)

        val summary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(0L, summary.totalExpenseCents)
        assertEquals(0, summary.transactionCount)
    }

    private suspend fun recordRefund(
        originalTransactionId: Long,
        amountCents: Long,
        accountId: Long?,
        offsetMillis: Long = 0L,
    ): Long = repository.recordRefund(
        RefundDraft(
            originalTransactionId = originalTransactionId,
            amount = Money.ofCents(amountCents),
            occurredAtEpochMillis = currentNow + offsetMillis,
            localDateEpochDay = TEST_EPOCH_DAY,
            accountId = accountId,
        ),
    )

    private suspend fun recordExpense(
        amountCents: Long,
        accountId: Long? = null,
    ): Long = repository.recordTransaction(
        QuickTransactionDraft(
            type = TransactionType.EXPENSE,
            amount = Money.ofCents(amountCents),
            occurredAtEpochMillis = currentNow,
            localDateEpochDay = TEST_EPOCH_DAY,
            categoryId = foodCategoryId,
            accountId = accountId,
        ),
    )

    private suspend fun balanceOf(accountId: Long): Long =
        database.accountDao().getById(accountId)!!.balanceCents

    private suspend fun insertAccount(
        name: String,
        type: AccountType,
        balanceCents: Long,
        archived: Boolean = false,
    ): Long = database.accountDao().insert(
        AccountEntity(
            name = name,
            type = type,
            balanceCents = balanceCents,
            isLiability = type.defaultIsLiability,
            archived = archived,
            createdAtEpochMillis = currentNow,
            updatedAtEpochMillis = currentNow,
        ),
    )

    companion object {
        private const val TEST_EPOCH_DAY: Long = 20_081L
    }
}
