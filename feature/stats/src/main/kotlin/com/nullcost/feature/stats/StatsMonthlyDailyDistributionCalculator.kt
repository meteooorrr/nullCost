package com.nullcost.feature.stats

import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * Display style toggle for the monthly daily income/expense distribution card.
 */
enum class StatsDailyDistributionViewMode(val label: String) {
    HEATMAP("热力图"),
    BAR("柱状图"),
}

/**
 * Metric visualized across each day of the selected month.
 */
enum class StatsDailyDistributionMetric(val label: String) {
    EXPENSE("支出"),
    INCOME("收入"),
    NET_BALANCE("净结余"),
}

/**
 * Deterministic 5-step intensity bucket (0 = none, 1..4 = quartile intensity) computed purely in
 * integer cents with zero floating-point money math.
 */
enum class StatsHeatmapIntensity(val level: Int) {
    NONE(0),
    LEVEL_1(1),
    LEVEL_2(2),
    LEVEL_3(3),
    LEVEL_4(4),
}

/**
 * Sign of the active daily metric used to distinguish positive vs negative color ramps
 * (e.g. surplus vs deficit days in NET_BALANCE, or net-refund days in EXPENSE).
 */
enum class StatsDailySign {
    ZERO,
    POSITIVE,
    NEGATIVE,
}

/**
 * Single calendar day inside the monthly daily distribution grid & bar view.
 */
data class StatsDailyHeatmapCell(
    val date: LocalDate,
    val dayOfMonth: Int,
    val bucketKey: String,
    val summary: PeriodSummary,
    val metricAmount: Money,
    val sign: StatsDailySign,
    val intensity: StatsHeatmapIntensity,
    /** Pure-UI dimensionless normalized Y coordinate (`0f` = bottom, `1f` = top) for bar Canvas. */
    val barNormalizedY: Float,
    val isToday: Boolean,
) {
    val hasActivity: Boolean
        get() = summary.transactionCount > 0
}

/**
 * Complete pure-Kotlin monthly daily distribution model aligned to Mon–Sun calendar weeks
 * plus daily bar geometry.
 */
data class StatsMonthlyDailyDistribution(
    val year: Int,
    val month: Int,
    val metric: StatsDailyDistributionMetric,
    val leadingEmptySlots: Int,
    val trailingEmptySlots: Int,
    val cells: List<StatsDailyHeatmapCell>,
    val weeks: List<List<StatsDailyHeatmapCell?>>,
    val maxMagnitude: Money,
    val peakCell: StatsDailyHeatmapCell?,
    val activeDayCount: Int,
    val hasAnyNonZeroMetric: Boolean,
    val barYAxisTicks: List<StatsChartYAxisTick>,
    val barXAxisLabelIndices: Set<Int>,
    val barZeroLineY: Float,
    val barAxisMinCents: Long,
    val barAxisMaxCents: Long,
)

/**
 * Pure-Kotlin exact integer-cent calculator for the monthly daily calendar heatmap and daily bar
 * distribution view. Zero `Float`/`Double` monetary fields or arithmetic.
 */
object StatsMonthlyDailyDistributionCalculator {
    private const val DAYS_PER_WEEK: Int = 7
    private const val DEFAULT_EMPTY_MAX_CENTS: Long = 10_000L
    private const val TARGET_TICK_INTERVALS: Int = 4
    private val BIG_TWO: BigInteger = BigInteger.valueOf(2L)
    private val BIG_THREE: BigInteger = BigInteger.valueOf(3L)
    private val BIG_FOUR: BigInteger = BigInteger.valueOf(4L)

    private data class RawDayEntry(
        val date: LocalDate,
        val bucketKey: String,
        val summary: PeriodSummary,
        val metricAmount: Money,
    )

    private data class RawMonthRange(
        val maxAbsBig: BigInteger,
        val minDataCents: Long,
        val maxDataCents: Long,
        val hasNonZero: Boolean,
    )

    fun build(
        period: StatsPeriod,
        buckets: List<StatsPeriodBucket>,
        metric: StatsDailyDistributionMetric,
        today: LocalDate,
    ): StatsMonthlyDailyDistribution {
        require(period.granularity == StatsGranularity.MONTH) {
            "Monthly daily distribution requires MONTH granularity, got ${period.granularity}"
        }

        val yearMonth = YearMonth.of(period.startDate.year, period.startDate.monthValue)
        val rawDays = buildRawDayEntries(yearMonth = yearMonth, buckets = buckets, metric = metric)
        val range = computeRawRange(rawDays)
        val barScale = computeBarAxisScale(
            minDataCents = range.minDataCents,
            maxDataCents = range.maxDataCents,
            hasNonZero = range.hasNonZero,
        )
        val cells = buildHeatmapCells(
            rawDays = rawDays,
            maxAbsBig = range.maxAbsBig,
            barScale = barScale,
            today = today,
        )

        val leadingEmpty = yearMonth.atDay(1).dayOfWeek.value - 1
        val totalSlotsBeforePad = leadingEmpty + cells.size
        val trailingEmpty = (DAYS_PER_WEEK - (totalSlotsBeforePad % DAYS_PER_WEEK)) % DAYS_PER_WEEK
        val weeks = buildWeeksGrid(
            cells = cells,
            leadingEmpty = leadingEmpty,
            trailingEmpty = trailingEmpty,
        )
        val peakCell = if (range.hasNonZero) {
            cells.maxWithOrNull(
                compareBy<StatsDailyHeatmapCell> { BigInteger.valueOf(it.metricAmount.cents).abs() }
                    .thenBy { it.metricAmount.cents }
                    .thenByDescending { it.dayOfMonth },
            )
        } else {
            null
        }

        return StatsMonthlyDailyDistribution(
            year = yearMonth.year,
            month = yearMonth.monthValue,
            metric = metric,
            leadingEmptySlots = leadingEmpty,
            trailingEmptySlots = trailingEmpty,
            cells = cells,
            weeks = weeks,
            maxMagnitude = Money.ofCents(range.maxAbsBig.coerceToLong()),
            peakCell = peakCell,
            activeDayCount = cells.count { it.hasActivity },
            hasAnyNonZeroMetric = range.hasNonZero,
            barYAxisTicks = barScale.ticks,
            barXAxisLabelIndices = StatsTrendChartCalculator.selectXAxisLabelIndices(
                granularity = StatsGranularity.MONTH,
                bucketCount = cells.size,
            ),
            barZeroLineY = normalizeToUnit(
                valueBig = BigInteger.ZERO,
                axisMin = barScale.minBig,
                axisSpan = barScale.spanBig,
            ),
            barAxisMinCents = barScale.minBig.coerceToLong(),
            barAxisMaxCents = barScale.maxBig.coerceToLong(),
        )
    }

    private fun buildRawDayEntries(
        yearMonth: YearMonth,
        buckets: List<StatsPeriodBucket>,
        metric: StatsDailyDistributionMetric,
    ): List<RawDayEntry> {
        val bucketByDate = buckets.associateBy { it.startDate }
        return (1..yearMonth.lengthOfMonth()).map { day ->
            val date = yearMonth.atDay(day)
            val bucket = bucketByDate[date]
            val summary = bucket?.summary ?: StatsUiState.ZERO_PERIOD_SUMMARY
            RawDayEntry(
                date = date,
                bucketKey = bucket?.key ?: formatDateKey(date),
                summary = summary,
                metricAmount = metricAmountFor(summary = summary, metric = metric),
            )
        }
    }

    private fun computeRawRange(rawDays: List<RawDayEntry>): RawMonthRange {
        var maxAbsBig = BigInteger.ZERO
        var minDataCents = 0L
        var maxDataCents = 0L
        var hasNonZero = false
        for (entry in rawDays) {
            val cents = entry.metricAmount.cents
            val absBig = BigInteger.valueOf(cents).abs()
            if (absBig > maxAbsBig) maxAbsBig = absBig
            if (cents != 0L) hasNonZero = true
            if (cents < minDataCents) minDataCents = cents
            if (cents > maxDataCents) maxDataCents = cents
        }
        return RawMonthRange(
            maxAbsBig = maxAbsBig,
            minDataCents = minDataCents,
            maxDataCents = maxDataCents,
            hasNonZero = hasNonZero,
        )
    }

    private fun buildHeatmapCells(
        rawDays: List<RawDayEntry>,
        maxAbsBig: BigInteger,
        barScale: ComputedBarScale,
        today: LocalDate,
    ): List<StatsDailyHeatmapCell> = rawDays.map { entry ->
        val sign = when {
            entry.metricAmount.isPositive -> StatsDailySign.POSITIVE
            entry.metricAmount.isNegative -> StatsDailySign.NEGATIVE
            else -> StatsDailySign.ZERO
        }
        StatsDailyHeatmapCell(
            date = entry.date,
            dayOfMonth = entry.date.dayOfMonth,
            bucketKey = entry.bucketKey,
            summary = entry.summary,
            metricAmount = entry.metricAmount,
            sign = sign,
            intensity = computeIntensity(
                valueBig = BigInteger.valueOf(entry.metricAmount.cents).abs(),
                maxAbsBig = maxAbsBig,
            ),
            barNormalizedY = normalizeToUnit(
                valueBig = BigInteger.valueOf(entry.metricAmount.cents),
                axisMin = barScale.minBig,
                axisSpan = barScale.spanBig,
            ),
            isToday = entry.date == today,
        )
    }

    private fun buildWeeksGrid(
        cells: List<StatsDailyHeatmapCell>,
        leadingEmpty: Int,
        trailingEmpty: Int,
    ): List<List<StatsDailyHeatmapCell?>> = buildList(leadingEmpty + cells.size + trailingEmpty) {
        repeat(leadingEmpty) { add(null) }
        addAll(cells)
        repeat(trailingEmpty) { add(null) }
    }.chunked(DAYS_PER_WEEK)

    /**
     * Exact integer quartile intensity classifier:
     * - `abs == 0` or `max == 0` -> [StatsHeatmapIntensity.NONE]
     * - `0 < abs <= 25% of max` -> [StatsHeatmapIntensity.LEVEL_1]
     * - `25% < abs <= 50% of max` -> [StatsHeatmapIntensity.LEVEL_2]
     * - `50% < abs <= 75% of max` -> [StatsHeatmapIntensity.LEVEL_3]
     * - `abs > 75% of max` -> [StatsHeatmapIntensity.LEVEL_4]
     */
    fun computeIntensity(
        absValueCents: Long,
        maxAbsCents: Long,
    ): StatsHeatmapIntensity = computeIntensity(
        valueBig = BigInteger.valueOf(absValueCents).abs(),
        maxAbsBig = BigInteger.valueOf(maxAbsCents).abs(),
    )

    fun hitTestDayIndex(
        tapX: Float,
        plotWidth: Float,
        dayCount: Int,
    ): Int? = StatsTrendChartCalculator.hitTestBucketIndex(
        tapX = tapX,
        plotLeft = 0f,
        plotWidth = plotWidth,
        bucketCount = dayCount,
        chartType = StatsTrendChartType.BAR,
    )

    private fun computeIntensity(
        valueBig: BigInteger,
        maxAbsBig: BigInteger,
    ): StatsHeatmapIntensity {
        if (valueBig.signum() <= 0 || maxAbsBig.signum() <= 0) return StatsHeatmapIntensity.NONE
        val scaled = valueBig.multiply(BIG_FOUR)
        return when {
            scaled <= maxAbsBig -> StatsHeatmapIntensity.LEVEL_1
            scaled <= maxAbsBig.multiply(BIG_TWO) -> StatsHeatmapIntensity.LEVEL_2
            scaled <= maxAbsBig.multiply(BIG_THREE) -> StatsHeatmapIntensity.LEVEL_3
            else -> StatsHeatmapIntensity.LEVEL_4
        }
    }

    private fun metricAmountFor(
        summary: PeriodSummary,
        metric: StatsDailyDistributionMetric,
    ): Money = when (metric) {
        StatsDailyDistributionMetric.EXPENSE -> summary.totalExpense
        StatsDailyDistributionMetric.INCOME -> summary.totalIncome
        StatsDailyDistributionMetric.NET_BALANCE -> summary.netBalance
    }

    private data class ComputedBarScale(
        val minBig: BigInteger,
        val maxBig: BigInteger,
        val spanBig: BigInteger,
        val ticks: List<StatsChartYAxisTick>,
    )

    private fun computeBarAxisScale(
        minDataCents: Long,
        maxDataCents: Long,
        hasNonZero: Boolean,
    ): ComputedBarScale {
        if (!hasNonZero) {
            val maxBig = BigInteger.valueOf(DEFAULT_EMPTY_MAX_CENTS)
            val stepBig = BigInteger.valueOf(DEFAULT_EMPTY_MAX_CENTS / TARGET_TICK_INTERVALS)
            return buildScaleFromStep(
                minTicks = 0,
                maxTicks = TARGET_TICK_INTERVALS,
                stepBig = stepBig,
                fallbackMax = maxBig,
            )
        }

        val minBig = BigInteger.valueOf(minDataCents)
        val maxBig = BigInteger.valueOf(maxDataCents)
        val rawSpan = maxBig.subtract(minBig).max(BigInteger.ONE)
        val roughStep = ceilDiv(rawSpan, BigInteger.valueOf(TARGET_TICK_INTERVALS.toLong()))
        val niceStep = roundUpToNiceStep(roughStep)

        val minTickCount = if (minBig.signum() < 0) {
            -ceilDiv(minBig.abs(), niceStep).toInt()
        } else {
            0
        }
        val maxTickCount = if (maxBig.signum() > 0) {
            ceilDiv(maxBig, niceStep).toInt()
        } else {
            0
        }
        val adjustedMax = if (maxTickCount == minTickCount) maxTickCount + 1 else maxTickCount

        return buildScaleFromStep(
            minTicks = minTickCount,
            maxTicks = adjustedMax,
            stepBig = niceStep,
            fallbackMax = maxBig,
        )
    }

    private fun buildScaleFromStep(
        minTicks: Int,
        maxTicks: Int,
        stepBig: BigInteger,
        fallbackMax: BigInteger,
    ): ComputedBarScale {
        val axisMin = stepBig.multiply(BigInteger.valueOf(minTicks.toLong()))
        val axisMax = stepBig.multiply(BigInteger.valueOf(maxTicks.toLong())).max(fallbackMax)
        val span = axisMax.subtract(axisMin).max(BigInteger.ONE)

        val totalSteps = (maxTicks - minTicks).coerceAtLeast(1)
        val stepMultiplier = if (totalSteps > 5) (totalSteps + 3) / 4 else 1
        val tickIndices = buildList {
            var cursor = minTicks
            while (cursor < maxTicks) {
                add(cursor)
                cursor += stepMultiplier
            }
            add(maxTicks)
            if (minTicks < 0 && maxTicks > 0 && !contains(0)) {
                add(0)
            }
        }.distinct().sorted()

        val ticks = tickIndices.map { idx ->
            val tickBig = stepBig.multiply(BigInteger.valueOf(idx.toLong()))
            val clampedCents = tickBig.coerceToLong()
            StatsChartYAxisTick(
                value = Money.ofCents(clampedCents),
                label = StatsTrendChartCalculator.formatCompactAxisLabel(clampedCents),
                normalizedY = normalizeToUnit(
                    valueBig = tickBig,
                    axisMin = axisMin,
                    axisSpan = span,
                ),
            )
        }
        return ComputedBarScale(minBig = axisMin, maxBig = axisMax, spanBig = span, ticks = ticks)
    }
}

private val DIST_BIG_TEN: BigInteger = BigInteger.TEN
private val DIST_NICE_MULTIPLIERS: LongArray = longArrayOf(1L, 2L, 5L, 10L)
private val DIST_MATH_CONTEXT: MathContext = MathContext(12, RoundingMode.HALF_UP)

private fun roundUpToNiceStep(roughStep: BigInteger): BigInteger {
    if (roughStep <= BigInteger.ONE) return BigInteger.ONE
    val digitCount = roughStep.toString().length
    val power = DIST_BIG_TEN.pow((digitCount - 1).coerceAtLeast(0))
    for (mult in DIST_NICE_MULTIPLIERS) {
        val candidate = power.multiply(BigInteger.valueOf(mult))
        if (candidate >= roughStep) return candidate
    }
    return power.multiply(DIST_BIG_TEN)
}

private fun ceilDiv(numerator: BigInteger, denominator: BigInteger): BigInteger {
    val divRem = numerator.divideAndRemainder(denominator)
    return if (divRem[1].signum() == 0) divRem[0] else divRem[0].add(BigInteger.ONE)
}

private fun normalizeToUnit(
    valueBig: BigInteger,
    axisMin: BigInteger,
    axisSpan: BigInteger,
): Float {
    if (axisSpan.signum() <= 0) return 0f
    return BigDecimal(valueBig.subtract(axisMin))
        .divide(BigDecimal(axisSpan), DIST_MATH_CONTEXT)
        .toFloat()
        .coerceIn(0f, 1f)
}

private fun formatDateKey(date: LocalDate): String =
    "${date.year}-${date.monthValue.padTwo()}-${date.dayOfMonth.padTwo()}"

private fun BigInteger.coerceToLong(): Long = when {
    this > BigInteger.valueOf(Long.MAX_VALUE) -> Long.MAX_VALUE
    this < BigInteger.valueOf(Long.MIN_VALUE) -> Long.MIN_VALUE
    else -> longValueExact()
}
