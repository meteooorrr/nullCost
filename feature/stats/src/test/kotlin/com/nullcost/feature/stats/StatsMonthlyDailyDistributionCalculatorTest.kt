package com.nullcost.feature.stats

import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsMonthlyDailyDistributionCalculatorTest {
    @Test
    fun alignsCalendarGridToMondayThroughSundayAcrossStandardLeapAndSixWeekMonths() {
        // 2026-05 starts Friday -> 4 leading empty, 31 days, 0 trailing -> 5 weeks x 7
        val may2026 = StatsPeriodEngine.monthOf(2026, 5)
        val mayDist = StatsMonthlyDailyDistributionCalculator.build(
            period = may2026,
            buckets = StatsBucketBuilder.buildBuckets(may2026, emptyList()),
            metric = StatsDailyDistributionMetric.EXPENSE,
            today = LocalDate.of(2026, 5, 15),
        )
        assertEquals(4, mayDist.leadingEmptySlots)
        assertEquals(0, mayDist.trailingEmptySlots)
        assertEquals(31, mayDist.cells.size)
        assertEquals(5, mayDist.weeks.size)
        assertTrue(mayDist.weeks.all { it.size == 7 })
        assertNull(mayDist.weeks[0][3])
        assertEquals(1, mayDist.weeks[0][4]?.dayOfMonth)
        assertEquals(31, mayDist.weeks[4][6]?.dayOfMonth)
        assertTrue(mayDist.cells[14].isToday)

        // 2024-02 leap year starts Thursday -> 3 leading, 29 days, 3 trailing -> 5 weeks x 7
        val feb2024 = StatsPeriodEngine.monthOf(2024, 2)
        val febDist = StatsMonthlyDailyDistributionCalculator.build(
            period = feb2024,
            buckets = StatsBucketBuilder.buildBuckets(feb2024, emptyList()),
            metric = StatsDailyDistributionMetric.EXPENSE,
            today = LocalDate.of(2026, 5, 15),
        )
        assertEquals(3, febDist.leadingEmptySlots)
        assertEquals(3, febDist.trailingEmptySlots)
        assertEquals(29, febDist.cells.size)
        assertEquals(5, febDist.weeks.size)

        // 2021-02 starts Monday -> 0 leading, 28 days, 0 trailing -> 4 weeks x 7
        val feb2021 = StatsPeriodEngine.monthOf(2021, 2)
        val feb2021Dist = StatsMonthlyDailyDistributionCalculator.build(
            period = feb2021,
            buckets = StatsBucketBuilder.buildBuckets(feb2021, emptyList()),
            metric = StatsDailyDistributionMetric.EXPENSE,
            today = LocalDate.of(2026, 5, 15),
        )
        assertEquals(0, feb2021Dist.leadingEmptySlots)
        assertEquals(0, feb2021Dist.trailingEmptySlots)
        assertEquals(4, feb2021Dist.weeks.size)

        // 2026-03 starts Sunday -> 6 leading, 31 days, 5 trailing -> 6 weeks x 7
        val mar2026 = StatsPeriodEngine.monthOf(2026, 3)
        val marDist = StatsMonthlyDailyDistributionCalculator.build(
            period = mar2026,
            buckets = StatsBucketBuilder.buildBuckets(mar2026, emptyList()),
            metric = StatsDailyDistributionMetric.EXPENSE,
            today = LocalDate.of(2026, 5, 15),
        )
        assertEquals(6, marDist.leadingEmptySlots)
        assertEquals(5, marDist.trailingEmptySlots)
        assertEquals(6, marDist.weeks.size)
    }

    @Test
    fun computesExactIntegerQuartileIntensityBucketsIncludingOverflowBoundaries() {
        val calc = StatsMonthlyDailyDistributionCalculator
        assertEquals(StatsHeatmapIntensity.NONE, calc.computeIntensity(0L, 10_000L))
        assertEquals(StatsHeatmapIntensity.NONE, calc.computeIntensity(1_000L, 0L))
        assertEquals(StatsHeatmapIntensity.LEVEL_1, calc.computeIntensity(1L, 10_000L))
        assertEquals(StatsHeatmapIntensity.LEVEL_1, calc.computeIntensity(2_500L, 10_000L))
        assertEquals(StatsHeatmapIntensity.LEVEL_2, calc.computeIntensity(2_501L, 10_000L))
        assertEquals(StatsHeatmapIntensity.LEVEL_2, calc.computeIntensity(5_000L, 10_000L))
        assertEquals(StatsHeatmapIntensity.LEVEL_3, calc.computeIntensity(5_001L, 10_000L))
        assertEquals(StatsHeatmapIntensity.LEVEL_3, calc.computeIntensity(7_500L, 10_000L))
        assertEquals(StatsHeatmapIntensity.LEVEL_4, calc.computeIntensity(7_501L, 10_000L))
        assertEquals(StatsHeatmapIntensity.LEVEL_4, calc.computeIntensity(10_000L, 10_000L))

        // Extreme Long boundaries must not overflow
        val hugeMax = Long.MAX_VALUE / 2L
        assertEquals(StatsHeatmapIntensity.LEVEL_4, calc.computeIntensity(hugeMax, hugeMax))
        assertEquals(StatsHeatmapIntensity.LEVEL_2, calc.computeIntensity(hugeMax / 2L, hugeMax))
        assertEquals(StatsHeatmapIntensity.LEVEL_4, calc.computeIntensity(Long.MIN_VALUE, Long.MIN_VALUE))
    }

    @Test
    fun handlesEmptyMonthExpenseIncomeNetBalanceAndNegativeRefundDays() {
        val may2026 = StatsPeriodEngine.monthOf(2026, 5)

        val emptyDist = StatsMonthlyDailyDistributionCalculator.build(
            period = may2026,
            buckets = StatsBucketBuilder.buildBuckets(may2026, emptyList()),
            metric = StatsDailyDistributionMetric.EXPENSE,
            today = LocalDate.of(2026, 5, 15),
        )
        assertFalse(emptyDist.hasAnyNonZeroMetric)
        assertEquals(Money.ZERO, emptyDist.maxMagnitude)
        assertNull(emptyDist.peakCell)
        assertEquals(0, emptyDist.activeDayCount)
        assertTrue(emptyDist.cells.all { it.intensity == StatsHeatmapIntensity.NONE })
        assertTrue(emptyDist.barYAxisTicks.isNotEmpty())

        val dailies = listOf(
            dailySummary(LocalDate.of(2026, 5, 1), expenseCents = 2_500L, incomeCents = 0L, count = 1),
            dailySummary(LocalDate.of(2026, 5, 5), expenseCents = 10_000L, incomeCents = 3_000L, count = 2),
            dailySummary(LocalDate.of(2026, 5, 10), expenseCents = -4_000L, incomeCents = 20_000L, count = 2),
        )
        val buckets = StatsBucketBuilder.buildBuckets(may2026, dailies)

        // EXPENSE metric: max magnitude = 10_000, day 1 = 25% (LEVEL_1), day 5 = 100% (LEVEL_4), day 10 = -40% (NEGATIVE, LEVEL_2)
        val expDist = StatsMonthlyDailyDistributionCalculator.build(
            period = may2026,
            buckets = buckets,
            metric = StatsDailyDistributionMetric.EXPENSE,
            today = LocalDate.of(2026, 5, 15),
        )
        assertTrue(expDist.hasAnyNonZeroMetric)
        assertEquals(3, expDist.activeDayCount)
        assertEquals(Money.ofCents(10_000L), expDist.maxMagnitude)
        assertEquals(5, expDist.peakCell?.dayOfMonth)
        assertEquals(StatsHeatmapIntensity.LEVEL_1, expDist.cells[0].intensity)
        assertEquals(StatsHeatmapIntensity.LEVEL_4, expDist.cells[4].intensity)
        assertEquals(StatsDailySign.NEGATIVE, expDist.cells[9].sign)
        assertEquals(StatsHeatmapIntensity.LEVEL_2, expDist.cells[9].intensity)
        assertTrue(expDist.barAxisMinCents < 0L)
        assertTrue(expDist.barZeroLineY in 0.01f..0.99f)

        // NET_BALANCE metric: day 5 = -7_000 (NEGATIVE), day 10 = +24_000 (POSITIVE, peak)
        val netDist = StatsMonthlyDailyDistributionCalculator.build(
            period = may2026,
            buckets = buckets,
            metric = StatsDailyDistributionMetric.NET_BALANCE,
            today = LocalDate.of(2026, 5, 15),
        )
        assertEquals(10, netDist.peakCell?.dayOfMonth)
        assertEquals(StatsDailySign.NEGATIVE, netDist.cells[4].sign)
        assertEquals(Money.ofCents(-7_000L), netDist.cells[4].metricAmount)
        assertEquals(StatsDailySign.POSITIVE, netDist.cells[9].sign)
        assertEquals(Money.ofCents(24_000L), netDist.cells[9].metricAmount)
        assertTrue(netDist.barAxisMinCents < 0L && netDist.barAxisMaxCents > 0L)
    }

    @Test
    fun hitTestDayIndexMapsEdgesAndRejectsInvalidGeometry() {
        assertNull(StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(10f, 0f, 31))
        assertNull(StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(10f, 310f, 0))
        assertEquals(0, StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(0f, 310f, 31))
        assertEquals(0, StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(-10f, 310f, 31))
        assertEquals(15, StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(155f, 310f, 31))
        assertEquals(30, StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(310f, 310f, 31))
        assertEquals(30, StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(500f, 310f, 31))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonMonthGranularity() {
        val year2026 = StatsPeriodEngine.yearOf(2026)
        StatsMonthlyDailyDistributionCalculator.build(
            period = year2026,
            buckets = emptyList(),
            metric = StatsDailyDistributionMetric.EXPENSE,
            today = LocalDate.of(2026, 5, 15),
        )
    }

    private fun dailySummary(
        date: LocalDate,
        expenseCents: Long,
        incomeCents: Long,
        count: Int,
    ): DailySummary = DailySummary(
        localDateEpochDay = date.toEpochDay(),
        totalIncome = Money.ofCents(incomeCents),
        totalExpense = Money.ofCents(expenseCents),
        netBalance = Money.ofCents(incomeCents - expenseCents),
        transactionCount = count,
    )
}
