package com.nullcost.feature.stats

import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsComparisonCalculatorTest {
    @Test
    fun computesExactGrowthDeclineRoundingAndFlatPercentages() {
        val growth = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.EXPENSE,
            current = Money.ofCents(11_250L),
            baseline = Money.ofCents(10_000L),
        )
        assertEquals(StatsComparisonChangeKind.INCREASED, growth.changeKind)
        assertEquals(Money.ofCents(1_250L), growth.delta)
        assertEquals(125L, growth.magnitudeTenthsPercent)
        assertEquals("+12.5%", growth.formattedChangeBadge)
        assertEquals("+¥12.50", growth.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.UNFAVORABLE, growth.emphasis)

        val decline = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.EXPENSE,
            current = Money.ofCents(11_000L),
            baseline = Money.ofCents(12_000L),
        )
        assertEquals(StatsComparisonChangeKind.DECREASED, decline.changeKind)
        assertEquals(Money.ofCents(-1_000L), decline.delta)
        assertEquals(83L, decline.magnitudeTenthsPercent)
        assertEquals("-8.3%", decline.formattedChangeBadge)
        assertEquals("-¥10.00", decline.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.FAVORABLE, decline.emphasis)

        val halfUp = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.INCOME,
            current = Money.ofCents(14_000L),
            baseline = Money.ofCents(12_000L),
        )
        assertEquals(167L, halfUp.magnitudeTenthsPercent)
        assertEquals("+16.7%", halfUp.formattedChangeBadge)
        assertEquals(StatsDeltaEmphasis.FAVORABLE, halfUp.emphasis)

        val tinyPositive = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.INCOME,
            current = Money.ofCents(100_001L),
            baseline = Money.ofCents(100_000L),
        )
        assertTrue(tinyPositive.isTinyNonZeroPercent)
        assertEquals("+<0.1%", tinyPositive.formattedChangeBadge)

        val dropToZero = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.EXPENSE,
            current = Money.ZERO,
            baseline = Money.ofCents(50_000L),
        )
        assertEquals(StatsComparisonChangeKind.DECREASED, dropToZero.changeKind)
        assertEquals("-100.0%", dropToZero.formattedChangeBadge)
        assertEquals("-¥500.00", dropToZero.formattedDeltaText)

        val flat = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.INCOME,
            current = Money.ofCents(50_000L),
            baseline = Money.ofCents(50_000L),
        )
        assertEquals(StatsComparisonChangeKind.FLAT, flat.changeKind)
        assertEquals(0L, flat.magnitudeTenthsPercent)
        assertEquals("持平 0.0%", flat.formattedChangeBadge)
        assertEquals("¥0.00", flat.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.NEUTRAL, flat.emphasis)
    }

    @Test
    fun handlesZeroBaselinesWithoutNaNOrInfinity() {
        val bothZero = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.EXPENSE,
            current = Money.ZERO,
            baseline = Money.ZERO,
        )
        assertEquals(StatsComparisonChangeKind.FLAT, bothZero.changeKind)
        assertEquals("持平 0.0%", bothZero.formattedChangeBadge)
        assertEquals("¥0.00", bothZero.formattedDeltaText)

        val newPositive = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.INCOME,
            current = Money.ofCents(25_000L),
            baseline = Money.ZERO,
        )
        assertEquals(StatsComparisonChangeKind.NEW_POSITIVE, newPositive.changeKind)
        assertNull(newPositive.magnitudeTenthsPercent)
        assertEquals("新增", newPositive.formattedChangeBadge)
        assertEquals("+¥250.00", newPositive.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.FAVORABLE, newPositive.emphasis)

        val newNegative = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = Money.ofCents(-8_000L),
            baseline = Money.ZERO,
        )
        assertEquals(StatsComparisonChangeKind.NEW_NEGATIVE, newNegative.changeKind)
        assertNull(newNegative.magnitudeTenthsPercent)
        assertEquals("转负", newNegative.formattedChangeBadge)
        assertEquals("-¥80.00", newNegative.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.UNFAVORABLE, newNegative.emphasis)
    }

    @Test
    fun handlesNegativeBalanceSignFlipsAndDeepeningClearly() {
        val negToPos = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = Money.ofCents(5_000L),
            baseline = Money.ofCents(-10_000L),
        )
        assertEquals(StatsComparisonChangeKind.TURNED_POSITIVE, negToPos.changeKind)
        assertNull(negToPos.magnitudeTenthsPercent)
        assertEquals("负转正", negToPos.formattedChangeBadge)
        assertEquals("+¥150.00", negToPos.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.FAVORABLE, negToPos.emphasis)

        val negToZero = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = Money.ZERO,
            baseline = Money.ofCents(-10_000L),
        )
        assertEquals(StatsComparisonChangeKind.TURNED_POSITIVE, negToZero.changeKind)
        assertEquals("回正", negToZero.formattedChangeBadge)
        assertEquals("+¥100.00", negToZero.formattedDeltaText)

        val posToNeg = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = Money.ofCents(-5_000L),
            baseline = Money.ofCents(10_000L),
        )
        assertEquals(StatsComparisonChangeKind.TURNED_NEGATIVE, posToNeg.changeKind)
        assertNull(posToNeg.magnitudeTenthsPercent)
        assertEquals("正转负", posToNeg.formattedChangeBadge)
        assertEquals("-¥150.00", posToNeg.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.UNFAVORABLE, posToNeg.emphasis)

        val negWidened = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = Money.ofCents(-15_000L),
            baseline = Money.ofCents(-10_000L),
        )
        assertEquals(StatsComparisonChangeKind.NEGATIVE_WIDENED, negWidened.changeKind)
        assertEquals(500L, negWidened.magnitudeTenthsPercent)
        assertEquals("负扩 50.0%", negWidened.formattedChangeBadge)
        assertEquals("-¥50.00", negWidened.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.UNFAVORABLE, negWidened.emphasis)

        val negNarrowed = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = Money.ofCents(-4_000L),
            baseline = Money.ofCents(-10_000L),
        )
        assertEquals(StatsComparisonChangeKind.NEGATIVE_NARROWED, negNarrowed.changeKind)
        assertEquals(600L, negNarrowed.magnitudeTenthsPercent)
        assertEquals("收窄 60.0%", negNarrowed.formattedChangeBadge)
        assertEquals("+¥60.00", negNarrowed.formattedDeltaText)
        assertEquals(StatsDeltaEmphasis.FAVORABLE, negNarrowed.emphasis)
    }

    @Test
    fun handlesExtremeValuesAndOverflowWithoutThrowing() {
        val cappedGrowth = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.INCOME,
            current = Money.ofCents(Long.MAX_VALUE / 2L),
            baseline = Money.ofCents(1L),
        )
        assertTrue(cappedGrowth.isPercentCapped)
        assertEquals("+>9999.9%", cappedGrowth.formattedChangeBadge)

        val diffOverflow = StatsComparisonCalculator.compareMetric(
            metricType = StatsComparisonMetricType.NET_BALANCE,
            current = Money.ofCents(Long.MAX_VALUE),
            baseline = Money.ofCents(-1_000_000L),
        )
        assertNull(diffOverflow.delta)
        assertEquals(1, diffOverflow.deltaSign)
        assertEquals(StatsComparisonChangeKind.TURNED_POSITIVE, diffOverflow.changeKind)
        assertTrue(diffOverflow.formattedDeltaText.startsWith("+¥"))
    }

    @Test
    fun deduplicatesYearGranularityAndHandlesEarliest1970Boundary() {
        val summary = PeriodSummary(
            totalIncome = Money.ofCents(100_000L),
            totalExpense = Money.ofCents(40_000L),
            netBalance = Money.ofCents(60_000L),
            transactionCount = 2,
        )
        val priorSummary = PeriodSummary(
            totalIncome = Money.ofCents(80_000L),
            totalExpense = Money.ofCents(50_000L),
            netBalance = Money.ofCents(30_000L),
            transactionCount = 2,
        )

        val year2026 = StatsPeriodEngine.yearOf(2026)
        val year2025 = StatsPeriodEngine.yearOf(2025)
        val yearComp = StatsComparisonCalculator.calculate(
            currentPeriod = year2026,
            currentSummary = summary,
            comparisonSnapshot = StatsPeriodComparisonSnapshot(
                previousPeriod = year2025,
                previousSummary = priorSummary,
                yearOverYearPeriod = year2025,
                yearOverYearSummary = priorSummary,
            ),
        )
        assertNull(yearComp.sequential)
        assertNull(yearComp.sequentialUnavailableReason)
        assertNotNull(yearComp.yearOverYear)
        assertEquals("同比去年", yearComp.yearOverYear!!.title)
        assertEquals("-20.0%", yearComp.yearOverYear!!.expense.formattedChangeBadge)
        assertEquals("+25.0%", yearComp.yearOverYear!!.income.formattedChangeBadge)

        val year1970 = StatsPeriodEngine.yearOf(1970)
        val comp1970 = StatsComparisonCalculator.calculate(
            currentPeriod = year1970,
            currentSummary = summary,
            comparisonSnapshot = StatsPeriodComparisonSnapshot(),
        )
        assertFalse(comp1970.hasAnyComparison)
        assertNull(comp1970.sequential)
        assertNull(comp1970.yearOverYear)
        assertNotNull(comp1970.yearOverYearUnavailableReason)

        val jan1970 = StatsPeriodEngine.monthOf(1970, 1)
        val compJan1970 = StatsComparisonCalculator.calculate(
            currentPeriod = jan1970,
            currentSummary = summary,
            comparisonSnapshot = StatsPeriodComparisonSnapshot(),
        )
        assertNull(compJan1970.sequential)
        assertNull(compJan1970.yearOverYear)
        assertNotNull(compJan1970.sequentialUnavailableReason)
        assertNotNull(compJan1970.yearOverYearUnavailableReason)

        val week = StatsPeriodEngine.weekOf(LocalDate.of(2026, 5, 15))
        val weekComp = StatsComparisonCalculator.calculate(
            currentPeriod = week,
            currentSummary = summary,
            comparisonSnapshot = StatsPeriodComparisonSnapshot(
                previousPeriod = week.previousPeriod(),
                previousSummary = priorSummary,
                yearOverYearPeriod = week.yearOverYearPeriod(),
                yearOverYearSummary = priorSummary,
            ),
        )
        assertEquals("环比上周", weekComp.sequential?.title)
        assertEquals("同比去年同周", weekComp.yearOverYear?.title)
    }
}
