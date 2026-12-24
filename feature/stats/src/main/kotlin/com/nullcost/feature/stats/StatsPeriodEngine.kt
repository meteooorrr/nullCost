package com.nullcost.feature.stats

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields

/**
 * Pure-Kotlin calendar & multi-period navigation engine supporting ISO weeks (Mon..Sun),
 * calendar months (28/29/30/31 days), and full years (365/366 days) across [MIN_YEAR]..[MAX_YEAR].
 */
object StatsPeriodEngine {
    const val MIN_YEAR: Int = 1970
    const val MAX_YEAR: Int = 2100

    val MIN_DATE: LocalDate = LocalDate.of(MIN_YEAR, 1, 1)
    val MAX_DATE: LocalDate = LocalDate.of(MAX_YEAR, 12, 31)

    /** Builds the canonical [StatsPeriod] for [granularity] containing [date]. */
    fun periodFor(granularity: StatsGranularity, date: LocalDate): StatsPeriod {
        val clamped = clampDate(date)
        return when (granularity) {
            StatsGranularity.WEEK -> weekOf(clamped)
            StatsGranularity.MONTH -> {
                val ym = YearMonth.from(clamped)
                StatsPeriod(
                    granularity = StatsGranularity.MONTH,
                    startDate = ym.atDay(1),
                    endDate = ym.atEndOfMonth(),
                    anchorDate = clamped,
                )
            }

            StatsGranularity.YEAR -> StatsPeriod(
                granularity = StatsGranularity.YEAR,
                startDate = LocalDate.of(clamped.year, 1, 1),
                endDate = LocalDate.of(clamped.year, 12, 31),
                anchorDate = clamped,
            )
        }
    }

    /** Returns the ISO Monday..Sunday week containing [date]. */
    fun weekOf(date: LocalDate): StatsPeriod {
        val clamped = clampDate(date)
        val monday = clamped.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val sunday = monday.plusDays(6L)
        return StatsPeriod(
            granularity = StatsGranularity.WEEK,
            startDate = monday,
            endDate = sunday,
            anchorDate = clamped,
        )
    }

    /** Returns the calendar month period for ([year], [month]), preserving [preferredDayOfMonth] when possible. */
    fun monthOf(year: Int, month: Int, preferredDayOfMonth: Int = 1): StatsPeriod {
        val clampedYear = year.coerceIn(MIN_YEAR, MAX_YEAR)
        val clampedMonth = month.coerceIn(1, 12)
        val ym = YearMonth.of(clampedYear, clampedMonth)
        val anchorDay = preferredDayOfMonth.coerceIn(1, ym.lengthOfMonth())
        return StatsPeriod(
            granularity = StatsGranularity.MONTH,
            startDate = ym.atDay(1),
            endDate = ym.atEndOfMonth(),
            anchorDate = ym.atDay(anchorDay),
        )
    }

    /** Returns the calendar year period for [year], preserving [preferredMonth]/[preferredDayOfMonth] when possible. */
    fun yearOf(year: Int, preferredMonth: Int = 1, preferredDayOfMonth: Int = 1): StatsPeriod {
        val clampedYear = year.coerceIn(MIN_YEAR, MAX_YEAR)
        val clampedMonth = preferredMonth.coerceIn(1, 12)
        val ym = YearMonth.of(clampedYear, clampedMonth)
        val anchorDay = preferredDayOfMonth.coerceIn(1, ym.lengthOfMonth())
        return StatsPeriod(
            granularity = StatsGranularity.YEAR,
            startDate = LocalDate.of(clampedYear, 1, 1),
            endDate = LocalDate.of(clampedYear, 12, 31),
            anchorDate = ym.atDay(anchorDay),
        )
    }

    /**
     * Returns the ISO-8601 week period for ([isoWeekYear], [weekNumber]),
     * clamping [weekNumber] to `1..isoWeeksInYear(isoWeekYear)`.
     */
    fun isoWeekOf(isoWeekYear: Int, weekNumber: Int): StatsPeriod {
        val clampedYear = isoWeekYear.coerceIn(MIN_YEAR, MAX_YEAR)
        val maxWeeks = isoWeeksInYear(clampedYear)
        val clampedWeek = weekNumber.coerceIn(1, maxWeeks)
        // Jan 4 is always inside ISO week 1 of its calendar year.
        val week1Monday = LocalDate.of(clampedYear, 1, 4)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val targetMonday = week1Monday.plusWeeks((clampedWeek - 1).toLong())
        val targetSunday = targetMonday.plusDays(6L)
        val anchor = clampDate(
            if (targetMonday.year == clampedYear) targetMonday else targetSunday,
        ).coerceInRange(targetMonday, targetSunday)
        return StatsPeriod(
            granularity = StatsGranularity.WEEK,
            startDate = targetMonday,
            endDate = targetSunday,
            anchorDate = anchor,
        )
    }

    /** Returns 52 or 53 according to ISO-8601 week-year rules (Dec 28 is always in the final ISO week). */
    fun isoWeeksInYear(isoWeekYear: Int): Int {
        val clampedYear = isoWeekYear.coerceIn(MIN_YEAR, MAX_YEAR)
        return LocalDate.of(clampedYear, 12, 28).get(WeekFields.ISO.weekOfWeekBasedYear())
    }

    /**
     * Returns every ISO week overlapping ([year], [month]) in chronological order.
     * Anchors each week on the earliest date within that month so switching back to MONTH stays cohesive.
     */
    fun weeksForMonth(year: Int, month: Int): List<StatsPeriod> {
        val clampedYear = year.coerceIn(MIN_YEAR, MAX_YEAR)
        val clampedMonth = month.coerceIn(1, 12)
        val ym = YearMonth.of(clampedYear, clampedMonth)
        val monthStart = ym.atDay(1)
        val monthEnd = ym.atEndOfMonth()

        val result = mutableListOf<StatsPeriod>()
        var cursorMonday = monthStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        while (!cursorMonday.isAfter(monthEnd)) {
            val sunday = cursorMonday.plusDays(6L)
            val anchor = if (cursorMonday.isBefore(monthStart)) monthStart else cursorMonday
            result += StatsPeriod(
                granularity = StatsGranularity.WEEK,
                startDate = cursorMonday,
                endDate = sunday,
                anchorDate = anchor,
            )
            cursorMonday = cursorMonday.plusWeeks(1L)
        }
        return result
    }

    /** Switches [current] to [target] granularity while preserving [current]'s anchor date. */
    fun switchGranularity(current: StatsPeriod, target: StatsGranularity): StatsPeriod =
        if (current.granularity == target) {
            current
        } else {
            periodFor(granularity = target, date = current.anchorDate)
        }

    /** Steps [period] forward or backward by [delta] units, safely clamped within [MIN_YEAR]..[MAX_YEAR]. */
    fun step(period: StatsPeriod, delta: Long): StatsPeriod {
        if (delta == 0L) return period
        return when (period.granularity) {
            StatsGranularity.WEEK -> stepWeek(period = period, delta = delta)
            StatsGranularity.MONTH -> stepMonth(period = period, delta = delta)
            StatsGranularity.YEAR -> stepYear(period = period, delta = delta)
        }
    }

    fun previousPeriod(period: StatsPeriod): StatsPeriod = step(period, -1L)

    fun nextPeriod(period: StatsPeriod): StatsPeriod = step(period, 1L)

    /**
     * Returns the year-over-year comparison period (1 year earlier) for F-014 trend & YoY calculations,
     * or `null` if stepping back one year would go below [MIN_YEAR].
     * For [StatsGranularity.WEEK], matches the same ISO week number in `isoWeekYear - 1`
     * (clamping ISO week 53 to week 52 if the prior year has 52 ISO weeks).
     */
    fun yearOverYearPeriod(period: StatsPeriod): StatsPeriod? = when (period.granularity) {
        StatsGranularity.YEAR -> {
            val priorYear = period.startDate.year - 1
            if (priorYear < MIN_YEAR) {
                null
            } else {
                yearOf(
                    year = priorYear,
                    preferredMonth = period.anchorDate.monthValue,
                    preferredDayOfMonth = period.anchorDate.dayOfMonth,
                )
            }
        }

        StatsGranularity.MONTH -> {
            val priorYear = period.startDate.year - 1
            if (priorYear < MIN_YEAR) {
                null
            } else {
                monthOf(
                    year = priorYear,
                    month = period.startDate.monthValue,
                    preferredDayOfMonth = period.anchorDate.dayOfMonth,
                )
            }
        }

        StatsGranularity.WEEK -> {
            val priorIsoYear = period.isoWeekYear - 1
            if (priorIsoYear < MIN_YEAR) {
                null
            } else {
                isoWeekOf(
                    isoWeekYear = priorIsoYear,
                    weekNumber = period.isoWeekNumber,
                )
            }
        }
    }

    /**
     * Builds the descending list of quick-jump years covering [today], [selectedYear], and [bounds].
     */
    fun selectableYears(
        bounds: StatsActiveDateBounds,
        today: LocalDate,
        selectedYear: Int,
    ): List<Int> {
        val candidates = listOfNotNull(
            today.year,
            selectedYear,
            bounds.minYear,
            bounds.maxYear,
        ).map { it.coerceIn(MIN_YEAR, MAX_YEAR) }
        val minYear = candidates.min()
        val maxYear = candidates.max()
        return (maxYear downTo minYear).toList()
    }
}

private fun stepWeek(period: StatsPeriod, delta: Long): StatsPeriod {
    val targetMonday = period.startDate.plusWeeks(delta)
    val targetSunday = targetMonday.plusDays(6L)
    val minWeek = StatsPeriodEngine.weekOf(StatsPeriodEngine.MIN_DATE)
    val maxWeek = StatsPeriodEngine.weekOf(StatsPeriodEngine.MAX_DATE)
    return when {
        targetMonday.isBefore(minWeek.startDate) -> minWeek
        targetMonday.isAfter(maxWeek.startDate) -> maxWeek
        else -> {
            val anchorOffset = period.anchorDate.toEpochDay() - period.startDate.toEpochDay()
            val targetAnchor = clampDate(targetMonday.plusDays(anchorOffset))
                .coerceInRange(targetMonday, targetSunday)
            StatsPeriod(
                granularity = StatsGranularity.WEEK,
                startDate = targetMonday,
                endDate = targetSunday,
                anchorDate = targetAnchor,
            )
        }
    }
}

private fun stepMonth(period: StatsPeriod, delta: Long): StatsPeriod {
    val currentYm = YearMonth.from(period.startDate)
    val shiftedYm = currentYm.plusMonths(delta)
    val minYearMonth = YearMonth.of(StatsPeriodEngine.MIN_YEAR, 1)
    val maxYearMonth = YearMonth.of(StatsPeriodEngine.MAX_YEAR, 12)
    val clampedYm = when {
        shiftedYm.isBefore(minYearMonth) -> minYearMonth
        shiftedYm.isAfter(maxYearMonth) -> maxYearMonth
        else -> shiftedYm
    }
    return StatsPeriodEngine.monthOf(
        year = clampedYm.year,
        month = clampedYm.monthValue,
        preferredDayOfMonth = period.anchorDate.dayOfMonth,
    )
}

private fun stepYear(period: StatsPeriod, delta: Long): StatsPeriod {
    val targetYear = (period.startDate.year.toLong() + delta)
        .coerceIn(StatsPeriodEngine.MIN_YEAR.toLong(), StatsPeriodEngine.MAX_YEAR.toLong())
        .toInt()
    return StatsPeriodEngine.yearOf(
        year = targetYear,
        preferredMonth = period.anchorDate.monthValue,
        preferredDayOfMonth = period.anchorDate.dayOfMonth,
    )
}

private fun clampDate(date: LocalDate): LocalDate = when {
    date.isBefore(StatsPeriodEngine.MIN_DATE) -> StatsPeriodEngine.MIN_DATE
    date.isAfter(StatsPeriodEngine.MAX_DATE) -> StatsPeriodEngine.MAX_DATE
    else -> date
}

private fun LocalDate.coerceInRange(start: LocalDate, end: LocalDate): LocalDate = when {
    isBefore(start) -> start
    isAfter(end) -> end
    else -> this
}
