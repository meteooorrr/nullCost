package com.nullcost.feature.stats

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

/**
 * Light minimalist Material 3 palette & paint factories matching `NullCostLightColorScheme`
 * and `NullCostLightExtendedColors` for crisp HD PNG report rendering.
 */
internal object StatsReportCanvasPalette {
    val background: Int = Color.parseColor("#F7F8FA")
    val surface: Int = Color.parseColor("#FFFFFF")
    val surfaceContainerLow: Int = Color.parseColor("#F5F7F9")
    val surfaceContainerHigh: Int = Color.parseColor("#E7ECF0")
    val primary: Int = Color.parseColor("#1F6E5C")
    val onPrimary: Int = Color.parseColor("#FFFFFF")
    val primaryContainer: Int = Color.parseColor("#D4EFE6")
    val onPrimaryContainer: Int = Color.parseColor("#09382D")
    val primaryBadgeOverlay: Int = Color.argb(46, 255, 255, 255)
    val privacyBadgeOverlay: Int = Color.argb(72, 255, 255, 255)
    val onSurface: Int = Color.parseColor("#151A1E")
    val onSurfaceVariant: Int = Color.parseColor("#5A656E")
    val subtleDivider: Int = Color.parseColor("#E6EBF0")
    val outline: Int = Color.parseColor("#C5CED6")
    val expense: Int = Color.parseColor("#C94040")
    val expenseContainer: Int = Color.parseColor("#FCEAEA")
    val income: Int = Color.parseColor("#1D8A65")
    val incomeContainer: Int = Color.parseColor("#E2F5EE")

    fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    fun strokePaint(
        color: Int,
        strokeWidthPx: Float,
        cap: Paint.Cap = Paint.Cap.ROUND,
        join: Paint.Join = Paint.Join.ROUND,
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        this.color = color
        strokeWidth = strokeWidthPx
        strokeCap = cap
        strokeJoin = join
    }

    fun textPaint(
        color: Int,
        sizePx: Float,
        bold: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT,
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = sizePx
        textAlign = align
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    fun resolveMetricColor(tone: ReportMetricTone): Int = when (tone) {
        ReportMetricTone.EXPENSE -> expense
        ReportMetricTone.INCOME -> income
        ReportMetricTone.NEUTRAL -> onSurfaceVariant
    }

    fun resolveDeltaColors(tone: ReportDeltaTone): Pair<Int, Int> = when (tone) {
        ReportDeltaTone.FAVORABLE -> incomeContainer to income
        ReportDeltaTone.UNFAVORABLE -> expenseContainer to expense
        ReportDeltaTone.NEUTRAL -> surfaceContainerHigh to onSurfaceVariant
    }

    fun withAlpha(color: Int, alphaFraction: Float): Int {
        val alpha = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun compositeOver(foreground: Int, background: Int): Int {
        val fgAlpha = Color.alpha(foreground) / 255f
        val invAlpha = 1f - fgAlpha
        val r = (Color.red(foreground) * fgAlpha + Color.red(background) * invAlpha).toInt().coerceIn(0, 255)
        val g = (Color.green(foreground) * fgAlpha + Color.green(background) * invAlpha).toInt().coerceIn(0, 255)
        val b = (Color.blue(foreground) * fgAlpha + Color.blue(background) * invAlpha).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun resolveHeatmapCellColor(
        metric: StatsDailyDistributionMetric,
        sign: StatsDailySign,
        intensity: StatsHeatmapIntensity,
    ): Int {
        if (intensity == StatsHeatmapIntensity.NONE || sign == StatsDailySign.ZERO) {
            return surfaceContainerLow
        }
        val baseColor = when (metric) {
            StatsDailyDistributionMetric.EXPENSE ->
                if (sign == StatsDailySign.NEGATIVE) income else expense

            StatsDailyDistributionMetric.INCOME ->
                if (sign == StatsDailySign.NEGATIVE) expense else income

            StatsDailyDistributionMetric.NET_BALANCE ->
                if (sign == StatsDailySign.NEGATIVE) expense else income
        }
        val alpha = when (intensity) {
            StatsHeatmapIntensity.NONE -> 0f
            StatsHeatmapIntensity.LEVEL_1 -> 0.22f
            StatsHeatmapIntensity.LEVEL_2 -> 0.44f
            StatsHeatmapIntensity.LEVEL_3 -> 0.68f
            StatsHeatmapIntensity.LEVEL_4 -> 0.92f
        }
        return compositeOver(withAlpha(baseColor, alpha), surfaceContainerLow)
    }

    fun isLightColor(color: Int): Boolean {
        val luma = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)
        return luma > 150.0
    }

    fun ellipsizeText(
        text: String,
        paint: Paint,
        maxWidthPx: Float,
    ): String {
        if (maxWidthPx <= 0f || paint.measureText(text) <= maxWidthPx) return text
        val ellipsis = "…"
        val ellipsisWidth = paint.measureText(ellipsis)
        if (ellipsisWidth >= maxWidthPx) return ellipsis
        var end = text.length
        while (end > 0 && paint.measureText(text, 0, end) + ellipsisWidth > maxWidthPx) {
            end -= 1
        }
        return if (end <= 0) ellipsis else text.substring(0, end) + ellipsis
    }
}
