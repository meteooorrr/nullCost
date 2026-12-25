package com.nullcost.feature.stats

import com.nullcost.core.model.Money
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/**
 * Supported visual chart styles for the income/expense trend card.
 */
enum class StatsTrendChartType(val label: String) {
    LINE("折线"),
    BAR("柱状"),
}

/**
 * Visible series selection for the trend chart.
 */
enum class StatsTrendSeriesMode(val label: String) {
    BOTH("收支"),
    EXPENSE("支出"),
    INCOME("收入"),
}

/**
 * Single Y-axis tick mark in exact integer cents with a pre-formatted compact label
 * and pure-UI normalized Y coordinate (`0f` = bottom, `1f` = top).
 */
data class StatsChartYAxisTick(
    val value: Money,
    val label: String,
    val normalizedY: Float,
)

/**
 * Single plotted bucket point linking the exact integer-cent [bucket] to pure-UI
 * dimensionless Y coordinates (`0f` = bottom, `1f` = top) for Canvas rendering.
 */
data class StatsTrendPoint(
    val index: Int,
    val bucket: StatsPeriodBucket,
    val primaryY: Float,
    val secondaryY: Float,
)

/**
 * Immutable pure-Kotlin trend chart geometry model computed from [StatsPeriodBucket]s.
 * Monetary aggregation remains in exact integer `Long`/`BigInteger` cents; `Float` values
 * represent dimensionless `[0f, 1f]` Canvas coordinates only.
 */
data class StatsTrendChartData(
    val granularity: StatsGranularity,
    val seriesMode: StatsTrendSeriesMode,
    val points: List<StatsTrendPoint>,
    val yAxisTicks: List<StatsChartYAxisTick>,
    val xAxisLabelIndices: Set<Int>,
    val zeroLineY: Float,
    val hasNonZeroValues: Boolean,
    val axisMinCents: Long,
    val axisMaxCents: Long,
) {
    val isEmpty: Boolean
        get() = points.isEmpty()

    companion object {
        val EMPTY: StatsTrendChartData = StatsTrendChartData(
            granularity = StatsGranularity.MONTH,
            seriesMode = StatsTrendSeriesMode.BOTH,
            points = emptyList(),
            yAxisTicks = emptyList(),
            xAxisLabelIndices = emptySet(),
            zeroLineY = 0f,
            hasNonZeroValues = false,
            axisMinCents = 0L,
            axisMaxCents = 10_000L,
        )
    }
}

/**
 * Pure-Kotlin trend chart scale, tick, coordinate normalization, and hit-test calculator.
 */
object StatsTrendChartCalculator {
    private const val DEFAULT_EMPTY_MAX_CENTS: Long = 10_000L // ¥100.00 visual ceiling when all zeros
    private const val TARGET_TICK_INTERVALS: Int = 4
    private const val CENTS_PER_YUAN: Long = 100L
    private const val CENTS_PER_WAN: Long = 1_000_000L
    private const val CENTS_PER_YI: Long = 10_000_000_000L
    private val NICE_MULTIPLIERS: LongArray = longArrayOf(1L, 2L, 5L, 10L)
    private val BIG_TEN: BigInteger = BigInteger.TEN
    private val MATH_CONTEXT: MathContext = MathContext(12, RoundingMode.HALF_UP)

    fun buildChartData(
        period: StatsPeriod,
        buckets: List<StatsPeriodBucket>,
        seriesMode: StatsTrendSeriesMode,
    ): StatsTrendChartData {
        if (buckets.isEmpty()) {
            return StatsTrendChartData.EMPTY.copy(
                granularity = period.granularity,
                seriesMode = seriesMode,
            )
        }

        val includeExpense = seriesMode != StatsTrendSeriesMode.INCOME
        val includeIncome = seriesMode != StatsTrendSeriesMode.EXPENSE

        var minCents = 0L
        var maxCents = 0L
        var hasNonZero = false
        for (bucket in buckets) {
            if (includeExpense) {
                val c = bucket.summary.totalExpense.cents
                if (c != 0L) hasNonZero = true
                if (c < minCents) minCents = c
                if (c > maxCents) maxCents = c
            }
            if (includeIncome) {
                val c = bucket.summary.totalIncome.cents
                if (c != 0L) hasNonZero = true
                if (c < minCents) minCents = c
                if (c > maxCents) maxCents = c
            }
        }

        val axisScale = computeAxisScale(
            minDataCents = minCents,
            maxDataCents = maxCents,
            hasNonZero = hasNonZero,
        )

        val points = buckets.mapIndexed { index, bucket ->
            StatsTrendPoint(
                index = index,
                bucket = bucket,
                primaryY = normalizeToUnit(
                    valueCents = bucket.summary.totalExpense.cents,
                    axisMin = axisScale.minBig,
                    axisSpan = axisScale.spanBig,
                ),
                secondaryY = normalizeToUnit(
                    valueCents = bucket.summary.totalIncome.cents,
                    axisMin = axisScale.minBig,
                    axisSpan = axisScale.spanBig,
                ),
            )
        }

        return StatsTrendChartData(
            granularity = period.granularity,
            seriesMode = seriesMode,
            points = points,
            yAxisTicks = axisScale.ticks,
            xAxisLabelIndices = selectXAxisLabelIndices(
                granularity = period.granularity,
                bucketCount = buckets.size,
            ),
            zeroLineY = normalizeToUnit(
                valueCents = 0L,
                axisMin = axisScale.minBig,
                axisSpan = axisScale.spanBig,
            ),
            hasNonZeroValues = hasNonZero,
            axisMinCents = axisScale.minBig.coerceToLong(),
            axisMaxCents = axisScale.maxBig.coerceToLong(),
        )
    }

    /**
     * Maps a horizontal tap position inside `[plotLeft, plotLeft + plotWidth]` to the nearest
     * bucket index in `0 until bucketCount`, or `null` when [bucketCount] <= 0 or [plotWidth] <= 0.
     */
    fun hitTestBucketIndex(
        tapX: Float,
        plotLeft: Float,
        plotWidth: Float,
        bucketCount: Int,
        chartType: StatsTrendChartType = StatsTrendChartType.LINE,
    ): Int? {
        if (bucketCount <= 0 || plotWidth <= 0f) return null
        if (bucketCount == 1) return 0
        val relativeX = (tapX - plotLeft).coerceIn(0f, plotWidth)
        return when (chartType) {
            StatsTrendChartType.BAR -> {
                val slotWidth = plotWidth / bucketCount.toFloat()
                (relativeX / slotWidth).toInt().coerceIn(0, bucketCount - 1)
            }

            StatsTrendChartType.LINE -> {
                val fraction = relativeX / plotWidth
                kotlin.math.round(fraction * (bucketCount - 1).toFloat())
                    .toInt()
                    .coerceIn(0, bucketCount - 1)
            }
        }
    }

    /**
     * Selects non-overlapping X-axis tick indices appropriate for 360dp small screens.
     */
    fun selectXAxisLabelIndices(
        granularity: StatsGranularity,
        bucketCount: Int,
    ): Set<Int> {
        if (bucketCount <= 0) return emptySet()
        return when (granularity) {
            StatsGranularity.WEEK -> (0 until bucketCount).toSet()
            StatsGranularity.YEAR -> {
                if (bucketCount <= 6) {
                    (0 until bucketCount).toSet()
                } else {
                    val last = bucketCount - 1
                    val candidate = linkedSetOf(0, 3, 6, 9, last)
                    if (last - 9 < 2) {
                        candidate.remove(9)
                    }
                    candidate
                }
            }

            StatsGranularity.MONTH -> {
                if (bucketCount <= 6) {
                    (0 until bucketCount).toSet()
                } else {
                    val last = bucketCount - 1
                    val candidate = linkedSetOf(0, 7, 14, 21, last)
                    if (last - 21 <= 3) {
                        candidate.remove(21)
                    }
                    candidate
                }
            }
        }
    }

    /**
     * Formats an integer-cent Y-axis tick concisely using pure integer arithmetic.
     */
    fun formatCompactAxisLabel(cents: Long): String {
        if (cents == 0L) return "0"
        val sign = if (cents < 0L) "-" else ""
        val absBig = BigInteger.valueOf(cents).abs()
        val yiBig = BigInteger.valueOf(CENTS_PER_YI)
        val wanBig = BigInteger.valueOf(CENTS_PER_WAN)
        return when {
            absBig >= yiBig -> "$sign${formatScaledUnit(absBig, yiBig, "亿")}"
            absBig >= wanBig -> "$sign${formatScaledUnit(absBig, wanBig, "万")}"
            else -> {
                val yuan = absBig.divide(BigInteger.valueOf(CENTS_PER_YUAN))
                val fen = absBig.remainder(BigInteger.valueOf(CENTS_PER_YUAN)).toInt()
                when {
                    fen == 0 -> "$sign$yuan"
                    fen % 10 == 0 -> "$sign$yuan.${fen / 10}"
                    else -> "$sign$yuan.${fen.toString().padStart(2, '0')}"
                }
            }
        }
    }

    private data class ComputedAxisScale(
        val minBig: BigInteger,
        val maxBig: BigInteger,
        val spanBig: BigInteger,
        val ticks: List<StatsChartYAxisTick>,
    )

    private fun computeAxisScale(
        minDataCents: Long,
        maxDataCents: Long,
        hasNonZero: Boolean,
    ): ComputedAxisScale {
        if (!hasNonZero) {
            val maxBig = BigInteger.valueOf(DEFAULT_EMPTY_MAX_CENTS)
            val stepBig = BigInteger.valueOf(DEFAULT_EMPTY_MAX_CENTS / TARGET_TICK_INTERVALS)
            return buildAxisFromStep(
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
        val adjustedMaxTicks = if (maxTickCount == minTickCount) maxTickCount + 1 else maxTickCount

        return buildAxisFromStep(
            minTicks = minTickCount,
            maxTicks = adjustedMaxTicks,
            stepBig = niceStep,
            fallbackMax = maxBig,
        )
    }

    private fun buildAxisFromStep(
        minTicks: Int,
        maxTicks: Int,
        stepBig: BigInteger,
        fallbackMax: BigInteger,
    ): ComputedAxisScale {
        val axisMin = stepBig.multiply(BigInteger.valueOf(minTicks.toLong()))
        val axisMax = stepBig.multiply(BigInteger.valueOf(maxTicks.toLong())).max(fallbackMax)
        val span = axisMax.subtract(axisMin).max(BigInteger.ONE)

        val totalSteps = (maxTicks - minTicks).coerceAtLeast(1)
        val tickStepMultiplier = if (totalSteps > 5) {
            (totalSteps + 3) / 4
        } else {
            1
        }

        val tickIndices = buildList {
            var cursor = minTicks
            while (cursor < maxTicks) {
                add(cursor)
                cursor += tickStepMultiplier
            }
            add(maxTicks)
            if (minTicks < 0 && maxTicks > 0 && !contains(0)) {
                add(0)
            }
        }.distinct().sorted()

        val ticks = tickIndices.map { stepIdx ->
            val tickBig = stepBig.multiply(BigInteger.valueOf(stepIdx.toLong()))
            val clampedCents = tickBig.coerceToLong()
            StatsChartYAxisTick(
                value = Money.ofCents(clampedCents),
                label = formatCompactAxisLabel(clampedCents),
                normalizedY = normalizeToUnit(
                    valueBig = tickBig,
                    axisMin = axisMin,
                    axisSpan = span,
                ),
            )
        }

        return ComputedAxisScale(
            minBig = axisMin,
            maxBig = axisMax,
            spanBig = span,
            ticks = ticks,
        )
    }

    private fun roundUpToNiceStep(roughStep: BigInteger): BigInteger {
        if (roughStep <= BigInteger.ONE) return BigInteger.ONE
        val digitCount = roughStep.toString().length
        val power = BIG_TEN.pow((digitCount - 1).coerceAtLeast(0))
        for (mult in NICE_MULTIPLIERS) {
            val candidate = power.multiply(BigInteger.valueOf(mult))
            if (candidate >= roughStep) return candidate
        }
        return power.multiply(BIG_TEN)
    }

    private fun ceilDiv(numerator: BigInteger, denominator: BigInteger): BigInteger {
        val divRem = numerator.divideAndRemainder(denominator)
        return if (divRem[1].signum() == 0) divRem[0] else divRem[0].add(BigInteger.ONE)
    }

    private fun normalizeToUnit(
        valueCents: Long,
        axisMin: BigInteger,
        axisSpan: BigInteger,
    ): Float = normalizeToUnit(
        valueBig = BigInteger.valueOf(valueCents),
        axisMin = axisMin,
        axisSpan = axisSpan,
    )

    private fun normalizeToUnit(
        valueBig: BigInteger,
        axisMin: BigInteger,
        axisSpan: BigInteger,
    ): Float {
        if (axisSpan.signum() <= 0) return 0f
        val offset = BigDecimal(valueBig.subtract(axisMin))
        val span = BigDecimal(axisSpan)
        return offset.divide(span, MATH_CONTEXT).toFloat().coerceIn(0f, 1f)
    }

    private fun formatScaledUnit(
        absBig: BigInteger,
        unitCents: BigInteger,
        unitSuffix: String,
    ): String {
        val scaledTenths = absBig.multiply(BIG_TEN)
            .add(unitCents.divide(BigInteger.valueOf(2L)))
            .divide(unitCents)
        val whole = scaledTenths.divide(BIG_TEN)
        val tenth = scaledTenths.remainder(BIG_TEN).toInt()
        return if (tenth == 0) {
            "$whole$unitSuffix"
        } else {
            "$whole.$tenth$unitSuffix"
        }
    }

    private fun BigInteger.coerceToLong(): Long = when {
        this > BigInteger.valueOf(Long.MAX_VALUE) -> Long.MAX_VALUE
        this < BigInteger.valueOf(Long.MIN_VALUE) -> Long.MIN_VALUE
        else -> this.longValueExact()
    }
}
