package com.nullcost.feature.stats

import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsTrendChartCalculatorTest {
    @Test
    fun handlesEmptyBucketsAndAllZeroBucketsCleanly() {
        val month = StatsPeriodEngine.monthOf(2026, 5)
        val empty = StatsTrendChartCalculator.buildChartData(
            period = month,
            buckets = emptyList(),
            seriesMode = StatsTrendSeriesMode.BOTH,
        )
        assertTrue(empty.isEmpty)
        assertFalse(empty.hasNonZeroValues)

        val zeroBuckets = StatsBucketBuilder.buildBuckets(month, emptyList())
        val zeroChart = StatsTrendChartCalculator.buildChartData(
            period = month,
            buckets = zeroBuckets,
            seriesMode = StatsTrendSeriesMode.BOTH,
        )
        assertEquals(31, zeroChart.points.size)
        assertFalse(zeroChart.hasNonZeroValues)
        assertEquals(0L, zeroChart.axisMinCents)
        assertTrue(zeroChart.axisMaxCents > 0L)
        assertEquals(0f, zeroChart.zeroLineY, 0.0001f)
        assertTrue(zeroChart.points.all { it.primaryY == 0f && it.secondaryY == 0f })
        assertTrue(zeroChart.yAxisTicks.size >= 4)
    }

    @Test
    fun normalizesPositiveNegativeAndExtremeValuesWithinUnitBounds() {
        val week = StatsPeriodEngine.weekOf(LocalDate.of(2026, 5, 13))
        val daily = listOf(
            DailySummary(
                localDateEpochDay = LocalDate.of(2026, 5, 11).toEpochDay(),
                totalIncome = Money.ofCents(30_000L),
                totalExpense = Money.ofCents(10_000L),
                netBalance = Money.ofCents(20_000L),
                transactionCount = 2,
            ),
            DailySummary(
                localDateEpochDay = LocalDate.of(2026, 5, 12).toEpochDay(),
                totalIncome = Money.ZERO,
                // Cross-day refund makes net expense negative
                totalExpense = Money.ofCents(-10_000L),
                netBalance = Money.ofCents(10_000L),
                transactionCount = 1,
            ),
        )
        val buckets = StatsBucketBuilder.buildBuckets(week, daily)
        val chart = StatsTrendChartCalculator.buildChartData(
            period = week,
            buckets = buckets,
            seriesMode = StatsTrendSeriesMode.BOTH,
        )

        assertTrue(chart.hasNonZeroValues)
        assertTrue(chart.axisMinCents < 0L)
        assertTrue(chart.axisMaxCents >= 30_000L)
        assertTrue(chart.zeroLineY in 0.01f..0.99f)
        assertTrue(chart.yAxisTicks.any { it.value.isZero })
        assertTrue(chart.points[0].secondaryY > chart.points[0].primaryY)
        assertTrue(chart.points[0].primaryY > chart.zeroLineY)
        assertTrue(chart.points[1].primaryY < chart.zeroLineY)

        // Switching to INCOME-only rescales out the negative expense range
        val incomeOnly = StatsTrendChartCalculator.buildChartData(
            period = week,
            buckets = buckets,
            seriesMode = StatsTrendSeriesMode.INCOME,
        )
        assertEquals(0L, incomeOnly.axisMinCents)
        assertEquals(0f, incomeOnly.zeroLineY, 0.0001f)

        // Extreme Long values normalize cleanly without overflow or NaN
        val extremeDaily = listOf(
            DailySummary(
                localDateEpochDay = LocalDate.of(2026, 5, 11).toEpochDay(),
                totalIncome = Money.ofCents(Long.MAX_VALUE / 4L),
                totalExpense = Money.ofCents(100_000L),
                netBalance = Money.ofCents(Long.MAX_VALUE / 4L - 100_000L),
                transactionCount = 1,
            ),
        )
        val extremeChart = StatsTrendChartCalculator.buildChartData(
            period = week,
            buckets = StatsBucketBuilder.buildBuckets(week, extremeDaily),
            seriesMode = StatsTrendSeriesMode.BOTH,
        )
        assertTrue(extremeChart.points.all { it.primaryY.isFinite() && it.secondaryY.isFinite() })
        assertTrue(extremeChart.points[0].secondaryY in 0f..1f)
    }

    @Test
    fun selectsNonOverlappingXAxisLabelsAcrossGranularities() {
        val weekLabels = StatsTrendChartCalculator.selectXAxisLabelIndices(StatsGranularity.WEEK, 7)
        assertEquals((0..6).toSet(), weekLabels)

        for (monthDays in 28..31) {
            val monthLabels = StatsTrendChartCalculator.selectXAxisLabelIndices(StatsGranularity.MONTH, monthDays)
            val sortedMonth = monthLabels.sorted()
            assertTrue(0 in monthLabels)
            assertTrue((monthDays - 1) in monthLabels)
            assertTrue(monthLabels.size <= 5)
            val minMonthGap = sortedMonth.zipWithNext { a, b -> b - a }.min()
            assertTrue("Expected min gap >= 4 for $monthDays-day month, got $sortedMonth", minMonthGap >= 4)
        }

        val yearLabels = StatsTrendChartCalculator.selectXAxisLabelIndices(StatsGranularity.YEAR, 12)
        val sortedYear = yearLabels.sorted()
        assertEquals(listOf(0, 3, 6, 9, 11), sortedYear)
        val minYearGap = sortedYear.zipWithNext { a, b -> b - a }.min()
        assertTrue("Expected min gap >= 2 for 12-month year, got $sortedYear", minYearGap >= 2)
    }

    @Test
    fun formatsCompactAxisLabelsWithExactIntegerMath() {
        assertEquals("0", StatsTrendChartCalculator.formatCompactAxisLabel(0L))
        assertEquals("50", StatsTrendChartCalculator.formatCompactAxisLabel(5_000L))
        assertEquals("1.5", StatsTrendChartCalculator.formatCompactAxisLabel(150L))
        assertEquals("1.25", StatsTrendChartCalculator.formatCompactAxisLabel(125L))
        assertEquals("-200", StatsTrendChartCalculator.formatCompactAxisLabel(-20_000L))
        assertEquals("1万", StatsTrendChartCalculator.formatCompactAxisLabel(1_000_000L))
        assertEquals("1.5万", StatsTrendChartCalculator.formatCompactAxisLabel(1_500_000L))
        assertEquals("1.2亿", StatsTrendChartCalculator.formatCompactAxisLabel(12_000_000_000L))
    }

    @Test
    fun hitTestMapsTapCoordinatesAccuratelyForLineAndBarModes() {
        assertNull(StatsTrendChartCalculator.hitTestBucketIndex(50f, 0f, 300f, 0))
        assertNull(StatsTrendChartCalculator.hitTestBucketIndex(50f, 0f, 0f, 7))
        assertEquals(0, StatsTrendChartCalculator.hitTestBucketIndex(150f, 0f, 300f, 1))

        // LINE mode with 7 points over width 600 (step = 100): points at 0, 100, 200, 300, 400, 500, 600
        assertEquals(0, StatsTrendChartCalculator.hitTestBucketIndex(0f, 0f, 600f, 7, StatsTrendChartType.LINE))
        assertEquals(3, StatsTrendChartCalculator.hitTestBucketIndex(310f, 0f, 600f, 7, StatsTrendChartType.LINE))
        assertEquals(6, StatsTrendChartCalculator.hitTestBucketIndex(620f, 0f, 600f, 7, StatsTrendChartType.LINE))

        // BAR mode with 12 slots over width 240 (slot = 20): slot 0=[0..20), slot 11=[220..240]
        assertEquals(0, StatsTrendChartCalculator.hitTestBucketIndex(5f, 0f, 240f, 12, StatsTrendChartType.BAR))
        assertEquals(5, StatsTrendChartCalculator.hitTestBucketIndex(110f, 0f, 240f, 12, StatsTrendChartType.BAR))
        assertEquals(11, StatsTrendChartCalculator.hitTestBucketIndex(240f, 0f, 240f, 12, StatsTrendChartType.BAR))
    }
}
