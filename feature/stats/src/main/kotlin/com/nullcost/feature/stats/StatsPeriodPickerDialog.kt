package com.nullcost.feature.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.NullCostTheme
import java.time.LocalDate
import java.time.YearMonth

const val STATS_PICKER_DIALOG_TAG: String = "stats_picker_dialog"
const val STATS_PICKER_PREV_YEAR_TAG: String = "stats_picker_prev_year"
const val STATS_PICKER_NEXT_YEAR_TAG: String = "stats_picker_next_year"
const val STATS_PICKER_YEAR_TEXT_TAG: String = "stats_picker_year_text"
const val STATS_PICKER_TODAY_TAG: String = "stats_picker_today"
const val STATS_PICKER_DISMISS_TAG: String = "stats_picker_dismiss"
const val STATS_PICKER_RANGE_HINT_TAG: String = "stats_picker_range_hint"

fun statsPickerQuickYearTag(year: Int): String = "stats_picker_quick_year_$year"

fun statsPickerYearOptionTag(year: Int): String = "stats_picker_year_option_$year"

fun statsPickerMonthOptionTag(month: Int): String = "stats_picker_month_option_$month"

fun statsPickerWeekMonthTag(month: Int): String = "stats_picker_week_month_$month"

fun statsPickerWeekOptionTag(startEpochDay: Long): String = "stats_picker_week_option_$startEpochDay"

private const val YEAR_GRID_PAGE_SIZE: Int = 12
private val MONTH_GRID_ROWS: List<List<Int>> = listOf(
    listOf(1, 2, 3),
    listOf(4, 5, 6),
    listOf(7, 8, 9),
    listOf(10, 11, 12),
)

@Composable
internal fun StatsPeriodPickerDialog(
    selectedPeriod: StatsPeriod,
    today: LocalDate,
    selectableYears: List<Int>,
    activeDateBounds: StatsActiveDateBounds,
    onSelectYear: (Int) -> Unit,
    onSelectYearMonth: (Int, Int) -> Unit,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onJumpToCurrentPeriod: () -> Unit,
    onDismiss: () -> Unit,
) {
    var displayedYear by rememberSaveable(selectedPeriod) {
        mutableIntStateOf(selectedPeriod.anchorDate.year)
    }
    var displayedMonth by rememberSaveable(selectedPeriod) {
        mutableIntStateOf(selectedPeriod.anchorDate.monthValue)
    }
    val title = when (selectedPeriod.granularity) {
        StatsGranularity.YEAR -> "选择年份"
        StatsGranularity.MONTH -> "选择年月"
        StatsGranularity.WEEK -> "选择周"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(STATS_PICKER_DIALOG_TAG),
        title = { Text(text = title) },
        text = {
            StatsPeriodPickerDialogContent(
                selectedPeriod = selectedPeriod,
                today = today,
                displayedYear = displayedYear,
                displayedMonth = displayedMonth,
                selectableYears = selectableYears,
                activeDateBounds = activeDateBounds,
                onChangeDisplayedYear = { displayedYear = it },
                onChangeDisplayedMonth = { displayedMonth = it },
                onSelectYear = { year ->
                    onSelectYear(year)
                    onDismiss()
                },
                onSelectYearMonth = { year, month ->
                    onSelectYearMonth(year, month)
                    onDismiss()
                },
                onSelectPeriod = { week ->
                    onSelectPeriod(week)
                    onDismiss()
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onJumpToCurrentPeriod()
                    onDismiss()
                },
                modifier = Modifier.testTag(STATS_PICKER_TODAY_TAG),
            ) {
                Text(text = selectedPeriod.granularity.backToCurrentLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(STATS_PICKER_DISMISS_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )
}

@Composable
private fun StatsPeriodPickerDialogContent(
    selectedPeriod: StatsPeriod,
    today: LocalDate,
    displayedYear: Int,
    displayedMonth: Int,
    selectableYears: List<Int>,
    activeDateBounds: StatsActiveDateBounds,
    onChangeDisplayedYear: (Int) -> Unit,
    onChangeDisplayedMonth: (Int) -> Unit,
    onSelectYear: (Int) -> Unit,
    onSelectYearMonth: (Int, Int) -> Unit,
    onSelectPeriod: (StatsPeriod) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.sm),
    ) {
        activeDateBounds.formatRangeHint()?.let { hint ->
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(STATS_PICKER_RANGE_HINT_TAG),
            )
        }

        if (selectableYears.size > 1) {
            QuickHistoricalYearsStrip(
                years = selectableYears,
                selectedYear = displayedYear,
                onSelectQuickYear = { year ->
                    if (selectedPeriod.granularity == StatsGranularity.YEAR) {
                        onSelectYear(year)
                    } else {
                        onChangeDisplayedYear(year)
                    }
                },
            )
        }

        when (selectedPeriod.granularity) {
            StatsGranularity.YEAR -> YearPickerBody(
                displayedYear = displayedYear,
                selectedYear = selectedPeriod.startDate.year,
                currentYear = today.year,
                onChangeDisplayedYear = onChangeDisplayedYear,
                onPickYear = onSelectYear,
            )

            StatsGranularity.MONTH -> MonthPickerBody(
                displayedYear = displayedYear,
                selectedYearMonth = YearMonth.from(selectedPeriod.startDate),
                currentYearMonth = YearMonth.from(today),
                onChangeDisplayedYear = onChangeDisplayedYear,
                onPickMonth = { month -> onSelectYearMonth(displayedYear, month) },
            )

            StatsGranularity.WEEK -> WeekPickerBody(
                displayedYear = displayedYear,
                displayedMonth = displayedMonth,
                selectedPeriod = selectedPeriod,
                currentWeek = StatsPeriodEngine.weekOf(today),
                onChangeDisplayedYear = onChangeDisplayedYear,
                onChangeDisplayedMonth = onChangeDisplayedMonth,
                onPickWeek = onSelectPeriod,
            )
        }
    }
}

@Composable
private fun QuickHistoricalYearsStrip(
    years: List<Int>,
    selectedYear: Int,
    onSelectQuickYear: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        years.forEach { year ->
            FilterChip(
                selected = year == selectedYear,
                onClick = { onSelectQuickYear(year) },
                label = {
                    Text(
                        text = "${year}年",
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                modifier = Modifier.testTag(statsPickerQuickYearTag(year)),
            )
        }
    }
}

@Composable
private fun YearStepperHeader(
    label: String,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    previousContentDescription: String = "上一年",
    nextContentDescription: String = "下一年",
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onPrevious,
            enabled = canPrevious,
            modifier = Modifier.testTag(STATS_PICKER_PREV_YEAR_TAG),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = previousContentDescription,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag(STATS_PICKER_YEAR_TEXT_TAG),
        )
        IconButton(
            onClick = onNext,
            enabled = canNext,
            modifier = Modifier.testTag(STATS_PICKER_NEXT_YEAR_TAG),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = nextContentDescription,
            )
        }
    }
}

@Composable
private fun YearPickerBody(
    displayedYear: Int,
    selectedYear: Int,
    currentYear: Int,
    onChangeDisplayedYear: (Int) -> Unit,
    onPickYear: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val rawStart = StatsPeriodEngine.MIN_YEAR +
        ((displayedYear - StatsPeriodEngine.MIN_YEAR) / YEAR_GRID_PAGE_SIZE) * YEAR_GRID_PAGE_SIZE
    val pageEnd = minOf(rawStart + YEAR_GRID_PAGE_SIZE - 1, StatsPeriodEngine.MAX_YEAR)
    val pageStart = maxOf(StatsPeriodEngine.MIN_YEAR, pageEnd - YEAR_GRID_PAGE_SIZE + 1)
    val years = (pageStart..pageEnd).toList()

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        YearStepperHeader(
            label = "${pageStart}年 - ${pageEnd}年",
            canPrevious = pageStart > StatsPeriodEngine.MIN_YEAR,
            canNext = pageEnd < StatsPeriodEngine.MAX_YEAR,
            onPrevious = {
                onChangeDisplayedYear((pageStart - 1).coerceAtLeast(StatsPeriodEngine.MIN_YEAR))
            },
            onNext = {
                onChangeDisplayedYear((pageEnd + 1).coerceAtMost(StatsPeriodEngine.MAX_YEAR))
            },
            previousContentDescription = "上一页",
            nextContentDescription = "下一页",
        )

        years.chunked(3).forEach { rowYears ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                rowYears.forEach { year ->
                    PickerGridCell(
                        label = "${year}年",
                        isSelected = year == selectedYear,
                        isCurrent = year == currentYear,
                        onClick = { onPickYear(year) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(statsPickerYearOptionTag(year)),
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthPickerBody(
    displayedYear: Int,
    selectedYearMonth: YearMonth,
    currentYearMonth: YearMonth,
    onChangeDisplayedYear: (Int) -> Unit,
    onPickMonth: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        YearStepperHeader(
            label = "${displayedYear}年",
            canPrevious = displayedYear > StatsPeriodEngine.MIN_YEAR,
            canNext = displayedYear < StatsPeriodEngine.MAX_YEAR,
            onPrevious = {
                onChangeDisplayedYear((displayedYear - 1).coerceAtLeast(StatsPeriodEngine.MIN_YEAR))
            },
            onNext = {
                onChangeDisplayedYear((displayedYear + 1).coerceAtMost(StatsPeriodEngine.MAX_YEAR))
            },
        )

        MONTH_GRID_ROWS.forEach { rowMonths ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                rowMonths.forEach { month ->
                    val candidate = YearMonth.of(displayedYear, month)
                    PickerGridCell(
                        label = "${month}月",
                        isSelected = candidate == selectedYearMonth,
                        isCurrent = candidate == currentYearMonth,
                        onClick = { onPickMonth(month) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(statsPickerMonthOptionTag(month)),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekPickerBody(
    displayedYear: Int,
    displayedMonth: Int,
    selectedPeriod: StatsPeriod,
    currentWeek: StatsPeriod,
    onChangeDisplayedYear: (Int) -> Unit,
    onChangeDisplayedMonth: (Int) -> Unit,
    onPickWeek: (StatsPeriod) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val weeks = StatsPeriodEngine.weeksForMonth(year = displayedYear, month = displayedMonth)

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        YearStepperHeader(
            label = "${displayedYear}年",
            canPrevious = displayedYear > StatsPeriodEngine.MIN_YEAR,
            canNext = displayedYear < StatsPeriodEngine.MAX_YEAR,
            onPrevious = {
                onChangeDisplayedYear((displayedYear - 1).coerceAtLeast(StatsPeriodEngine.MIN_YEAR))
            },
            onNext = {
                onChangeDisplayedYear((displayedYear + 1).coerceAtMost(StatsPeriodEngine.MAX_YEAR))
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            for (month in 1..12) {
                FilterChip(
                    selected = month == displayedMonth,
                    onClick = { onChangeDisplayedMonth(month) },
                    label = { Text(text = "${month}月", maxLines = 1, softWrap = false) },
                    modifier = Modifier.testTag(statsPickerWeekMonthTag(month)),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            weeks.forEach { week ->
                WeekPickerRowItem(
                    week = week,
                    isSelected = week.startDate == selectedPeriod.startDate &&
                        week.endDate == selectedPeriod.endDate,
                    isCurrent = week.startDate == currentWeek.startDate &&
                        week.endDate == currentWeek.endDate,
                    onClick = { onPickWeek(week) },
                )
            }
        }
    }
}

@Composable
private fun WeekPickerRowItem(
    week: StatsPeriod,
    isSelected: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val border = if (isCurrent && !isSelected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(statsPickerWeekOptionTag(week.startEpochDay))
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = week.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${week.isoWeekYear}年第${week.isoWeekNumber}周" +
                        if (week.isCrossYear) " · 跨年" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isCurrent) {
                Text(
                    text = "本周",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun PickerGridCell(
    label: String,
    isSelected: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val textColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val border = if (isCurrent && !isSelected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = border,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected || isCurrent) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.sm, horizontal = spacing.xs),
        )
    }
}
