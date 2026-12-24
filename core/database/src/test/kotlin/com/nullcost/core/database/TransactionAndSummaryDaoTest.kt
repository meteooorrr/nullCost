package com.nullcost.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.database.mapper.toEntity
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TransactionAndSummaryDaoTest {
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
    fun crudAndTagAttachmentRoundTrip() = runTest {
        val txDao = database.transactionDao()
        val tagDao = database.tagDao()

        val tagA = tagDao.insert(TagEntity(name = "出差", sortOrder = 1))
        val tagB = tagDao.insert(TagEntity(name = "可报销", sortOrder = 2))

        val original = Transaction(
            type = TransactionType.EXPENSE,
            amount = Money.ofCents(3_550L),
            occurredAtEpochMillis = 1_750_000_000_000L,
            localDateEpochDay = 20_250L,
            categoryId = 10L,
            accountId = 20L,
            note = "午饭套餐",
            merchant = "盒马鲜生",
            tagIds = listOf(tagA, tagB),
            excludeFromStats = false,
            receiptRelativePath = "receipts/2026/05/r1.jpg",
        )

        val insertedId = txDao.insert(original.toEntity())
        tagDao.replaceTransactionTags(insertedId, original.tagIds)

        val loadedEntity = txDao.getById(insertedId)
        assertNotNull(loadedEntity)
        val loadedDomain = loadedEntity!!.toDomain(tagDao.getTagIdsForTransaction(insertedId))
        assertEquals(original.copy(id = insertedId), loadedDomain)

        val updated = loadedDomain.copy(
            amount = Money.ofCents(4_200L),
            note = "午饭加奶茶",
            updatedAtEpochMillis = 1_750_000_100_000L,
        )
        assertEquals(1, txDao.update(updated.toEntity()))
        tagDao.replaceTransactionTags(insertedId, listOf(tagB))

        val reloaded = txDao.getById(insertedId)!!.toDomain(tagDao.getTagIdsForTransaction(insertedId))
        assertEquals(Money.ofCents(4_200L), reloaded.amount)
        assertEquals("午饭加奶茶", reloaded.note)
        assertEquals(listOf(tagB), reloaded.tagIds)
    }

    @Test
    fun softDeleteRestoreAndRecycleBinPurgeGuard() = runTest {
        val txDao = database.transactionDao()
        val tagDao = database.tagDao()

        val tagId = tagDao.insert(TagEntity(name = "餐饮"))
        val txId = txDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 2_800L,
                occurredAtEpochMillis = 1_750_000_000_000L,
                localDateEpochDay = 20_250L,
                accountId = 5L,
            ),
        )
        tagDao.replaceTransactionTags(txId, listOf(tagId))

        // Active transactions cannot be physically purged directly.
        assertEquals(0, txDao.purgeDeletedById(txId))
        assertNotNull(txDao.getById(txId))

        // Soft delete hides from active queries, moves to recycle bin, keeps in backup.
        val firstDeleted = txDao.softDelete(
            id = txId,
            deletedAtEpochMillis = 1_750_000_500_000L,
            updatedAtEpochMillis = 1_750_000_500_000L,
        )
        assertEquals(1, firstDeleted)
        assertEquals(0, txDao.getByDateRange(20_240L, 20_260L).size)
        assertEquals(0, txDao.getByAccountId(5L).size)
        assertEquals(1, txDao.observeDeleted().first().size)
        assertEquals(1, txDao.getAllForBackup().size)

        // Restore brings it back to active feed and empties recycle bin.
        assertEquals(1, txDao.restore(txId, updatedAtEpochMillis = 1_750_000_600_000L))
        assertEquals(1, txDao.observeByDateRange(20_240L, 20_260L).first().size)
        assertEquals(0, txDao.observeDeleted().first().size)

        // Soft delete again, then explicitly purge from recycle bin (cascades transaction_tags).
        val secondDeleted = txDao.softDelete(
            id = txId,
            deletedAtEpochMillis = 1_750_000_700_000L,
            updatedAtEpochMillis = 1_750_000_700_000L,
        )
        assertEquals(1, secondDeleted)
        assertEquals(1, txDao.purgeDeletedById(txId))
        assertNull(txDao.getById(txId))
        assertEquals(emptyList<Long>(), tagDao.getTagIdsForTransaction(txId))
    }

    @Test
    fun softDeleteByImportBatchOnlyAffectsTargetBatch() = runTest {
        val txDao = database.transactionDao()
        txDao.insertAll(
            listOf(
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 1_000L,
                    occurredAtEpochMillis = 100L,
                    localDateEpochDay = 20_200L,
                    importBatchId = 7L,
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 2_000L,
                    occurredAtEpochMillis = 200L,
                    localDateEpochDay = 20_200L,
                    importBatchId = 7L,
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 3_000L,
                    occurredAtEpochMillis = 300L,
                    localDateEpochDay = 20_200L,
                    importBatchId = 8L,
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountCents = 4_000L,
                    occurredAtEpochMillis = 400L,
                    localDateEpochDay = 20_200L,
                    importBatchId = null,
                ),
            ),
        )

        val reverted = txDao.softDeleteByImportBatch(
            importBatchId = 7L,
            deletedAtEpochMillis = 999L,
            updatedAtEpochMillis = 999L,
        )
        assertEquals(2, reverted)

        val active = txDao.getByDateRange(20_199L, 20_201L)
        assertEquals(2, active.size)
        assertEquals(setOf(3_000L, 4_000L), active.map { it.amountCents }.toSet())
    }

    @Test
    fun periodAndDailySummariesMatchLedgerCalculatorWithRefundsAndExclusions() = runTest {
        val txDao = database.transactionDao()
        val summaryDao = database.transactionSummaryDao()

        val day1 = 20_250L
        val day2 = 20_251L
        val day3 = 20_252L
        val day4 = 20_253L
        val originalExpenseId = seedAggregationFixture(day1, day2, day3, day4)

        val allDomain = txDao.getAllForBackup().map { it.toDomain() }
        val expectedPeriod = LedgerCalculator.summarizePeriod(allDomain)
        val expectedDaily = LedgerCalculator.summarizeByDay(allDomain)

        val actualPeriod = summaryDao.getPeriodSummary(day1, day4).toDomain()
        val observedPeriod = summaryDao.observePeriodSummary(day1, day4).first().toDomain()
        assertEquals(expectedPeriod, actualPeriod)
        assertEquals(expectedPeriod, observedPeriod)
        assertEquals(Money.ofCents(987_654_371_123L), actualPeriod.totalIncome)
        assertEquals(Money.ofCents(123_456_799_012L), actualPeriod.totalExpense)
        assertEquals(Money.ofCents(864_197_572_111L), actualPeriod.netBalance)
        assertEquals(5, actualPeriod.transactionCount)

        val actualDaily = summaryDao.getDailySummaries(day1, day4).map { it.toDomain() }
        val observedDaily = summaryDao.observeDailySummaries(day1, day4).first().map { it.toDomain() }
        assertEquals(expectedDaily, actualDaily)
        assertEquals(expectedDaily, observedDaily)
        assertEquals(listOf(day4, day2, day1), actualDaily.map { it.localDateEpochDay })

        val expenseCategories = summaryDao.observeCategoryExpenseSummaries(day1, day4).first()
        assertEquals(2, expenseCategories.size)
        assertEquals(3L, expenseCategories[0].categoryId)
        assertEquals(123_456_789_012L, expenseCategories[0].totalAmountCents)
        assertEquals(1L, expenseCategories[1].categoryId)
        assertEquals(10_000L, expenseCategories[1].totalAmountCents)
        assertEquals(2, expenseCategories[1].transactionCount)

        val incomeCategories = summaryDao.observeCategoryIncomeSummaries(day1, day4).first()
        assertEquals(1, incomeCategories.size)
        assertEquals(2L, incomeCategories[0].categoryId)
        assertEquals(987_654_371_123L, incomeCategories[0].totalAmountCents)

        val refunds = txDao.getRefundsForTransaction(originalExpenseId)
        assertEquals(1, refunds.size)
        assertEquals(2_345L, refunds.single().amountCents)

        val bounds = summaryDao.getActiveDateBounds()
        assertEquals(day1, bounds.minEpochDay)
        assertEquals(day4, bounds.maxEpochDay)
    }

    private suspend fun seedAggregationFixture(
        day1: Long,
        day2: Long,
        day3: Long,
        day4: Long,
    ): Long {
        val txDao = database.transactionDao()
        val originalExpenseId = txDao.insert(
            tx(type = TransactionType.EXPENSE, amountCents = 12_345L, day = day1, categoryId = 1L, accountId = 10L),
        )
        txDao.insertAll(
            listOf(
                tx(
                    type = TransactionType.REFUND,
                    amountCents = 2_345L,
                    day = day1,
                    categoryId = 1L,
                    accountId = 10L,
                    refundOfId = originalExpenseId,
                ),
                tx(type = TransactionType.INCOME, amountCents = 50_000L, day = day1, categoryId = 2L, accountId = 10L),
                tx(
                    type = TransactionType.EXPENSE,
                    amountCents = 99_999L,
                    day = day1,
                    categoryId = 1L,
                    excludeFromStats = true,
                ),
                tx(
                    type = TransactionType.EXPENSE,
                    amountCents = 88_888L,
                    day = day1,
                    categoryId = 1L,
                    deletedAt = 6_000L,
                ),
                tx(
                    type = TransactionType.TRANSFER,
                    amountCents = 30_000L,
                    day = day2,
                    accountId = 10L,
                    targetAccountId = 11L,
                ),
                tx(
                    type = TransactionType.DEBT_REPAYMENT,
                    amountCents = 20_000L,
                    day = day2,
                    accountId = 10L,
                    targetAccountId = 12L,
                ),
                tx(type = TransactionType.BALANCE_ADJUSTMENT, amountCents = -1_500L, day = day2, accountId = 10L),
                tx(
                    type = TransactionType.EXPENSE,
                    amountCents = 5_000L,
                    day = day3,
                    categoryId = 3L,
                    deletedAt = 11_000L,
                ),
                tx(type = TransactionType.INCOME, amountCents = 987_654_321_123L, day = day4, categoryId = 2L),
                tx(type = TransactionType.EXPENSE, amountCents = 123_456_789_012L, day = day4, categoryId = 3L),
            ),
        )
        return originalExpenseId
    }

    private fun tx(
        type: TransactionType,
        amountCents: Long,
        day: Long,
        categoryId: Long? = null,
        accountId: Long? = null,
        targetAccountId: Long? = null,
        excludeFromStats: Boolean = false,
        refundOfId: Long? = null,
        deletedAt: Long? = null,
    ): TransactionEntity = TransactionEntity(
        type = type,
        amountCents = amountCents,
        occurredAtEpochMillis = day * 86_400_000L,
        localDateEpochDay = day,
        categoryId = categoryId,
        accountId = accountId,
        targetAccountId = targetAccountId,
        excludeFromStats = excludeFromStats,
        refundOfId = refundOfId,
        deletedAtEpochMillis = deletedAt,
    )

    @Test
    fun emptyRangeSummariesReturnExactZeroesAndNullBounds() = runTest {
        val summaryDao = database.transactionSummaryDao()

        val period = summaryDao.getPeriodSummary(1L, 100L).toDomain()
        assertEquals(Money.ZERO, period.totalIncome)
        assertEquals(Money.ZERO, period.totalExpense)
        assertEquals(Money.ZERO, period.netBalance)
        assertEquals(0, period.transactionCount)

        val daily = summaryDao.getDailySummaries(1L, 100L)
        assertEquals(0, daily.size)

        val bounds = summaryDao.getActiveDateBounds()
        assertNull(bounds.minEpochDay)
        assertNull(bounds.maxEpochDay)
    }
}
