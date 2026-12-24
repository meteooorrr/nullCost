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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LedgerRepositoryUpdateTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private var currentNow: Long = 1_735_000_000_000L

    private var foodCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { currentNow })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "餐饮",
                type = CategoryType.EXPENSE,
                iconKey = "food",
                colorArgb = 0xFFE57373L,
                sortOrder = 0,
            ),
        )
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "工资",
                type = CategoryType.INCOME,
                iconKey = "salary",
                colorArgb = 0xFF2E7D32L,
                sortOrder = 0,
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun observeTransactionsByDateRangeReturnsActiveOrderedEntriesWithTags() = runBlocking {
        val tagId = database.tagDao().insert(TagEntity(name = "出差", sortOrder = 0))
        val day1 = TEST_EPOCH_DAY - 1L
        val day2 = TEST_EPOCH_DAY
        val outOfRangeDay = TEST_EPOCH_DAY + 2L

        val txOld = recordExpense(1_200L, day1, currentNow)
        val txDay2First = recordExpense(2_500L, day2, currentNow + 1_000L, tagIds = listOf(tagId))
        val txDay2Second = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(8_000L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = day2,
                categoryId = salaryCategoryId,
            ),
        )
        val deletedId = recordExpense(9_900L, day2, currentNow + 3_000L)
        database.transactionDao().softDelete(deletedId, currentNow + 4_000L, currentNow + 4_000L)
        recordExpense(5_000L, outOfRangeDay, currentNow + 5_000L)

        val inRange = repository.observeTransactionsByDateRange(day1, day2).first()
        assertEquals(listOf(txDay2Second, txDay2First, txOld), inRange.map { it.id })
        assertEquals(listOf(tagId), inRange.first { it.id == txDay2First }.tagIds)
    }

    @Test
    fun updateTransactionRevertsAndReappliesBalancesAcrossAccountsAndTypes() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val creditCardId = insertAccount("招行信用卡", AccountType.CREDIT_CARD, balanceCents = 20_000L)
        val wechatId = insertAccount("微信零钱", AccountType.WECHAT, balanceCents = 30_000L)

        // 1. EXPENSE 30.00 on bank -> bank = 970.00
        val txId = recordExpense(3_000L, TEST_EPOCH_DAY, currentNow, accountId = bankId)
        assertEquals(97_000L, balanceOf(bankId))

        // 2. Edit amount 30.00 -> 45.00 and switch bank -> creditCard
        repository.updateTransaction(
            transactionId = txId,
            draft = QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_500L),
                occurredAtEpochMillis = currentNow + 5_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = creditCardId,
            ),
        )
        assertEquals(100_000L, balanceOf(bankId))
        assertEquals(24_500L, balanceOf(creditCardId))

        // 3. Edit EXPENSE -> INCOME 100.00 on wechat, then unlink to EXPENSE 15.00
        repository.updateTransaction(
            transactionId = txId,
            draft = QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow + 10_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = salaryCategoryId,
                accountId = wechatId,
            ),
        )
        assertEquals(20_000L, balanceOf(creditCardId))
        assertEquals(40_000L, balanceOf(wechatId))

        repository.updateTransaction(
            transactionId = txId,
            draft = QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_500L),
                occurredAtEpochMillis = currentNow + 15_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = null,
            ),
        )
        assertEquals(30_000L, balanceOf(wechatId))
    }

    @Test
    fun updateTransactionSwapsTransferAccountsAtomically() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val wechatId = insertAccount("微信零钱", AccountType.WECHAT, balanceCents = 30_000L)

        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(2_500L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                targetAccountId = wechatId,
            ),
        )
        assertEquals(97_500L, balanceOf(bankId))
        assertEquals(32_500L, balanceOf(wechatId))

        repository.updateTransaction(
            transactionId = txId,
            draft = QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(2_500L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = wechatId,
                targetAccountId = bankId,
            ),
        )
        assertEquals(102_500L, balanceOf(bankId))
        assertEquals(27_500L, balanceOf(wechatId))
    }

    @Test
    fun updateTransactionPreservesSystemMetadataAndUpdatesTags() = runBlocking {
        val tagA = database.tagDao().insert(TagEntity(name = "标签A", sortOrder = 0))
        val tagB = database.tagDao().insert(TagEntity(name = "标签B", sortOrder = 1))
        val createdAt = 1_700_000_000_000L
        val insertedId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 5_000L,
                occurredAtEpochMillis = createdAt,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                note = "原始备注",
                merchant = "星巴克",
                excludeFromStats = true,
                receiptRelativePath = "Receipts/2026-12/test.jpg",
                createdAtEpochMillis = createdAt,
                updatedAtEpochMillis = createdAt,
            ),
        )
        database.tagDao().replaceTransactionTags(insertedId, listOf(tagA))

        currentNow = 1_735_555_000_000L
        val updated = repository.updateTransaction(
            transactionId = insertedId,
            draft = QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(6_200L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                note = "  更新备注  ",
                tagIds = listOf(tagB, tagB),
                excludeFromStats = true,
            ),
        )

        assertEquals(createdAt, updated.createdAtEpochMillis)
        assertEquals(currentNow, updated.updatedAtEpochMillis)
        assertEquals("星巴克", updated.merchant)
        assertTrue(updated.excludeFromStats)
        assertEquals("Receipts/2026-12/test.jpg", updated.receiptRelativePath)
        assertNull(updated.deletedAtEpochMillis)
        assertEquals("更新备注", updated.note)
        assertEquals(listOf(tagB), updated.tagIds)
    }

    @Test
    fun updateTransactionKeepsAssignedArchivedItemsAndRejectsNewArchivedSelections() = runBlocking {
        val otherArchivedCat = database.categoryDao().insert(
            CategoryEntity(
                name = "另一停用分类",
                type = CategoryType.EXPENSE,
                iconKey = "other",
                colorArgb = 0xFF607D8BL,
                archived = true,
            ),
        )
        val account1 = insertAccount("旧卡1", AccountType.BANK_CARD, balanceCents = 50_000L)
        val otherArchivedAcc = insertAccount("旧卡2", AccountType.BANK_CARD, balanceCents = 50_000L, archived = true)
        val tag1 = database.tagDao().insert(TagEntity(name = "旧标签1", sortOrder = 0))
        val otherArchivedTag = database.tagDao().insert(TagEntity(name = "旧标签2", sortOrder = 1, archived = true))

        val txId = recordExpense(2_000L, TEST_EPOCH_DAY, currentNow, accountId = account1, tagIds = listOf(tag1))
        database.categoryDao().setArchived(foodCategoryId, true)
        database.accountDao().setArchived(account1, true, currentNow)
        database.tagDao().setArchived(tag1, true)

        val kept = repository.updateTransaction(
            transactionId = txId,
            draft = QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(3_500L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = account1,
                tagIds = listOf(tag1),
            ),
        )
        assertEquals(Money.ofCents(3_500L), kept.amount)
        assertEquals(46_500L, balanceOf(account1))

        val rejectedDrafts = listOf(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = otherArchivedCat,
                accountId = account1,
            ),
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = otherArchivedAcc,
            ),
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = account1,
                tagIds = listOf(otherArchivedTag),
            ),
        )
        for (draft in rejectedDrafts) {
            assertTrue(runCatching { repository.updateTransaction(txId, draft) }.isFailure)
        }
        assertEquals(46_500L, balanceOf(account1))
    }

    @Test
    fun updateTransactionHandlesRefundSafelyAndRejectsSoftDeleted() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 50_000L)
        val originalExpenseId = recordExpense(10_000L, TEST_EPOCH_DAY, currentNow, accountId = bankId)
        val refundId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.REFUND,
                amountCents = 2_000L,
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                refundOfId = originalExpenseId,
                createdAtEpochMillis = currentNow,
                updatedAtEpochMillis = currentNow,
            ),
        )
        database.accountDao().adjustBalance(bankId, 2_000L, currentNow)

        val updatedRefund = repository.updateTransaction(
            transactionId = refundId,
            draft = QuickTransactionDraft(
                type = TransactionType.REFUND,
                amount = Money.ofCents(3_500L),
                occurredAtEpochMillis = currentNow + 2_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "修正退款金额",
            ),
        )
        assertEquals(originalExpenseId, updatedRefund.refundOfId)
        assertEquals(43_500L, balanceOf(bankId))

        // Changing refund type to INCOME is rejected; soft-deleted entry cannot be edited.
        assertTrue(
            runCatching {
                repository.updateTransaction(
                    transactionId = refundId,
                    draft = QuickTransactionDraft(
                        type = TransactionType.INCOME,
                        amount = Money.ofCents(3_500L),
                        occurredAtEpochMillis = currentNow,
                        localDateEpochDay = TEST_EPOCH_DAY,
                        categoryId = salaryCategoryId,
                        accountId = bankId,
                    ),
                )
            }.isFailure,
        )
        database.transactionDao().softDelete(originalExpenseId, currentNow + 3_000L, currentNow + 3_000L)
        assertTrue(
            runCatching {
                repository.updateTransaction(
                    transactionId = originalExpenseId,
                    draft = QuickTransactionDraft(
                        type = TransactionType.EXPENSE,
                        amount = Money.ofCents(1_000L),
                        occurredAtEpochMillis = currentNow,
                        localDateEpochDay = TEST_EPOCH_DAY,
                        categoryId = foodCategoryId,
                        accountId = bankId,
                    ),
                )
            }.isFailure,
        )
    }

    @Test
    fun updateTransactionRejectsChangingBalanceAdjustmentAmountOrAccount() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 50_000L)
        val otherBankId = insertAccount("工商银行", AccountType.BANK_CARD, balanceCents = 30_000L)
        val adjustmentId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amountCents = -1_500L,
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                note = "初始校准",
                excludeFromStats = true,
                createdAtEpochMillis = currentNow,
                updatedAtEpochMillis = currentNow,
            ),
        )

        val amountChangeResult = runCatching {
            repository.updateTransaction(
                transactionId = adjustmentId,
                draft = QuickTransactionDraft(
                    type = TransactionType.BALANCE_ADJUSTMENT,
                    amount = Money.ofCents(-2_500L),
                    occurredAtEpochMillis = currentNow,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    accountId = bankId,
                ),
            )
        }
        assertTrue(amountChangeResult.exceptionOrNull() is IllegalArgumentException)

        val accountChangeResult = runCatching {
            repository.updateTransaction(
                transactionId = adjustmentId,
                draft = QuickTransactionDraft(
                    type = TransactionType.BALANCE_ADJUSTMENT,
                    amount = Money.ofCents(-1_500L),
                    occurredAtEpochMillis = currentNow,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    accountId = otherBankId,
                ),
            )
        }
        assertTrue(accountChangeResult.exceptionOrNull() is IllegalArgumentException)

        // Safe metadata edit preserving immutable amount and accountId succeeds.
        val updated = repository.updateTransaction(
            transactionId = adjustmentId,
            draft = QuickTransactionDraft(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amount = Money.ofCents(-1_500L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                note = "核对余额备注",
            ),
        )
        assertEquals("核对余额备注", updated.note)
        assertTrue(updated.excludeFromStats)
        assertEquals(50_000L, balanceOf(bankId))
        assertEquals(30_000L, balanceOf(otherBankId))
    }

    private suspend fun recordExpense(
        amountCents: Long,
        epochDay: Long,
        occurredAt: Long,
        accountId: Long? = null,
        tagIds: List<Long> = emptyList(),
    ): Long = repository.recordTransaction(
        QuickTransactionDraft(
            type = TransactionType.EXPENSE,
            amount = Money.ofCents(amountCents),
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = epochDay,
            categoryId = foodCategoryId,
            accountId = accountId,
            tagIds = tagIds,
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
