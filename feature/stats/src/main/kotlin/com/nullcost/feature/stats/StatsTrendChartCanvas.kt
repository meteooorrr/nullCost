package com.nullcost.feature.stats

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min

internal val CHART_VERTICAL_PLOT_INSET = 10.dp
internal val CHART_LINE_HORIZONTAL_INSET = 8.dp

internal data class ChartPlotPalette(
    val primaryColor: Color,
    val secondaryColor: Color,
    val gridColor: Color,
    val zeroLineColor: Color,
    val highlightColor: Color,
    val surfaceColor: Color,
)

internal fun DrawScope.drawTrendChartCanvas(
    chartData: StatsTrendChartData,
    chartType: StatsTrendChartType,
    selectedIndex: Int?,
    palette: ChartPlotPalette,
) {
    if (size.width <= 0f || size.height <= 0f) return
    val topInset = CHART_VERTICAL_PLOT_INSET.toPx()
    val bottomInset = CHART_VERTICAL_PLOT_INSET.toPx()
    val plotHeight = (size.height - topInset - bottomInset).coerceAtLeast(1f)
    val zeroY = mapNormalizedY(chartData.zeroLineY, topInset, plotHeight)

    drawGridLines(
        ticks = chartData.yAxisTicks,
        zeroY = zeroY,
        hasNegativeRange = chartData.axisMinCents < 0L,
        topInset = topInset,
        plotHeight = plotHeight,
        palette = palette,
    )

    if (chartData.isEmpty) return

    when (chartType) {
        StatsTrendChartType.LINE -> drawLineTrend(
            chartData = chartData,
            selectedIndex = selectedIndex,
            topInset = topInset,
            plotHeight = plotHeight,
            zeroY = zeroY,
            palette = palette,
        )

        StatsTrendChartType.BAR -> drawBarTrend(
            chartData = chartData,
            selectedIndex = selectedIndex,
            topInset = topInset,
            plotHeight = plotHeight,
            zeroY = zeroY,
            palette = palette,
        )
    }
}

internal fun computeChartPointX(
    index: Int,
    totalCount: Int,
    plotLeft: Float,
    plotWidth: Float,
    chartType: StatsTrendChartType,
): Float {
    if (totalCount <= 1) return plotLeft + plotWidth / 2f
    return when (chartType) {
        StatsTrendChartType.BAR -> {
            val slotWidth = plotWidth / totalCount.toFloat()
            plotLeft + (index + 0.5f) * slotWidth
        }

        StatsTrendChartType.LINE -> {
            val step = plotWidth / (totalCount - 1).toFloat()
            plotLeft + index * step
        }
    }
}

private fun DrawScope.drawGridLines(
    ticks: List<StatsChartYAxisTick>,
    zeroY: Float,
    hasNegativeRange: Boolean,
    topInset: Float,
    plotHeight: Float,
    palette: ChartPlotPalette,
) {
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    ticks.forEach { tick ->
        val y = mapNormalizedY(tick.normalizedY, topInset, plotHeight)
        val isZeroTick = tick.value.isZero
        drawLine(
            color = if (isZeroTick && hasNegativeRange) palette.zeroLineColor else palette.gridColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = if (isZeroTick) 1.2.dp.toPx() else 0.8.dp.toPx(),
            pathEffect = if (isZeroTick) null else dashEffect,
        )
    }
    if (ticks.none { it.value.isZero }) {
        drawLine(
            color = palette.zeroLineColor,
            start = Offset(0f, zeroY),
            end = Offset(size.width, zeroY),
            strokeWidth = 1.dp.toPx(),
        )
    }
}

private fun DrawScope.drawLineTrend(
    chartData: StatsTrendChartData,
    selectedIndex: Int?,
    topInset: Float,
    plotHeight: Float,
    zeroY: Float,
    palette: ChartPlotPalette,
) {
    val insetX = CHART_LINE_HORIZONTAL_INSET.toPx()
    val plotWidth = (size.width - insetX * 2f).coerceAtLeast(1f)
    val count = chartData.points.size
    val showPrimary = chartData.seriesMode != StatsTrendSeriesMode.INCOME
    val showSecondary = chartData.seriesMode != StatsTrendSeriesMode.EXPENSE

    if (selectedIndex != null && selectedIndex in 0 until count) {
        val selX = computeChartPointX(selectedIndex, count, insetX, plotWidth, StatsTrendChartType.LINE)
        drawLine(
            color = palette.highlightColor.copy(alpha = 0.45f),
            start = Offset(selX, topInset),
            end = Offset(selX, topInset + plotHeight),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
        )
    }

    if (showSecondary) {
        val offsets = chartData.points.map { point ->
            Offset(
                x = computeChartPointX(point.index, count, insetX, plotWidth, StatsTrendChartType.LINE),
                y = mapNormalizedY(point.secondaryY, topInset, plotHeight),
            )
        }
        drawSingleLineSeries(
            offsets = offsets,
            zeroY = zeroY,
            lineColor = palette.secondaryColor,
            surfaceColor = palette.surfaceColor,
            selectedIndex = selectedIndex,
            compactDots = count > 14,
        )
    }

    if (showPrimary) {
        val offsets = chartData.points.map { point ->
            Offset(
                x = computeChartPointX(point.index, count, insetX, plotWidth, StatsTrendChartType.LINE),
                y = mapNormalizedY(point.primaryY, topInset, plotHeight),
            )
        }
        drawSingleLineSeries(
            offsets = offsets,
            zeroY = zeroY,
            lineColor = palette.primaryColor,
            surfaceColor = palette.surfaceColor,
            selectedIndex = selectedIndex,
            compactDots = count > 14,
        )
    }
}

private fun DrawScope.drawSingleLineSeries(
    offsets: List<Offset>,
    zeroY: Float,
    lineColor: Color,
    surfaceColor: Color,
    selectedIndex: Int?,
    compactDots: Boolean,
) {
    if (offsets.isEmpty()) return

    if (offsets.size >= 2) {
        val linePath = Path().apply {
            moveTo(offsets.first().x, offsets.first().y)
            for (i in 1 until offsets.size) {
                lineTo(offsets[i].x, offsets[i].y)
            }
        }
        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(offsets.last().x, zeroY)
            lineTo(offsets.first().x, zeroY)
            close()
        }
        drawPath(path = fillPath, color = lineColor.copy(alpha = 0.09f))
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(
                width = 2.2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }

    val baseRadius = if (compactDots) 2.2.dp.toPx() else 3.2.dp.toPx()
    offsets.forEachIndexed { idx, center ->
        val isSelected = idx == selectedIndex
        if (isSelected) {
            drawCircle(color = lineColor, radius = 5.5.dp.toPx(), center = center)
            drawCircle(color = surfaceColor, radius = 2.6.dp.toPx(), center = center)
        } else {
            drawCircle(color = lineColor, radius = baseRadius, center = center)
        }
    }
}

private fun DrawScope.drawBarTrend(
    chartData: StatsTrendChartData,
    selectedIndex: Int?,
    topInset: Float,
    plotHeight: Float,
    zeroY: Float,
    palette: ChartPlotPalette,
) {
    val count = chartData.points.size
    val slotWidth = size.width / count.toFloat()
    val showPrimary = chartData.seriesMode != StatsTrendSeriesMode.INCOME
    val showSecondary = chartData.seriesMode != StatsTrendSeriesMode.EXPENSE
    val dualMode = showPrimary && showSecondary

    if (selectedIndex != null && selectedIndex in 0 until count) {
        drawRect(
            color = palette.highlightColor.copy(alpha = 0.12f),
            topLeft = Offset(selectedIndex * slotWidth, topInset),
            size = Size(slotWidth, plotHeight),
        )
    }

    val maxBarWidth = 18.dp.toPx()
    val minBarWidth = 2.dp.toPx()
    val barWidth = if (dualMode) {
        min(slotWidth * 0.36f, maxBarWidth).coerceAtLeast(minBarWidth)
    } else {
        min(slotWidth * 0.56f, maxBarWidth).coerceAtLeast(minBarWidth)
    }
    val pairGap = if (dualMode) min(slotWidth * 0.08f, 3.dp.toPx()) else 0f
    val cornerRadius = CornerRadius(min(barWidth / 2f, 3.dp.toPx()))

    chartData.points.forEach { point ->
        val slotCenterX = (point.index + 0.5f) * slotWidth
        val isSelected = point.index == selectedIndex
        val barAlpha = if (selectedIndex == null || isSelected) 1f else 0.65f

        if (dualMode) {
            val primaryLeft = slotCenterX - pairGap / 2f - barWidth
            val secondaryLeft = slotCenterX + pairGap / 2f
            drawVerticalBar(
                leftX = primaryLeft,
                barWidth = barWidth,
                zeroY = zeroY,
                targetY = mapNormalizedY(point.primaryY, topInset, plotHeight),
                color = palette.primaryColor.copy(alpha = barAlpha),
                cornerRadius = cornerRadius,
            )
            drawVerticalBar(
                leftX = secondaryLeft,
                barWidth = barWidth,
                zeroY = zeroY,
                targetY = mapNormalizedY(point.secondaryY, topInset, plotHeight),
                color = palette.secondaryColor.copy(alpha = barAlpha),
                cornerRadius = cornerRadius,
            )
        } else {
            val targetNormalized = if (showPrimary) point.primaryY else point.secondaryY
            val barColor = if (showPrimary) palette.primaryColor else palette.secondaryColor
            drawVerticalBar(
                leftX = slotCenterX - barWidth / 2f,
                barWidth = barWidth,
                zeroY = zeroY,
                targetY = mapNormalizedY(targetNormalized, topInset, plotHeight),
                color = barColor.copy(alpha = barAlpha),
                cornerRadius = cornerRadius,
            )
        }
    }
}

private fun DrawScope.drawVerticalBar(
    leftX: Float,
    barWidth: Float,
    zeroY: Float,
    targetY: Float,
    color: Color,
    cornerRadius: CornerRadius,
) {
    val barHeight = abs(zeroY - targetY)
    if (barHeight < 0.5f) return
    val topY = min(zeroY, targetY)
    drawRoundRect(
        color = color,
        topLeft = Offset(leftX, topY),
        size = Size(barWidth, barHeight),
        cornerRadius = cornerRadius,
    )
}

private fun mapNormalizedY(
    normalizedY: Float,
    topInset: Float,
    plotHeight: Float,
): Float = topInset + (1f - normalizedY.coerceIn(0f, 1f)) * plotHeight
