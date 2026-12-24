package com.nullcost.feature.stats

import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * Pure-Kotlin exact integer-cent bucket builder aggregating [DailySummary] entries
 * into chronological daily (WEEK/MONTH) or monthly (YEAR) buckets.
 */
object StatsBucketBuilder {
    /**
     * Builds exact integer-cent sub-period buckets for [period] from [dailySummaries]:
     * - [StatsGranularity.WEEK]: 7 chronological daily buckets (Mon..Sun)
     * - [StatsGranularity.MONTH]: 28..31 chronological daily buckets (1..end of month)
     * - [StatsGranularity.YEAR]: 12 chronological monthly buckets (Jan..Dec)
     */
    fun buildBuckets(
        period: StatsPeriod,
        dailySummaries: List<DailySummary>,
    ): List<StatsPeriodBucket> = when (period.granularity) {
        StatsGranularity.WEEK,
        StatsGranularity.MONTH,
        -> buildDailyBuckets(period = period, dailySummaries = dailySummaries)

        StatsGranularity.YEAR -> buildMonthlyBuckets(period = period, dailySummaries = dailySummaries)
    }
}

private fun buildDailyBuckets(
    period: StatsPeriod,
    dailySummaries: List<DailySummary>,
): List<StatsPeriodBucket> {
    val dayCount = period.dayCount
    val startEpochDay = period.startEpochDay
    val incomeByDay = LongArray(dayCount)
    val expenseByDay = LongArray(dayCount)
    val countByDay = IntArray(dayCount)

    for (day in dailySummaries) {
        if (day.localDateEpochDay in startEpochDay..period.endEpochDay) {
            val idx = (day.localDateEpochDay - startEpochDay).toInt()
            incomeByDay[idx] = Math.addExact(incomeByDay[idx], day.totalIncome.cents)
            expenseByDay[idx] = Math.addExact(expenseByDay[idx], day.totalExpense.cents)
            countByDay[idx] = Math.addExact(countByDay[idx], day.transactionCount)
        }
    }

    val result = ArrayList<StatsPeriodBucket>(dayCount)
    for (idx in 0 until dayCount) {
        val cursor = period.startDate.plusDays(idx.toLong())
        val income = Money.ofCents(incomeByDay[idx])
        val expense = Money.ofCents(expenseByDay[idx])
        val count = countByDay[idx]
        val periodSummary = if (count == 0 && income.isZero && expense.isZero) {
            StatsUiState.ZERO_PERIOD_SUMMARY
        } else {
            PeriodSummary(
                totalIncome = income,
                totalExpense = expense,
                netBalance = income - expense,
                transactionCount = count,
            )
        }
        val shortLabel = if (period.granularity == StatsGranularity.WEEK) {
            dayOfWeekShortChinese(cursor.dayOfWeek)
        } else {
            "${cursor.dayOfMonth}日"
        }
        val label = if (period.granularity == StatsGranularity.WEEK) {
            "${cursor.monthValue}月${cursor.dayOfMonth}日 ${dayOfWeekShortChinese(cursor.dayOfWeek)}"
        } else {
            "${cursor.monthValue}月${cursor.dayOfMonth}日"
        }
        result += StatsPeriodBucket(
            key = cursor.toString(),
            label = label,
            shortLabel = shortLabel,
            startDate = cursor,
            endDate = cursor,
            summary = periodSummary,
        )
    }
    return result
}

private fun buildMonthlyBuckets(
    period: StatsPeriod,
    dailySummaries: List<DailySummary>,
): List<StatsPeriodBucket> {
    val year = period.startDate.year
    val incomeByMonth = LongArray(12)
    val expenseByMonth = LongArray(12)
    val countByMonth = IntArray(12)

    for (day in dailySummaries) {
        if (day.localDateEpochDay in period.startEpochDay..period.endEpochDay) {
            val date = LocalDate.ofEpochDay(day.localDateEpochDay)
            if (date.year == year) {
                val idx = date.monthValue - 1
                incomeByMonth[idx] = Math.addExact(incomeByMonth[idx], day.totalIncome.cents)
                expenseByMonth[idx] = Math.addExact(expenseByMonth[idx], day.totalExpense.cents)
                countByMonth[idx] = Math.addExact(countByMonth[idx], day.transactionCount)
            }
        }
    }

    return (1..12).map { month ->
        val ym = YearMonth.of(year, month)
        val idx = month - 1
        val income = Money.ofCents(incomeByMonth[idx])
        val expense = Money.ofCents(expenseByMonth[idx])
        StatsPeriodBucket(
            key = "$year-${month.padTwo()}",
            label = "${month}月",
            shortLabel = "${month}月",
            startDate = ym.atDay(1),
            endDate = ym.atEndOfMonth(),
            summary = PeriodSummary(
                totalIncome = income,
                totalExpense = expense,
                netBalance = income - expense,
                transactionCount = countByMonth[idx],
            ),
        )
    }
}

private fun dayOfWeekShortChinese(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}
