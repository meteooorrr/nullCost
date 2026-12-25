package com.nullcost.feature.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Money
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import java.time.DayOfWeek
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

const val STATS_MONTHLY_DIST_CARD_TAG: String = "stats_monthly_dist_card"
const val STATS_MONTHLY_DIST_MODE_HEATMAP_TAG: String = "stats_monthly_dist_mode_heatmap"
const val STATS_MONTHLY_DIST_MODE_BAR_TAG: String = "stats_monthly_dist_mode_bar"
const val STATS_MONTHLY_DIST_METRIC_EXPENSE_TAG: String = "stats_monthly_dist_metric_expense"
const val STATS_MONTHLY_DIST_METRIC_INCOME_TAG: String = "stats_monthly_dist_metric_income"
const val STATS_MONTHLY_DIST_METRIC_NET_TAG: String = "stats_monthly_dist_metric_net"
const val STATS_MONTHLY_DIST_HEATMAP_GRID_TAG: String = "stats_monthly_dist_heatmap_grid"
const val STATS_MONTHLY_DIST_BAR_CANVAS_TAG: String = "stats_monthly_dist_bar_canvas"
const val STATS_MONTHLY_DIST_HINT_TAG: String = "stats_monthly_dist_hint"
const val STATS_MONTHLY_DIST_SELECTED_CARD_TAG: String = "stats_monthly_dist_selected_card"
const val STATS_MONTHLY_DIST_SELECTED_DATE_TAG: String = "stats_monthly_dist_selected_date"
const val STATS_MONTHLY_DIST_SELECTED_COUNT_TAG: String = "stats_monthly_dist_selected_count"
const val STATS_MONTHLY_DIST_SELECTED_EXPENSE_TAG: String = "stats_monthly_dist_selected_expense"
const val STATS_MONTHLY_DIST_SELECTED_INCOME_TAG: String = "stats_monthly_dist_selected_income"
const val STATS_MONTHLY_DIST_SELECTED_NET_TAG: String = "stats_monthly_dist_selected_net"
const val STATS_MONTHLY_DIST_DAY_PREV_TAG: String = "stats_monthly_dist_day_prev"
const val STATS_MONTHLY_DIST_DAY_NEXT_TAG: String = "stats_monthly_dist_day_next"
const val STATS_MONTHLY_DIST_DAY_CLEAR_TAG: String = "stats_monthly_dist_day_clear"

fun statsHeatmapDayTag(dayOfMonth: Int): String = "stats_heatmap_day_$dayOfMonth"

fun statsDistBarYTickTag(index: Int): String = "stats_dist_bar_y_tick_$index"

private val WEEKDAY_HEADERS: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")
private val DIST_BAR_Y_AXIS_WIDTH = 46.dp
private val DIST_BAR_HEIGHT = 144.dp
private val HEATMAP_CELL_HEIGHT = 36.dp

@Composable
internal fun StatsMonthlyDailyDistributionCard(
    distribution: StatsMonthlyDailyDistribution,
    viewMode: StatsDailyDistributionViewMode,
    selectedCell: StatsDailyHeatmapCell?,
    selectedDayIndex: Int?,
    onAction: (StatsDailyDistributionAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(STATS_MONTHLY_DIST_CARD_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            DailyDistributionHeaderRow(
                distribution = distribution,
                viewMode = viewMode,
                onSelectViewMode = { onAction(StatsDailyDistributionAction.SelectViewMode(it)) },
            )

            DailyDistributionMetricRow(
                selectedMetric = distribution.metric,
                onSelectMetric = { onAction(StatsDailyDistributionAction.SelectMetric(it)) },
            )

            if (selectedCell != null && selectedDayIndex != null) {
                SelectedDayDistributionCard(
                    cell = selectedCell,
                    canStepPrevious = selectedDayIndex > 0,
                    canStepNext = selectedDayIndex < distribution.cells.lastIndex,
                    onPreviousDay = { onAction(StatsDailyDistributionAction.StepDay(-1)) },
                    onNextDay = { onAction(StatsDailyDistributionAction.StepDay(1)) },
                    onClearSelection = { onAction(StatsDailyDistributionAction.ClearDaySelection) },
                )
            } else {
                Text(
                    text = if (distribution.activeDayCount > 0) {
                        "点击任意日期查看当日支出、收入与净结余"
                    } else {
                        "本月暂无每日收支分布数据"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(STATS_MONTHLY_DIST_HINT_TAG),
                )
            }

            when (viewMode) {
                StatsDailyDistributionViewMode.HEATMAP -> DailyCalendarHeatmapGrid(
                    distribution = distribution,
                    selectedDayKey = selectedCell?.bucketKey,
                    onSelectDayIndex = { onAction(StatsDailyDistributionAction.SelectDayIndex(it)) },
                )

                StatsDailyDistributionViewMode.BAR -> DailyBarDistributionPlot(
                    distribution = distribution,
                    selectedDayIndex = selectedDayIndex,
                    onSelectDayIndex = { onAction(StatsDailyDistributionAction.SelectDayIndex(it)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DailyDistributionHeaderRow(
    distribution: StatsMonthlyDailyDistribution,
    viewMode: StatsDailyDistributionViewMode,
    onSelectViewMode: (StatsDailyDistributionViewMode) -> Unit,
) {
    val entries = StatsDailyDistributionViewMode.entries
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "月度每日分布",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${distribution.year}年${distribution.month}月 · 有记录 " +
                    "${distribution.activeDayCount}/${distribution.cells.size} 天",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        SingleChoiceSegmentedButtonRow(modifier = Modifier.width(148.dp)) {
            entries.forEachIndexed { index, mode ->
                val tag = when (mode) {
                    StatsDailyDistributionViewMode.HEATMAP -> STATS_MONTHLY_DIST_MODE_HEATMAP_TAG
                    StatsDailyDistributionViewMode.BAR -> STATS_MONTHLY_DIST_MODE_BAR_TAG
                }
                SegmentedButton(
                    selected = viewMode == mode,
                    onClick = { onSelectViewMode(mode) },
                    icon = {},
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = entries.size),
                    modifier = Modifier.testTag(tag),
                    label = {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun DailyDistributionMetricRow(
    selectedMetric: StatsDailyDistributionMetric,
    onSelectMetric: (StatsDailyDistributionMetric) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatsDailyDistributionMetric.entries.forEach { metric ->
            val tag = when (metric) {
                StatsDailyDistributionMetric.EXPENSE -> STATS_MONTHLY_DIST_METRIC_EXPENSE_TAG
                StatsDailyDistributionMetric.INCOME -> STATS_MONTHLY_DIST_METRIC_INCOME_TAG
                StatsDailyDistributionMetric.NET_BALANCE -> STATS_MONTHLY_DIST_METRIC_NET_TAG
            }
            FilterChip(
                selected = selectedMetric == metric,
                onClick = { onSelectMetric(metric) },
                modifier = Modifier.testTag(tag),
                label = {
                    Text(
                        text = metric.label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                    )
                },
            )
        }
    }
}

@Composable
private fun DailyCalendarHeatmapGrid(
    distribution: StatsMonthlyDailyDistribution,
    selectedDayKey: String?,
    onSelectDayIndex: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STATS_MONTHLY_DIST_HEATMAP_GRID_TAG),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            WEEKDAY_HEADERS.forEach { dayLabel ->
                Text(
                    text = dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        distribution.weeks.forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                week.forEach { cell ->
                    if (cell == null) {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .height(HEATMAP_CELL_HEIGHT),
                        )
                    } else {
                        HeatmapDayCell(
                            cell = cell,
                            metric = distribution.metric,
                            isSelected = cell.bucketKey == selectedDayKey,
                            onClick = { onSelectDayIndex(cell.dayOfMonth - 1) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        HeatmapIntensityLegend(metric = distribution.metric)
    }
}

@Composable
private fun HeatmapDayCell(
    cell: StatsDailyHeatmapCell,
    metric: StatsDailyDistributionMetric,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val surfaceBase = MaterialTheme.colorScheme.surfaceContainerLow
    val fillColor = resolveHeatmapCellColor(
        metric = metric,
        sign = cell.sign,
        intensity = cell.intensity,
        surfaceBase = surfaceBase,
    )
    val textColor = when {
        cell.intensity == StatsHeatmapIntensity.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
        fillColor.luminance() > 0.52f -> Color(0xFF151A1E)
        else -> Color.White
    }
    val border = when {
        isSelected -> BorderStroke(1.8.dp, MaterialTheme.colorScheme.primary)
        cell.isToday -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        else -> null
    }

    Surface(
        modifier = modifier
            .height(HEATMAP_CELL_HEIGHT)
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(statsHeatmapDayTag(cell.dayOfMonth)),
        shape = MaterialTheme.shapes.extraSmall,
        color = fillColor,
        border = border,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = cell.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = if (isSelected || cell.isToday) FontWeight.SemiBold else FontWeight.Medium,
                    color = textColor,
                    maxLines = 1,
                )
                if (cell.hasActivity && cell.intensity == StatsHeatmapIntensity.NONE) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeatmapIntensityLegend(metric: StatsDailyDistributionMetric) {
    val surfaceBase = MaterialTheme.colorScheme.surfaceContainerLow
    val legendSign = when (metric) {
        StatsDailyDistributionMetric.EXPENSE -> StatsDailySign.POSITIVE
        StatsDailyDistributionMetric.INCOME -> StatsDailySign.POSITIVE
        StatsDailyDistributionMetric.NET_BALANCE -> StatsDailySign.POSITIVE
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = NullCostTheme.spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hintText = when (metric) {
            StatsDailyDistributionMetric.EXPENSE -> "颜色越深表示当日支出越高"
            StatsDailyDistributionMetric.INCOME -> "颜色越深表示当日收入越高"
            StatsDailyDistributionMetric.NET_BALANCE -> "绿为正结余，红为负结余"
        }
        Text(
            text = hintText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "浅",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatsHeatmapIntensity.entries.forEach { level ->
                val color = resolveHeatmapCellColor(
                    metric = metric,
                    sign = legendSign,
                    intensity = level,
                    surfaceBase = surfaceBase,
                )
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(color),
                )
            }
            Text(
                text = "深",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DailyBarDistributionPlot(
    distribution: StatsMonthlyDailyDistribution,
    selectedDayIndex: Int?,
    onSelectDayIndex: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val currentOnSelectDayIndex by rememberUpdatedState(onSelectDayIndex)
    val palette = ChartPlotPalette(
        primaryColor = NullCostTheme.colors.expense,
        secondaryColor = NullCostTheme.colors.income,
        gridColor = NullCostTheme.colors.subtleDivider,
        zeroLineColor = MaterialTheme.colorScheme.outline,
        highlightColor = MaterialTheme.colorScheme.primary,
        surfaceColor = MaterialTheme.colorScheme.surface,
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(DIST_BAR_HEIGHT),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DistributionYAxisColumn(
                ticks = distribution.barYAxisTicks,
                hideAmounts = hideAmounts,
                modifier = Modifier
                    .width(DIST_BAR_Y_AXIS_WIDTH)
                    .fillMaxHeight(),
            )

            Spacer(modifier = Modifier.width(spacing.xs))

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag(STATS_MONTHLY_DIST_BAR_CANVAS_TAG)
                    .pointerInput(distribution.cells.size) {
                        detectTapGestures { offset ->
                            val idx = StatsMonthlyDailyDistributionCalculator.hitTestDayIndex(
                                tapX = offset.x,
                                plotWidth = size.width.toFloat(),
                                dayCount = distribution.cells.size,
                            )
                            if (idx != null) {
                                currentOnSelectDayIndex(idx)
                            }
                        }
                    },
            ) {
                drawDailyDistributionBars(
                    distribution = distribution,
                    selectedDayIndex = selectedDayIndex,
                    palette = palette,
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(modifier = Modifier.width(DIST_BAR_Y_AXIS_WIDTH + spacing.xs))
            DistributionXAxisRow(
                distribution = distribution,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDailyDistributionBars(
    distribution: StatsMonthlyDailyDistribution,
    selectedDayIndex: Int?,
    palette: ChartPlotPalette,
) {
    val topInset = CHART_VERTICAL_PLOT_INSET.toPx()
    val plotHeight = (size.height - topInset * 2f).coerceAtLeast(1f)
    val zeroY = topInset + (1f - distribution.barZeroLineY.coerceIn(0f, 1f)) * plotHeight
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

    distribution.barYAxisTicks.forEach { tick ->
        val y = topInset + (1f - tick.normalizedY.coerceIn(0f, 1f)) * plotHeight
        val isZero = tick.value.isZero
        drawLine(
            color = if (isZero && distribution.barAxisMinCents < 0L) palette.zeroLineColor else palette.gridColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = if (isZero) 1.2.dp.toPx() else 0.8.dp.toPx(),
            pathEffect = if (isZero) null else dashEffect,
        )
    }

    val dayCount = distribution.cells.size
    if (dayCount <= 0) return
    val slotWidth = size.width / dayCount.toFloat()
    if (selectedDayIndex != null && selectedDayIndex in 0 until dayCount) {
        drawRect(
            color = palette.highlightColor.copy(alpha = 0.14f),
            topLeft = Offset(selectedDayIndex * slotWidth, topInset),
            size = Size(slotWidth, plotHeight),
        )
    }
    val barWidth = min(slotWidth * 0.62f, 12.dp.toPx()).coerceAtLeast(2.dp.toPx())
    val cornerRadius = CornerRadius(min(barWidth / 2f, 2.5.dp.toPx()))

    distribution.cells.forEachIndexed { idx, cell ->
        val targetY = topInset + (1f - cell.barNormalizedY.coerceIn(0f, 1f)) * plotHeight
        val barHeight = abs(zeroY - targetY)
        if (barHeight >= 0.5f) {
            val baseColor = resolveDailyBarColor(
                metric = distribution.metric,
                sign = cell.sign,
                expenseColor = palette.primaryColor,
                incomeColor = palette.secondaryColor,
            )
            val alpha = if (selectedDayIndex == null || selectedDayIndex == idx) 1f else 0.6f
            drawRoundRect(
                color = baseColor.copy(alpha = alpha),
                topLeft = Offset((idx + 0.5f) * slotWidth - barWidth / 2f, min(zeroY, targetY)),
                size = Size(barWidth, barHeight),
                cornerRadius = cornerRadius,
            )
        }
    }
}

@Composable
private fun DistributionYAxisColumn(
    ticks: List<StatsChartYAxisTick>,
    hideAmounts: Boolean,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            ticks.forEachIndexed { index, tick ->
                Text(
                    text = if (hideAmounts) MoneyMaskFormatter.MASKED_PLACEHOLDER else tick.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(statsDistBarYTickTag(index)),
                )
            }
        },
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val totalHeight = constraints.maxHeight
        val verticalInset = CHART_VERTICAL_PLOT_INSET.roundToPx().coerceAtMost(totalHeight / 4)
        val plotHeight = (totalHeight - verticalInset * 2).coerceAtLeast(1)

        layout(constraints.maxWidth, totalHeight) {
            placeables.forEachIndexed { index, placeable ->
                val normalizedY = ticks.getOrNull(index)?.normalizedY ?: 0f
                val targetCenterY = verticalInset + ((1f - normalizedY) * plotHeight).roundToInt()
                val topY = (targetCenterY - placeable.height / 2)
                    .coerceIn(0, (totalHeight - placeable.height).coerceAtLeast(0))
                placeable.placeRelative(x = 0, y = topY)
            }
        }
    }
}

@Composable
private fun DistributionXAxisRow(
    distribution: StatsMonthlyDailyDistribution,
    modifier: Modifier = Modifier,
) {
    val labeledCells = distribution.cells.filterIndexed { index, _ ->
        index in distribution.barXAxisLabelIndices
    }
    if (labeledCells.isEmpty()) {
        Spacer(modifier = modifier.height(16.dp))
        return
    }

    Layout(
        modifier = modifier,
        content = {
            labeledCells.forEach { cell ->
                Text(
                    text = "${cell.dayOfMonth}日",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val maxHeight = placeables.maxOfOrNull { it.height } ?: 0
        val totalWidth = constraints.maxWidth
        val totalCount = distribution.cells.size

        layout(totalWidth, maxHeight) {
            placeables.forEachIndexed { idx, placeable ->
                val dayIdx = labeledCells[idx].dayOfMonth - 1
                val centerX = computeChartPointX(
                    index = dayIdx,
                    totalCount = totalCount,
                    plotLeft = 0f,
                    plotWidth = totalWidth.toFloat(),
                    chartType = StatsTrendChartType.BAR,
                ).roundToInt()
                val leftX = (centerX - placeable.width / 2)
                    .coerceIn(0, (totalWidth - placeable.width).coerceAtLeast(0))
                placeable.placeRelative(x = leftX, y = 0)
            }
        }
    }
}

@Composable
private fun SelectedDayDistributionCard(
    cell: StatsDailyHeatmapCell,
    canStepPrevious: Boolean,
    canStepNext: Boolean,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STATS_MONTHLY_DIST_SELECTED_CARD_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            SelectedDayHeaderRow(
                cell = cell,
                canStepPrevious = canStepPrevious,
                canStepNext = canStepNext,
                onPreviousDay = onPreviousDay,
                onNextDay = onNextDay,
                onClearSelection = onClearSelection,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                SelectedDayMetricCell(
                    label = "支出",
                    money = cell.summary.totalExpense,
                    tone = MoneyTone.EXPENSE,
                    showSign = false,
                    tag = STATS_MONTHLY_DIST_SELECTED_EXPENSE_TAG,
                    modifier = Modifier.weight(1f),
                )
                SelectedDayMetricCell(
                    label = "收入",
                    money = cell.summary.totalIncome,
                    tone = MoneyTone.INCOME,
                    showSign = false,
                    tag = STATS_MONTHLY_DIST_SELECTED_INCOME_TAG,
                    modifier = Modifier.weight(1f),
                )
                SelectedDayMetricCell(
                    label = "净结余",
                    money = cell.summary.netBalance,
                    tone = MoneyTone.AUTO_SIGNED,
                    showSign = true,
                    tag = STATS_MONTHLY_DIST_SELECTED_NET_TAG,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SelectedDayHeaderRow(
    cell: StatsDailyHeatmapCell,
    canStepPrevious: Boolean,
    canStepNext: Boolean,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val date = cell.date
    val dateTitle = "${date.year}年${date.monthValue}月${date.dayOfMonth}日 ${weekdayShortLabel(date.dayOfWeek)}"
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DistCompactIconButton(
            icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
            contentDescription = "前一天",
            enabled = canStepPrevious,
            onClick = onPreviousDay,
            tag = STATS_MONTHLY_DIST_DAY_PREV_TAG,
        )
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = dateTitle,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .testTag(STATS_MONTHLY_DIST_SELECTED_DATE_TAG),
            )
            Text(
                text = "· ${cell.summary.transactionCount} 笔",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag(STATS_MONTHLY_DIST_SELECTED_COUNT_TAG),
            )
        }
        DistCompactIconButton(
            icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = "后一天",
            enabled = canStepNext,
            onClick = onNextDay,
            tag = STATS_MONTHLY_DIST_DAY_NEXT_TAG,
        )
        DistCompactIconButton(
            icon = Icons.Outlined.Close,
            contentDescription = "收起单日详情",
            enabled = true,
            onClick = onClearSelection,
            tag = STATS_MONTHLY_DIST_DAY_CLEAR_TAG,
        )
    }
}

@Composable
private fun DistCompactIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    }
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SelectedDayMetricCell(
    label: String,
    money: Money,
    tone: MoneyTone,
    showSign: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val hideAmounts = LocalHideAmounts.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        MoneyText(
            money = money,
            tone = tone,
            color = if (hideAmounts) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
            showSign = showSign,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun resolveHeatmapCellColor(
    metric: StatsDailyDistributionMetric,
    sign: StatsDailySign,
    intensity: StatsHeatmapIntensity,
    surfaceBase: Color,
): Color {
    if (intensity == StatsHeatmapIntensity.NONE) return surfaceBase
    val accent = resolveDailyBarColor(
        metric = metric,
        sign = sign,
        expenseColor = NullCostTheme.colors.expense,
        incomeColor = NullCostTheme.colors.income,
    )
    val alpha = when (intensity) {
        StatsHeatmapIntensity.NONE -> 0f
        StatsHeatmapIntensity.LEVEL_1 -> 0.18f
        StatsHeatmapIntensity.LEVEL_2 -> 0.38f
        StatsHeatmapIntensity.LEVEL_3 -> 0.64f
        StatsHeatmapIntensity.LEVEL_4 -> 0.88f
    }
    return accent.copy(alpha = alpha).compositeOver(surfaceBase)
}

private fun resolveDailyBarColor(
    metric: StatsDailyDistributionMetric,
    sign: StatsDailySign,
    expenseColor: Color,
    incomeColor: Color,
): Color = when (metric) {
    StatsDailyDistributionMetric.EXPENSE ->
        if (sign == StatsDailySign.NEGATIVE) incomeColor else expenseColor

    StatsDailyDistributionMetric.INCOME ->
        if (sign == StatsDailySign.NEGATIVE) expenseColor else incomeColor

    StatsDailyDistributionMetric.NET_BALANCE ->
        if (sign == StatsDailySign.NEGATIVE) expenseColor else incomeColor
}

private fun weekdayShortLabel(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}
