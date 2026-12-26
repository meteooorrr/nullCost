package com.nullcost.feature.stats

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

internal const val REPORT_CARD_PADDING: Float = 36f
internal const val REPORT_CARD_CORNER_RADIUS: Float = 24f

/**
 * Pure `android.graphics.Canvas` card-section drawers for header banner, KPI summary,
 * YoY/MoM comparison rows, card chrome, and footer inside [StatsReportPngRenderer].
 */
internal object StatsReportSectionDrawer {
    fun drawHeaderBanner(
        canvas: Canvas,
        rect: RectF,
        display: StatsReportDisplayModel,
        themeColors: StatsReportThemeColors = StatsReportCanvasPalette.forPreset(
            com.nullcost.core.ui.theme.NullCostThemePreset.DEFAULT,
        ),
    ) {
        canvas.drawRoundRect(
            rect,
            REPORT_CARD_CORNER_RADIUS,
            REPORT_CARD_CORNER_RADIUS,
            StatsReportCanvasPalette.fillPaint(themeColors.primary),
        )
        val innerLeft = rect.left + REPORT_CARD_PADDING
        val innerRight = rect.right - REPORT_CARD_PADDING

        val brandPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.withAlpha(themeColors.onPrimary, 0.88f),
            sizePx = 24f,
            bold = true,
        )
        canvas.drawText(display.brandTitle, innerLeft, rect.top + 54f, brandPaint)

        var pillRight = innerRight
        pillRight = drawPillRight(
            canvas = canvas,
            text = display.granularityBadge,
            rightX = pillRight,
            centerY = rect.top + 46f,
            bgColor = StatsReportCanvasPalette.primaryBadgeOverlay,
            textColor = themeColors.onPrimary,
        )
        display.privacyBadge?.let { badge ->
            drawPillRight(
                canvas = canvas,
                text = badge,
                rightX = pillRight - 12f,
                centerY = rect.top + 46f,
                bgColor = StatsReportCanvasPalette.privacyBadgeOverlay,
                textColor = themeColors.onPrimary,
            )
        }

        val titlePaint = StatsReportCanvasPalette.textPaint(
            color = themeColors.onPrimary,
            sizePx = 46f,
            bold = true,
        )
        val clippedTitle = StatsReportCanvasPalette.ellipsizeText(
            display.periodTitle,
            titlePaint,
            innerRight - innerLeft,
        )
        canvas.drawText(clippedTitle, innerLeft, rect.top + 122f, titlePaint)

        val subtitlePaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.withAlpha(themeColors.onPrimary, 0.86f),
            sizePx = 22f,
        )
        val timestampPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.withAlpha(themeColors.onPrimary, 0.78f),
            sizePx = 20f,
            align = Paint.Align.RIGHT,
        )
        val timestampWidth = timestampPaint.measureText(display.generatedAtLabel)
        val clippedSubtitle = StatsReportCanvasPalette.ellipsizeText(
            display.periodSubtitle,
            subtitlePaint,
            (innerRight - innerLeft - timestampWidth - 18f).coerceAtLeast(120f),
        )
        canvas.drawText(clippedSubtitle, innerLeft, rect.top + 168f, subtitlePaint)
        canvas.drawText(display.generatedAtLabel, innerRight, rect.top + 168f, timestampPaint)
    }

    fun drawKpiSummaryCard(
        canvas: Canvas,
        rect: RectF,
        display: StatsReportDisplayModel,
    ) {
        drawCardContainer(canvas, rect)
        val innerLeft = rect.left + REPORT_CARD_PADDING
        val innerRight = rect.right - REPORT_CARD_PADDING
        val innerWidth = innerRight - innerLeft

        val labelPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 23f,
        )
        canvas.drawText(display.expenseLabel, innerLeft, rect.top + 52f, labelPaint)

        drawPillRight(
            canvas = canvas,
            text = display.transactionCountBadge,
            rightX = innerRight,
            centerY = rect.top + 44f,
            bgColor = StatsReportCanvasPalette.surfaceContainerLow,
            textColor = StatsReportCanvasPalette.onSurfaceVariant,
        )

        val heroPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.resolveMetricColor(display.expenseTone),
            sizePx = 52f,
            bold = true,
        )
        canvas.drawText(
            StatsReportCanvasPalette.ellipsizeText(display.expenseText, heroPaint, innerWidth),
            innerLeft,
            rect.top + 118f,
            heroPaint,
        )

        val dividerY = rect.top + 146f
        canvas.drawLine(
            innerLeft,
            dividerY,
            innerRight,
            dividerY,
            StatsReportCanvasPalette.strokePaint(StatsReportCanvasPalette.subtleDivider, 1.5f),
        )

        drawKpiSecondaryRow(
            canvas = canvas,
            left = innerLeft,
            top = dividerY,
            width = innerWidth,
            labelPaint = labelPaint,
            display = display,
        )

        if (display.comparisonRows.isNotEmpty()) {
            var compY = dividerY + 114f
            display.comparisonRows.forEach { row ->
                drawComparisonRow(
                    canvas = canvas,
                    left = innerLeft,
                    top = compY,
                    width = innerWidth,
                    row = row,
                )
                compY += 136f
            }
        }
    }

    fun drawTrendLegend(
        canvas: Canvas,
        rightX: Float,
        centerY: Float,
        seriesMode: StatsTrendSeriesMode,
    ) {
        val textPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 21f,
            align = Paint.Align.RIGHT,
        )
        var cursorX = rightX
        if (seriesMode != StatsTrendSeriesMode.EXPENSE) {
            canvas.drawText("收入", cursorX, centerY + 7f, textPaint)
            cursorX -= textPaint.measureText("收入") + 10f
            canvas.drawCircle(
                cursorX - 6f,
                centerY,
                6f,
                StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.income),
            )
            cursorX -= 26f
        }
        if (seriesMode != StatsTrendSeriesMode.INCOME) {
            canvas.drawText("支出", cursorX, centerY + 7f, textPaint)
            cursorX -= textPaint.measureText("支出") + 10f
            canvas.drawCircle(
                cursorX - 6f,
                centerY,
                6f,
                StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.expense),
            )
        }
    }

    fun drawFooter(
        canvas: Canvas,
        widthPx: Int,
        topY: Float,
        display: StatsReportDisplayModel,
    ) {
        val centerX = widthPx / 2f
        val maxFooterWidth = (widthPx.toFloat() - 96f).coerceAtLeast(120f)
        val noticePaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 20f,
            align = Paint.Align.CENTER,
        )
        val filePaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.outline,
            sizePx = 19f,
            align = Paint.Align.CENTER,
        )
        val clippedNotice = StatsReportCanvasPalette.ellipsizeText(
            text = display.footerNotice,
            paint = noticePaint,
            maxWidthPx = maxFooterWidth,
        )
        val clippedFileName = StatsReportCanvasPalette.ellipsizeText(
            text = display.footerFileName,
            paint = filePaint,
            maxWidthPx = maxFooterWidth,
        )
        canvas.drawText(clippedNotice, centerX, topY + 28f, noticePaint)
        canvas.drawText(clippedFileName, centerX, topY + 58f, filePaint)
    }

    fun drawCardContainer(canvas: Canvas, rect: RectF) {
        canvas.drawRoundRect(
            rect,
            REPORT_CARD_CORNER_RADIUS,
            REPORT_CARD_CORNER_RADIUS,
            StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.surface),
        )
        canvas.drawRoundRect(
            rect,
            REPORT_CARD_CORNER_RADIUS,
            REPORT_CARD_CORNER_RADIUS,
            StatsReportCanvasPalette.strokePaint(StatsReportCanvasPalette.subtleDivider, 1.5f),
        )
    }

    fun drawCardSectionHeader(
        canvas: Canvas,
        left: Float,
        top: Float,
        title: String,
        subtitle: String,
    ) {
        val titlePaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurface,
            sizePx = 28f,
            bold = true,
        )
        val subPaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 21f,
        )
        canvas.drawText(title, left, top + 24f, titlePaint)
        canvas.drawText(subtitle, left, top + 54f, subPaint)
    }

    fun drawEmptyMessageBox(
        canvas: Canvas,
        rect: RectF,
        message: String,
    ) {
        canvas.drawRoundRect(
            rect,
            14f,
            14f,
            StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.surfaceContainerLow),
        )
        val paint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 23f,
            align = Paint.Align.CENTER,
        )
        canvas.drawText(message, rect.centerX(), rect.centerY() + 8f, paint)
    }
}

private fun drawKpiSecondaryRow(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    labelPaint: Paint,
    display: StatsReportDisplayModel,
) {
    val colHalf = width / 2f
    val secondaryValuePaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.resolveMetricColor(display.incomeTone),
        sizePx = 34f,
        bold = true,
    )
    canvas.drawText(display.incomeLabel, left, top + 38f, labelPaint)
    canvas.drawText(
        StatsReportCanvasPalette.ellipsizeText(display.incomeText, secondaryValuePaint, colHalf - 20f),
        left,
        top + 84f,
        secondaryValuePaint,
    )

    val rightColX = left + colHalf + 12f
    val netValuePaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.resolveMetricColor(display.netBalanceTone),
        sizePx = 34f,
        bold = true,
    )
    canvas.drawText(display.netBalanceLabel, rightColX, top + 38f, labelPaint)
    canvas.drawText(
        StatsReportCanvasPalette.ellipsizeText(display.netBalanceText, netValuePaint, colHalf - 20f),
        rightColX,
        top + 84f,
        netValuePaint,
    )
}

private fun drawComparisonRow(
    canvas: Canvas,
    left: Float,
    top: Float,
    width: Float,
    row: ReportComparisonRowDisplay,
) {
    canvas.drawLine(
        left,
        top,
        left + width,
        top,
        StatsReportCanvasPalette.strokePaint(StatsReportCanvasPalette.subtleDivider, 1.5f),
    )
    val titlePaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurface,
        sizePx = 22f,
        bold = true,
    )
    val baselinePaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 20f,
        align = Paint.Align.RIGHT,
    )
    canvas.drawText(row.title, left, top + 30f, titlePaint)
    canvas.drawText(row.baselineLabel, left + width, top + 30f, baselinePaint)

    val cellGap = 14f
    val cellWidth = (width - cellGap * 2f) / 3f
    val boxTop = top + 44f
    val boxHeight = 76f
    row.metrics.forEachIndexed { idx, metric ->
        val cellLeft = left + idx * (cellWidth + cellGap)
        drawComparisonMetricBox(
            canvas = canvas,
            rect = RectF(cellLeft, boxTop, cellLeft + cellWidth, boxTop + boxHeight),
            metric = metric,
        )
    }
}

private fun drawComparisonMetricBox(
    canvas: Canvas,
    rect: RectF,
    metric: ReportComparisonMetricDisplay,
) {
    canvas.drawRoundRect(
        rect,
        12f,
        12f,
        StatsReportCanvasPalette.fillPaint(StatsReportCanvasPalette.surfaceContainerLow),
    )
    val (badgeBg, badgeFg) = StatsReportCanvasPalette.resolveDeltaColors(metric.tone)
    val labelPaint = StatsReportCanvasPalette.textPaint(
        color = StatsReportCanvasPalette.onSurfaceVariant,
        sizePx = 19f,
    )
    val badgePaint = StatsReportCanvasPalette.textPaint(
        color = badgeFg,
        sizePx = 20f,
        bold = true,
    )
    val deltaPaint = StatsReportCanvasPalette.textPaint(
        color = if (metric.tone == ReportDeltaTone.NEUTRAL) {
            StatsReportCanvasPalette.onSurfaceVariant
        } else {
            StatsReportCanvasPalette.onSurface
        },
        sizePx = 20f,
    )
    val padX = 14f
    val maxW = rect.width() - padX * 2f
    canvas.drawText(metric.label, rect.left + padX, rect.top + 26f, labelPaint)

    val badgeText = StatsReportCanvasPalette.ellipsizeText(metric.badgeText, badgePaint, maxW * 0.56f)
    val badgeW = badgePaint.measureText(badgeText) + 16f
    val badgeRect = RectF(
        rect.right - padX - badgeW,
        rect.top + 8f,
        rect.right - padX,
        rect.top + 34f,
    )
    canvas.drawRoundRect(badgeRect, 6f, 6f, StatsReportCanvasPalette.fillPaint(badgeBg))
    canvas.drawText(badgeText, badgeRect.left + 8f, badgeRect.top + 20f, badgePaint)

    val deltaText = StatsReportCanvasPalette.ellipsizeText(metric.deltaText, deltaPaint, maxW)
    canvas.drawText(deltaText, rect.left + padX, rect.top + 60f, deltaPaint)
}

private fun drawPillRight(
    canvas: Canvas,
    text: String,
    rightX: Float,
    centerY: Float,
    bgColor: Int,
    textColor: Int,
): Float {
    val textPaint = StatsReportCanvasPalette.textPaint(
        color = textColor,
        sizePx = 20f,
        bold = true,
    )
    val padH = 16f
    val pillWidth = textPaint.measureText(text) + padH * 2f
    val pillHeight = 36f
    val pillLeft = rightX - pillWidth
    val pillRect = RectF(pillLeft, centerY - pillHeight / 2f, rightX, centerY + pillHeight / 2f)
    canvas.drawRoundRect(pillRect, pillHeight / 2f, pillHeight / 2f, StatsReportCanvasPalette.fillPaint(bgColor))
    canvas.drawText(text, pillLeft + padH, centerY + 7f, textPaint)
    return pillLeft
}
