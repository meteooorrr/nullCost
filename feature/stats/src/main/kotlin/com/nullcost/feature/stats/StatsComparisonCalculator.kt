package com.nullcost.feature.stats

import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import java.math.BigInteger

/**
 * Semantic classification of a metric change relative to a comparison baseline period.
 * Explicitly separates zero-baseline and sign-flip transitions so negative net balances
 * never render misleading percentage signs.
 */
enum class StatsComparisonChangeKind {
    FLAT,
    INCREASED,
    DECREASED,
    NEW_POSITIVE,
    NEW_NEGATIVE,
    TURNED_POSITIVE,
    TURNED_NEGATIVE,
    NEGATIVE_WIDENED,
    NEGATIVE_NARROWED,
}

/**
 * Metric domain used to resolve favorable vs unfavorable visual emphasis.
 */
enum class StatsComparisonMetricType(val label: String) {
    EXPENSE("支出"),
    INCOME("收入"),
    NET_BALANCE("净结余"),
}

/**
 * Visual emphasis of a metric delta when amounts are visible.
 */
enum class StatsDeltaEmphasis {
    FAVORABLE,
    UNFAVORABLE,
    NEUTRAL,
}

/**
 * Exact integer-cent delta and basis-point-derived tenths-percent comparison for a single metric.
 */
data class StatsMetricComparison(
    val metricType: StatsComparisonMetricType,
    val current: Money,
    val baseline: Money,
    val delta: Money?,
    val deltaSign: Int,
    val changeKind: StatsComparisonChangeKind,
    /**
     * Non-negative magnitude in tenths of a percent (`125` = `12.5%`) when a percentage is
     * mathematically meaningful (`FLAT`, `INCREASED`, `DECREASED`, `NEGATIVE_WIDENED`, `NEGATIVE_NARROWED`);
     * `null` for zero-baseline (`NEW_*`) or sign-flip (`TURNED_*`) transitions.
     */
    val magnitudeTenthsPercent: Long?,
    val isPercentCapped: Boolean = false,
    val isTinyNonZeroPercent: Boolean = false,
    val formattedDeltaText: String,
    val formattedChangeBadge: String,
) {
    val emphasis: StatsDeltaEmphasis
        get() = when (changeKind) {
            StatsComparisonChangeKind.FLAT -> StatsDeltaEmphasis.NEUTRAL
            StatsComparisonChangeKind.INCREASED,
            StatsComparisonChangeKind.NEW_POSITIVE,
            StatsComparisonChangeKind.TURNED_POSITIVE,
            StatsComparisonChangeKind.NEGATIVE_NARROWED,
            -> if (metricType == StatsComparisonMetricType.EXPENSE) {
                StatsDeltaEmphasis.UNFAVORABLE
            } else {
                StatsDeltaEmphasis.FAVORABLE
            }

            StatsComparisonChangeKind.DECREASED,
            StatsComparisonChangeKind.NEW_NEGATIVE,
            StatsComparisonChangeKind.TURNED_NEGATIVE,
            StatsComparisonChangeKind.NEGATIVE_WIDENED,
            -> if (metricType == StatsComparisonMetricType.EXPENSE) {
                StatsDeltaEmphasis.FAVORABLE
            } else {
                StatsDeltaEmphasis.UNFAVORABLE
            }
        }
}

/**
 * Complete metric comparison between the selected period and a single baseline period
 * (either sequential MoM/WoW or year-over-year YoY).
 */
data class StatsPeriodComparisonItem(
    val title: String,
    val baselinePeriod: StatsPeriod,
    val baselineSummary: PeriodSummary,
    val expense: StatsMetricComparison,
    val income: StatsMetricComparison,
    val netBalance: StatsMetricComparison,
)

/**
 * Raw repository snapshot carrying baseline summaries for the currently selected period.
 */
data class StatsPeriodComparisonSnapshot(
    val previousPeriod: StatsPeriod? = null,
    val previousSummary: PeriodSummary? = null,
    val yearOverYearPeriod: StatsPeriod? = null,
    val yearOverYearSummary: PeriodSummary? = null,
)

/**
 * Full comparison state rendered by the period comparison card.
 * Note: For [StatsGranularity.YEAR], [sequential] is always `null` because the prior year
 * is semantically identical to [yearOverYear] ("同比去年"), avoiding confusing duplication.
 */
data class StatsPeriodComparison(
    val sequential: StatsPeriodComparisonItem? = null,
    val yearOverYear: StatsPeriodComparisonItem? = null,
    val sequentialUnavailableReason: String? = null,
    val yearOverYearUnavailableReason: String? = null,
) {
    val hasAnyComparison: Boolean
        get() = sequential != null || yearOverYear != null

    companion object {
        val EMPTY: StatsPeriodComparison = StatsPeriodComparison()
    }
}

/**
 * Pure-Kotlin exact integer arithmetic engine for period-over-period (MoM/WoW) and
 * year-over-year (YoY) comparisons. Zero `Float`/`Double` usage.
 */
object StatsComparisonCalculator {
    private const val TENTHS_PERCENT_SCALE: Long = 1_000L
    private const val MAX_DISPLAY_TENTHS_PERCENT: Long = 99_999L
    private const val CENTS_PER_YUAN: Long = 100L
    private val BIG_TENTHS_SCALE: BigInteger = BigInteger.valueOf(TENTHS_PERCENT_SCALE)
    private val BIG_MAX_DISPLAY_TENTHS: BigInteger = BigInteger.valueOf(MAX_DISPLAY_TENTHS_PERCENT)
    private val BIG_LONG_MIN: BigInteger = BigInteger.valueOf(Long.MIN_VALUE)
    private val BIG_LONG_MAX: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)
    private val BIG_TWO: BigInteger = BigInteger.valueOf(2L)
    private val BIG_HUNDRED: BigInteger = BigInteger.valueOf(CENTS_PER_YUAN)

    fun calculate(
        currentPeriod: StatsPeriod,
        currentSummary: PeriodSummary,
        comparisonSnapshot: StatsPeriodComparisonSnapshot,
    ): StatsPeriodComparison {
        val sequentialTitle = sequentialTitleFor(currentPeriod.granularity)
        val yoyTitle = yoyTitleFor(currentPeriod.granularity)

        val sequential = if (
            sequentialTitle != null &&
            comparisonSnapshot.previousPeriod != null &&
            comparisonSnapshot.previousSummary != null
        ) {
            buildItem(
                title = sequentialTitle,
                currentSummary = currentSummary,
                baselinePeriod = comparisonSnapshot.previousPeriod,
                baselineSummary = comparisonSnapshot.previousSummary,
            )
        } else {
            null
        }

        val yearOverYear = if (
            comparisonSnapshot.yearOverYearPeriod != null &&
            comparisonSnapshot.yearOverYearSummary != null
        ) {
            buildItem(
                title = yoyTitle,
                currentSummary = currentSummary,
                baselinePeriod = comparisonSnapshot.yearOverYearPeriod,
                baselineSummary = comparisonSnapshot.yearOverYearSummary,
            )
        } else {
            null
        }

        val sequentialReason = if (sequentialTitle != null && sequential == null) {
            "已达最早历史边界（${StatsPeriodEngine.MIN_YEAR}年），无上期可比"
        } else {
            null
        }
        val yoyReason = if (yearOverYear == null) {
            "已达最早历史边界（${StatsPeriodEngine.MIN_YEAR}年），无去年同期可比"
        } else {
            null
        }

        return StatsPeriodComparison(
            sequential = sequential,
            yearOverYear = yearOverYear,
            sequentialUnavailableReason = sequentialReason,
            yearOverYearUnavailableReason = yoyReason,
        )
    }

    fun compareMetric(
        metricType: StatsComparisonMetricType,
        current: Money,
        baseline: Money,
    ): StatsMetricComparison {
        val currentBig = BigInteger.valueOf(current.cents)
        val baselineBig = BigInteger.valueOf(baseline.cents)
        val diffBig = currentBig.subtract(baselineBig)
        val deltaMoney = if (diffBig in BIG_LONG_MIN..BIG_LONG_MAX) {
            Money.ofCents(diffBig.longValueExact())
        } else {
            null
        }
        val formattedDelta = formatSignedBigCents(diffBig)
        val changeKind = classifyChange(
            currentCents = current.cents,
            baselineCents = baseline.cents,
            diffSign = diffBig.signum(),
        )
        val percentResult = computeMagnitudePercent(
            changeKind = changeKind,
            absDiff = diffBig.abs(),
            absBaseline = baselineBig.abs(),
        )
        val badge = formatChangeBadge(
            changeKind = changeKind,
            currentCents = current.cents,
            percentResult = percentResult,
        )

        return StatsMetricComparison(
            metricType = metricType,
            current = current,
            baseline = baseline,
            delta = deltaMoney,
            deltaSign = diffBig.signum(),
            changeKind = changeKind,
            magnitudeTenthsPercent = percentResult.tenths,
            isPercentCapped = percentResult.isCapped,
            isTinyNonZeroPercent = percentResult.isTinyNonZero,
            formattedDeltaText = formattedDelta,
            formattedChangeBadge = badge,
        )
    }

    private fun buildItem(
        title: String,
        currentSummary: PeriodSummary,
        baselinePeriod: StatsPeriod,
        baselineSummary: PeriodSummary,
    ): StatsPeriodComparisonItem = StatsPeriodComparisonItem(
        title = title,
        baselinePeriod = baselinePeriod,
        baselineSummary = baselineSummary,
        expense = compareMetric(
            metricType = StatsComparisonMetricType.EXPENSE,
            current = currentSummary.totalExpense,
            baseline = baselineSummary.totalExpense,
        ),
        income = compareMetric(
            metricType = StatsComparisonMetricType.INCOME,
            current = currentSummary.totalIncome,
            baseline = baselineSummary.totalIncome,
        ),
        netBalance = compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = currentSummary.netBalance,
            baseline = baselineSummary.netBalance,
        ),
    )

    private fun sequentialTitleFor(granularity: StatsGranularity): String? = when (granularity) {
        StatsGranularity.WEEK -> "环比上周"
        StatsGranularity.MONTH -> "环比上月"
        StatsGranularity.YEAR -> null
    }

    private fun yoyTitleFor(granularity: StatsGranularity): String = when (granularity) {
        StatsGranularity.WEEK -> "同比去年同周"
        StatsGranularity.MONTH -> "同比去年同月"
        StatsGranularity.YEAR -> "同比去年"
    }

    private fun classifyChange(
        currentCents: Long,
        baselineCents: Long,
        diffSign: Int,
    ): StatsComparisonChangeKind = when {
        diffSign == 0 -> StatsComparisonChangeKind.FLAT
        baselineCents == 0L && currentCents > 0L -> StatsComparisonChangeKind.NEW_POSITIVE
        baselineCents == 0L -> StatsComparisonChangeKind.NEW_NEGATIVE
        baselineCents < 0L && currentCents >= 0L -> StatsComparisonChangeKind.TURNED_POSITIVE
        baselineCents > 0L && currentCents < 0L -> StatsComparisonChangeKind.TURNED_NEGATIVE
        baselineCents < 0L && diffSign < 0 -> StatsComparisonChangeKind.NEGATIVE_WIDENED
        baselineCents < 0L -> StatsComparisonChangeKind.NEGATIVE_NARROWED
        diffSign > 0 -> StatsComparisonChangeKind.INCREASED
        else -> StatsComparisonChangeKind.DECREASED
    }

    private data class PercentResult(
        val tenths: Long?,
        val isCapped: Boolean = false,
        val isTinyNonZero: Boolean = false,
    )

    private fun computeMagnitudePercent(
        changeKind: StatsComparisonChangeKind,
        absDiff: BigInteger,
        absBaseline: BigInteger,
    ): PercentResult = when (changeKind) {
        StatsComparisonChangeKind.FLAT -> PercentResult(tenths = 0L)
        StatsComparisonChangeKind.NEW_POSITIVE,
        StatsComparisonChangeKind.NEW_NEGATIVE,
        StatsComparisonChangeKind.TURNED_POSITIVE,
        StatsComparisonChangeKind.TURNED_NEGATIVE,
        -> PercentResult(tenths = null)

        StatsComparisonChangeKind.INCREASED,
        StatsComparisonChangeKind.DECREASED,
        StatsComparisonChangeKind.NEGATIVE_WIDENED,
        StatsComparisonChangeKind.NEGATIVE_NARROWED,
        -> {
            val scaled = absDiff.multiply(BIG_TENTHS_SCALE)
            val divRem = scaled.divideAndRemainder(absBaseline)
            val quotient = divRem[0]
            val remainder = divRem[1]
            val rounded = if (remainder.multiply(BIG_TWO) >= absBaseline) {
                quotient.add(BigInteger.ONE)
            } else {
                quotient
            }
            when {
                rounded > BIG_MAX_DISPLAY_TENTHS -> PercentResult(
                    tenths = MAX_DISPLAY_TENTHS_PERCENT,
                    isCapped = true,
                )

                rounded.signum() == 0 -> PercentResult(
                    tenths = 0L,
                    isTinyNonZero = true,
                )

                else -> PercentResult(tenths = rounded.longValueExact())
            }
        }
    }

    private fun formatChangeBadge(
        changeKind: StatsComparisonChangeKind,
        currentCents: Long,
        percentResult: PercentResult,
    ): String = when (changeKind) {
        StatsComparisonChangeKind.FLAT -> "持平 0.0%"
        StatsComparisonChangeKind.NEW_POSITIVE -> "新增"
        StatsComparisonChangeKind.NEW_NEGATIVE -> "转负"
        StatsComparisonChangeKind.TURNED_POSITIVE -> if (currentCents == 0L) "回正" else "负转正"
        StatsComparisonChangeKind.TURNED_NEGATIVE -> "正转负"
        StatsComparisonChangeKind.INCREASED -> "+${formatMagnitudeText(percentResult)}"
        StatsComparisonChangeKind.DECREASED -> "-${formatMagnitudeText(percentResult)}"
        StatsComparisonChangeKind.NEGATIVE_WIDENED -> "负扩 ${formatMagnitudeText(percentResult)}"
        StatsComparisonChangeKind.NEGATIVE_NARROWED -> "收窄 ${formatMagnitudeText(percentResult)}"
    }

    private fun formatMagnitudeText(percentResult: PercentResult): String = when {
        percentResult.isTinyNonZero -> "<0.1%"
        percentResult.isCapped -> ">9999.9%"
        else -> {
            val tenths = percentResult.tenths ?: 0L
            "${tenths / 10L}.${tenths % 10L}%"
        }
    }

    private fun formatSignedBigCents(diffBig: BigInteger): String {
        val signPrefix = when (diffBig.signum()) {
            1 -> "+"
            -1 -> "-"
            else -> ""
        }
        val absBig = diffBig.abs()
        val yuanAndFen = absBig.divideAndRemainder(BIG_HUNDRED)
        val yuanGrouped = groupDigits(yuanAndFen[0].toString())
        val fenText = yuanAndFen[1].toString().padStart(2, '0')
        return "$signPrefix¥$yuanGrouped.$fenText"
    }

    private fun groupDigits(digits: String): String {
        if (digits.length <= 3) return digits
        val sb = StringBuilder(digits.length + (digits.length - 1) / 3)
        val firstGroup = digits.length % 3
        var index = 0
        if (firstGroup > 0) {
            sb.append(digits, 0, firstGroup)
            index = firstGroup
        }
        while (index < digits.length) {
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(digits, index, index + 3)
            index += 3
        }
        return sb.toString()
    }
}
