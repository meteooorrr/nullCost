package com.nullcost.feature.stats

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Deterministic offscreen HD PNG statistics report renderer using pure Android `Bitmap` + `Canvas`
 * + `Paint` (zero network, works identically on Android runtime and Robolectric unit tests).
 *
 * Always recycles the backing `ARGB_8888` [Bitmap] inside a `finally` block after PNG encoding.
 */
class StatsReportPngRenderer(
    private val widthPx: Int = DEFAULT_REPORT_WIDTH_PX,
) {
    init {
        require(widthPx >= MIN_REPORT_WIDTH_PX) {
            "StatsReportPngRenderer widthPx must be >= $MIN_REPORT_WIDTH_PX, got $widthPx"
        }
    }

    fun render(request: StatsReportRenderRequest): StatsReportRenderedPng {
        val display = StatsReportDisplayModelBuilder.build(request)
        val layout = measureLayout(request = request, display = display)
        val bitmap = Bitmap.createBitmap(widthPx, layout.totalHeightPx, Bitmap.Config.ARGB_8888)
        val pngBytes = try {
            val canvas = Canvas(bitmap)
            drawReport(
                canvas = canvas,
                request = request,
                display = display,
                layout = layout,
            )
            ByteArrayOutputStream().use { stream ->
                val compressed = bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, stream)
                check(compressed) { "Failed to encode statistics report Bitmap as PNG." }
                stream.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
        return StatsReportRenderedPng(
            spec = request.exportSpec,
            pngBytes = pngBytes,
            widthPx = widthPx,
            heightPx = layout.totalHeightPx,
            hideAmounts = request.hideAmounts,
        )
    }

    private data class ReportSectionHeights(
        val headerHeight: Float,
        val kpiHeight: Float,
        val trendHeight: Float,
        val categoryHeight: Float,
        val monthlyDistHeight: Float,
        val footerHeight: Float,
        val totalHeightPx: Int,
    )

    private fun measureLayout(
        request: StatsReportRenderRequest,
        display: StatsReportDisplayModel,
    ): ReportSectionHeights {
        val headerHeight = 204f
        val comparisonRowsHeight = when (display.comparisonRows.size) {
            0 -> 0f
            1 -> 152f
            else -> 288f
        }
        val kpiHeight = 266f + comparisonRowsHeight
        val trendHeight = if (display.trendEmptyMessage != null) 216f else 432f
        val categoryHeight = measureCategoryCardHeight(display)
        val monthlyDistHeight = measureMonthlyDistributionHeight(request, display)
        val footerHeight = 96f

        var total = OUTER_PADDING_Y * 2f + headerHeight + kpiHeight + trendHeight + categoryHeight + footerHeight
        total += SECTION_GAP * 4f
        if (monthlyDistHeight > 0f) {
            total += monthlyDistHeight + SECTION_GAP
        }
        return ReportSectionHeights(
            headerHeight = headerHeight,
            kpiHeight = kpiHeight,
            trendHeight = trendHeight,
            categoryHeight = categoryHeight,
            monthlyDistHeight = monthlyDistHeight,
            footerHeight = footerHeight,
            totalHeightPx = total.toInt().coerceAtLeast(MIN_REPORT_HEIGHT_PX),
        )
    }

    private fun measureCategoryCardHeight(display: StatsReportDisplayModel): Float {
        if (display.categoryEmptyMessage != null) return 208f
        val rowsHeight = display.categoryRows.size * 72f +
            if (display.categoryOverflowSummary != null) 34f else 0f
        val bodyHeight = max(236f, rowsHeight)
        val hintExtra = if (display.categoryNegativeHint != null) 34f else 0f
        return 118f + bodyHeight + hintExtra + REPORT_CARD_PADDING
    }

    private fun measureMonthlyDistributionHeight(
        request: StatsReportRenderRequest,
        display: StatsReportDisplayModel,
    ): Float {
        val dist = request.monthlyDailyDistribution ?: return 0f
        if (display.monthlyDistribution == null) return 0f
        val visualHeight = when (request.dailyDistributionViewMode) {
            StatsDailyDistributionViewMode.HEATMAP -> 40f + dist.weeks.size * 62f + 40f
            StatsDailyDistributionViewMode.BAR -> 268f
        }
        return 146f + visualHeight + REPORT_CARD_PADDING
    }

    private fun drawReport(
        canvas: Canvas,
        request: StatsReportRenderRequest,
        display: StatsReportDisplayModel,
        layout: ReportSectionHeights,
    ) {
        val themeColors = StatsReportCanvasPalette.forPreset(request.themePreset)
        canvas.drawColor(themeColors.background)

        val cardLeft = OUTER_PADDING_X
        val cardRight = widthPx.toFloat() - OUTER_PADDING_X
        var cursorY = OUTER_PADDING_Y

        StatsReportSectionDrawer.drawHeaderBanner(
            canvas = canvas,
            rect = RectF(cardLeft, cursorY, cardRight, cursorY + layout.headerHeight),
            display = display,
            themeColors = themeColors,
        )
        cursorY += layout.headerHeight + SECTION_GAP

        StatsReportSectionDrawer.drawKpiSummaryCard(
            canvas = canvas,
            rect = RectF(cardLeft, cursorY, cardRight, cursorY + layout.kpiHeight),
            display = display,
        )
        cursorY += layout.kpiHeight + SECTION_GAP

        drawTrendCard(
            canvas = canvas,
            rect = RectF(cardLeft, cursorY, cardRight, cursorY + layout.trendHeight),
            request = request,
            display = display,
        )
        cursorY += layout.trendHeight + SECTION_GAP

        drawCategoryCard(
            canvas = canvas,
            rect = RectF(cardLeft, cursorY, cardRight, cursorY + layout.categoryHeight),
            request = request,
            display = display,
        )
        cursorY += layout.categoryHeight + SECTION_GAP

        if (layout.monthlyDistHeight > 0f) {
            val distribution = request.monthlyDailyDistribution
            val distDisplay = display.monthlyDistribution
            if (distribution != null && distDisplay != null) {
                drawMonthlyDistributionCard(
                    canvas = canvas,
                    rect = RectF(cardLeft, cursorY, cardRight, cursorY + layout.monthlyDistHeight),
                    distribution = distribution,
                    viewMode = request.dailyDistributionViewMode,
                    display = distDisplay,
                )
                cursorY += layout.monthlyDistHeight + SECTION_GAP
            }
        }

        StatsReportSectionDrawer.drawFooter(
            canvas = canvas,
            widthPx = widthPx,
            topY = cursorY,
            display = display,
        )
    }

    private fun drawTrendCard(
        canvas: Canvas,
        rect: RectF,
        request: StatsReportRenderRequest,
        display: StatsReportDisplayModel,
    ) {
        StatsReportSectionDrawer.drawCardContainer(canvas, rect)
        val innerLeft = rect.left + REPORT_CARD_PADDING
        val innerRight = rect.right - REPORT_CARD_PADDING
        StatsReportSectionDrawer.drawCardSectionHeader(
            canvas = canvas,
            left = innerLeft,
            top = rect.top + REPORT_CARD_PADDING,
            title = display.trendTitle,
            subtitle = display.trendSubtitle,
        )
        StatsReportSectionDrawer.drawTrendLegend(
            canvas = canvas,
            rightX = innerRight,
            centerY = rect.top + REPORT_CARD_PADDING + 18f,
            seriesMode = request.seriesMode,
        )

        val bodyTop = rect.top + 114f
        val bodyBottom = rect.bottom - REPORT_CARD_PADDING
        if (display.trendEmptyMessage != null) {
            StatsReportSectionDrawer.drawEmptyMessageBox(
                canvas = canvas,
                rect = RectF(innerLeft, bodyTop, innerRight, bodyBottom),
                message = display.trendEmptyMessage,
            )
        } else {
            StatsReportChartCanvasDrawer.drawTrendPlot(
                canvas = canvas,
                bounds = RectF(innerLeft, bodyTop, innerRight, bodyBottom),
                chartData = request.trendChart,
                chartType = request.chartType,
                yAxisLabels = display.trendYAxisLabels,
            )
        }
    }

    private fun drawCategoryCard(
        canvas: Canvas,
        rect: RectF,
        request: StatsReportRenderRequest,
        display: StatsReportDisplayModel,
    ) {
        StatsReportSectionDrawer.drawCardContainer(canvas, rect)
        val innerLeft = rect.left + REPORT_CARD_PADDING
        val innerRight = rect.right - REPORT_CARD_PADDING
        StatsReportSectionDrawer.drawCardSectionHeader(
            canvas = canvas,
            left = innerLeft,
            top = rect.top + REPORT_CARD_PADDING,
            title = display.categoryTitle,
            subtitle = display.categorySubtitle,
        )

        var bodyTop = rect.top + 114f
        display.categoryNegativeHint?.let { hint ->
            val hintPaint = StatsReportCanvasPalette.textPaint(
                color = StatsReportCanvasPalette.onSurfaceVariant,
                sizePx = 20f,
            )
            canvas.drawText(hint, innerLeft, bodyTop + 14f, hintPaint)
            bodyTop += 34f
        }
        val bodyBottom = rect.bottom - REPORT_CARD_PADDING
        if (display.categoryEmptyMessage != null) {
            StatsReportSectionDrawer.drawEmptyMessageBox(
                canvas = canvas,
                rect = RectF(innerLeft, bodyTop, innerRight, bodyBottom),
                message = display.categoryEmptyMessage,
            )
        } else {
            StatsReportChartCanvasDrawer.drawCategoryDonutAndRows(
                canvas = canvas,
                bounds = RectF(innerLeft, bodyTop, innerRight, bodyBottom),
                slices = request.categoryBreakdown.pieSlices,
                display = display,
            )
        }
    }

    private fun drawMonthlyDistributionCard(
        canvas: Canvas,
        rect: RectF,
        distribution: StatsMonthlyDailyDistribution,
        viewMode: StatsDailyDistributionViewMode,
        display: ReportMonthlyDistDisplay,
    ) {
        StatsReportSectionDrawer.drawCardContainer(canvas, rect)
        val innerLeft = rect.left + REPORT_CARD_PADDING
        val innerRight = rect.right - REPORT_CARD_PADDING
        StatsReportSectionDrawer.drawCardSectionHeader(
            canvas = canvas,
            left = innerLeft,
            top = rect.top + REPORT_CARD_PADDING,
            title = display.title,
            subtitle = display.subtitle,
        )

        display.peakSummaryText?.let { peakText ->
            val peakBg = RectF(innerLeft, rect.top + 106f, innerRight, rect.top + 144f)
            canvas.drawRoundRect(
                peakBg,
                10f,
                10f,
                StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.surfaceContainerLow),
            )
            val peakPaint = StatsReportCanvasPalette.textPaint(
                color = StatsReportCanvasPalette.onSurfaceVariant,
                sizePx = 21f,
            )
            canvas.drawText(
                StatsReportCanvasPalette.ellipsizeText(peakText, peakPaint, peakBg.width() - 28f),
                peakBg.left + 14f,
                peakBg.top + 26f,
                peakPaint,
            )
        }

        val visualBounds = RectF(innerLeft, rect.top + 160f, innerRight, rect.bottom - REPORT_CARD_PADDING)
        when (viewMode) {
            StatsDailyDistributionViewMode.HEATMAP -> StatsReportChartCanvasDrawer.drawMonthlyHeatmap(
                canvas = canvas,
                bounds = visualBounds,
                distribution = distribution,
                legendHint = display.legendHint,
            )

            StatsDailyDistributionViewMode.BAR -> StatsReportChartCanvasDrawer.drawMonthlyDailyBars(
                canvas = canvas,
                bounds = visualBounds,
                distribution = distribution,
                yAxisLabels = display.yAxisLabels,
            )
        }
    }

    companion object {
        const val DEFAULT_REPORT_WIDTH_PX: Int = 1080
        const val MIN_REPORT_WIDTH_PX: Int = 720
        private const val MIN_REPORT_HEIGHT_PX: Int = 720
        private const val PNG_QUALITY: Int = 100
        private const val OUTER_PADDING_X: Float = 48f
        private const val OUTER_PADDING_Y: Float = 40f
        private const val SECTION_GAP: Float = 24f
    }
}
