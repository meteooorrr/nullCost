package com.nullcost.feature.stats

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.dao.CategorySummaryRow
import com.nullcost.core.database.dao.DailySummaryRow
import com.nullcost.core.database.dao.DateRangeRow
import com.nullcost.core.database.dao.PeriodSummaryRow
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Room-backed reactive statistics repository exposing exact integer-cent period summaries,
 * sub-period daily/monthly buckets, active historical date bounds, and category projections.
 *
 * Strictly delegates aggregation filtering to [com.nullcost.core.database.dao.TransactionSummaryDao],
 * excluding soft-deleted records, `excludeFromStats` entries, transfers, debt repayments, and
 * balance adjustments while offsetting refunds against expenses.
 */
class StatsRepository(
    private val database: NullCostDatabase,
) {
    private val summaryDao = database.transactionSummaryDao()
    private val transactionDao = database.transactionDao()
    private val categoryDao = database.categoryDao()
    private val accountDao = database.accountDao()

    fun observePeriodSummary(period: StatsPeriod): Flow<PeriodSummary> =
        summaryDao.observePeriodSummary(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        ).map(PeriodSummaryRow::toPeriodSummary)

    suspend fun getPeriodSummary(period: StatsPeriod): PeriodSummary =
        summaryDao.getPeriodSummary(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        ).toPeriodSummary()

    fun observeDailySummaries(period: StatsPeriod): Flow<List<DailySummary>> =
        summaryDao.observeDailySummaries(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        ).map { rows -> rows.map(DailySummaryRow::toDailySummary) }

    suspend fun getDailySummaries(period: StatsPeriod): List<DailySummary> =
        summaryDao.getDailySummaries(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        ).map(DailySummaryRow::toDailySummary)

    fun observePeriodSnapshot(period: StatsPeriod): Flow<StatsPeriodSnapshot> =
        observeDailySummaries(period).map { dailySummaries ->
            StatsPeriodSnapshot(
                period = period,
                summary = summarizeDailySummaries(dailySummaries),
                buckets = StatsBucketBuilder.buildBuckets(
                    period = period,
                    dailySummaries = dailySummaries,
                ),
                dailySummaries = dailySummaries,
            )
        }

    /**
     * Atomically reads the period snapshot, comparison baselines (sequential & YoY), and
     * ledger-wide active date bounds inside a single SQLite transaction whenever the
     * `transactions` table changes, preventing torn reads across concurrent projections.
     */
    fun observePeriodBundle(period: StatsPeriod): Flow<StatsObservedPeriodBundle> =
        summaryDao.observeDailySummaries(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        ).map {
            database.withTransaction {
                StatsObservedPeriodBundle(
                    snapshot = getPeriodSnapshot(period),
                    comparisonSnapshot = getPeriodComparison(period),
                    activeDateBounds = getActiveDateBounds(),
                )
            }
        }.distinctUntilChanged()

    suspend fun getPeriodSnapshot(period: StatsPeriod): StatsPeriodSnapshot {
        val summary = getPeriodSummary(period)
        val dailySummaries = getDailySummaries(period)
        return StatsPeriodSnapshot(
            period = period,
            summary = summary,
            buckets = StatsBucketBuilder.buildBuckets(
                period = period,
                dailySummaries = dailySummaries,
            ),
            dailySummaries = dailySummaries,
        )
    }

    /**
     * Observes comparison baseline summaries for [period]:
     * - Sequential previous period (for WEEK/MONTH; omitted for YEAR to avoid duplicating YoY)
     * - Year-over-year period (for WEEK/MONTH/YEAR; `null` at the 1970 earliest history boundary)
     */
    fun observePeriodComparison(period: StatsPeriod): Flow<StatsPeriodComparisonSnapshot> {
        val previousPeriod = if (period.granularity != StatsGranularity.YEAR && period.canStepPrevious) {
            period.previousPeriod()
        } else {
            null
        }
        val yoyPeriod = period.yearOverYearPeriod()

        val previousSummaryFlow: Flow<PeriodSummary?> = previousPeriod
            ?.let(::observePeriodSummary)
            ?: flowOf(null)
        val yoySummaryFlow: Flow<PeriodSummary?> = yoyPeriod
            ?.let(::observePeriodSummary)
            ?: flowOf(null)

        return combine(previousSummaryFlow, yoySummaryFlow) { previousSummary, yoySummary ->
            StatsPeriodComparisonSnapshot(
                previousPeriod = previousPeriod,
                previousSummary = previousSummary,
                yearOverYearPeriod = yoyPeriod,
                yearOverYearSummary = yoySummary,
            )
        }.distinctUntilChanged()
    }

    suspend fun getPeriodComparison(period: StatsPeriod): StatsPeriodComparisonSnapshot {
        val previousPeriod = if (period.granularity != StatsGranularity.YEAR && period.canStepPrevious) {
            period.previousPeriod()
        } else {
            null
        }
        val yoyPeriod = period.yearOverYearPeriod()
        return StatsPeriodComparisonSnapshot(
            previousPeriod = previousPeriod,
            previousSummary = previousPeriod?.let { getPeriodSummary(it) },
            yearOverYearPeriod = yoyPeriod,
            yearOverYearSummary = yoyPeriod?.let { getPeriodSummary(it) },
        )
    }

    /**
     * Observes the earliest and latest active transaction dates across the full ledger.
     * Piggybacks on Room's `transactions` table invalidation tracker without requiring extra DAO queries.
     */
    fun observeActiveDateBounds(): Flow<StatsActiveDateBounds> =
        summaryDao.observePeriodSummary(
            startEpochDay = StatsPeriodEngine.MIN_DATE.toEpochDay(),
            endEpochDay = StatsPeriodEngine.MAX_DATE.toEpochDay(),
        ).map { getActiveDateBounds() }
            .distinctUntilChanged()

    suspend fun getActiveDateBounds(): StatsActiveDateBounds =
        summaryDao.getActiveDateBounds().toActiveDateBounds()

    fun observeCategoryExpenseSummaries(period: StatsPeriod): Flow<List<CategorySummaryRow>> =
        summaryDao.observeCategoryExpenseSummaries(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        )

    fun observeCategoryIncomeSummaries(period: StatsPeriod): Flow<List<CategorySummaryRow>> =
        summaryDao.observeCategoryIncomeSummaries(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        )

    fun observeAllCategories(): Flow<List<Category>> = combine(
        categoryDao.observeAllByType(CategoryType.EXPENSE),
        categoryDao.observeAllByType(CategoryType.INCOME),
    ) { expenseCategories, incomeCategories ->
        (expenseCategories + incomeCategories).map { it.toDomain() }
    }.distinctUntilChanged()

    fun observeCategoryBreakdown(
        period: StatsPeriod,
        direction: StatsCategoryDirection,
    ): Flow<StatsCategoryBreakdown> {
        val summaryFlow = when (direction) {
            StatsCategoryDirection.EXPENSE -> observeCategoryExpenseSummaries(period)
            StatsCategoryDirection.INCOME -> observeCategoryIncomeSummaries(period)
        }
        return combine(summaryFlow, observeAllCategories()) { rows, categories ->
            StatsCategoryBreakdownCalculator.buildBreakdown(
                direction = direction,
                rows = rows,
                categoriesById = categories.associateBy { it.id },
            )
        }.distinctUntilChanged()
    }

    fun observeCategoryDetail(
        period: StatsPeriod,
        selection: StatsCategoryDetailSelection,
    ): Flow<StatsCategoryDetailState> = combine(
        transactionDao.observeByDateRange(
            startEpochDay = period.startEpochDay,
            endEpochDay = period.endEpochDay,
        ),
        accountDao.observeAll(),
    ) { transactionEntities, accountEntities ->
        val accountsById = accountEntities.associate { it.id to it.toDomain() }
        val transactions = transactionEntities.map { it.toDomain() }
        val items = StatsCategoryBreakdownCalculator.buildCategoryTransactions(
            direction = selection.direction,
            categoryId = selection.categoryId,
            categoryName = selection.categoryName,
            transactions = transactions,
            accountsById = accountsById,
        )
        StatsCategoryDetailState(
            selection = selection,
            period = period,
            netAmount = StatsCategoryBreakdownCalculator.computeNetCategoryAmount(
                direction = selection.direction,
                items = items,
            ),
            transactionCount = items.size,
            transactions = items,
        )
    }.distinctUntilChanged()

    suspend fun getAllCategories(): List<Category> =
        categoryDao.getAll().map { it.toDomain() }
}

private fun PeriodSummaryRow.toPeriodSummary(): PeriodSummary {
    val income = Money.ofCents(totalIncomeCents)
    val expense = Money.ofCents(totalExpenseCents)
    return PeriodSummary(
        totalIncome = income,
        totalExpense = expense,
        netBalance = income - expense,
        transactionCount = transactionCount,
    )
}

private fun DailySummaryRow.toDailySummary(): DailySummary {
    val income = Money.ofCents(totalIncomeCents)
    val expense = Money.ofCents(totalExpenseCents)
    return DailySummary(
        localDateEpochDay = localDateEpochDay,
        totalIncome = income,
        totalExpense = expense,
        netBalance = income - expense,
        transactionCount = transactionCount,
    )
}

private fun DateRangeRow.toActiveDateBounds(): StatsActiveDateBounds =
    StatsActiveDateBounds(
        minDate = minEpochDay?.let(LocalDate::ofEpochDay),
        maxDate = maxEpochDay?.let(LocalDate::ofEpochDay),
    )

private fun summarizeDailySummaries(dailySummaries: List<DailySummary>): PeriodSummary {
    if (dailySummaries.isEmpty()) return StatsUiState.ZERO_PERIOD_SUMMARY
    var totalIncomeCents = 0L
    var totalExpenseCents = 0L
    var totalCount = 0
    for (day in dailySummaries) {
        totalIncomeCents = Math.addExact(totalIncomeCents, day.totalIncome.cents)
        totalExpenseCents = Math.addExact(totalExpenseCents, day.totalExpense.cents)
        totalCount = Math.addExact(totalCount, day.transactionCount)
    }
    val income = Money.ofCents(totalIncomeCents)
    val expense = Money.ofCents(totalExpenseCents)
    return PeriodSummary(
        totalIncome = income,
        totalExpense = expense,
        netBalance = income - expense,
        transactionCount = totalCount,
    )
}
