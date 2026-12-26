package com.nullcost.feature.stats

import com.nullcost.core.model.PeriodSummary
import com.nullcost.core.storage.ChartExportPeriod
import com.nullcost.core.storage.SafDirectoryHealth
import com.nullcost.core.storage.StorageDirectorySpec
import com.nullcost.core.ui.theme.NullCostThemePreset
import java.time.LocalDateTime

/**
 * Canonical filename and SAF path specification for an exported HD statistics PNG report.
 * Strictly aligned with [StatsPeriod.exportSlug], [ChartExportPeriod], and [StorageDirectorySpec].
 */
data class StatsReportExportSpec(
    val period: StatsPeriod,
    val exportSlug: String,
    val fileName: String,
    val mimeType: String = PNG_MIME_TYPE,
) {
    val safRelativePath: String
        get() = "${StorageDirectorySpec.CHARTS_DIR}/$fileName"

    fun toChartExportPeriod(): ChartExportPeriod = when (period.granularity) {
        StatsGranularity.WEEK -> ChartExportPeriod.Weekly(
            isoWeekYear = period.isoWeekYear,
            isoWeek = period.isoWeekNumber,
        )

        StatsGranularity.MONTH -> ChartExportPeriod.Monthly(
            year = period.startDate.year,
            month = period.startDate.monthValue,
        )

        StatsGranularity.YEAR -> ChartExportPeriod.Yearly(
            year = period.startDate.year,
        )
    }

    companion object {
        const val PNG_MIME_TYPE: String = "image/png"

        fun fromPeriod(period: StatsPeriod): StatsReportExportSpec {
            val slug = period.exportSlug
            val canonicalFileName = when (period.granularity) {
                StatsGranularity.WEEK -> StorageDirectorySpec.weeklyChartFileName(
                    isoWeekYear = period.isoWeekYear,
                    isoWeek = period.isoWeekNumber,
                )

                StatsGranularity.MONTH -> StorageDirectorySpec.monthlyChartFileName(
                    year = period.startDate.year,
                    month = period.startDate.monthValue,
                )

                StatsGranularity.YEAR -> StorageDirectorySpec.yearlyChartFileName(
                    year = period.startDate.year,
                )
            }
            return StatsReportExportSpec(
                period = period,
                exportSlug = slug,
                fileName = canonicalFileName,
                mimeType = PNG_MIME_TYPE,
            )
        }
    }
}

/**
 * Immutable snapshot of statistics state to render into an offscreen HD PNG report.
 */
data class StatsReportRenderRequest(
    val period: StatsPeriod,
    val summary: PeriodSummary,
    val comparison: StatsPeriodComparison = StatsPeriodComparison.EMPTY,
    val chartType: StatsTrendChartType = StatsTrendChartType.LINE,
    val seriesMode: StatsTrendSeriesMode = StatsTrendSeriesMode.BOTH,
    val trendChart: StatsTrendChartData = StatsTrendChartData.EMPTY,
    val categoryBreakdown: StatsCategoryBreakdown = StatsCategoryBreakdown.EMPTY_EXPENSE,
    val monthlyDailyDistribution: StatsMonthlyDailyDistribution? = null,
    val dailyDistributionViewMode: StatsDailyDistributionViewMode = StatsDailyDistributionViewMode.HEATMAP,
    val hideAmounts: Boolean = false,
    val generatedAt: LocalDateTime = LocalDateTime.now(),
    val themePreset: NullCostThemePreset = NullCostThemePreset.DEFAULT,
) {
    val exportSpec: StatsReportExportSpec
        get() = StatsReportExportSpec.fromPeriod(period)

    companion object {
        fun fromUiState(
            uiState: StatsUiState,
            hideAmounts: Boolean,
            generatedAt: LocalDateTime = LocalDateTime.now(),
            themePreset: NullCostThemePreset = NullCostThemePreset.DEFAULT,
        ): StatsReportRenderRequest = StatsReportRenderRequest(
            period = uiState.selectedPeriod,
            summary = uiState.summary,
            comparison = uiState.comparison,
            chartType = uiState.chartType,
            seriesMode = uiState.seriesMode,
            trendChart = uiState.trendChart,
            categoryBreakdown = uiState.categoryBreakdown,
            monthlyDailyDistribution = uiState.monthlyDailyDistribution,
            dailyDistributionViewMode = uiState.dailyDistributionViewMode,
            hideAmounts = hideAmounts,
            generatedAt = generatedAt,
            themePreset = themePreset,
        )
    }
}

/**
 * Offscreen rendered HD PNG byte payload and image dimensions.
 */
class StatsReportRenderedPng(
    val spec: StatsReportExportSpec,
    val pngBytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    val hideAmounts: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StatsReportRenderedPng) return false
        return spec == other.spec &&
            widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            hideAmounts == other.hideAmounts &&
            pngBytes.contentEquals(other.pngBytes)
    }

    override fun hashCode(): Int {
        var result = spec.hashCode()
        result = 31 * result + pngBytes.contentHashCode()
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        result = 31 * result + hideAmounts.hashCode()
        return result
    }

    override fun toString(): String =
        "StatsReportRenderedPng(fileName=${spec.fileName}, size=${widthPx}x$heightPx, " +
            "bytes=${pngBytes.size}, hideAmounts=$hideAmounts)"
}

/**
 * Export destination selected by the user.
 */
enum class StatsReportExportTarget {
    SAF_CHARTS,
    SYSTEM_SAVE,
}

/**
 * Structured outcome returned by [StatsReportExportCoordinator].
 */
data class StatsReportExportOutcome(
    val succeeded: Boolean,
    val target: StatsReportExportTarget,
    val fileName: String,
    val relativePath: String? = null,
    val bytesWritten: Long = 0L,
    val hideAmounts: Boolean = false,
    val message: String,
    val safHealth: SafDirectoryHealth? = null,
)

/**
 * Injectable destination sink for system save (`CreateDocument("image/png")` or test doubles).
 */
fun interface StatsReportSystemSaveSink {
    suspend fun save(
        spec: StatsReportExportSpec,
        pngBytes: ByteArray,
    ): Result<String>
}

/**
 * UI state driving [StatsReportExportDialog] and export Snackbar feedback.
 */
data class StatsReportExportUiState(
    val isDialogOpen: Boolean = false,
    val isExporting: Boolean = false,
    val isAwaitingSystemSavePicker: Boolean = false,
    val activeTarget: StatsReportExportTarget? = null,
    val maskAmounts: Boolean = false,
    val themePreset: NullCostThemePreset = NullCostThemePreset.DEFAULT,
    val safHealth: SafDirectoryHealth? = null,
    val statusMessageId: Long = 0L,
    val statusMessage: String? = null,
    val lastExportSucceeded: Boolean? = null,
)
