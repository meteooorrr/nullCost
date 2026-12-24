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
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LedgerRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private var currentNow: Long = 1_735_000_000_000L

    private var foodCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var archivedCategoryId: Long = 0L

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
        archivedCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "旧分类",
                type = CategoryType.EXPENSE,
                iconKey = "other",
                colorArgb = 0xFF607D8BL,
                sortOrder = 1,
                archived = true,
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun unlinkedExpenseAndIncomePersistAndUpdateDailyStatsWithoutTouchingAccounts() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 50_000L)
        val cardId = insertAccount("招行信用卡", AccountType.CREDIT_CARD, balanceCents = 12_000L)

        val expenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(3_550L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = null,
                note = "午饭",
            ),
        )
        val incomeId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = salaryCategoryId,
                accountId = null,
                note = "兼职",
            ),
        )

        val expense = repository.getTransactionById(expenseId)
        val income = repository.getTransactionById(incomeId)
        assertNotNull(expense)
        assertNotNull(income)
        assertNull(expense!!.accountId)
        assertNull(income!!.accountId)

        // Account balances remain untouched for unlinked bookkeeping.
        assertEquals(50_000L, database.accountDao().getById(bankId)!!.balanceCents)
        assertEquals(12_000L, database.accountDao().getById(cardId)!!.balanceCents)

        // Daily stats include both unlinked records.
        val summary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(10_000L, summary.totalIncomeCents)
        assertEquals(3_550L, summary.totalExpenseCents)
        assertEquals(2, summary.transactionCount)
    }

    @Test
    fun linkedExpenseAndIncomeUpdateAssetAccountBalanceAccurately() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 50_000L)

        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_580L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        assertEquals(45_420L, database.accountDao().getById(bankId)!!.balanceCents)

        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(12_020L),
                occurredAtEpochMillis = currentNow + 1_000L,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = salaryCategoryId,
                accountId = bankId,
            ),
        )
        assertEquals(57_440L, database.accountDao().getById(bankId)!!.balanceCents)

        val summary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(12_020L, summary.totalIncomeCents)
        assertEquals(4_580L, summary.totalExpenseCents)
    }

    @Test
    fun expenseOnLiabilityAccountIncreasesDebtBalance() = runBlocking {
        val creditCardId = insertAccount("招行信用卡", AccountType.CREDIT_CARD, balanceCents = 10_000L)

        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(8_850L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = creditCardId,
                note = "刷卡晚餐",
            ),
        )

        assertEquals(18_850L, database.accountDao().getById(creditCardId)!!.balanceCents)

        val summary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(0L, summary.totalIncomeCents)
        assertEquals(8_850L, summary.totalExpenseCents)
        assertEquals(1, summary.transactionCount)
    }

    @Test
    fun transferBetweenAccountsUpdatesBothBalancesAndExcludesFromDailyStats() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 100_000L)
        val wechatId = insertAccount("微信零钱", AccountType.WECHAT, balanceCents = 20_000L)

        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(30_050L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = null,
                accountId = bankId,
                targetAccountId = wechatId,
                note = "零钱充值",
            ),
        )

        assertEquals(69_950L, database.accountDao().getById(bankId)!!.balanceCents)
        assertEquals(50_050L, database.accountDao().getById(wechatId)!!.balanceCents)

        val sqlSummary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(0L, sqlSummary.totalIncomeCents)
        assertEquals(0L, sqlSummary.totalExpenseCents)
        assertEquals(0, sqlSummary.transactionCount)

        val tx = repository.getTransactionById(txId)!!
        val calcSummary = LedgerCalculator.summarizePeriod(listOf(tx))
        assertEquals(Money.ZERO, calcSummary.totalIncome)
        assertEquals(Money.ZERO, calcSummary.totalExpense)
        assertEquals(0, calcSummary.transactionCount)
    }

    @Test
    fun debtRepaymentDecreasesAssetAndLiabilityDebtAndExcludesFromDailyStats() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 200_000L)
        val huabeiId = insertAccount("花呗", AccountType.HUABEI, balanceCents = 65_000L)

        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.DEBT_REPAYMENT,
                amount = Money.ofCents(50_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = null,
                accountId = bankId,
                targetAccountId = huabeiId,
                note = "还花呗账单",
            ),
        )

        assertEquals(150_000L, database.accountDao().getById(bankId)!!.balanceCents)
        assertEquals(15_000L, database.accountDao().getById(huabeiId)!!.balanceCents)

        val sqlSummary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(0L, sqlSummary.totalIncomeCents)
        assertEquals(0L, sqlSummary.totalExpenseCents)
        assertEquals(0, sqlSummary.transactionCount)
    }

    @Test
    fun tagsPersistAndRetrieveWithDeduplication() = runBlocking {
        val tag1 = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        val tag2 = database.tagDao().insert(TagEntity(name = "报销", sortOrder = 1))

        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_200L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                tagIds = listOf(tag1, tag2, tag1),
            ),
        )

        val fetched = repository.getTransactionById(txId)!!
        assertEquals(listOf(tag1, tag2), fetched.tagIds)

        val recent = repository.observeRecentTransactions().first()
        assertEquals(1, recent.size)
        assertEquals(listOf(tag1, tag2), recent.single().tagIds)
    }

    @Test
    fun invalidDraftsAreRejectedAtomicallyWithoutCorruptingBalances() = runBlocking {
        val bankId = insertAccount("招商银行", AccountType.BANK_CARD, balanceCents = 80_000L)
        val archivedAccountId = insertAccount("旧卡", AccountType.BANK_CARD, balanceCents = 10_000L, archived = true)

        val invalidDrafts = listOf(
            // Zero amount
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ZERO,
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
            // Missing category on expense
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = null,
                accountId = bankId,
            ),
            // Category direction mismatch
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = salaryCategoryId,
                accountId = bankId,
            ),
            // Archived category
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                categoryId = archivedCategoryId,
                accountId = bankId,
            ),
            // Transfer to same account
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                targetAccountId = bankId,
            ),
            // Transfer missing target account
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                targetAccountId = null,
            ),
            // Archived account
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
                targetAccountId = archivedAccountId,
            ),
            // Unsupported manual type
            QuickTransactionDraft(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amount = Money.ofCents(1_000L),
                occurredAtEpochMillis = currentNow,
                localDateEpochDay = TEST_EPOCH_DAY,
                accountId = bankId,
            ),
        )

        for (draft in invalidDrafts) {
            val result = runCatching { repository.recordTransaction(draft) }
            assertTrue("Expected failure for draft=$draft", result.isFailure)
        }

        assertEquals(80_000L, database.accountDao().getById(bankId)!!.balanceCents)
        assertTrue(repository.observeRecentTransactions().first().isEmpty())
    }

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
