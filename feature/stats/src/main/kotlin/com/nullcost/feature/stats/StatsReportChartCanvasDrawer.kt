package com.nullcost.feature.stats

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.min

private data class PlotAreaMetrics(
    val yAxisRightX: Float,
    val left: Float,
    val right: Float,
    val top: Float,
    val height: Float,
    val zeroY: Float,
) {
    val width: Float
        get() = (right - left).coerceAtLeast(1f)
}

private val REPORT_WEEKDAY_HEADERS: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")
private const val REPORT_Y_AXIS_WIDTH_PX: Float = 112f
private const val REPORT_Y_AXIS_GAP_PX: Float = 16f
private const val REPORT_PLOT_TOP_INSET_PX: Float = 16f
private const val REPORT_PLOT_BOTTOM_INSET_PX: Float = 16f
private const val REPORT_LINE_SIDE_INSET_PX: Float = 16f

/**
 * Pure `android.graphics.Canvas` vector drawing helpers for the trend chart, category donut &
 * ranking rows, and monthly daily heatmap / bar chart inside the offscreen HD PNG report.
 */
internal object StatsReportChartCanvasDrawer {
    fun drawTrendPlot(
        canvas: Canvas,
        bounds: RectF,
        chartData: StatsTrendChartData,
        chartType: StatsTrendChartType,
        yAxisLabels: List<String>,
    ) {
        val plot = buildPlotMetrics(bounds = bounds, zeroLineY = chartData.zeroLineY)
        drawTrendGridAndYAxis(
            canvas = canvas,
            plot = plot,
            ticks = chartData.yAxisTicks,
            yAxisLabels = yAxisLabels,
            hasNegativeRange = chartData.axisMinCents < 0L,
        )

        when (chartType) {
            StatsTrendChartType.LINE -> drawLineSeries(
                canvas = canvas,
                plot = plot,
                chartData = chartData,
            )

            StatsTrendChartType.BAR -> drawBarSeries(
                canvas = canvas,
                plot = plot,
                chartData = chartData,
            )
        }

        drawTrendXAxisLabels(
            canvas = canvas,
            plot = plot,
            baselineY = bounds.bottom - 6f,
            chartData = chartData,
            chartType = chartType,
        )
    }

    fun drawCategoryDonutAndRows(
        canvas: Canvas,
        bounds: RectF,
        slices: List<StatsCategoryPieSlice>,
        display: StatsReportDisplayModel,
    ) {
        val donutSize = 216f
        val strokePx = 32f
        val donutLeft = bounds.left + 8f
        val donutTop = bounds.top + 8f
        val donutRect = RectF(
            donutLeft + strokePx / 2f,
            donutTop + strokePx / 2f,
            donutLeft + donutSize - strokePx / 2f,
            donutTop + donutSize - strokePx / 2f,
        )
        drawReportDonutArcs(canvas = canvas, arcRect = donutRect, strokePx = strokePx, slices = slices)
        drawReportDonutCenterText(
            canvas = canvas,
            centerX = donutLeft + donutSize / 2f,
            centerY = donutTop + donutSize / 2f,
            maxTextWidth = donutSize - strokePx * 2f - 12f,
            display = display,
        )

        val rowsLeft = donutLeft + donutSize + 36f
        val rowsWidth = (bounds.right - rowsLeft).coerceAtLeast(120f)
        var cursorY = bounds.top
        display.categoryRows.forEachIndexed { index, row ->
            if (index > 0) {
                canvas.drawLine(
                    rowsLeft,
                    cursorY - 8f,
                    rowsLeft + rowsWidth,
                    cursorY - 8f,
                    StatsReportCanvasPalette.strokePaint(StatsReportCanvasPalette.subtleDivider, 1.5f),
                )
            }
            drawReportCategoryRankRow(
                canvas = canvas,
                left = rowsLeft,
                top = cursorY,
                width = rowsWidth,
                row = row,
            )
            cursorY += 72f
        }

        display.categoryOverflowSummary?.let { overflow ->
            val paint = StatsReportCanvasPalette.textPaint(
                color = StatsReportCanvasPalette.onSurfaceVariant,
                sizePx = 22f,
            )
            canvas.drawText(overflow, rowsLeft, cursorY + 18f, paint)
        }
    }

    fun drawMonthlyHeatmap(
        canvas: Canvas,
        bounds: RectF,
        distribution: StatsMonthlyDailyDistribution,
        legendHint: String,
    ) {
        val colGap = 10f
        val rowGap = 10f
        val cellWidth = ((bounds.width() - colGap * 6f) / 7f).coerceAtLeast(24f)
        val cellHeight = 52f
        val headerPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 22f,
            align = Paint.Align.CENTER,
        )

        var cursorY = bounds.top + 20f
        REPORT_WEEKDAY_HEADERS.forEachIndexed { col, label ->
            val cx = bounds.left + col * (cellWidth + colGap) + cellWidth / 2f
            canvas.drawText(label, cx, cursorY, headerPaint)
        }
        cursorY += 16f

        distribution.weeks.forEach { week ->
            week.forEachIndexed { col, cell ->
                if (cell != null) {
                    val left = bounds.left + col * (cellWidth + colGap)
                    val rect = RectF(left, cursorY, left + cellWidth, cursorY + cellHeight)
                    drawReportHeatmapTile(
                        canvas = canvas,
                        rect = rect,
                        cell = cell,
                        metric = distribution.metric,
                    )
                }
            }
            cursorY += cellHeight + rowGap
        }

        drawReportHeatmapLegendRow(
            canvas = canvas,
            left = bounds.left,
            right = bounds.right,
            baselineY = cursorY + 24f,
            metric = distribution.metric,
            legendHint = legendHint,
        )
    }

    fun drawMonthlyDailyBars(
        canvas: Canvas,
        bounds: RectF,
        distribution: StatsMonthlyDailyDistribution,
        yAxisLabels: List<String>,
    ) {
        val plot = buildPlotMetrics(bounds = bounds, zeroLineY = distribution.barZeroLineY)
        drawTrendGridAndYAxis(
            canvas = canvas,
            plot = plot,
            ticks = distribution.barYAxisTicks,
            yAxisLabels = yAxisLabels,
            hasNegativeRange = distribution.barAxisMinCents < 0L,
        )

        val dayCount = distribution.cells.size
        if (dayCount <= 0) return
        val slotWidth = plot.width / dayCount.toFloat()
        val barWidth = min(slotWidth * 0.62f, 20f).coerceAtLeast(4f)
        val radius = min(barWidth / 2f, 5f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        distribution.cells.forEachIndexed { idx, cell ->
            val targetY = mapReportNormalizedY(cell.barNormalizedY, plot.top, plot.height)
            val barHeight = abs(plot.zeroY - targetY)
            if (barHeight >= 1f) {
                fillPaint.color = resolveReportDailyBarColor(distribution.metric, cell.sign)
                val barLeft = plot.left + (idx + 0.5f) * slotWidth - barWidth / 2f
                val barTop = min(plot.zeroY, targetY)
                canvas.drawRoundRect(
                    RectF(barLeft, barTop, barLeft + barWidth, barTop + barHeight),
                    radius,
                    radius,
                    fillPaint,
                )
            }
        }

        val labelPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 21f,
            align = Paint.Align.CENTER,
        )
        val baselineY = bounds.bottom - 6f
        distribution.cells.forEachIndexed { idx, cell ->
            if (idx in distribution.barXAxisLabelIndices) {
                val centerX = plot.left + (idx + 0.5f) * slotWidth
                val text = "${cell.dayOfMonth}日"
                val half = labelPaint.measureText(text) / 2f
                val clampedX = centerX.coerceIn(plot.left + half, plot.right - half)
                canvas.drawText(text, clampedX, baselineY, labelPaint)
            }
        }
    }

    private fun drawTrendGridAndYAxis(
        canvas: Canvas,
        plot: PlotAreaMetrics,
        ticks: List<StatsChartYAxisTick>,
        yAxisLabels: List<String>,
        hasNegativeRange: Boolean,
    ) {
        val gridPaint = StatsReportCanvasPalette.strokePaint(
            color = StatsReportCanvasPalette.subtleDivider,
            strokeWidthPx = 1.6f,
        ).apply {
            pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        val zeroPaint = StatsReportCanvasPalette.strokePaint(
            color = if (hasNegativeRange) StatsReportCanvasPalette.outline else StatsReportCanvasPalette.subtleDivider,
            strokeWidthPx = 2f,
        )
        val tickPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 21f,
            align = Paint.Align.RIGHT,
        )

        ticks.forEachIndexed { idx, tick ->
            val y = mapReportNormalizedY(tick.normalizedY, plot.top, plot.height)
            val isZero = tick.value.isZero
            canvas.drawLine(plot.left, y, plot.right, y, if (isZero) zeroPaint else gridPaint)
            val rawLabel = yAxisLabels.getOrNull(idx) ?: tick.label
            val clipped = StatsReportCanvasPalette.ellipsizeText(rawLabel, tickPaint, REPORT_Y_AXIS_WIDTH_PX)
            canvas.drawText(clipped, plot.yAxisRightX, y + 7f, tickPaint)
        }

        if (ticks.none { it.value.isZero }) {
            canvas.drawLine(plot.left, plot.zeroY, plot.right, plot.zeroY, zeroPaint)
        }
    }

    private fun drawLineSeries(
        canvas: Canvas,
        plot: PlotAreaMetrics,
        chartData: StatsTrendChartData,
    ) {
        val count = chartData.points.size
        if (count <= 0) return
        val innerLeft = plot.left + REPORT_LINE_SIDE_INSET_PX
        val innerWidth = (plot.width - REPORT_LINE_SIDE_INSET_PX * 2f).coerceAtLeast(1f)
        val showPrimary = chartData.seriesMode != StatsTrendSeriesMode.INCOME
        val showSecondary = chartData.seriesMode != StatsTrendSeriesMode.EXPENSE

        if (showSecondary) {
            val coords = chartData.points.map { point ->
                computeChartPointX(point.index, count, innerLeft, innerWidth, StatsTrendChartType.LINE) to
                    mapReportNormalizedY(point.secondaryY, plot.top, plot.height)
            }
            drawSingleLinePath(
                canvas = canvas,
                coords = coords,
                zeroY = plot.zeroY,
                lineColor = StatsReportCanvasPalette.income,
                compactDots = count > 14,
            )
        }

        if (showPrimary) {
            val coords = chartData.points.map { point ->
                computeChartPointX(point.index, count, innerLeft, innerWidth, StatsTrendChartType.LINE) to
                    mapReportNormalizedY(point.primaryY, plot.top, plot.height)
            }
            drawSingleLinePath(
                canvas = canvas,
                coords = coords,
                zeroY = plot.zeroY,
                lineColor = StatsReportCanvasPalette.expense,
                compactDots = count > 14,
            )
        }
    }

    private fun drawSingleLinePath(
        canvas: Canvas,
        coords: List<Pair<Float, Float>>,
        zeroY: Float,
        lineColor: Int,
        compactDots: Boolean,
    ) {
        if (coords.isEmpty()) return
        if (coords.size >= 2) {
            val linePath = Path().apply {
                moveTo(coords.first().first, coords.first().second)
                for (i in 1 until coords.size) {
                    lineTo(coords[i].first, coords[i].second)
                }
            }
            val fillPath = Path(linePath).apply {
                lineTo(coords.last().first, zeroY)
                lineTo(coords.first().first, zeroY)
                close()
            }
            canvas.drawPath(
                fillPath,
                StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.withAlpha(lineColor, 0.09f)),
            )
            canvas.drawPath(
                linePath,
                StatsReportCanvasPalette.strokePaint(lineColor, 4.4f),
            )
        }
        val dotRadius = if (compactDots) 4.4f else 6f
        val dotPaint = StatsReportCanvasPalette.fillPaint(lineColor)
        val dotCenterPaint = StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.surface)
        coords.forEach { (cx, cy) ->
            canvas.drawCircle(cx, cy, dotRadius, dotPaint)
            if (!compactDots) {
                canvas.drawCircle(cx, cy, dotRadius * 0.42f, dotCenterPaint)
            }
        }
    }

    private fun drawBarSeries(
        canvas: Canvas,
        plot: PlotAreaMetrics,
        chartData: StatsTrendChartData,
    ) {
        val count = chartData.points.size
        if (count <= 0) return
        val slotWidth = plot.width / count.toFloat()
        val showPrimary = chartData.seriesMode != StatsTrendSeriesMode.INCOME
        val showSecondary = chartData.seriesMode != StatsTrendSeriesMode.EXPENSE
        val dualMode = showPrimary && showSecondary

        val barWidth = if (dualMode) {
            min(slotWidth * 0.36f, 28f).coerceAtLeast(4f)
        } else {
            min(slotWidth * 0.56f, 32f).coerceAtLeast(5f)
        }
        val pairGap = if (dualMode) min(slotWidth * 0.08f, 6f) else 0f
        val radius = min(barWidth / 2f, 6f)
        val primaryPaint = StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.expense)
        val secondaryPaint = StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.income)

        chartData.points.forEach { point ->
            val centerX = plot.left + (point.index + 0.5f) * slotWidth
            if (dualMode) {
                drawReportVerticalBar(
                    canvas = canvas,
                    leftX = centerX - pairGap / 2f - barWidth,
                    barWidth = barWidth,
                    zeroY = plot.zeroY,
                    targetY = mapReportNormalizedY(point.primaryY, plot.top, plot.height),
                    radius = radius,
                    paint = primaryPaint,
                )
                drawReportVerticalBar(
                    canvas = canvas,
                    leftX = centerX + pairGap / 2f,
                    barWidth = barWidth,
                    zeroY = plot.zeroY,
                    targetY = mapReportNormalizedY(point.secondaryY, plot.top, plot.height),
                    radius = radius,
                    paint = secondaryPaint,
                )
            } else {
                val targetNorm = if (showPrimary) point.primaryY else point.secondaryY
                val paint = if (showPrimary) primaryPaint else secondaryPaint
                drawReportVerticalBar(
                    canvas = canvas,
                    leftX = centerX - barWidth / 2f,
                    barWidth = barWidth,
                    zeroY = plot.zeroY,
                    targetY = mapReportNormalizedY(targetNorm, plot.top, plot.height),
                    radius = radius,
                    paint = paint,
                )
            }
        }
    }

    private fun drawTrendXAxisLabels(
        canvas: Canvas,
        plot: PlotAreaMetrics,
        baselineY: Float,
        chartData: StatsTrendChartData,
        chartType: StatsTrendChartType,
    ) {
        val count = chartData.points.size
        if (count <= 0) return
        val inset = if (chartType == StatsTrendChartType.LINE) REPORT_LINE_SIDE_INSET_PX else 0f
        val innerLeft = plot.left + inset
        val innerWidth = (plot.width - inset * 2f).coerceAtLeast(1f)
        val labelPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 21f,
            align = Paint.Align.CENTER,
        )
        chartData.points.forEach { point ->
            if (point.index in chartData.xAxisLabelIndices) {
                val text = point.bucket.shortLabel
                val centerX = computeChartPointX(point.index, count, innerLeft, innerWidth, chartType)
                val half = labelPaint.measureText(text) / 2f
                val clampedX = centerX.coerceIn(plot.left + half, plot.right - half)
                canvas.drawText(text, clampedX, baselineY, labelPaint)
            }
        }
    }
}

private fun buildPlotMetrics(bounds: RectF, zeroLineY: Float): PlotAreaMetrics {
    val plotLeft = bounds.left + REPORT_Y_AXIS_WIDTH_PX + REPORT_Y_AXIS_GAP_PX
    val plotTop = bounds.top + REPORT_PLOT_TOP_INSET_PX
    val plotBottom = bounds.bottom - 38f - REPORT_PLOT_BOTTOM_INSET_PX
    val plotHeight = (plotBottom - plotTop).coerceAtLeast(1f)
    return PlotAreaMetrics(
        yAxisRightX = bounds.left + REPORT_Y_AXIS_WIDTH_PX,
        left = plotLeft,
        right = bounds.right,
        top = plotTop,
        height = plotHeight,
        zeroY = mapReportNormalizedY(zeroLineY, plotTop, plotHeight),
    )
}

private fun drawReportDonutArcs(
    canvas: Canvas,
    arcRect: RectF,
    strokePx: Float,
    slices: List<StatsCategoryPieSlice>,
) {
    val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.BUTT
    }
    if (slices.isEmpty()) {
        arcPaint.color = StatsReportCanvasPalette.surfaceContainerHigh
        canvas.drawArc(arcRect, 0f, 360f, false, arcPaint)
        return
    }
    val minSweep = slices.minOfOrNull { it.sweepAngleDeg } ?: 0f
    val gapDeg = if (slices.size > 1 && minSweep >= 4f) 1.5f else 0f
    slices.forEach { slice ->
        arcPaint.color = slice.colorArgb.toInt()
        val sweep = (slice.sweepAngleDeg - gapDeg).coerceAtLeast(0.5f)
        canvas.drawArc(arcRect, slice.startAngleDeg + gapDeg / 2f, sweep, false, arcPaint)
    }
}

private fun drawReportDonutCenterText(
    canvas: Canvas,
    centerX: Float,
    centerY: Float,
    maxTextWidth: Float,
    display: StatsReportDisplayModel,
) {
    val labelPaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 20f,
        align = Paint.Align.CENTER,
    )
    val valuePaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.resolveMetricColor(display.categoryCenterTone),
        sizePx = 24f,
        bold = true,
        align = Paint.Align.CENTER,
    )
    val countPaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 19f,
        align = Paint.Align.CENTER,
    )
    val valueText = StatsReportCanvasPalette.ellipsizeText(
        display.categoryCenterValueText,
        valuePaint,
        maxTextWidth,
    )
    canvas.drawText(display.categoryCenterLabel, centerX, centerY - 20f, labelPaint)
    canvas.drawText(valueText, centerX, centerY + 10f, valuePaint)
    canvas.drawText(display.categoryCenterCountText, centerX, centerY + 34f, countPaint)
}

private fun drawReportCategoryRankRow(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    row: ReportCategoryRowDisplay,
) {
    val dotRadius = 9f
    val dotColor = row.colorArgb.toInt()
    val rankPaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 22f,
        bold = true,
    )
    val namePaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurface,
        sizePx = 25f,
        bold = true,
    )
    val valuePaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.resolveMetricColor(row.valueTone),
        sizePx = 25f,
        bold = true,
        align = Paint.Align.RIGHT,
    )
    val subPaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 20f,
    )

    canvas.drawText(row.rankLabel, left, top + 24f, rankPaint)
    val dotCenterX = left + 36f
    canvas.drawCircle(dotCenterX, top + 16f, dotRadius, StatsReportCanvasPalette.fillPaint(dotColor))

    val valueWidth = valuePaint.measureText(row.formattedValueText)
    val nameLeft = dotCenterX + 18f
    val maxNameWidth = (width - (nameLeft - left) - valueWidth - 16f).coerceAtLeast(60f)
    val clippedName = StatsReportCanvasPalette.ellipsizeText(row.name, namePaint, maxNameWidth)
    canvas.drawText(clippedName, nameLeft, top + 24f, namePaint)
    canvas.drawText(row.formattedValueText, left + width, top + 24f, valuePaint)

    canvas.drawText(row.shareAndCountText, nameLeft, top + 48f, subPaint)

    val barTop = top + 56f
    val barHeight = 7f
    val barWidth = (left + width - nameLeft).coerceAtLeast(40f)
    canvas.drawRoundRect(
        RectF(nameLeft, barTop, nameLeft + barWidth, barTop + barHeight),
        3.5f,
        3.5f,
        StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.surfaceContainerHigh),
    )
    val clamped = row.barProgress.coerceIn(0f, 1f)
    if (clamped > 0f) {
        val fillWidth = (barWidth * clamped).coerceAtLeast(8f)
        canvas.drawRoundRect(
            RectF(nameLeft, barTop, nameLeft + fillWidth, barTop + barHeight),
            3.5f,
            3.5f,
            StatsReportCanvasPalette.fillPaint(dotColor),
        )
    }
}

private fun drawReportHeatmapTile(
    canvas: Canvas,
    rect: RectF,
    cell: StatsDailyHeatmapCell,
    metric: StatsDailyDistributionMetric,
) {
    val fillColor = StatsReportCanvasPalette.resolveHeatmapCellColor(
        metric = metric,
        sign = cell.sign,
        intensity = cell.intensity,
    )
    canvas.drawRoundRect(rect, 10f, 10f, StatsReportCanvasPalette.fillPaint(fillColor))
    if (cell.isToday) {
        canvas.drawRoundRect(
            rect,
            10f,
            10f,
            StatsReportCanvasPalette.strokePaint(StatsReportCanvasPalette.primary, 2f),
        )
    }
    val textColor = when {
        cell.intensity == StatsHeatmapIntensity.NONE -> StatsReportCanvasPalette.onSurfaceVariant
        StatsReportCanvasPalette.isLightColor(fillColor) -> StatsReportCanvasPalette.onSurface
        else -> StatsReportCanvasPalette.onPrimary
    }
    val dayPaint = StatsReportCanvasPalette.textPaint(
        color = textColor,
        sizePx = 22f,
        bold = cell.isToday || cell.intensity.level >= 3,
        align = Paint.Align.CENTER,
    )
    canvas.drawText(cell.dayOfMonth.toString(), rect.centerX(), rect.centerY() + 8f, dayPaint)
}

private fun drawReportHeatmapLegendRow(
    canvas: Canvas,
    left: Float,
    right: Float,
    baselineY: Float,
    metric: StatsDailyDistributionMetric,
    legendHint: String,
) {
    val hintPaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 20f,
    )
    val swatchSize = 18f
    val swatchGap = 6f
    val rightLabelPaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 20f,
        align = Paint.Align.RIGHT,
    )
    val deepWidth = rightLabelPaint.measureText("深")
    val lightWidth = rightLabelPaint.measureText("浅")
    val swatchesTotalWidth = 5 * swatchSize + 4 * swatchGap
    val legendWidth = lightWidth + 10f + swatchesTotalWidth + 10f + deepWidth

    val clippedHint = StatsReportCanvasPalette.ellipsizeText(
        legendHint,
        hintPaint,
        (right - left - legendWidth - 16f).coerceAtLeast(80f),
    )
    canvas.drawText(clippedHint, left, baselineY, hintPaint)
    canvas.drawText("深", right, baselineY, rightLabelPaint)

    val swatchRightEdge = right - deepWidth - 10f
    val swatchTop = baselineY - swatchSize + 2f
    val levels = StatsHeatmapIntensity.entries
    levels.forEachIndexed { idx, level ->
        val reverseOffset = levels.size - 1 - idx
        val boxLeft = swatchRightEdge - swatchSize - reverseOffset * (swatchSize + swatchGap)
        val swatchColor = StatsReportCanvasPalette.resolveHeatmapCellColor(
            metric = metric,
            sign = StatsDailySign.POSITIVE,
            intensity = level,
        )
        canvas.drawRoundRect(
            RectF(boxLeft, swatchTop, boxLeft + swatchSize, swatchTop + swatchSize),
            4f,
            4f,
            StatsReportCanvasPalette.fillPaint(swatchColor),
        )
    }
    canvas.drawText("浅", swatchRightEdge - swatchesTotalWidth - 10f, baselineY, rightLabelPaint)
}

private fun drawReportVerticalBar(
    canvas: Canvas,
    leftX: Float,
    barWidth: Float,
    zeroY: Float,
    targetY: Float,
    radius: Float,
    paint: Paint,
) {
    val barHeight = abs(zeroY - targetY)
    if (barHeight < 1f) return
    val topY = min(zeroY, targetY)
    canvas.drawRoundRect(
        RectF(leftX, topY, leftX + barWidth, topY + barHeight),
        radius,
        radius,
        paint,
    )
}

private fun resolveReportDailyBarColor(
    metric: StatsDailyDistributionMetric,
    sign: StatsDailySign,
): Int = when (metric) {
    StatsDailyDistributionMetric.EXPENSE ->
        if (sign == StatsDailySign.NEGATIVE) StatsReportCanvasPalette.income else StatsReportCanvasPalette.expense

    StatsDailyDistributionMetric.INCOME ->
        if (sign == StatsDailySign.NEGATIVE) StatsReportCanvasPalette.expense else StatsReportCanvasPalette.income

    StatsDailyDistributionMetric.NET_BALANCE ->
        if (sign == StatsDailySign.NEGATIVE) StatsReportCanvasPalette.expense else StatsReportCanvasPalette.income
}

private fun mapReportNormalizedY(
    normalizedY: Float,
    plotTop: Float,
    plotHeight: Float,
): Float = plotTop + (1f - normalizedY.coerceIn(0f, 1f)) * plotHeight
