package com.nullcost.feature.stats

import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields

/**
 * Supported time granularities for multi-period statistics.
 */
enum class StatsGranularity(
    val displayLabel: String,
    val backToCurrentLabel: String,
    val breakdownTitle: String,
    val bucketUnitLabel: String,
) {
    WEEK(
        displayLabel = "周",
        backToCurrentLabel = "回到本周",
        breakdownTitle = "每日明细",
        bucketUnitLabel = "天",
    ),
    MONTH(
        displayLabel = "月",
        backToCurrentLabel = "回到本月",
        breakdownTitle = "每日明细",
        bucketUnitLabel = "天",
    ),
    YEAR(
        displayLabel = "年",
        backToCurrentLabel = "回到本年",
        breakdownTitle = "每月明细",
        bucketUnitLabel = "个月",
    ),
}

/**
 * Canonical inclusive calendar period `[startDate, endDate]` paired with an [anchorDate]
 * that keeps historical navigation cohesive when switching between WEEK, MONTH, and YEAR.
 */
data class StatsPeriod(
    val granularity: StatsGranularity,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val anchorDate: LocalDate,
) {
    init {
        require(!endDate.isBefore(startDate)) {
            "StatsPeriod endDate ($endDate) must not precede startDate ($startDate)"
        }
        require(!anchorDate.isBefore(startDate) && !anchorDate.isAfter(endDate)) {
            "StatsPeriod anchorDate ($anchorDate) must lie within [$startDate, $endDate]"
        }
    }

    val startEpochDay: Long
        get() = startDate.toEpochDay()

    val endEpochDay: Long
        get() = endDate.toEpochDay()

    val dayCount: Int
        get() = (ChronoUnit.DAYS.between(startDate, endDate) + 1L).toInt()

    val isoWeekYear: Int
        get() = if (granularity == StatsGranularity.WEEK) {
            startDate.get(WeekFields.ISO.weekBasedYear())
        } else {
            startDate.year
        }

    val isoWeekNumber: Int
        get() = startDate.get(WeekFields.ISO.weekOfWeekBasedYear())

    val isCrossYear: Boolean
        get() = startDate.year != endDate.year

    /** Primary compact label rendered in the period switcher bar. */
    val label: String
        get() = when (granularity) {
            StatsGranularity.YEAR -> "${startDate.year}年"
            StatsGranularity.MONTH -> "${startDate.year}年${startDate.monthValue}月"
            StatsGranularity.WEEK -> formatWeekLabel(startDate = startDate, endDate = endDate)
        }

    /** Secondary detail line describing exact calendar coverage. */
    val subtitle: String
        get() = when (granularity) {
            StatsGranularity.YEAR -> {
                "${startDate.year}年1月1日 - 12月31日 · 共${dayCount}天"
            }

            StatsGranularity.MONTH -> {
                "${startDate.monthValue}月1日 - ${endDate.monthValue}月${endDate.dayOfMonth}日 · 共${dayCount}天"
            }

            StatsGranularity.WEEK -> {
                val crossYearSuffix = if (isCrossYear) " · 跨年周" else ""
                "${isoWeekYear}年第${isoWeekNumber}周 · 共${dayCount}天$crossYearSuffix"
            }
        }

    /** Canonical filename stem reserved for chart report export (F-016). */
    val exportSlug: String
        get() = when (granularity) {
            StatsGranularity.YEAR -> "stats_${startDate.year}"
            StatsGranularity.MONTH -> "stats_${startDate.year}_${startDate.monthValue.padTwo()}"
            StatsGranularity.WEEK -> "stats_${isoWeekYear}_W${isoWeekNumber.padTwo()}"
        }

    val canStepPrevious: Boolean
        get() = previousPeriod().startDate != startDate

    val canStepNext: Boolean
        get() = nextPeriod().startDate != startDate

    fun previousPeriod(): StatsPeriod = StatsPeriodEngine.previousPeriod(this)

    fun nextPeriod(): StatsPeriod = StatsPeriodEngine.nextPeriod(this)

    fun yearOverYearPeriod(): StatsPeriod? = StatsPeriodEngine.yearOverYearPeriod(this)

    fun isCurrentPeriod(today: LocalDate): Boolean {
        val current = StatsPeriodEngine.periodFor(granularity = granularity, date = today)
        return startDate == current.startDate && endDate == current.endDate
    }
}

/**
 * Single sub-period aggregation bucket used by breakdown rows and downstream trend charts:
 * - 7 daily buckets for [StatsGranularity.WEEK]
 * - 28..31 daily buckets for [StatsGranularity.MONTH]
 * - 12 monthly buckets for [StatsGranularity.YEAR]
 */
data class StatsPeriodBucket(
    val key: String,
    val label: String,
    val shortLabel: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val summary: PeriodSummary,
) {
    val startEpochDay: Long
        get() = startDate.toEpochDay()

    val endEpochDay: Long
        get() = endDate.toEpochDay()

    val hasActivity: Boolean
        get() = summary.transactionCount > 0
}

/**
 * Earliest and latest active transaction dates discovered in the local ledger.
 */
data class StatsActiveDateBounds(
    val minDate: LocalDate? = null,
    val maxDate: LocalDate? = null,
) {
    val hasData: Boolean
        get() = minDate != null && maxDate != null

    val minYear: Int?
        get() = minDate?.year

    val maxYear: Int?
        get() = maxDate?.year

    fun formatRangeHint(): String? {
        val min = minDate ?: return null
        val max = maxDate ?: return null
        return if (min.year == max.year) {
            "已有记录：${min.year}年${min.monthValue}月 - ${max.monthValue}月"
        } else {
            "已有记录：${min.year}年 - ${max.year}年"
        }
    }
}

/**
 * Reactive repository snapshot for a selected [StatsPeriod].
 */
data class StatsPeriodSnapshot(
    val period: StatsPeriod,
    val summary: PeriodSummary,
    val buckets: List<StatsPeriodBucket>,
    val dailySummaries: List<DailySummary>,
)

/**
 * Atomic single-transaction bundle of period snapshot, comparison baselines, and date bounds.
 */
data class StatsObservedPeriodBundle(
    val snapshot: StatsPeriodSnapshot,
    val comparisonSnapshot: StatsPeriodComparisonSnapshot,
    val activeDateBounds: StatsActiveDateBounds,
)

/**
 * User actions targeting the category pie chart, ranking list, and drill-down detail dialog.
 */
sealed interface StatsCategoryAction {
    data class SelectDirection(val direction: StatsCategoryDirection) : StatsCategoryAction
    data class OpenDetail(val item: StatsCategoryRankItem) : StatsCategoryAction
    data object DismissDetail : StatsCategoryAction
}

/**
 * User actions targeting the monthly daily heatmap / bar distribution card.
 */
sealed interface StatsDailyDistributionAction {
    data class SelectViewMode(val viewMode: StatsDailyDistributionViewMode) : StatsDailyDistributionAction
    data class SelectMetric(val metric: StatsDailyDistributionMetric) : StatsDailyDistributionAction
    data class SelectDayIndex(val index: Int) : StatsDailyDistributionAction
    data class StepDay(val delta: Int) : StatsDailyDistributionAction
    data object ClearDaySelection : StatsDailyDistributionAction
}

/**
 * Immutable UI state rendered by [StatsScreen].
 */
data class StatsUiState(
    val isLoading: Boolean = true,
    val granularity: StatsGranularity = StatsGranularity.MONTH,
    val selectedPeriod: StatsPeriod,
    val today: LocalDate,
    val summary: PeriodSummary = ZERO_PERIOD_SUMMARY,
    val buckets: List<StatsPeriodBucket> = emptyList(),
    val comparison: StatsPeriodComparison = StatsPeriodComparison.EMPTY,
    val chartType: StatsTrendChartType = StatsTrendChartType.LINE,
    val seriesMode: StatsTrendSeriesMode = StatsTrendSeriesMode.BOTH,
    val trendChart: StatsTrendChartData = StatsTrendChartData.EMPTY,
    val selectedBucketKey: String? = null,
    val categoryDirection: StatsCategoryDirection = StatsCategoryDirection.EXPENSE,
    val categoryBreakdown: StatsCategoryBreakdown = StatsCategoryBreakdown.EMPTY_EXPENSE,
    val categoryDetail: StatsCategoryDetailState? = null,
    val dailyDistributionViewMode: StatsDailyDistributionViewMode = StatsDailyDistributionViewMode.HEATMAP,
    val dailyDistributionMetric: StatsDailyDistributionMetric = StatsDailyDistributionMetric.EXPENSE,
    val monthlyDailyDistribution: StatsMonthlyDailyDistribution? = null,
    val selectedDistributionDayKey: String? = null,
    val activeDateBounds: StatsActiveDateBounds = StatsActiveDateBounds(),
    val selectableYears: List<Int> = listOf(today.year),
    val canStepPrevious: Boolean = true,
    val canStepNext: Boolean = true,
) {
    val isCurrentPeriod: Boolean
        get() = selectedPeriod.isCurrentPeriod(today)

    val hasDataInPeriod: Boolean
        get() = summary.transactionCount > 0

    val activeBucketCount: Int
        get() = buckets.count { it.hasActivity }

    val selectedBucket: StatsPeriodBucket?
        get() = selectedBucketKey?.let { key -> buckets.firstOrNull { it.key == key } }

    val selectedBucketIndex: Int?
        get() = selectedBucketKey?.let { key ->
            buckets.indexOfFirst { it.key == key }.takeIf { it >= 0 }
        }

    val selectedDistributionCell: StatsDailyHeatmapCell?
        get() = selectedDistributionDayKey?.let { key ->
            monthlyDailyDistribution?.cells?.firstOrNull { it.bucketKey == key }
        }

    val selectedDistributionDayIndex: Int?
        get() = selectedDistributionDayKey?.let { key ->
            monthlyDailyDistribution?.cells?.indexOfFirst { it.bucketKey == key }?.takeIf { it >= 0 }
        }

    val previousPeriod: StatsPeriod?
        get() = if (canStepPrevious) selectedPeriod.previousPeriod() else null

    val yearOverYearPeriod: StatsPeriod?
        get() = selectedPeriod.yearOverYearPeriod()

    companion object {
        val ZERO_PERIOD_SUMMARY: PeriodSummary = PeriodSummary(
            totalIncome = Money.ZERO,
            totalExpense = Money.ZERO,
            netBalance = Money.ZERO,
            transactionCount = 0,
        )
    }
}

private fun formatWeekLabel(startDate: LocalDate, endDate: LocalDate): String {
    val startText = "${startDate.year}.${startDate.monthValue.padTwo()}.${startDate.dayOfMonth.padTwo()}"
    val endText = if (startDate.year == endDate.year) {
        "${endDate.monthValue.padTwo()}.${endDate.dayOfMonth.padTwo()}"
    } else {
        "${endDate.year}.${endDate.monthValue.padTwo()}.${endDate.dayOfMonth.padTwo()}"
    }
    return "$startText - $endText"
}

internal fun Int.padTwo(): String = toString().padStart(2, '0')
