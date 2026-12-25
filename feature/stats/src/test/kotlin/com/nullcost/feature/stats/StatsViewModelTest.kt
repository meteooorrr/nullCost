package com.nullcost.feature.stats

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class StatsViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val fixedToday = LocalDate.of(2026, 5, 15)

    private lateinit var database: NullCostDatabase
    private lateinit var repository: StatsRepository
    private lateinit var viewModel: StatsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = StatsRepository(database = database)
        viewModel = StatsViewModel(
            repository = repository,
            todayProvider = { fixedToday },
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun awaitState(
        predicate: (StatsUiState) -> Boolean,
    ): StatsUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    @Test
    fun granularitySwitchingPreservesHistoricalAnchorAcrossMonthYearAndWeek() = runBlocking {
        seedMultiYearTransactions()

        val initial = awaitState { !it.isLoading && it.activeDateBounds.hasData }
        assertEquals(StatsGranularity.MONTH, initial.granularity)
        assertEquals("2026年5月", initial.selectedPeriod.label)
        assertTrue(initial.isCurrentPeriod)
        assertEquals(Money.ofCents(12_000L), initial.summary.totalExpense)
        assertEquals(listOf(2026, 2025, 2024, 2023, 2022, 2021), initial.selectableYears)

        // Jump to historical 2023-05
        viewModel.selectYearMonth(2023, 5)
        val may2023 = awaitState { it.selectedPeriod.label == "2023年5月" }
        assertFalse(may2023.isCurrentPeriod)
        assertEquals(Money.ofCents(35_000L), may2023.summary.totalExpense)
        assertEquals(LocalDate.of(2023, 5, 15), may2023.selectedPeriod.anchorDate)

        // Switch to YEAR -> inspects 2023 (preserving 2023-05-15 anchor)
        viewModel.selectGranularity(StatsGranularity.YEAR)
        val year2023 = awaitState {
            it.granularity == StatsGranularity.YEAR && it.selectedPeriod.label == "2023年"
        }
        assertEquals(Money.ofCents(55_000L), year2023.summary.totalExpense)
        assertEquals(12, year2023.buckets.size)
        assertEquals(LocalDate.of(2023, 5, 15), year2023.selectedPeriod.anchorDate)

        // Switch to WEEK -> inspects ISO week containing 2023-05-15 (2023-05-15..2023-05-21)
        viewModel.selectGranularity(StatsGranularity.WEEK)
        val week2023 = awaitState {
            it.granularity == StatsGranularity.WEEK &&
                it.selectedPeriod.startDate == LocalDate.of(2023, 5, 15)
        }
        assertEquals(LocalDate.of(2023, 5, 21), week2023.selectedPeriod.endDate)
        assertEquals(Money.ofCents(35_000L), week2023.summary.totalExpense)
        assertEquals(7, week2023.buckets.size)

        // Jump back to current week (2026-05-11..2026-05-17)
        viewModel.jumpToCurrentPeriod()
        val currentWeek = awaitState { it.isCurrentPeriod && it.granularity == StatsGranularity.WEEK }
        assertEquals(LocalDate.of(2026, 5, 11), currentWeek.selectedPeriod.startDate)
        assertEquals(LocalDate.of(2026, 5, 17), currentWeek.selectedPeriod.endDate)
        assertEquals(Money.ofCents(12_000L), currentWeek.summary.totalExpense)
    }

    @Test
    fun steppingAndArbitraryHistoricalWeekAndYearSelectionUpdateSummaryReactively() = runBlocking {
        seedMultiYearTransactions()
        awaitState { !it.isLoading }

        // Select leap year 2024-02
        viewModel.selectYearMonth(2024, 2)
        val feb2024 = awaitState { it.selectedPeriod.label == "2024年2月" }
        assertEquals(29, feb2024.buckets.size)
        assertEquals(Money.ofCents(29_000L), feb2024.summary.totalExpense)

        // Step previous month -> 2024-01 (empty)
        viewModel.previousPeriod()
        val jan2024 = awaitState { it.selectedPeriod.label == "2024年1月" }
        assertFalse(jan2024.hasDataInPeriod)
        assertEquals(Money.ZERO, jan2024.summary.totalExpense)

        // Step next month -> back to 2024-02
        viewModel.nextPeriod()
        val backToFeb = awaitState { it.selectedPeriod.label == "2024年2月" }
        assertEquals(Money.ofCents(29_000L), backToFeb.summary.totalExpense)

        // Jump to cross-year ISO week 2024-12-30..2025-01-05
        viewModel.selectWeekContaining(LocalDate.of(2024, 12, 31))
        val crossYearWeek = awaitState {
            it.granularity == StatsGranularity.WEEK &&
                it.selectedPeriod.startDate == LocalDate.of(2024, 12, 30)
        }
        assertEquals(Money.ofCents(9_500L), crossYearWeek.summary.totalExpense)

        // Jump to arbitrary historical year 2021
        viewModel.selectYear(2021)
        val year2021 = awaitState { it.selectedPeriod.label == "2021年" }
        assertEquals(Money.ofCents(10_000L), year2021.summary.totalExpense)
        assertEquals(Money.ofCents(600_000L), year2021.summary.totalIncome)

        // Insert a new transaction into 2021 and verify reactive update without re-querying manually
        val insertedId = database.transactionDao().insert(
            txEntity(
                type = TransactionType.EXPENSE,
                amountCents = 5_000L,
                epochDay = LocalDate.of(2021, 8, 8).toEpochDay(),
            ),
        )
        val updated2021 = awaitState {
            it.selectedPeriod.label == "2021年" && it.summary.totalExpense == Money.ofCents(15_000L)
        }
        assertEquals(Money.ofCents(585_000L), updated2021.summary.netBalance)

        // Soft-delete reverts summary reactively
        database.transactionDao().softDelete(
            id = insertedId,
            deletedAtEpochMillis = 1_750_000_000_000L,
            updatedAtEpochMillis = 1_750_000_000_000L,
        )
        val restored2021 = awaitState {
            it.selectedPeriod.label == "2021年" && it.summary.totalExpense == Money.ofCents(10_000L)
        }
        assertEquals(Money.ofCents(590_000L), restored2021.summary.netBalance)
    }

    @Test
    fun syncsComparisonsAndClearsStaleSelectedBucketOnPeriodAndGranularitySwitch() = runBlocking {
        val txDao = database.transactionDao()
        txDao.insertAll(
            listOf(
                // 2025-05 (YoY baseline for 2026-05): expense ¥100, income ¥500
                txEntity(TransactionType.EXPENSE, 10_000L, LocalDate.of(2025, 5, 10).toEpochDay()),
                txEntity(TransactionType.INCOME, 50_000L, LocalDate.of(2025, 5, 10).toEpochDay()),
                // 2026-04 (MoM baseline for 2026-05): expense ¥200, income ¥400
                txEntity(TransactionType.EXPENSE, 20_000L, LocalDate.of(2026, 4, 15).toEpochDay()),
                txEntity(TransactionType.INCOME, 40_000L, LocalDate.of(2026, 4, 15).toEpochDay()),
                // 2026-05 (current): expense ¥150, income ¥600
                txEntity(TransactionType.EXPENSE, 15_000L, LocalDate.of(2026, 5, 14).toEpochDay()),
                txEntity(TransactionType.INCOME, 60_000L, LocalDate.of(2026, 5, 15).toEpochDay()),
            ),
        )

        val may2026 = awaitState {
            !it.isLoading &&
                it.summary.totalExpense == Money.ofCents(15_000L) &&
                it.comparison.sequential?.expense?.formattedChangeBadge == "-25.0%"
        }
        // MoM: 150 vs 200 -> -25.0% (-¥50.00); YoY: 150 vs 100 -> +50.0% (+¥50.00)
        assertEquals("环比上月", may2026.comparison.sequential?.title)
        assertEquals("-25.0%", may2026.comparison.sequential?.expense?.formattedChangeBadge)
        assertEquals("+50.0%", may2026.comparison.sequential?.income?.formattedChangeBadge)
        assertEquals("同比去年同月", may2026.comparison.yearOverYear?.title)
        assertEquals("+50.0%", may2026.comparison.yearOverYear?.expense?.formattedChangeBadge)
        assertEquals("+20.0%", may2026.comparison.yearOverYear?.income?.formattedChangeBadge)
        assertEquals(31, may2026.trendChart.points.size)

        // Select a node (day 14 -> index 13) & switch chart type / series mode
        viewModel.selectChartType(StatsTrendChartType.BAR)
        viewModel.selectSeriesMode(StatsTrendSeriesMode.EXPENSE)
        viewModel.selectBucketAt(13)
        val selectedState = awaitState {
            it.chartType == StatsTrendChartType.BAR &&
                it.seriesMode == StatsTrendSeriesMode.EXPENSE &&
                it.selectedBucket?.key == "2026-05-14"
        }
        assertEquals(Money.ofCents(15_000L), selectedState.selectedBucket?.summary?.totalExpense)

        // Step next node -> 2026-05-15
        viewModel.stepSelectedBucket(1)
        val steppedState = awaitState { it.selectedBucket?.key == "2026-05-15" }
        assertEquals(Money.ofCents(60_000L), steppedState.selectedBucket?.summary?.totalIncome)

        // Switch granularity to YEAR -> stale bucket MUST be cleared and sequential comparison deduplicated
        viewModel.selectGranularity(StatsGranularity.YEAR)
        val year2026 = awaitState { it.granularity == StatsGranularity.YEAR }
        assertNull(year2026.selectedBucketKey)
        assertNull(year2026.selectedBucket)
        assertNull(year2026.comparison.sequential)
        assertEquals("同比去年", year2026.comparison.yearOverYear?.title)
        assertEquals(12, year2026.trendChart.points.size)

        // Select a monthly bucket then step previous year -> stale selection cleared
        viewModel.selectBucketAt(4)
        awaitState { it.selectedBucket?.key == "2026-05" }
        viewModel.previousPeriod()
        val year2025 = awaitState { it.selectedPeriod.label == "2025年" }
        assertNull(year2025.selectedBucketKey)
        assertNull(year2025.selectedBucket)

        // Jump to 1970 earliest boundary -> comparison returns null gracefully
        viewModel.selectYear(1970)
        val year1970 = awaitState { it.selectedPeriod.label == "1970年" }
        assertNull(year1970.comparison.sequential)
        assertNull(year1970.comparison.yearOverYear)
        assertNotNull(year1970.comparison.yearOverYearUnavailableReason)
    }

    @Test
    fun baselinePeriodMutationsRefreshComparisonsReactivelyWithoutCurrentPeriodChanges() = runBlocking {
        val txDao = database.transactionDao()
        // Populate only current month (2026-05): expense ¥150
        txDao.insert(txEntity(TransactionType.EXPENSE, 15_000L, LocalDate.of(2026, 5, 10).toEpochDay()))

        val initial = awaitState {
            !it.isLoading && it.summary.totalExpense == Money.ofCents(15_000L)
        }
        assertEquals("新增", initial.comparison.sequential?.expense?.formattedChangeBadge)
        assertEquals("新增", initial.comparison.yearOverYear?.expense?.formattedChangeBadge)

        // Mutate previous month (2026-04) only -> MoM must refresh reactively to +50.0% (+¥50.00)
        txDao.insert(txEntity(TransactionType.EXPENSE, 10_000L, LocalDate.of(2026, 4, 12).toEpochDay()))
        val afterMomBaseline = awaitState {
            it.comparison.sequential?.expense?.formattedChangeBadge == "+50.0%"
        }
        assertEquals("+¥50.00", afterMomBaseline.comparison.sequential?.expense?.formattedDeltaText)
        assertEquals("新增", afterMomBaseline.comparison.yearOverYear?.expense?.formattedChangeBadge)

        // Mutate prior-year same month (2025-05) only -> YoY must refresh reactively to -50.0% (-¥150.00)
        txDao.insert(txEntity(TransactionType.EXPENSE, 30_000L, LocalDate.of(2025, 5, 8).toEpochDay()))
        val afterYoyBaseline = awaitState {
            it.comparison.yearOverYear?.expense?.formattedChangeBadge == "-50.0%"
        }
        assertEquals("-¥150.00", afterYoyBaseline.comparison.yearOverYear?.expense?.formattedDeltaText)
    }

    @Test
    fun categoryDirectionDrillDownAndMonthlyDailyDistributionReactAndClearOnNavigation() = runBlocking {
        val foodCatId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        val salaryCatId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF4DB6ACL),
        )
        val day10 = LocalDate.of(2026, 5, 10).toEpochDay()
        val day15 = LocalDate.of(2026, 5, 15).toEpochDay()
        database.transactionDao().insertAll(
            listOf(
                txEntity(TransactionType.EXPENSE, 8_000L, day10, categoryId = foodCatId),
                txEntity(TransactionType.REFUND, 2_000L, day15, categoryId = foodCatId),
                txEntity(TransactionType.INCOME, 50_000L, day15, categoryId = salaryCatId),
            ),
        )

        val initial = awaitState {
            !it.isLoading && it.categoryBreakdown.items.isNotEmpty() && it.monthlyDailyDistribution != null
        }
        assertEquals(StatsCategoryDirection.EXPENSE, initial.categoryDirection)
        assertEquals(Money.ofCents(6_000L), initial.categoryBreakdown.netTotal)
        assertEquals(31, initial.monthlyDailyDistribution?.cells?.size)

        // Open category drill-down -> reacts to live DB insertion and dismisses cleanly on direction switch
        viewModel.onCategoryAction(StatsCategoryAction.OpenDetail(initial.categoryBreakdown.items.first()))
        val withDetail = awaitState { it.categoryDetail?.transactionCount == 2 }
        assertEquals(Money.ofCents(6_000L), withDetail.categoryDetail?.netAmount)

        database.transactionDao().insert(txEntity(TransactionType.EXPENSE, 4_000L, day15, categoryId = foodCatId))
        val updatedDetail = awaitState { it.categoryDetail?.transactionCount == 3 }
        assertEquals(Money.ofCents(10_000L), updatedDetail.categoryDetail?.netAmount)

        viewModel.onCategoryAction(StatsCategoryAction.SelectDirection(StatsCategoryDirection.INCOME))
        val incomeState = awaitState {
            it.categoryDirection == StatsCategoryDirection.INCOME && it.categoryDetail == null
        }
        assertEquals("工资", incomeState.categoryBreakdown.items.single().categoryName)

        // Monthly daily distribution: toggle BAR + NET_BALANCE, select day 10 (index 9), step +5 -> day 15
        viewModel.onDailyDistributionAction(
            StatsDailyDistributionAction.SelectViewMode(StatsDailyDistributionViewMode.BAR),
        )
        viewModel.onDailyDistributionAction(
            StatsDailyDistributionAction.SelectMetric(StatsDailyDistributionMetric.NET_BALANCE),
        )
        viewModel.onDailyDistributionAction(StatsDailyDistributionAction.SelectDayIndex(9))
        val day10State = awaitState {
            it.dailyDistributionViewMode == StatsDailyDistributionViewMode.BAR &&
                it.dailyDistributionMetric == StatsDailyDistributionMetric.NET_BALANCE &&
                it.selectedDistributionCell?.dayOfMonth == 10
        }
        assertEquals(Money.ofCents(-8_000L), day10State.selectedDistributionCell?.metricAmount)

        viewModel.onDailyDistributionAction(StatsDailyDistributionAction.StepDay(5))
        val day15State = awaitState { it.selectedDistributionCell?.dayOfMonth == 15 }
        assertEquals(Money.ofCents(48_000L), day15State.selectedDistributionCell?.metricAmount)

        // Switching granularity to YEAR hides monthlyDailyDistribution and clears selected day
        viewModel.selectGranularity(StatsGranularity.YEAR)
        val yearState = awaitState { it.granularity == StatsGranularity.YEAR }
        assertNull(yearState.monthlyDailyDistribution)
        assertNull(yearState.selectedDistributionDayKey)
    }

    private suspend fun seedMultiYearTransactions() {
        val txDao = database.transactionDao()
        txDao.insertAll(
            listOf(
                txEntity(TransactionType.EXPENSE, 10_000L, LocalDate.of(2021, 4, 10).toEpochDay()),
                txEntity(TransactionType.INCOME, 600_000L, LocalDate.of(2021, 6, 1).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 35_000L, LocalDate.of(2023, 5, 16).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 20_000L, LocalDate.of(2023, 10, 1).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 29_000L, LocalDate.of(2024, 2, 29).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 4_500L, LocalDate.of(2024, 12, 31).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 5_000L, LocalDate.of(2025, 1, 2).toEpochDay()),
                txEntity(TransactionType.EXPENSE, 12_000L, LocalDate.of(2026, 5, 15).toEpochDay()),
            ),
        )
    }

    private fun txEntity(
        type: TransactionType,
        amountCents: Long,
        epochDay: Long,
        categoryId: Long? = null,
    ): TransactionEntity = TransactionEntity(
        type = type,
        amountCents = amountCents,
        occurredAtEpochMillis = epochDay * 86_400_000L + 36_000_000L,
        localDateEpochDay = epochDay,
        categoryId = categoryId,
    )
}
