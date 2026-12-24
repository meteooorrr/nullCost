package com.nullcost.feature.stats

import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsPeriodEngineTest {
    @Test
    fun handlesCrossYearWeeksAccurately() {
        val cross2024To2025 = StatsPeriodEngine.weekOf(LocalDate.of(2024, 12, 31))
        assertEquals(StatsGranularity.WEEK, cross2024To2025.granularity)
        assertEquals(LocalDate.of(2024, 12, 30), cross2024To2025.startDate)
        assertEquals(LocalDate.of(2025, 1, 5), cross2024To2025.endDate)
        assertEquals(DayOfWeek.MONDAY, cross2024To2025.startDate.dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, cross2024To2025.endDate.dayOfWeek)
        assertEquals(7, cross2024To2025.dayCount)
        assertTrue(cross2024To2025.isCrossYear)
        assertEquals(2025, cross2024To2025.isoWeekYear)
        assertEquals(1, cross2024To2025.isoWeekNumber)
        assertEquals("2024.12.30 - 2025.01.05", cross2024To2025.label)
        assertEquals("stats_2025_W01", cross2024To2025.exportSlug)

        val cross2025To2026 = StatsPeriodEngine.weekOf(LocalDate.of(2026, 1, 2))
        assertEquals(LocalDate.of(2025, 12, 29), cross2025To2026.startDate)
        assertEquals(LocalDate.of(2026, 1, 4), cross2025To2026.endDate)
        assertTrue(cross2025To2026.isCrossYear)
        assertEquals(2026, cross2025To2026.isoWeekYear)
        assertEquals(1, cross2025To2026.isoWeekNumber)
        assertEquals("2025.12.29 - 2026.01.04", cross2025To2026.label)

        // ISO 53-week years: 2020 and 2026 both have 53 ISO weeks; 2024 and 2025 have 52.
        assertEquals(53, StatsPeriodEngine.isoWeeksInYear(2020))
        assertEquals(52, StatsPeriodEngine.isoWeeksInYear(2024))
        assertEquals(52, StatsPeriodEngine.isoWeeksInYear(2025))
        assertEquals(53, StatsPeriodEngine.isoWeeksInYear(2026))

        val week53Of2020 = StatsPeriodEngine.isoWeekOf(2020, 53)
        assertEquals(LocalDate.of(2020, 12, 28), week53Of2020.startDate)
        assertEquals(LocalDate.of(2021, 1, 3), week53Of2020.endDate)
        assertTrue(week53Of2020.isCrossYear)

        // YoY of 2020-W53 clamps cleanly to 2019-W52 (2019 has 52 ISO weeks).
        val yoyOfWeek53 = week53Of2020.yearOverYearPeriod()
        assertNotNull(yoyOfWeek53)
        assertEquals(2019, yoyOfWeek53!!.isoWeekYear)
        assertEquals(52, yoyOfWeek53.isoWeekNumber)
    }

    @Test
    fun handlesLeapYearsAndNonLeapYearsCorrectly() {
        val feb2020 = StatsPeriodEngine.monthOf(2020, 2, preferredDayOfMonth = 31)
        assertEquals(LocalDate.of(2020, 2, 1), feb2020.startDate)
        assertEquals(LocalDate.of(2020, 2, 29), feb2020.endDate)
        assertEquals(LocalDate.of(2020, 2, 29), feb2020.anchorDate)
        assertEquals(29, feb2020.dayCount)
        assertEquals("2020年2月", feb2020.label)
        assertEquals("stats_2020_02", feb2020.exportSlug)

        val feb2024 = StatsPeriodEngine.monthOf(2024, 2, preferredDayOfMonth = 29)
        assertEquals(29, feb2024.dayCount)
        assertEquals(LocalDate.of(2024, 2, 29), feb2024.endDate)

        // Stepping from leap Feb 2024 to non-leap Feb 2025 via YoY or year step clamps anchor to Feb 28.
        val feb2025 = StatsPeriodEngine.step(feb2024, 12L)
        assertEquals(LocalDate.of(2025, 2, 1), feb2025.startDate)
        assertEquals(LocalDate.of(2025, 2, 28), feb2025.endDate)
        assertEquals(LocalDate.of(2025, 2, 28), feb2025.anchorDate)
        assertEquals(28, feb2025.dayCount)

        val leapYear2024 = StatsPeriodEngine.yearOf(2024, preferredMonth = 2, preferredDayOfMonth = 29)
        assertEquals(366, leapYear2024.dayCount)
        assertEquals(LocalDate.of(2024, 2, 29), leapYear2024.anchorDate)

        val nonLeapYear2025 = leapYear2024.nextPeriod()
        assertEquals(365, nonLeapYear2025.dayCount)
        assertEquals(LocalDate.of(2025, 2, 28), nonLeapYear2025.anchorDate)
        assertEquals("2025年", nonLeapYear2025.label)
        assertEquals("stats_2025", nonLeapYear2025.exportSlug)

        val yoyLeap = leapYear2024.yearOverYearPeriod()
        assertEquals(LocalDate.of(2023, 1, 1), yoyLeap?.startDate)
        assertEquals(LocalDate.of(2023, 12, 31), yoyLeap?.endDate)
        assertEquals(365, yoyLeap?.dayCount)
    }

    @Test
    fun switchGranularityPreservesHistoricalAnchorCohesively() {
        val month2023May = StatsPeriodEngine.monthOf(2023, 5, preferredDayOfMonth = 15)
        val year2023 = StatsPeriodEngine.switchGranularity(month2023May, StatsGranularity.YEAR)
        assertEquals(StatsGranularity.YEAR, year2023.granularity)
        assertEquals(LocalDate.of(2023, 1, 1), year2023.startDate)
        assertEquals(LocalDate.of(2023, 12, 31), year2023.endDate)
        assertEquals(LocalDate.of(2023, 5, 15), year2023.anchorDate)

        val weekIn2023May = StatsPeriodEngine.switchGranularity(year2023, StatsGranularity.WEEK)
        assertEquals(StatsGranularity.WEEK, weekIn2023May.granularity)
        assertEquals(LocalDate.of(2023, 5, 15), weekIn2023May.startDate)
        assertEquals(LocalDate.of(2023, 5, 21), weekIn2023May.endDate)
        assertEquals(LocalDate.of(2023, 5, 15), weekIn2023May.anchorDate)

        val backToMonth = StatsPeriodEngine.switchGranularity(weekIn2023May, StatsGranularity.MONTH)
        assertEquals(month2023May, backToMonth)
    }

    @Test
    fun weeksForMonthCoversAllDaysAndAnchorsInsideRequestedMonth() {
        val dec2024Weeks = StatsPeriodEngine.weeksForMonth(2024, 12)
        assertEquals(6, dec2024Weeks.size)
        assertEquals(LocalDate.of(2024, 11, 25), dec2024Weeks.first().startDate)
        assertEquals(LocalDate.of(2024, 12, 1), dec2024Weeks.first().anchorDate)
        assertEquals(LocalDate.of(2024, 12, 30), dec2024Weeks.last().startDate)
        assertEquals(LocalDate.of(2025, 1, 5), dec2024Weeks.last().endDate)
        assertEquals(LocalDate.of(2024, 12, 30), dec2024Weeks.last().anchorDate)

        val jan2025Weeks = StatsPeriodEngine.weeksForMonth(2025, 1)
        assertEquals(LocalDate.of(2024, 12, 30), jan2025Weeks.first().startDate)
        assertEquals(LocalDate.of(2025, 1, 1), jan2025Weeks.first().anchorDate)
    }

    @Test
    fun boundsClampingPreventsOutOfRangeStepping() {
        val minYear = StatsPeriodEngine.yearOf(StatsPeriodEngine.MIN_YEAR)
        assertFalse(minYear.canStepPrevious)
        assertTrue(minYear.canStepNext)
        assertEquals(minYear, minYear.previousPeriod())
        assertNull(minYear.yearOverYearPeriod())

        val maxYear = StatsPeriodEngine.yearOf(StatsPeriodEngine.MAX_YEAR)
        assertTrue(maxYear.canStepPrevious)
        assertFalse(maxYear.canStepNext)
        assertEquals(maxYear, maxYear.nextPeriod())

        val selectable = StatsPeriodEngine.selectableYears(
            bounds = StatsActiveDateBounds(
                minDate = LocalDate.of(2018, 3, 1),
                maxDate = LocalDate.of(2026, 5, 20),
            ),
            today = LocalDate.of(2026, 5, 20),
            selectedYear = 2021,
        )
        assertEquals(listOf(2026, 2025, 2024, 2023, 2022, 2021, 2020, 2019, 2018), selectable)
    }

    @Test
    fun buildBucketsProducesExactDailyAndMonthlyIntegerCentAggregations() {
        val leapFeb = StatsPeriodEngine.monthOf(2024, 2)
        val dailyInputs = listOf(
            DailySummary(
                localDateEpochDay = LocalDate.of(2024, 2, 1).toEpochDay(),
                totalIncome = Money.ofCents(100_000L),
                totalExpense = Money.ofCents(23_450L),
                netBalance = Money.ofCents(76_550L),
                transactionCount = 3,
            ),
            DailySummary(
                localDateEpochDay = LocalDate.of(2024, 2, 29).toEpochDay(),
                totalIncome = Money.ZERO,
                // Cross-day refund on leap day
                totalExpense = Money.ofCents(-5_000L),
                netBalance = Money.ofCents(5_000L),
                transactionCount = 1,
            ),
            // Out-of-period record should be ignored
            DailySummary(
                localDateEpochDay = LocalDate.of(2024, 3, 1).toEpochDay(),
                totalIncome = Money.ofCents(999_999L),
                totalExpense = Money.ofCents(888_888L),
                netBalance = Money.ofCents(111_111L),
                transactionCount = 9,
            ),
        )

        val febBuckets = StatsBucketBuilder.buildBuckets(leapFeb, dailyInputs)
        assertEquals(29, febBuckets.size)
        assertEquals(Money.ofCents(23_450L), febBuckets[0].summary.totalExpense)
        assertEquals(Money.ofCents(-5_000L), febBuckets[28].summary.totalExpense)
        assertEquals("2月29日", febBuckets[28].label)
        assertEquals(2, febBuckets.count { it.hasActivity })

        val year2024 = StatsPeriodEngine.yearOf(2024)
        val yearBuckets = StatsBucketBuilder.buildBuckets(year2024, dailyInputs)
        assertEquals(12, yearBuckets.size)
        // Feb bucket sums Feb 1 (+23450) + Feb 29 (-5000) = 18450 net expense.
        val febYearBucket = yearBuckets[1]
        assertEquals("2024-02", febYearBucket.key)
        assertEquals(Money.ofCents(100_000L), febYearBucket.summary.totalIncome)
        assertEquals(Money.ofCents(18_450L), febYearBucket.summary.totalExpense)
        assertEquals(Money.ofCents(81_550L), febYearBucket.summary.netBalance)
        assertEquals(4, febYearBucket.summary.transactionCount)
        assertEquals(Money.ofCents(888_888L), yearBuckets[2].summary.totalExpense)
    }

    @Test
    fun buildDailyBucketsAccumulatesDuplicateEpochDaysSafely() {
        val targetDate = LocalDate.of(2026, 5, 12)
        val epochDay = targetDate.toEpochDay()
        val duplicates = listOf(
            DailySummary(
                localDateEpochDay = epochDay,
                totalIncome = Money.ofCents(10_000L),
                totalExpense = Money.ofCents(4_500L),
                netBalance = Money.ofCents(5_500L),
                transactionCount = 2,
            ),
            DailySummary(
                localDateEpochDay = epochDay,
                totalIncome = Money.ofCents(25_000L),
                totalExpense = Money.ofCents(1_500L),
                netBalance = Money.ofCents(23_500L),
                transactionCount = 3,
            ),
        )

        val weekBuckets = StatsBucketBuilder.buildBuckets(StatsPeriodEngine.weekOf(targetDate), duplicates)
        assertEquals(7, weekBuckets.size)
        val tueBucket = weekBuckets[1]
        assertEquals(Money.ofCents(35_000L), tueBucket.summary.totalIncome)
        assertEquals(Money.ofCents(6_000L), tueBucket.summary.totalExpense)
        assertEquals(Money.ofCents(29_000L), tueBucket.summary.netBalance)
        assertEquals(5, tueBucket.summary.transactionCount)

        val monthBuckets = StatsBucketBuilder.buildBuckets(StatsPeriodEngine.monthOf(2026, 5), duplicates)
        assertEquals(31, monthBuckets.size)
        val day12Bucket = monthBuckets[11]
        assertEquals(tueBucket.summary, day12Bucket.summary)
    }
}
