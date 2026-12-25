package com.nullcost.feature.stats

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StatsRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: StatsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = StatsRepository(database = database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun enforcesUnifiedNetExpenseAccountingAcrossAllTransactionTypesAndMatchesLedgerCalculator() = runBlocking {
        val may2026 = StatsPeriodEngine.monthOf(2026, 5)
        seedUnifiedAccountingTransactions()

        val snapshot = repository.observePeriodSnapshot(may2026).first()
        // Expected net expense: 12550 + 8000 - 2550 - 8000 = 10000 cents (¥100.00)
        // Expected income: 500000 cents (¥5,000.00)
        // Expected net balance: 490000 cents (+¥4,900.00)
        // Expected count: 5 countable entries (2 EXPENSE + 2 REFUND + 1 INCOME)
        assertEquals(Money.ofCents(10_000L), snapshot.summary.totalExpense)
        assertEquals(Money.ofCents(500_000L), snapshot.summary.totalIncome)
        assertEquals(Money.ofCents(490_000L), snapshot.summary.netBalance)
        assertEquals(5, snapshot.summary.transactionCount)

        // Cross-check exact equality against pure-JVM LedgerCalculator
        val allEntities = database.transactionDao().getAllForBackup().map { it.toDomain() }
        val calculatorSummary = LedgerCalculator.summarizePeriod(allEntities)
        assertEquals(calculatorSummary, snapshot.summary)

        // Sum of bucket amounts equals period summary exactly
        assertEquals(31, snapshot.buckets.size)
        val bucketExpenseSum = snapshot.buckets.fold(Money.ZERO) { acc, b -> acc + b.summary.totalExpense }
        val bucketIncomeSum = snapshot.buckets.fold(Money.ZERO) { acc, b -> acc + b.summary.totalIncome }
        assertEquals(snapshot.summary.totalExpense, bucketExpenseSum)
        assertEquals(snapshot.summary.totalIncome, bucketIncomeSum)
    }

    private suspend fun seedUnifiedAccountingTransactions() {
        val day1 = LocalDate.of(2026, 5, 1).toEpochDay()
        val day3 = LocalDate.of(2026, 5, 3).toEpochDay()
        val day5 = LocalDate.of(2026, 5, 5).toEpochDay()
        val txDao = database.transactionDao()

        val expense1Id = txDao.insert(txEntity(TransactionType.EXPENSE, 12_550L, day1, note = "聚餐"))
        val expense2Id = txDao.insert(txEntity(TransactionType.EXPENSE, 8_000L, day1, note = "网购外套"))
        txDao.insertAll(
            listOf(
                // Partial & full cross-day refunds
                txEntity(TransactionType.REFUND, 2_550L, day3, refundOfId = expense1Id),
                txEntity(TransactionType.REFUND, 8_000L, day5, refundOfId = expense2Id),
                // Countable income
                txEntity(TransactionType.INCOME, 500_000L, day5),
                // Excluded internal transfers, repayments, balance adjustments, excludeFromStats, and soft-deleted
                txEntity(TransactionType.TRANSFER, 200_000L, day1, accountId = 1L, targetAccountId = 2L),
                txEntity(TransactionType.DEBT_REPAYMENT, 150_000L, day3, accountId = 1L, targetAccountId = 3L),
                txEntity(TransactionType.BALANCE_ADJUSTMENT, -45_000L, day3, accountId = 1L),
                txEntity(TransactionType.EXPENSE, 99_900L, day5, excludeFromStats = true, note = "公司报销差旅"),
                txEntity(
                    TransactionType.EXPENSE,
                    77_700L,
                    day5,
                    deletedAtEpochMillis = 1_750_000_000_000L,
                    note = "回收站软删除",
                ),
            ),
        )
    }

    @Test
    fun queriesMultiYearHistoricalDataLeapDayAndCrossYearWeeksAccurately() = runBlocking {
        val txDao = database.transactionDao()
        // 2021..2026 historical dataset including leap day 2024-02-29 & cross-year week 2024-12-30..2025-01-05
        txDao.insert(txEntity(TransactionType.EXPENSE, 4_500L, LocalDate.of(2021, 3, 14).toEpochDay()))
        txDao.insert(txEntity(TransactionType.INCOME, 800_000L, LocalDate.of(2021, 11, 20).toEpochDay()))
        txDao.insert(txEntity(TransactionType.EXPENSE, 12_000L, LocalDate.of(2024, 2, 29).toEpochDay()))
        txDao.insert(txEntity(TransactionType.EXPENSE, 6_000L, LocalDate.of(2024, 12, 31).toEpochDay()))
        txDao.insert(txEntity(TransactionType.EXPENSE, 4_000L, LocalDate.of(2025, 1, 2).toEpochDay()))
        txDao.insert(txEntity(TransactionType.INCOME, 15_000L, LocalDate.of(2026, 6, 1).toEpochDay()))

        val bounds = repository.observeActiveDateBounds().first()
        assertTrue(bounds.hasData)
        assertEquals(LocalDate.of(2021, 3, 14), bounds.minDate)
        assertEquals(LocalDate.of(2026, 6, 1), bounds.maxDate)

        val year2021 = repository.getPeriodSnapshot(StatsPeriodEngine.yearOf(2021))
        assertEquals(Money.ofCents(4_500L), year2021.summary.totalExpense)
        assertEquals(Money.ofCents(800_000L), year2021.summary.totalIncome)
        assertEquals(Money.ofCents(795_500L), year2021.summary.netBalance)
        assertEquals(12, year2021.buckets.size)
        assertEquals(Money.ofCents(4_500L), year2021.buckets[2].summary.totalExpense) // March
        assertEquals(Money.ofCents(800_000L), year2021.buckets[10].summary.totalIncome) // Nov

        val feb2024 = repository.getPeriodSnapshot(StatsPeriodEngine.monthOf(2024, 2))
        assertEquals(29, feb2024.buckets.size)
        assertEquals(Money.ofCents(12_000L), feb2024.summary.totalExpense)
        assertEquals(Money.ofCents(12_000L), feb2024.buckets[28].summary.totalExpense)

        val crossYearWeek = repository.getPeriodSnapshot(StatsPeriodEngine.weekOf(LocalDate.of(2025, 1, 1)))
        assertEquals(LocalDate.of(2024, 12, 30), crossYearWeek.period.startDate)
        assertEquals(LocalDate.of(2025, 1, 5), crossYearWeek.period.endDate)
        assertEquals(Money.ofCents(10_000L), crossYearWeek.summary.totalExpense)
        assertEquals(2, crossYearWeek.summary.transactionCount)
        assertEquals(7, crossYearWeek.buckets.size)
        assertEquals(Money.ofCents(6_000L), crossYearWeek.buckets[1].summary.totalExpense) // 2024-12-31 Tue
        assertEquals(Money.ofCents(4_000L), crossYearWeek.buckets[3].summary.totalExpense) // 2025-01-02 Thu
    }

    @Test
    fun emptyDatabaseReportsNullDateBoundsAndZeroSummary() = runBlocking {
        val bounds = repository.getActiveDateBounds()
        assertFalse(bounds.hasData)
        assertNull(bounds.minDate)
        assertNull(bounds.maxDate)

        val summary = repository.getPeriodSummary(StatsPeriodEngine.monthOf(2026, 5))
        assertEquals(StatsUiState.ZERO_PERIOD_SUMMARY, summary)
    }

    @Test
    fun observesPeriodComparisonWithYearDeduplicationAnd1970Boundary() = runBlocking {
        val txDao = database.transactionDao()
        txDao.insertAll(
            listOf(
                txEntity(TransactionType.EXPENSE, 12_000L, LocalDate.of(2025, 5, 10).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 18_000L, LocalDate.of(2026, 4, 20).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 15_000L, LocalDate.of(2026, 5, 15).toEpochDay()),
            ),
        )

        val monthComp = repository.observePeriodComparison(StatsPeriodEngine.monthOf(2026, 5)).first()
        assertEquals("2026年4月", monthComp.previousPeriod?.label)
        assertEquals(Money.ofCents(18_000L), monthComp.previousSummary?.totalExpense)
        assertEquals("2025年5月", monthComp.yearOverYearPeriod?.label)
        assertEquals(Money.ofCents(12_000L), monthComp.yearOverYearSummary?.totalExpense)

        val yearComp = repository.observePeriodComparison(StatsPeriodEngine.yearOf(2026)).first()
        assertNull(yearComp.previousPeriod)
        assertNull(yearComp.previousSummary)
        assertEquals("2025年", yearComp.yearOverYearPeriod?.label)
        assertEquals(Money.ofCents(12_000L), yearComp.yearOverYearSummary?.totalExpense)

        val boundaryComp = repository.observePeriodComparison(StatsPeriodEngine.monthOf(1970, 1)).first()
        assertNull(boundaryComp.previousPeriod)
        assertNull(boundaryComp.previousSummary)
        assertNull(boundaryComp.yearOverYearPeriod)
        assertNull(boundaryComp.yearOverYearSummary)
    }

    private data class SeededCategoryFixture(
        val foodCatId: Long,
        val archivedCatId: Long,
        val foodExpId: Long,
        val foodRefundId: Long,
    )

    private suspend fun seedCategoryBreakdownFixture(): SeededCategoryFixture {
        val foodCatId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        val archivedCatId = database.categoryDao().insert(
            CategoryEntity(
                name = "旧房租",
                type = CategoryType.EXPENSE,
                iconKey = "housing",
                colorArgb = 0xFF64B5F6L,
                archived = true,
            ),
        )
        val salaryCatId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF4DB6ACL),
        )
        val archivedAccountId = database.accountDao().insert(
            AccountEntity(name = "停用银行卡", type = AccountType.BANK_CARD, archived = true),
        )
        val day10 = LocalDate.of(2026, 5, 10).toEpochDay()
        val day12 = LocalDate.of(2026, 5, 12).toEpochDay()
        val txDao = database.transactionDao()
        val foodExpId = txDao.insert(
            txEntity(
                type = TransactionType.EXPENSE,
                amountCents = 12_000L,
                epochDay = day10,
                categoryId = foodCatId,
                accountId = archivedAccountId,
                note = "聚餐",
            ),
        )
        val foodRefundId = txDao.insert(
            txEntity(
                type = TransactionType.REFUND,
                amountCents = 2_000L,
                epochDay = day12,
                categoryId = foodCatId,
                accountId = archivedAccountId,
                refundOfId = foodExpId,
                note = "聚餐退差价",
            ),
        )
        txDao.insertAll(
            listOf(
                txEntity(TransactionType.EXPENSE, 6_000L, day10, categoryId = archivedCatId, note = "老房租"),
                txEntity(TransactionType.EXPENSE, 4_000L, day12, categoryId = null, note = "无分类消费"),
                txEntity(TransactionType.EXPENSE, 99_000L, day12, categoryId = foodCatId, excludeFromStats = true),
                txEntity(
                    TransactionType.EXPENSE,
                    88_000L,
                    day12,
                    categoryId = foodCatId,
                    deletedAtEpochMillis = 1_750_000_000_000L,
                ),
                txEntity(
                    TransactionType.TRANSFER,
                    50_000L,
                    day12,
                    categoryId = foodCatId,
                    accountId = archivedAccountId,
                    targetAccountId = archivedAccountId + 1L,
                ),
                txEntity(TransactionType.INCOME, 500_000L, day12, categoryId = salaryCatId, note = "五月工资"),
            ),
        )
        return SeededCategoryFixture(
            foodCatId = foodCatId,
            archivedCatId = archivedCatId,
            foodExpId = foodExpId,
            foodRefundId = foodRefundId,
        )
    }

    @Test
    fun observesCategoryBreakdownAndDrillDownWithRefundArchivedAndUncategorized() = runBlocking {
        val may2026 = StatsPeriodEngine.monthOf(2026, 5)
        val fixture = seedCategoryBreakdownFixture()

        val expenseBreakdown = repository.observeCategoryBreakdown(may2026, StatsCategoryDirection.EXPENSE).first()
        // Net expenses: 餐饮 10000 (50.0%), 旧房租 6000 (30.0%), 未分类 4000 (20.0%) -> Total 20000
        assertEquals(Money.ofCents(20_000L), expenseBreakdown.netTotal)
        assertEquals(3, expenseBreakdown.items.size)
        assertEquals(
            listOf(fixture.foodCatId, fixture.archivedCatId, null),
            expenseBreakdown.items.map { it.categoryId },
        )
        assertEquals(listOf("50.0%", "30.0%", "20.0%"), expenseBreakdown.items.map { it.formattedShare })
        assertTrue(expenseBreakdown.items[1].isArchived)
        assertEquals("旧房租", expenseBreakdown.items[1].categoryName)
        assertTrue(expenseBreakdown.items[2].isUncategorized)
        assertEquals("未分类", expenseBreakdown.items[2].categoryName)

        // Drill-down for 餐饮: reverse-chronological [refund, expense], exact net ¥100.00, archived account resolved
        val foodDetail = repository.observeCategoryDetail(
            period = may2026,
            selection = expenseBreakdown.items[0].toDetailSelection(StatsCategoryDirection.EXPENSE),
        ).first()
        assertEquals(Money.ofCents(10_000L), foodDetail.netAmount)
        assertEquals(2, foodDetail.transactionCount)
        assertEquals(listOf(fixture.foodRefundId, fixture.foodExpId), foodDetail.transactions.map { it.transaction.id })
        assertTrue(foodDetail.transactions[0].isRefundOffset)
        assertEquals("停用银行卡", foodDetail.transactions[0].accountName)

        // Drill-down for 未分类
        val uncatDetail = repository.observeCategoryDetail(
            period = may2026,
            selection = expenseBreakdown.items[2].toDetailSelection(StatsCategoryDirection.EXPENSE),
        ).first()
        assertEquals(Money.ofCents(4_000L), uncatDetail.netAmount)
        assertEquals(1, uncatDetail.transactionCount)
        assertEquals("无分类消费", uncatDetail.transactions.single().displayTitle)

        // Income breakdown isolates INCOME only
        val incomeBreakdown = repository.observeCategoryBreakdown(may2026, StatsCategoryDirection.INCOME).first()
        assertEquals(1, incomeBreakdown.items.size)
        assertEquals("工资", incomeBreakdown.items.single().categoryName)
        assertEquals("100.0%", incomeBreakdown.items.single().formattedShare)
        assertEquals(Money.ofCents(500_000L), incomeBreakdown.netTotal)
    }

    private fun txEntity(
        type: TransactionType,
        amountCents: Long,
        epochDay: Long,
        categoryId: Long? = null,
        accountId: Long? = null,
        targetAccountId: Long? = null,
        excludeFromStats: Boolean = false,
        refundOfId: Long? = null,
        note: String = "",
        deletedAtEpochMillis: Long? = null,
    ): TransactionEntity = TransactionEntity(
        type = type,
        amountCents = amountCents,
        occurredAtEpochMillis = epochDay * 86_400_000L + 43_200_000L,
        localDateEpochDay = epochDay,
        categoryId = categoryId,
        accountId = accountId,
        targetAccountId = targetAccountId,
        excludeFromStats = excludeFromStats,
        refundOfId = refundOfId,
        note = note,
        deletedAtEpochMillis = deletedAtEpochMillis,
    )
}
