package com.nullcost.feature.stats

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.TransactionEntity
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
    ): TransactionEntity = TransactionEntity(
        type = type,
        amountCents = amountCents,
        occurredAtEpochMillis = epochDay * 86_400_000L + 36_000_000L,
        localDateEpochDay = epochDay,
    )
}
