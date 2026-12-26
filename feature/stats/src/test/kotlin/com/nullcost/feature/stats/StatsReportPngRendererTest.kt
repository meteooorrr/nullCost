package com.nullcost.feature.stats

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.toArgb
import com.nullcost.core.database.dao.CategorySummaryRow
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import com.nullcost.core.storage.ChartExportPeriod
import com.nullcost.core.storage.ReceiptImageFormat
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.theme.NullCostThemePreset
import java.nio.ByteBuffer
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StatsReportPngRendererTest {
    private val renderer = StatsReportPngRenderer()
    private val fixedGeneratedAt = LocalDateTime.of(2026, 5, 18, 14, 30)

    @Test
    fun rendersValidHdPngForMonthPeriodWithHeatmapAndBarModes() {
        val period = StatsPeriodEngine.monthOf(year = 2026, month = 5)
        val request = buildPopulatedMonthRequest(
            period = period,
            chartType = StatsTrendChartType.LINE,
            dailyViewMode = StatsDailyDistributionViewMode.HEATMAP,
            hideAmounts = false,
        )

        val rendered = renderer.render(request)

        assertEquals("stats_2026_05.png", rendered.spec.fileName)
        assertEquals("stats_2026_05", rendered.spec.exportSlug)
        assertEquals(StatsReportPngRenderer.DEFAULT_REPORT_WIDTH_PX, rendered.widthPx)
        assertTrue(rendered.heightPx > rendered.widthPx)
        assertValidDecodedHdPng(rendered)

        val barRendered = renderer.render(
            request.copy(
                chartType = StatsTrendChartType.BAR,
                seriesMode = StatsTrendSeriesMode.EXPENSE,
                dailyDistributionViewMode = StatsDailyDistributionViewMode.BAR,
            ),
        )
        assertValidDecodedHdPng(barRendered)
    }

    @Test
    fun rendersValidHdPngForWeekPeriodWithCanonicalNaming() {
        val weekPeriod = StatsPeriodEngine.isoWeekOf(isoWeekYear = 2026, weekNumber = 18)
        val weekBuckets = StatsBucketBuilder.buildBuckets(
            period = weekPeriod,
            dailySummaries = listOf(
                dailySummary(
                    epochDay = weekPeriod.startEpochDay,
                    incomeCents = 20_000L,
                    expenseCents = 8_500L,
                    count = 2,
                ),
                dailySummary(
                    epochDay = weekPeriod.startEpochDay + 3L,
                    incomeCents = 0L,
                    expenseCents = 15_200L,
                    count = 3,
                ),
            ),
        )
        val weekSummary = PeriodSummary(
            totalIncome = Money.ofCents(20_000L),
            totalExpense = Money.ofCents(23_700L),
            netBalance = Money.ofCents(-3_700L),
            transactionCount = 5,
        )
        val weekRendered = renderer.render(
            StatsReportRenderRequest(
                period = weekPeriod,
                summary = weekSummary,
                trendChart = StatsTrendChartCalculator.buildChartData(
                    period = weekPeriod,
                    buckets = weekBuckets,
                    seriesMode = StatsTrendSeriesMode.BOTH,
                ),
                categoryBreakdown = sampleCategoryBreakdown(),
                hideAmounts = false,
                generatedAt = fixedGeneratedAt,
            ),
        )

        assertEquals("stats_2026_W18.png", weekRendered.spec.fileName)
        assertEquals(ChartExportPeriod.Weekly(2026, 18), ChartExportPeriod.fromExportSlug(weekRendered.spec.exportSlug))
        assertValidDecodedHdPng(weekRendered)
    }

    @Test
    fun rendersValidHdPngForYearPeriodWithCanonicalNaming() {
        val yearPeriod = StatsPeriodEngine.yearOf(year = 2026)
        val yearBuckets = StatsBucketBuilder.buildBuckets(
            period = yearPeriod,
            dailySummaries = listOf(
                dailySummary(
                    epochDay = LocalDate.of(2026, 1, 10).toEpochDay(),
                    incomeCents = 1_200_000L,
                    expenseCents = 350_000L,
                    count = 12,
                ),
                dailySummary(
                    epochDay = LocalDate.of(2026, 5, 15).toEpochDay(),
                    incomeCents = 1_500_000L,
                    expenseCents = 420_000L,
                    count = 15,
                ),
            ),
        )
        val yearSummary = PeriodSummary(
            totalIncome = Money.ofCents(2_700_000L),
            totalExpense = Money.ofCents(770_000L),
            netBalance = Money.ofCents(1_930_000L),
            transactionCount = 27,
        )
        val yearRendered = renderer.render(
            StatsReportRenderRequest(
                period = yearPeriod,
                summary = yearSummary,
                comparison = StatsComparisonCalculator.calculate(
                    currentPeriod = yearPeriod,
                    currentSummary = yearSummary,
                    comparisonSnapshot = StatsPeriodComparisonSnapshot(
                        yearOverYearPeriod = yearPeriod.yearOverYearPeriod(),
                        yearOverYearSummary = PeriodSummary(
                            totalIncome = Money.ofCents(2_000_000L),
                            totalExpense = Money.ofCents(700_000L),
                            netBalance = Money.ofCents(1_300_000L),
                            transactionCount = 20,
                        ),
                    ),
                ),
                chartType = StatsTrendChartType.BAR,
                trendChart = StatsTrendChartCalculator.buildChartData(
                    period = yearPeriod,
                    buckets = yearBuckets,
                    seriesMode = StatsTrendSeriesMode.BOTH,
                ),
                categoryBreakdown = sampleCategoryBreakdown(),
                hideAmounts = false,
                generatedAt = fixedGeneratedAt,
            ),
        )

        assertEquals("stats_2026.png", yearRendered.spec.fileName)
        assertEquals(ChartExportPeriod.Yearly(2026), ChartExportPeriod.fromExportSlug(yearRendered.spec.exportSlug))
        assertValidDecodedHdPng(yearRendered)
    }

    @Test
    fun rendersEmptyDataPeriodCleanlyWithoutCrashing() {
        val period = StatsPeriodEngine.monthOf(year = 2026, month = 2)
        val buckets = StatsBucketBuilder.buildBuckets(period = period, dailySummaries = emptyList())
        val request = StatsReportRenderRequest(
            period = period,
            summary = StatsUiState.ZERO_PERIOD_SUMMARY,
            comparison = StatsPeriodComparison.EMPTY,
            trendChart = StatsTrendChartCalculator.buildChartData(
                period = period,
                buckets = buckets,
                seriesMode = StatsTrendSeriesMode.BOTH,
            ),
            categoryBreakdown = StatsCategoryBreakdown.EMPTY_EXPENSE,
            monthlyDailyDistribution = StatsMonthlyDailyDistributionCalculator.build(
                period = period,
                buckets = buckets,
                metric = StatsDailyDistributionMetric.EXPENSE,
                today = LocalDate.of(2026, 2, 14),
            ),
            hideAmounts = false,
            generatedAt = fixedGeneratedAt,
        )

        val display = StatsReportDisplayModelBuilder.build(request)
        assertEquals("当前周期暂无收支趋势数据", display.trendEmptyMessage)
        assertEquals("当前周期暂无支出分类统计数据", display.categoryEmptyMessage)
        assertEquals("本月暂无每日收支分布数据", display.monthlyDistribution?.peakSummaryText)

        val rendered = renderer.render(request)
        assertEquals("stats_2026_02.png", rendered.spec.fileName)
        assertValidDecodedHdPng(rendered)
    }

    @Test
    fun privacyMaskModeRemovesAllMonetaryNumbersAxisValuesAndPolarityLeaks() {
        val period = StatsPeriodEngine.monthOf(year = 2026, month = 5)
        val negativeBreakdown = StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            rows = listOf(
                CategorySummaryRow(categoryId = 1L, totalAmountCents = -12_345L, transactionCount = 2),
                CategorySummaryRow(categoryId = 2L, totalAmountCents = 4_567L, transactionCount = 1),
            ),
            categoriesById = mapOf(
                1L to sampleCategory(id = 1L, name = "购物", colorArgb = 0xFFFFB74DL),
                2L to sampleCategory(id = 2L, name = "餐饮", colorArgb = 0xFFE57373L),
            ),
        )
        val request = buildPopulatedMonthRequest(
            period = period,
            chartType = StatsTrendChartType.LINE,
            dailyViewMode = StatsDailyDistributionViewMode.HEATMAP,
            hideAmounts = true,
        ).copy(categoryBreakdown = negativeBreakdown)

        val display = StatsReportDisplayModelBuilder.build(request)
        val renderedTexts = display.allRenderedTexts()

        assertEquals("隐私打码", display.privacyBadge)
        assertEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER, display.expenseText)
        assertEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER, display.incomeText)
        assertEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER, display.netBalanceText)
        assertEquals(ReportMetricTone.NEUTRAL, display.expenseTone)
        assertEquals(ReportMetricTone.NEUTRAL, display.incomeTone)
        assertEquals(ReportMetricTone.NEUTRAL, display.netBalanceTone)
        assertEquals("净支出", display.categoryCenterLabel)
        assertEquals(null, display.categoryNegativeHint)

        assertTrue(renderedTexts.none { it.contains("¥") })
        assertTrue(renderedTexts.none { it.contains("净退款") })
        assertTrue(renderedTexts.none { it.contains("123.45") })
        assertTrue(renderedTexts.none { it.contains("45.67") })
        assertTrue(renderedTexts.none { it.contains("8,800") })
        assertTrue(renderedTexts.none { it.contains("2,345") })
        display.comparisonRows.flatMap { it.metrics }.forEach { metric ->
            assertEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER, metric.badgeText)
            assertEquals(MoneyMaskFormatter.MASKED_PLACEHOLDER, metric.deltaText)
            assertEquals(ReportDeltaTone.NEUTRAL, metric.tone)
        }
        assertTrue(display.trendYAxisLabels.all { it == MoneyMaskFormatter.MASKED_PLACEHOLDER })
        assertTrue(
            display.monthlyDistribution!!.yAxisLabels.all { it == MoneyMaskFormatter.MASKED_PLACEHOLDER },
        )

        val rendered = renderer.render(request)
        assertTrue(rendered.hideAmounts)
        assertValidDecodedHdPng(rendered)
    }

    @Test
    fun handlesLargeMonetaryValuesNegativeNetAndCategoryOverflowSafely() {
        val period = StatsPeriodEngine.monthOf(year = 2026, month = 5)
        val hugeSummary = PeriodSummary(
            // ¥1,000,000,000.00
            totalIncome = Money.ofCents(100_000_000_000L),
            // Net refund -¥50,000,000.00
            totalExpense = Money.ofCents(-5_000_000_000L),
            netBalance = Money.ofCents(105_000_000_000L),
            transactionCount = 42,
        )
        val rows = (1L..9L).map { id ->
            CategorySummaryRow(
                categoryId = id,
                totalAmountCents = if (id == 9L) -500_000L else (10L - id) * 100_000_000L,
                transactionCount = id.toInt(),
            )
        }
        val categories = (1L..9L).associateWith { id ->
            sampleCategory(
                id = id,
                name = "超长分类名称示例测试第${id}项",
                archived = id == 2L,
                colorArgb = 0xFFE57373L,
            )
        }
        val breakdown = StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            rows = rows,
            categoriesById = categories,
        )
        val buckets = StatsBucketBuilder.buildBuckets(
            period = period,
            dailySummaries = listOf(
                dailySummary(
                    epochDay = LocalDate.of(2026, 5, 10).toEpochDay(),
                    incomeCents = 100_000_000_000L,
                    expenseCents = -5_000_000_000L,
                    count = 42,
                ),
            ),
        )
        val request = StatsReportRenderRequest(
            period = period,
            summary = hugeSummary,
            trendChart = StatsTrendChartCalculator.buildChartData(
                period = period,
                buckets = buckets,
                seriesMode = StatsTrendSeriesMode.BOTH,
            ),
            categoryBreakdown = breakdown,
            monthlyDailyDistribution = StatsMonthlyDailyDistributionCalculator.build(
                period = period,
                buckets = buckets,
                metric = StatsDailyDistributionMetric.NET_BALANCE,
                today = LocalDate.of(2026, 5, 15),
            ),
            hideAmounts = false,
            generatedAt = fixedGeneratedAt,
        )

        val display = StatsReportDisplayModelBuilder.build(request)
        assertEquals(StatsReportDisplayModelBuilder.MAX_CATEGORY_ROWS, display.categoryRows.size)
        assertNotNull(display.categoryOverflowSummary)
        assertTrue(display.categoryOverflowSummary!!.contains("其余 3 个分类"))

        val rendered = renderer.render(request)
        assertValidDecodedHdPng(rendered)
    }

    @Test
    fun rendersMinimum720pxWidthWithoutFooterOverflow() {
        val minWidth = StatsReportPngRenderer.MIN_REPORT_WIDTH_PX
        val compactRenderer = StatsReportPngRenderer(widthPx = minWidth)
        val period = StatsPeriodEngine.monthOf(year = 2026, month = 5)
        val request = buildPopulatedMonthRequest(
            period = period,
            chartType = StatsTrendChartType.LINE,
            dailyViewMode = StatsDailyDistributionViewMode.HEATMAP,
            hideAmounts = false,
        )

        val display = StatsReportDisplayModelBuilder.build(request)
        val maxFooterWidth = minWidth.toFloat() - 96f
        val noticePaint = StatsReportCanvasPalette.textPaint(
            color = StatsReportCanvasPalette.onSurfaceVariant,
            sizePx = 20f,
        )
        val clippedNotice = StatsReportCanvasPalette.ellipsizeText(
            text = display.footerNotice,
            paint = noticePaint,
            maxWidthPx = maxFooterWidth,
        )
        assertTrue(noticePaint.measureText(clippedNotice) <= maxFooterWidth)

        val rendered = compactRenderer.render(request)
        assertEquals(minWidth, rendered.widthPx)
        assertValidDecodedHdPng(rendered)
    }

    @Test
    fun rendersHeaderBannerSynchronizedWithSelectedThemePreset() {
        val period = StatsPeriodEngine.monthOf(year = 2026, month = 5)
        val baseRequest = buildPopulatedMonthRequest(
            period = period,
            chartType = StatsTrendChartType.LINE,
            dailyViewMode = StatsDailyDistributionViewMode.HEATMAP,
            hideAmounts = false,
        )

        val resolvedPrimaries = mutableSetOf<Int>()
        NullCostThemePreset.entries.forEach { preset ->
            val themeColors = StatsReportCanvasPalette.forPreset(preset)
            val expectedScheme = preset.palette().lightColorScheme
            val expectedExtended = preset.palette().lightExtendedColors
            assertEquals(expectedScheme.primary.toArgb(), themeColors.primary)
            assertEquals(expectedScheme.onPrimary.toArgb(), themeColors.onPrimary)
            assertEquals(expectedScheme.background.toArgb(), themeColors.background)
            assertEquals(expectedExtended.income.toArgb(), themeColors.income)
            assertEquals(expectedExtended.expense.toArgb(), themeColors.expense)
            resolvedPrimaries += themeColors.primary

            val rendered = renderer.render(baseRequest.copy(themePreset = preset))
            assertValidDecodedHdPng(rendered)
        }
        assertEquals(NullCostThemePreset.entries.size, resolvedPrimaries.size)
    }

    private fun buildPopulatedMonthRequest(
        period: StatsPeriod,
        chartType: StatsTrendChartType,
        dailyViewMode: StatsDailyDistributionViewMode,
        hideAmounts: Boolean,
    ): StatsReportRenderRequest {
        val dailySummaries = listOf(
            dailySummary(
                epochDay = LocalDate.of(2026, 5, 1).toEpochDay(),
                incomeCents = 0L,
                expenseCents = 34_567L,
                count = 2,
            ),
            dailySummary(
                epochDay = LocalDate.of(2026, 5, 10).toEpochDay(),
                incomeCents = 880_000L,
                expenseCents = 100_000L,
                count = 4,
            ),
            dailySummary(
                epochDay = LocalDate.of(2026, 5, 15).toEpochDay(),
                incomeCents = 0L,
                expenseCents = 100_000L,
                count = 3,
            ),
        )
        val buckets = StatsBucketBuilder.buildBuckets(period = period, dailySummaries = dailySummaries)
        val summary = PeriodSummary(
            totalIncome = Money.ofCents(880_000L),
            totalExpense = Money.ofCents(234_567L),
            netBalance = Money.ofCents(645_433L),
            transactionCount = 9,
        )
        val comparison = StatsComparisonCalculator.calculate(
            currentPeriod = period,
            currentSummary = summary,
            comparisonSnapshot = StatsPeriodComparisonSnapshot(
                previousPeriod = period.previousPeriod(),
                previousSummary = PeriodSummary(
                    totalIncome = Money.ofCents(800_000L),
                    totalExpense = Money.ofCents(200_000L),
                    netBalance = Money.ofCents(600_000L),
                    transactionCount = 8,
                ),
                yearOverYearPeriod = period.yearOverYearPeriod(),
                yearOverYearSummary = PeriodSummary(
                    totalIncome = Money.ofCents(700_000L),
                    totalExpense = Money.ofCents(180_000L),
                    netBalance = Money.ofCents(520_000L),
                    transactionCount = 7,
                ),
            ),
        )
        return StatsReportRenderRequest(
            period = period,
            summary = summary,
            comparison = comparison,
            chartType = chartType,
            seriesMode = StatsTrendSeriesMode.BOTH,
            trendChart = StatsTrendChartCalculator.buildChartData(
                period = period,
                buckets = buckets,
                seriesMode = StatsTrendSeriesMode.BOTH,
            ),
            categoryBreakdown = sampleCategoryBreakdown(),
            monthlyDailyDistribution = StatsMonthlyDailyDistributionCalculator.build(
                period = period,
                buckets = buckets,
                metric = StatsDailyDistributionMetric.EXPENSE,
                today = LocalDate.of(2026, 5, 15),
            ),
            dailyDistributionViewMode = dailyViewMode,
            hideAmounts = hideAmounts,
            generatedAt = fixedGeneratedAt,
        )
    }

    private fun sampleCategoryBreakdown(): StatsCategoryBreakdown =
        StatsCategoryBreakdownCalculator.buildBreakdown(
            direction = StatsCategoryDirection.EXPENSE,
            rows = listOf(
                CategorySummaryRow(categoryId = 1L, totalAmountCents = 150_000L, transactionCount = 5),
                CategorySummaryRow(categoryId = 2L, totalAmountCents = 54_567L, transactionCount = 3),
                CategorySummaryRow(categoryId = null, totalAmountCents = 30_000L, transactionCount = 1),
            ),
            categoriesById = mapOf(
                1L to sampleCategory(id = 1L, name = "餐饮", colorArgb = 0xFFE57373L),
                2L to sampleCategory(id = 2L, name = "交通", colorArgb = 0xFF64B5F6L),
            ),
        )

    private fun sampleCategory(
        id: Long,
        name: String,
        colorArgb: Long,
        archived: Boolean = false,
    ): Category = Category(
        id = id,
        name = name,
        type = CategoryType.EXPENSE,
        iconKey = "food",
        colorArgb = colorArgb,
        archived = archived,
    )

    private fun dailySummary(
        epochDay: Long,
        incomeCents: Long,
        expenseCents: Long,
        count: Int,
    ): DailySummary = DailySummary(
        localDateEpochDay = epochDay,
        totalIncome = Money.ofCents(incomeCents),
        totalExpense = Money.ofCents(expenseCents),
        netBalance = Money.ofCents(incomeCents - expenseCents),
        transactionCount = count,
    )

    private fun assertValidDecodedHdPng(rendered: StatsReportRenderedPng) {
        val bytes = rendered.pngBytes
        assertTrue("PNG bytes must be non-empty", bytes.size > 128)
        assertEquals(ReceiptImageFormat.PNG, ReceiptImageFormat.detectFromBytes(bytes))
        assertEquals(0x89.toByte(), bytes[0])
        assertEquals(0x50.toByte(), bytes[1])
        assertEquals(0x4E.toByte(), bytes[2])
        assertEquals(0x47.toByte(), bytes[3])
        assertEquals(0x0D.toByte(), bytes[4])
        assertEquals(0x0A.toByte(), bytes[5])
        assertEquals(0x1A.toByte(), bytes[6])
        assertEquals(0x0A.toByte(), bytes[7])

        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertNotNull("Decoded Bitmap must not be null", decoded)
        try {
            assertEquals(rendered.widthPx, decoded.width)
            assertEquals(rendered.heightPx, decoded.height)
            assertFalse(decoded.isRecycled)
        } finally {
            decoded.recycle()
        }

        // Verify PNG IHDR chunk dimensions (bytes 12..23) and trailing IEND chunk directly
        assertEquals('I'.code.toByte(), bytes[12])
        assertEquals('H'.code.toByte(), bytes[13])
        assertEquals('D'.code.toByte(), bytes[14])
        assertEquals('R'.code.toByte(), bytes[15])
        val ihdrWidth = ByteBuffer.wrap(bytes, 16, 4).int
        val ihdrHeight = ByteBuffer.wrap(bytes, 20, 4).int
        assertEquals(rendered.widthPx, ihdrWidth)
        assertEquals(rendered.heightPx, ihdrHeight)
        val iendOffset = bytes.size - 8
        assertEquals('I'.code.toByte(), bytes[iendOffset])
        assertEquals('E'.code.toByte(), bytes[iendOffset + 1])
        assertEquals('N'.code.toByte(), bytes[iendOffset + 2])
        assertEquals('D'.code.toByte(), bytes[iendOffset + 3])
    }
}
