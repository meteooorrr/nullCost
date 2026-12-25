package com.nullcost.feature.ledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.CorrectionRuleEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LedgerChatRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private var currentNow: Long = 1_735_100_000_000L

    private var foodCategoryId: Long = 0L
    private var shoppingCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var archivedCategoryId: Long = 0L
    private var wechatId: Long = 0L
    private var creditCardId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { currentNow })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        shoppingCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "购物",
                type = CategoryType.EXPENSE,
                iconKey = "shopping",
                colorArgb = 0xFFAB47BCL,
                sortOrder = 1,
            ),
        )
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF2E7D32L),
        )
        archivedCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "停用分类",
                type = CategoryType.EXPENSE,
                iconKey = "other",
                colorArgb = 0xFF607D8BL,
                archived = true,
            ),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 20_000L),
        )
        creditCardId = database.accountDao().insert(
            AccountEntity(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                balanceCents = 10_000L,
                isLiability = true,
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun upsertCorrectionRulesInsertsUpdatesInPlaceAndRejectsArchivedCategory() = runBlocking {
        val inserted = repository.upsertCorrectionRules(
            listOf(
                CorrectionRule(
                    pattern = "星巴克",
                    matchType = CorrectionMatchType.MERCHANT,
                    targetCategoryId = foodCategoryId,
                    targetTransactionType = TransactionType.EXPENSE,
                    isUserDefined = true,
                    hitCount = 1,
                    createdAtEpochMillis = currentNow,
                    updatedAtEpochMillis = currentNow,
                ),
            ),
        )
        assertEquals(1, inserted.size)
        val firstId = inserted.single().id
        assertTrue(firstId > 0L)

        // Updating same (matchType, pattern, isUserDefined) preserves row ID and updates category.
        currentNow += 5_000L
        val updated = repository.upsertCorrectionRules(
            listOf(
                CorrectionRule(
                    pattern = "星巴克",
                    matchType = CorrectionMatchType.MERCHANT,
                    targetCategoryId = shoppingCategoryId,
                    targetTransactionType = TransactionType.EXPENSE,
                    isUserDefined = true,
                    hitCount = 2,
                    createdAtEpochMillis = currentNow,
                    updatedAtEpochMillis = currentNow,
                ),
            ),
        )
        assertEquals(firstId, updated.single().id)
        assertEquals(shoppingCategoryId, updated.single().targetCategoryId)
        assertEquals(2, updated.single().hitCount)

        val observed = repository.observeCorrectionRules().first()
        assertEquals(1, observed.size)
        assertEquals(shoppingCategoryId, observed.single().targetCategoryId)

        // Archived target category is rejected atomically.
        val failure = runCatching {
            repository.upsertCorrectionRules(
                listOf(
                    CorrectionRule(
                        pattern = "测试商户",
                        matchType = CorrectionMatchType.MERCHANT,
                        targetCategoryId = archivedCategoryId,
                        isUserDefined = true,
                        hitCount = 1,
                    ),
                ),
            )
        }
        assertTrue(failure.isFailure)
        assertEquals(1, repository.getCorrectionRules().size)
    }

    @Test
    fun recordTransactionsBatchPersistsAllAtomicallyUpdatesBalancesAndIncrementsRuleHits() = runBlocking {
        val rule = repository.upsertCorrectionRules(
            listOf(
                CorrectionRule(
                    pattern = "瑞幸",
                    matchType = CorrectionMatchType.MERCHANT,
                    targetCategoryId = foodCategoryId,
                    targetTransactionType = TransactionType.EXPENSE,
                    isUserDefined = true,
                    hitCount = 1,
                    createdAtEpochMillis = currentNow,
                    updatedAtEpochMillis = currentNow,
                ),
            ),
        ).single()

        val ids = repository.recordTransactionsBatch(
            drafts = listOf(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(2_800L),
                    occurredAtEpochMillis = currentNow,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    categoryId = foodCategoryId,
                    accountId = wechatId,
                    note = "瑞幸拿铁",
                ),
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(1_550L),
                    occurredAtEpochMillis = currentNow,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    categoryId = shoppingCategoryId,
                    accountId = creditCardId,
                    note = "日用品",
                ),
                QuickTransactionDraft(
                    type = TransactionType.INCOME,
                    amount = Money.ofCents(50_000L),
                    occurredAtEpochMillis = currentNow,
                    localDateEpochDay = TEST_EPOCH_DAY,
                    categoryId = salaryCategoryId,
                    accountId = wechatId,
                    note = "兼职收入",
                ),
            ),
            matchedRuleIds = listOf(rule.id),
        )

        assertEquals(3, ids.size)
        // WeChat: 20_000 - 2_800 + 50_000 = 67_200
        assertEquals(67_200L, database.accountDao().getById(wechatId)!!.balanceCents)
        // Credit card (liability): 10_000 + 1_550 = 11_550
        assertEquals(11_550L, database.accountDao().getById(creditCardId)!!.balanceCents)

        // Matched rule hit count incremented from 1 -> 2.
        val refreshedRule = repository.getCorrectionRules().single()
        assertEquals(2, refreshedRule.hitCount)

        val summary = database.transactionSummaryDao().getPeriodSummary(TEST_EPOCH_DAY, TEST_EPOCH_DAY)
        assertEquals(50_000L, summary.totalIncomeCents)
        assertEquals(4_350L, summary.totalExpenseCents)
        assertEquals(3, summary.transactionCount)
    }

    @Test
    fun recordTransactionsBatchRollsBackEntireTransactionIfAnyDraftFailsValidation() = runBlocking {
        val rule = repository.upsertCorrectionRules(
            listOf(
                CorrectionRule(
                    pattern = "午饭",
                    matchType = CorrectionMatchType.KEYWORD,
                    targetCategoryId = foodCategoryId,
                    isUserDefined = true,
                    hitCount = 1,
                ),
            ),
        ).single()

        val result = runCatching {
            repository.recordTransactionsBatch(
                drafts = listOf(
                    QuickTransactionDraft(
                        type = TransactionType.EXPENSE,
                        amount = Money.ofCents(2_800L),
                        occurredAtEpochMillis = currentNow,
                        localDateEpochDay = TEST_EPOCH_DAY,
                        categoryId = foodCategoryId,
                        accountId = wechatId,
                        note = "午饭",
                    ),
                    // Invalid: EXPENSE paired with INCOME category -> must trigger full rollback!
                    QuickTransactionDraft(
                        type = TransactionType.EXPENSE,
                        amount = Money.ofCents(1_500L),
                        occurredAtEpochMillis = currentNow,
                        localDateEpochDay = TEST_EPOCH_DAY,
                        categoryId = salaryCategoryId,
                        accountId = wechatId,
                        note = "非法分类",
                    ),
                ),
                matchedRuleIds = listOf(rule.id),
            )
        }

        assertTrue(result.isFailure)
        assertTrue(repository.observeRecentTransactions().first().isEmpty())
        assertEquals(20_000L, database.accountDao().getById(wechatId)!!.balanceCents)
        assertEquals(1, repository.getCorrectionRules().single().hitCount)
    }

    @Test
    fun upsertCorrectionRulesUpdatesLegacyUnnormalizedRowInPlaceByIdFallback() = runBlocking {
        val legacyId = database.correctionRuleDao().insertOrReplace(
            CorrectionRuleEntity(
                pattern = "  StarBucks  ",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = foodCategoryId,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = true,
                hitCount = 3,
                createdAtEpochMillis = currentNow,
                updatedAtEpochMillis = currentNow,
            ),
        )
        assertTrue(legacyId > 0L)

        currentNow += 10_000L
        val upserted = repository.upsertCorrectionRules(
            listOf(
                CorrectionRule(
                    id = legacyId,
                    pattern = "starbucks",
                    matchType = CorrectionMatchType.MERCHANT,
                    targetCategoryId = shoppingCategoryId,
                    targetTransactionType = TransactionType.EXPENSE,
                    isUserDefined = true,
                    hitCount = 1,
                    createdAtEpochMillis = currentNow,
                    updatedAtEpochMillis = currentNow,
                ),
            ),
        )

        assertEquals(1, upserted.size)
        assertEquals(legacyId, upserted.single().id)
        assertEquals("starbucks", upserted.single().pattern)
        assertEquals(shoppingCategoryId, upserted.single().targetCategoryId)

        val allRules = repository.getCorrectionRules()
        assertEquals(1, allRules.size)
        assertEquals(legacyId, allRules.single().id)
        assertEquals("starbucks", allRules.single().pattern)
        assertEquals(shoppingCategoryId, allRules.single().targetCategoryId)
    }

    companion object {
        private const val TEST_EPOCH_DAY: Long = 20_082L
    }
}
