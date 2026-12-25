package com.nullcost.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/**
 * Pure-Kotlin DI ViewModel driving multi-period (WEEK / MONTH / YEAR) statistics, arbitrary
 * historical browsing, period-over-period / year-over-year comparisons, and interactive
 * income/expense trend charts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val repository: StatsRepository,
    private val todayProvider: () -> LocalDate = LocalDate::now,
    initialGranularity: StatsGranularity = StatsGranularity.MONTH,
) : ViewModel() {
    private val initialToday: LocalDate = todayProvider()
    private val initialPeriod: StatsPeriod = StatsPeriodEngine.periodFor(
        granularity = initialGranularity,
        date = initialToday,
    )
    private val selectedPeriodFlow = MutableStateFlow(initialPeriod)
    private val chartTypeFlow = MutableStateFlow(StatsTrendChartType.LINE)
    private val seriesModeFlow = MutableStateFlow(StatsTrendSeriesMode.BOTH)
    private val selectedBucketKeyFlow = MutableStateFlow<String?>(null)

    private data class ObservedPeriodData(
        val snapshot: StatsPeriodSnapshot,
        val comparisonSnapshot: StatsPeriodComparisonSnapshot,
        val activeDateBounds: StatsActiveDateBounds,
    )

    private val periodDataFlow = selectedPeriodFlow.flatMapLatest { period ->
        combine(
            repository.observePeriodSnapshot(period),
            repository.observePeriodComparison(period),
        ) { snapshot, comparisonSnapshot ->
            ObservedPeriodData(
                snapshot = snapshot,
                comparisonSnapshot = comparisonSnapshot,
                activeDateBounds = repository.getActiveDateBounds(),
            )
        }
    }

    val uiState: StateFlow<StatsUiState> = combine(
        periodDataFlow,
        chartTypeFlow,
        seriesModeFlow,
        selectedBucketKeyFlow,
    ) { observed, chartType, seriesMode, selectedBucketKey ->
        val today = todayProvider()
        val snapshot = observed.snapshot
        val bounds = observed.activeDateBounds
        val period = snapshot.period
        val resolvedBucketKey = selectedBucketKey?.takeIf { key ->
            snapshot.buckets.any { it.key == key }
        }
        StatsUiState(
            isLoading = false,
            granularity = period.granularity,
            selectedPeriod = period,
            today = today,
            summary = snapshot.summary,
            buckets = snapshot.buckets,
            comparison = StatsComparisonCalculator.calculate(
                currentPeriod = period,
                currentSummary = snapshot.summary,
                comparisonSnapshot = observed.comparisonSnapshot,
            ),
            chartType = chartType,
            seriesMode = seriesMode,
            trendChart = StatsTrendChartCalculator.buildChartData(
                period = period,
                buckets = snapshot.buckets,
                seriesMode = seriesMode,
            ),
            selectedBucketKey = resolvedBucketKey,
            activeDateBounds = bounds,
            selectableYears = StatsPeriodEngine.selectableYears(
                bounds = bounds,
                today = today,
                selectedYear = period.anchorDate.year,
            ),
            canStepPrevious = period.canStepPrevious,
            canStepNext = period.canStepNext,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = StatsUiState(
            isLoading = true,
            granularity = initialGranularity,
            selectedPeriod = initialPeriod,
            today = initialToday,
            selectableYears = listOf(initialToday.year),
            canStepPrevious = initialPeriod.canStepPrevious,
            canStepNext = initialPeriod.canStepNext,
        ),
    )

    fun selectGranularity(granularity: StatsGranularity) {
        updateSelectedPeriod { current ->
            StatsPeriodEngine.switchGranularity(current = current, target = granularity)
        }
    }

    fun previousPeriod() {
        updateSelectedPeriod(StatsPeriodEngine::previousPeriod)
    }

    fun nextPeriod() {
        updateSelectedPeriod(StatsPeriodEngine::nextPeriod)
    }

    fun selectYear(year: Int) {
        updateSelectedPeriod { current ->
            StatsPeriodEngine.yearOf(
                year = year,
                preferredMonth = current.anchorDate.monthValue,
                preferredDayOfMonth = current.anchorDate.dayOfMonth,
            )
        }
    }

    fun selectYearMonth(year: Int, month: Int) {
        updateSelectedPeriod { current ->
            StatsPeriodEngine.monthOf(
                year = year,
                month = month,
                preferredDayOfMonth = current.anchorDate.dayOfMonth,
            )
        }
    }

    fun selectWeekContaining(date: LocalDate) {
        updateSelectedPeriod { StatsPeriodEngine.weekOf(date) }
    }

    fun selectIsoWeek(isoWeekYear: Int, weekNumber: Int) {
        updateSelectedPeriod {
            StatsPeriodEngine.isoWeekOf(
                isoWeekYear = isoWeekYear,
                weekNumber = weekNumber,
            )
        }
    }

    fun selectPeriod(period: StatsPeriod) {
        updateSelectedPeriod { period }
    }

    fun jumpToCurrentPeriod() {
        val today = todayProvider()
        updateSelectedPeriod { current ->
            StatsPeriodEngine.periodFor(granularity = current.granularity, date = today)
        }
    }

    fun selectChartType(chartType: StatsTrendChartType) {
        chartTypeFlow.value = chartType
    }

    fun selectSeriesMode(seriesMode: StatsTrendSeriesMode) {
        seriesModeFlow.value = seriesMode
    }

    fun selectBucket(bucketKey: String?) {
        if (bucketKey == null) {
            selectedBucketKeyFlow.value = null
            return
        }
        val existsInCurrent = uiState.value.buckets.any { it.key == bucketKey }
        if (existsInCurrent) {
            selectedBucketKeyFlow.value = bucketKey
        }
    }

    fun selectBucketAt(index: Int) {
        val target = uiState.value.buckets.getOrNull(index) ?: return
        selectedBucketKeyFlow.value = target.key
    }

    fun stepSelectedBucket(delta: Int) {
        val buckets = uiState.value.buckets
        if (buckets.isEmpty()) return
        val currentIdx = uiState.value.selectedBucketIndex ?: 0
        val nextIdx = (currentIdx + delta).coerceIn(0, buckets.lastIndex)
        selectedBucketKeyFlow.value = buckets[nextIdx].key
    }

    fun clearSelectedBucket() {
        selectedBucketKeyFlow.value = null
    }

    private fun updateSelectedPeriod(transform: (StatsPeriod) -> StatsPeriod) {
        val current = selectedPeriodFlow.value
        val updated = transform(current)
        if (updated != current) {
            selectedBucketKeyFlow.value = null
            selectedPeriodFlow.value = updated
        }
    }

    companion object {
        fun factory(
            repository: StatsRepository,
            todayProvider: () -> LocalDate = LocalDate::now,
            initialGranularity: StatsGranularity = StatsGranularity.MONTH,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(StatsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return StatsViewModel(
                    repository = repository,
                    todayProvider = todayProvider,
                    initialGranularity = initialGranularity,
                ) as T
            }
        }
    }
}
