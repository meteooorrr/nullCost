package com.nullcost.feature.stats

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
import androidx.compose.ui.graphics.Color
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
import kotlin.math.roundToInt

const val STATS_TREND_CHART_CARD_TAG: String = "stats_trend_chart_card"
const val STATS_CHART_TYPE_LINE_TAG: String = "stats_chart_type_line"
const val STATS_CHART_TYPE_BAR_TAG: String = "stats_chart_type_bar"
const val STATS_CHART_SERIES_BOTH_TAG: String = "stats_chart_series_both"
const val STATS_CHART_SERIES_EXPENSE_TAG: String = "stats_chart_series_expense"
const val STATS_CHART_SERIES_INCOME_TAG: String = "stats_chart_series_income"
const val STATS_TREND_CHART_CANVAS_TAG: String = "stats_trend_chart_canvas"
const val STATS_CHART_Y_AXIS_TAG: String = "stats_chart_y_axis"
const val STATS_CHART_X_AXIS_TAG: String = "stats_chart_x_axis"
const val STATS_CHART_SELECTED_NODE_CARD_TAG: String = "stats_chart_selected_node_card"
const val STATS_CHART_SELECTED_NODE_LABEL_TAG: String = "stats_chart_selected_node_label"
const val STATS_CHART_SELECTED_NODE_COUNT_TAG: String = "stats_chart_selected_node_count"
const val STATS_CHART_SELECTED_NODE_EXPENSE_TAG: String = "stats_chart_selected_node_expense"
const val STATS_CHART_SELECTED_NODE_INCOME_TAG: String = "stats_chart_selected_node_income"
const val STATS_CHART_SELECTED_NODE_NET_TAG: String = "stats_chart_selected_node_net"
const val STATS_CHART_NODE_PREV_TAG: String = "stats_chart_node_prev"
const val STATS_CHART_NODE_NEXT_TAG: String = "stats_chart_node_next"
const val STATS_CHART_NODE_CLEAR_TAG: String = "stats_chart_node_clear"
const val STATS_CHART_HINT_TAG: String = "stats_chart_hint"

fun statsChartYTickTag(index: Int): String = "stats_chart_y_tick_$index"

private val Y_AXIS_WIDTH = 46.dp
private val CHART_HEIGHT = 156.dp

@Composable
internal fun StatsTrendChartCard(
    uiState: StatsUiState,
    onSelectChartType: (StatsTrendChartType) -> Unit,
    onSelectSeriesMode: (StatsTrendSeriesMode) -> Unit,
    onSelectBucketAt: (Int) -> Unit,
    onStepSelectedBucket: (Int) -> Unit,
    onClearSelectedBucket: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val chartData = uiState.trendChart
    val selectedBucket = uiState.selectedBucket
    val selectedIndex = uiState.selectedBucketIndex
    val subtitle = when (uiState.granularity) {
        StatsGranularity.WEEK -> "按天 · ${chartData.points.size}天"
        StatsGranularity.MONTH -> "按天 · ${chartData.points.size}天"
        StatsGranularity.YEAR -> "按月 · ${chartData.points.size}个月"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(STATS_TREND_CHART_CARD_TAG),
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
            TrendChartHeaderRow(
                subtitle = subtitle,
                chartType = uiState.chartType,
                onSelectChartType = onSelectChartType,
            )

            TrendSeriesFilterRow(
                seriesMode = uiState.seriesMode,
                onSelectSeriesMode = onSelectSeriesMode,
            )

            if (selectedBucket != null && selectedIndex != null) {
                TrendSelectedNodeCard(
                    bucket = selectedBucket,
                    canStepPrevious = selectedIndex > 0,
                    canStepNext = selectedIndex < chartData.points.lastIndex,
                    onPreviousNode = { onStepSelectedBucket(-1) },
                    onNextNode = { onStepSelectedBucket(1) },
                    onClearSelection = onClearSelectedBucket,
                )
            } else {
                Text(
                    text = if (uiState.hasDataInPeriod) {
                        "点击图表节点查看当日/当月精确数值"
                    } else {
                        "当前周期暂无收支趋势数据"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(STATS_CHART_HINT_TAG),
                )
            }

            TrendChartPlotArea(
                chartData = chartData,
                chartType = uiState.chartType,
                selectedIndex = selectedIndex,
                onSelectBucketAt = onSelectBucketAt,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrendChartHeaderRow(
    subtitle: String,
    chartType: StatsTrendChartType,
    onSelectChartType: (StatsTrendChartType) -> Unit,
) {
    val entries = StatsTrendChartType.entries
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
                text = "收支趋势",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SingleChoiceSegmentedButtonRow(modifier = Modifier.width(128.dp)) {
            entries.forEachIndexed { index, type ->
                val tag = when (type) {
                    StatsTrendChartType.LINE -> STATS_CHART_TYPE_LINE_TAG
                    StatsTrendChartType.BAR -> STATS_CHART_TYPE_BAR_TAG
                }
                SegmentedButton(
                    selected = chartType == type,
                    onClick = { onSelectChartType(type) },
                    icon = {},
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = entries.size),
                    modifier = Modifier.testTag(tag),
                    label = {
                        Text(
                            text = type.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun TrendSeriesFilterRow(
    seriesMode: StatsTrendSeriesMode,
    onSelectSeriesMode: (StatsTrendSeriesMode) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val extended = NullCostTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatsTrendSeriesMode.entries.forEach { mode ->
            val tag = when (mode) {
                StatsTrendSeriesMode.BOTH -> STATS_CHART_SERIES_BOTH_TAG
                StatsTrendSeriesMode.EXPENSE -> STATS_CHART_SERIES_EXPENSE_TAG
                StatsTrendSeriesMode.INCOME -> STATS_CHART_SERIES_INCOME_TAG
            }
            FilterChip(
                selected = seriesMode == mode,
                onClick = { onSelectSeriesMode(mode) },
                modifier = Modifier.testTag(tag),
                label = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (mode != StatsTrendSeriesMode.INCOME) {
                            SeriesLegendDot(color = extended.expense)
                        }
                        if (mode != StatsTrendSeriesMode.EXPENSE) {
                            SeriesLegendDot(color = extended.income)
                        }
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun SeriesLegendDot(color: Color) {
    Box(
        modifier = Modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun TrendChartPlotArea(
    chartData: StatsTrendChartData,
    chartType: StatsTrendChartType,
    selectedIndex: Int?,
    onSelectBucketAt: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val currentOnSelectBucketAt by rememberUpdatedState(onSelectBucketAt)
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
                .height(CHART_HEIGHT),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YAxisLabelsColumn(
                ticks = chartData.yAxisTicks,
                hideAmounts = hideAmounts,
                modifier = Modifier
                    .width(Y_AXIS_WIDTH)
                    .fillMaxHeight()
                    .testTag(STATS_CHART_Y_AXIS_TAG),
            )

            Spacer(modifier = Modifier.width(spacing.xs))

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag(STATS_TREND_CHART_CANVAS_TAG)
                    .pointerInput(chartData.points.size, chartType) {
                        detectTapGestures { offset ->
                            val inset = if (chartType == StatsTrendChartType.LINE) {
                                CHART_LINE_HORIZONTAL_INSET.toPx()
                            } else {
                                0f
                            }
                            val plotWidth = (size.width.toFloat() - inset * 2f).coerceAtLeast(1f)
                            val index = StatsTrendChartCalculator.hitTestBucketIndex(
                                tapX = offset.x,
                                plotLeft = inset,
                                plotWidth = plotWidth,
                                bucketCount = chartData.points.size,
                                chartType = chartType,
                            )
                            if (index != null) {
                                currentOnSelectBucketAt(index)
                            }
                        }
                    },
            ) {
                drawTrendChartCanvas(
                    chartData = chartData,
                    chartType = chartType,
                    selectedIndex = selectedIndex,
                    palette = palette,
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(modifier = Modifier.width(Y_AXIS_WIDTH + spacing.xs))
            XAxisLabelsRow(
                chartData = chartData,
                chartType = chartType,
                modifier = Modifier
                    .weight(1f)
                    .testTag(STATS_CHART_X_AXIS_TAG),
            )
        }
    }
}

@Composable
private fun YAxisLabelsColumn(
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
                        .testTag(statsChartYTickTag(index)),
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
private fun XAxisLabelsRow(
    chartData: StatsTrendChartData,
    chartType: StatsTrendChartType,
    modifier: Modifier = Modifier,
) {
    val labeledPoints = chartData.points.filter { it.index in chartData.xAxisLabelIndices }
    if (labeledPoints.isEmpty()) {
        Spacer(modifier = modifier.height(16.dp))
        return
    }

    Layout(
        modifier = modifier,
        content = {
            labeledPoints.forEach { point ->
                Text(
                    text = point.bucket.shortLabel,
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
        val insetPx = if (chartType == StatsTrendChartType.LINE) {
            CHART_LINE_HORIZONTAL_INSET.roundToPx()
        } else {
            0
        }
        val plotWidth = (totalWidth - insetPx * 2).coerceAtLeast(1)
        val totalCount = chartData.points.size

        layout(totalWidth, maxHeight) {
            placeables.forEachIndexed { i, placeable ->
                val pointIdx = labeledPoints[i].index
                val centerX = computeChartPointX(
                    index = pointIdx,
                    totalCount = totalCount,
                    plotLeft = insetPx.toFloat(),
                    plotWidth = plotWidth.toFloat(),
                    chartType = chartType,
                ).roundToInt()
                val leftX = (centerX - placeable.width / 2)
                    .coerceIn(0, (totalWidth - placeable.width).coerceAtLeast(0))
                placeable.placeRelative(x = leftX, y = 0)
            }
        }
    }
}

@Composable
private fun TrendSelectedNodeCard(
    bucket: StatsPeriodBucket,
    canStepPrevious: Boolean,
    canStepNext: Boolean,
    onPreviousNode: () -> Unit,
    onNextNode: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STATS_CHART_SELECTED_NODE_CARD_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            SelectedNodeHeaderRow(
                bucket = bucket,
                canStepPrevious = canStepPrevious,
                canStepNext = canStepNext,
                onPreviousNode = onPreviousNode,
                onNextNode = onNextNode,
                onClearSelection = onClearSelection,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                SelectedNodeMetricCell(
                    label = "支出",
                    money = bucket.summary.totalExpense,
                    tone = MoneyTone.EXPENSE,
                    showSign = false,
                    tag = STATS_CHART_SELECTED_NODE_EXPENSE_TAG,
                    modifier = Modifier.weight(1f),
                )
                SelectedNodeMetricCell(
                    label = "收入",
                    money = bucket.summary.totalIncome,
                    tone = MoneyTone.INCOME,
                    showSign = false,
                    tag = STATS_CHART_SELECTED_NODE_INCOME_TAG,
                    modifier = Modifier.weight(1f),
                )
                SelectedNodeMetricCell(
                    label = "净结余",
                    money = bucket.summary.netBalance,
                    tone = MoneyTone.AUTO_SIGNED,
                    showSign = true,
                    tag = STATS_CHART_SELECTED_NODE_NET_TAG,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SelectedNodeHeaderRow(
    bucket: StatsPeriodBucket,
    canStepPrevious: Boolean,
    canStepNext: Boolean,
    onPreviousNode: () -> Unit,
    onNextNode: () -> Unit,
    onClearSelection: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CompactNodeIconButton(
            icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
            contentDescription = "上一节点",
            enabled = canStepPrevious,
            onClick = onPreviousNode,
            tag = STATS_CHART_NODE_PREV_TAG,
        )
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = bucket.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(STATS_CHART_SELECTED_NODE_LABEL_TAG),
            )
            Text(
                text = "· ${bucket.summary.transactionCount} 笔",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag(STATS_CHART_SELECTED_NODE_COUNT_TAG),
            )
        }
        CompactNodeIconButton(
            icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = "下一节点",
            enabled = canStepNext,
            onClick = onNextNode,
            tag = STATS_CHART_NODE_NEXT_TAG,
        )
        CompactNodeIconButton(
            icon = Icons.Outlined.Close,
            contentDescription = "收起节点详情",
            enabled = true,
            onClick = onClearSelection,
            tag = STATS_CHART_NODE_CLEAR_TAG,
        )
    }
}

@Composable
private fun CompactNodeIconButton(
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
private fun SelectedNodeMetricCell(
    label: String,
    money: Money,
    tone: MoneyTone,
    showSign: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
) {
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
            showSign = showSign,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag(tag),
        )
    }
}
