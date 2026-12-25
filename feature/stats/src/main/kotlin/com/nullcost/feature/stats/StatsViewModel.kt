package com.nullcost.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * Pure-Kotlin DI ViewModel driving multi-period (WEEK / MONTH / YEAR) statistics, arbitrary
 * historical browsing, period-over-period / year-over-year comparisons, interactive income/expense
 * trend charts, category share pie/ranking + drill-down details, and monthly daily heatmap/bar
 * distribution.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val repository: StatsRepository,
    private val todayProvider: () -> LocalDate = LocalDate::now,
    initialGranularity: StatsGranularity = StatsGranularity.MONTH,
    private val exportCoordinator: StatsReportExportCoordinator = StatsReportExportCoordinator(),
    private val generatedAtProvider: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    private val exportController = StatsReportExportController(
        scope = viewModelScope,
        coordinator = exportCoordinator,
        generatedAtProvider = generatedAtProvider,
    )
    val exportState: StateFlow<StatsReportExportUiState> = exportController.state
    val hasSafExporter: Boolean
        get() = exportCoordinator.hasSafExporter
    private val initialToday: LocalDate = todayProvider()
    private val initialPeriod: StatsPeriod = StatsPeriodEngine.periodFor(
        granularity = initialGranularity,
        date = initialToday,
    )
    private val selectedPeriodFlow = MutableStateFlow(initialPeriod)
    private val chartTypeFlow = MutableStateFlow(StatsTrendChartType.LINE)
    private val seriesModeFlow = MutableStateFlow(StatsTrendSeriesMode.BOTH)
    private val selectedBucketKeyFlow = MutableStateFlow<String?>(null)
    private val categoryDirectionFlow = MutableStateFlow(StatsCategoryDirection.EXPENSE)
    private val categoryDetailSelectionFlow = MutableStateFlow<StatsCategoryDetailSelection?>(null)
    private val dailyDistributionViewModeFlow = MutableStateFlow(StatsDailyDistributionViewMode.HEATMAP)
    private val dailyDistributionMetricFlow = MutableStateFlow(StatsDailyDistributionMetric.EXPENSE)
    private val selectedDistributionDayKeyFlow = MutableStateFlow<String?>(null)

    private data class TrendChartControls(
        val chartType: StatsTrendChartType,
        val seriesMode: StatsTrendSeriesMode,
        val selectedBucketKey: String?,
    )

    private data class DailyDistributionControls(
        val viewMode: StatsDailyDistributionViewMode,
        val metric: StatsDailyDistributionMetric,
        val selectedDayKey: String?,
    )

    private data class SynchronizedPeriodState(
        val bundle: StatsObservedPeriodBundle,
        val categoryBreakdown: StatsCategoryBreakdown,
    )

    private val synchronizedPeriodFlow = selectedPeriodFlow.flatMapLatest { period ->
        combine(
            repository.observePeriodBundle(period),
            categoryDirectionFlow.flatMapLatest { direction ->
                repository.observeCategoryBreakdown(period = period, direction = direction)
            },
        ) { bundle, categoryBreakdown ->
            SynchronizedPeriodState(
                bundle = bundle,
                categoryBreakdown = categoryBreakdown,
            )
        }
    }

    private val categoryDetailFlow = combine(
        selectedPeriodFlow,
        categoryDetailSelectionFlow,
    ) { period, selection -> period to selection }.flatMapLatest { (period, selection) ->
        if (selection == null) {
            flowOf(null)
        } else {
            repository.observeCategoryDetail(period = period, selection = selection)
        }
    }

    private val trendChartControlsFlow = combine(
        chartTypeFlow,
        seriesModeFlow,
        selectedBucketKeyFlow,
    ) { chartType, seriesMode, selectedBucketKey ->
        TrendChartControls(
            chartType = chartType,
            seriesMode = seriesMode,
            selectedBucketKey = selectedBucketKey,
        )
    }

    private val dailyDistributionControlsFlow = combine(
        dailyDistributionViewModeFlow,
        dailyDistributionMetricFlow,
        selectedDistributionDayKeyFlow,
    ) { viewMode, metric, selectedDayKey ->
        DailyDistributionControls(
            viewMode = viewMode,
            metric = metric,
            selectedDayKey = selectedDayKey,
        )
    }

    val uiState: StateFlow<StatsUiState> = combine(
        synchronizedPeriodFlow,
        categoryDetailFlow,
        trendChartControlsFlow,
        dailyDistributionControlsFlow,
    ) { synchronized, categoryDetail, chartControls, distControls ->
        val observed = synchronized.bundle
        val categoryBreakdown = synchronized.categoryBreakdown
        val today = todayProvider()
        val snapshot = observed.snapshot
        val bounds = observed.activeDateBounds
        val period = snapshot.period
        val resolvedBucketKey = chartControls.selectedBucketKey?.takeIf { key ->
            snapshot.buckets.any { it.key == key }
        }
        val monthlyDistribution = if (period.granularity == StatsGranularity.MONTH) {
            StatsMonthlyDailyDistributionCalculator.build(
                period = period,
                buckets = snapshot.buckets,
                metric = distControls.metric,
                today = today,
            )
        } else {
            null
        }
        val resolvedDistDayKey = distControls.selectedDayKey?.takeIf { key ->
            monthlyDistribution?.cells?.any { it.bucketKey == key } == true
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
            chartType = chartControls.chartType,
            seriesMode = chartControls.seriesMode,
            trendChart = StatsTrendChartCalculator.buildChartData(
                period = period,
                buckets = snapshot.buckets,
                seriesMode = chartControls.seriesMode,
            ),
            selectedBucketKey = resolvedBucketKey,
            categoryDirection = categoryBreakdown.direction,
            categoryBreakdown = categoryBreakdown,
            categoryDetail = categoryDetail,
            dailyDistributionViewMode = distControls.viewMode,
            dailyDistributionMetric = distControls.metric,
            monthlyDailyDistribution = monthlyDistribution,
            selectedDistributionDayKey = resolvedDistDayKey,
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

    fun onCategoryAction(action: StatsCategoryAction) {
        when (action) {
            is StatsCategoryAction.SelectDirection -> {
                if (categoryDirectionFlow.value != action.direction) {
                    categoryDetailSelectionFlow.value = null
                    categoryDirectionFlow.value = action.direction
                }
            }

            is StatsCategoryAction.OpenDetail -> {
                categoryDetailSelectionFlow.value = action.item.toDetailSelection(
                    direction = categoryDirectionFlow.value,
                )
            }

            StatsCategoryAction.DismissDetail -> {
                categoryDetailSelectionFlow.value = null
            }
        }
    }

    fun onDailyDistributionAction(action: StatsDailyDistributionAction) {
        when (action) {
            is StatsDailyDistributionAction.SelectViewMode -> {
                dailyDistributionViewModeFlow.value = action.viewMode
            }

            is StatsDailyDistributionAction.SelectMetric -> {
                dailyDistributionMetricFlow.value = action.metric
            }

            is StatsDailyDistributionAction.SelectDayIndex -> {
                val cell = uiState.value.monthlyDailyDistribution?.cells?.getOrNull(action.index)
                if (cell != null) {
                    selectedDistributionDayKeyFlow.value = cell.bucketKey
                }
            }

            is StatsDailyDistributionAction.StepDay -> {
                val cells = uiState.value.monthlyDailyDistribution?.cells.orEmpty()
                if (cells.isNotEmpty()) {
                    val currentIdx = uiState.value.selectedDistributionDayIndex ?: 0
                    val nextIdx = (currentIdx + action.delta).coerceIn(0, cells.lastIndex)
                    selectedDistributionDayKeyFlow.value = cells[nextIdx].bucketKey
                }
            }

            StatsDailyDistributionAction.ClearDaySelection -> {
                selectedDistributionDayKeyFlow.value = null
            }
        }
    }

    fun onExportAction(action: StatsExportAction) {
        exportController.handle(action = action, uiState = uiState.value)
    }

    private fun updateSelectedPeriod(transform: (StatsPeriod) -> StatsPeriod) {
        val current = selectedPeriodFlow.value
        val updated = transform(current)
        if (updated != current) {
            selectedBucketKeyFlow.value = null
            selectedDistributionDayKeyFlow.value = null
            categoryDetailSelectionFlow.value = null
            selectedPeriodFlow.value = updated
        }
    }

    companion object {
        fun factory(
            repository: StatsRepository,
            todayProvider: () -> LocalDate = LocalDate::now,
            initialGranularity: StatsGranularity = StatsGranularity.MONTH,
            exportCoordinator: StatsReportExportCoordinator = StatsReportExportCoordinator(),
            generatedAtProvider: () -> LocalDateTime = LocalDateTime::now,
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
                    exportCoordinator = exportCoordinator,
                    generatedAtProvider = generatedAtProvider,
                ) as T
            }
        }
    }
}
