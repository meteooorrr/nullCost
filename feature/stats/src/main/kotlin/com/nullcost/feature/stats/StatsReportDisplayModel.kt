package com.nullcost.feature.stats

import com.nullcost.core.model.Money
import com.nullcost.core.ui.MoneyMaskFormatter
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class ReportMetricTone {
    EXPENSE,
    INCOME,
    NEUTRAL,
}

internal enum class ReportDeltaTone {
    FAVORABLE,
    UNFAVORABLE,
    NEUTRAL,
}

internal data class ReportComparisonMetricDisplay(
    val label: String,
    val badgeText: String,
    val deltaText: String,
    val tone: ReportDeltaTone,
)

internal data class ReportComparisonRowDisplay(
    val title: String,
    val baselineLabel: String,
    val metrics: List<ReportComparisonMetricDisplay>,
)

internal data class ReportCategoryRowDisplay(
    val rankLabel: String,
    val name: String,
    val isArchived: Boolean,
    val shareAndCountText: String,
    val formattedValueText: String,
    val valueTone: ReportMetricTone,
    val colorArgb: Long,
    val barProgress: Float,
)

internal data class ReportMonthlyDistDisplay(
    val title: String,
    val subtitle: String,
    val peakSummaryText: String?,
    val legendHint: String,
    val yAxisLabels: List<String>,
)

/**
 * Pre-formatted display text model consumed by [StatsReportPngRenderer].
 * Keeping all text formatting in one pure-Kotlin model ensures deterministic privacy masking:
 * when [hideAmounts] is true, zero currency numbers, signs, or polarity-leaking labels are emitted.
 */
internal data class StatsReportDisplayModel(
    val hideAmounts: Boolean,
    val brandTitle: String,
    val granularityBadge: String,
    val privacyBadge: String?,
    val periodTitle: String,
    val periodSubtitle: String,
    val generatedAtLabel: String,
    val expenseLabel: String,
    val expenseText: String,
    val expenseTone: ReportMetricTone,
    val incomeLabel: String,
    val incomeText: String,
    val incomeTone: ReportMetricTone,
    val netBalanceLabel: String,
    val netBalanceText: String,
    val netBalanceTone: ReportMetricTone,
    val transactionCountBadge: String,
    val comparisonRows: List<ReportComparisonRowDisplay>,
    val trendTitle: String,
    val trendSubtitle: String,
    val trendEmptyMessage: String?,
    val trendYAxisLabels: List<String>,
    val categoryTitle: String,
    val categorySubtitle: String,
    val categoryEmptyMessage: String?,
    val categoryCenterLabel: String,
    val categoryCenterValueText: String,
    val categoryCenterTone: ReportMetricTone,
    val categoryCenterCountText: String,
    val categoryNegativeHint: String?,
    val categoryRows: List<ReportCategoryRowDisplay>,
    val categoryOverflowSummary: String?,
    val monthlyDistribution: ReportMonthlyDistDisplay?,
    val footerNotice: String,
    val footerFileName: String,
) {
    /**
     * Flattens every text string drawn onto the PNG canvas so tests can strictly audit
     * privacy masking with zero regex blind spots.
     */
    fun allRenderedTexts(): List<String> = buildList {
        add(brandTitle)
        add(granularityBadge)
        privacyBadge?.let(::add)
        add(periodTitle)
        add(periodSubtitle)
        add(generatedAtLabel)
        add(expenseLabel)
        add(expenseText)
        add(incomeLabel)
        add(incomeText)
        add(netBalanceLabel)
        add(netBalanceText)
        add(transactionCountBadge)
        comparisonRows.forEach { row ->
            add(row.title)
            add(row.baselineLabel)
            row.metrics.forEach { metric ->
                add(metric.label)
                add(metric.badgeText)
                add(metric.deltaText)
            }
        }
        add(trendTitle)
        add(trendSubtitle)
        trendEmptyMessage?.let(::add)
        addAll(trendYAxisLabels)
        add(categoryTitle)
        add(categorySubtitle)
        categoryEmptyMessage?.let(::add)
        add(categoryCenterLabel)
        add(categoryCenterValueText)
        add(categoryCenterCountText)
        categoryNegativeHint?.let(::add)
        categoryRows.forEach { row ->
            add(row.rankLabel)
            add(row.name)
            add(row.shareAndCountText)
            add(row.formattedValueText)
        }
        categoryOverflowSummary?.let(::add)
        monthlyDistribution?.let { dist ->
            add(dist.title)
            add(dist.subtitle)
            dist.peakSummaryText?.let(::add)
            add(dist.legendHint)
            addAll(dist.yAxisLabels)
        }
        add(footerNotice)
        add(footerFileName)
    }
}

internal object StatsReportDisplayModelBuilder {
    const val MAX_CATEGORY_ROWS: Int = 6
    private val TIMESTAMP_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    fun build(request: StatsReportRenderRequest): StatsReportDisplayModel {
        val hide = request.hideAmounts
        val period = request.period
        val summary = request.summary
        val spec = request.exportSpec

        val granularityBadge = when (period.granularity) {
            StatsGranularity.WEEK -> "周报"
            StatsGranularity.MONTH -> "月报"
            StatsGranularity.YEAR -> "年报"
        }

        val expenseText = formatReportMoney(
            money = summary.totalExpense,
            hideAmounts = hide,
            showSign = false,
        )
        val incomeText = formatReportMoney(
            money = summary.totalIncome,
            hideAmounts = hide,
            showSign = false,
        )
        val netBalanceText = formatReportMoney(
            money = summary.netBalance,
            hideAmounts = hide,
            showSign = true,
        )

        val trendSection = buildTrendDisplay(request)
        val categorySection = buildCategoryDisplay(
            breakdown = request.categoryBreakdown,
            hideAmounts = hide,
        )
        val monthlyDist = request.monthlyDailyDistribution
            ?.takeIf { period.granularity == StatsGranularity.MONTH }
            ?.let { buildMonthlyDistributionDisplay(it, hideAmounts = hide) }

        return StatsReportDisplayModel(
            hideAmounts = hide,
            brandTitle = "nullCost 统计报表",
            granularityBadge = granularityBadge,
            privacyBadge = if (hide) "隐私打码" else null,
            periodTitle = period.label,
            periodSubtitle = period.subtitle,
            generatedAtLabel = "生成于 ${request.generatedAt.format(TIMESTAMP_FORMATTER)}",
            expenseLabel = "净支出",
            expenseText = expenseText,
            expenseTone = resolveExpenseTone(summary.totalExpense, hide),
            incomeLabel = "总收入",
            incomeText = incomeText,
            incomeTone = if (hide) ReportMetricTone.NEUTRAL else ReportMetricTone.INCOME,
            netBalanceLabel = "当期结余",
            netBalanceText = netBalanceText,
            netBalanceTone = resolveSignedTone(summary.netBalance, hide),
            transactionCountBadge = "计入 ${summary.transactionCount} 笔",
            comparisonRows = buildComparisonRows(request.comparison, hide),
            trendTitle = "收支趋势",
            trendSubtitle = trendSection.subtitle,
            trendEmptyMessage = trendSection.emptyMessage,
            trendYAxisLabels = trendSection.yAxisLabels,
            categoryTitle = "分类占比与排行",
            categorySubtitle = categorySection.subtitle,
            categoryEmptyMessage = categorySection.emptyMessage,
            categoryCenterLabel = categorySection.centerLabel,
            categoryCenterValueText = categorySection.centerValueText,
            categoryCenterTone = categorySection.centerTone,
            categoryCenterCountText = categorySection.centerCountText,
            categoryNegativeHint = categorySection.negativeHint,
            categoryRows = categorySection.rows,
            categoryOverflowSummary = categorySection.overflowSummary,
            monthlyDistribution = monthlyDist,
            footerNotice = "由 nullCost 纯离线生成 · 已冲抵退款，自动排除转账、还款、不计入收支及回收站记录",
            footerFileName = spec.fileName,
        )
    }

    private fun buildComparisonRows(
        comparison: StatsPeriodComparison,
        hideAmounts: Boolean,
    ): List<ReportComparisonRowDisplay> = buildList {
        comparison.sequential?.let { add(toComparisonRow(it, hideAmounts)) }
        comparison.yearOverYear?.let { add(toComparisonRow(it, hideAmounts)) }
    }

    private fun toComparisonRow(
        item: StatsPeriodComparisonItem,
        hideAmounts: Boolean,
    ): ReportComparisonRowDisplay = ReportComparisonRowDisplay(
        title = item.title,
        baselineLabel = "对比 ${item.baselinePeriod.label}",
        metrics = listOf(
            toComparisonMetric(item.expense, hideAmounts),
            toComparisonMetric(item.income, hideAmounts),
            toComparisonMetric(item.netBalance, hideAmounts),
        ),
    )

    private fun toComparisonMetric(
        metric: StatsMetricComparison,
        hideAmounts: Boolean,
    ): ReportComparisonMetricDisplay {
        val tone = if (hideAmounts) {
            ReportDeltaTone.NEUTRAL
        } else {
            when (metric.emphasis) {
                StatsDeltaEmphasis.FAVORABLE -> ReportDeltaTone.FAVORABLE
                StatsDeltaEmphasis.UNFAVORABLE -> ReportDeltaTone.UNFAVORABLE
                StatsDeltaEmphasis.NEUTRAL -> ReportDeltaTone.NEUTRAL
            }
        }
        return ReportComparisonMetricDisplay(
            label = metric.metricType.label,
            badgeText = if (hideAmounts) MoneyMaskFormatter.MASKED_PLACEHOLDER else metric.formattedChangeBadge,
            deltaText = if (hideAmounts) MoneyMaskFormatter.MASKED_PLACEHOLDER else metric.formattedDeltaText,
            tone = tone,
        )
    }

    private data class TrendDisplayBundle(
        val subtitle: String,
        val emptyMessage: String?,
        val yAxisLabels: List<String>,
    )

    private fun buildTrendDisplay(request: StatsReportRenderRequest): TrendDisplayBundle {
        val chart = request.trendChart
        val unitText = when (request.period.granularity) {
            StatsGranularity.WEEK -> "按天 · ${chart.points.size}天"
            StatsGranularity.MONTH -> "按天 · ${chart.points.size}天"
            StatsGranularity.YEAR -> "按月 · ${chart.points.size}个月"
        }
        val subtitle = "$unitText · ${request.chartType.label}图 · ${request.seriesMode.label}"
        val hasActivity = !chart.isEmpty && (chart.hasNonZeroValues || chart.points.any { it.bucket.hasActivity })
        val emptyMessage = if (hasActivity) null else "当前周期暂无收支趋势数据"
        val yLabels = chart.yAxisTicks.map { tick ->
            if (request.hideAmounts) MoneyMaskFormatter.MASKED_PLACEHOLDER else tick.label
        }
        return TrendDisplayBundle(
            subtitle = subtitle,
            emptyMessage = emptyMessage,
            yAxisLabels = yLabels,
        )
    }

    private data class CategoryDisplayBundle(
        val subtitle: String,
        val emptyMessage: String?,
        val centerLabel: String,
        val centerValueText: String,
        val centerTone: ReportMetricTone,
        val centerCountText: String,
        val negativeHint: String?,
        val rows: List<ReportCategoryRowDisplay>,
        val overflowSummary: String?,
    )

    private fun buildCategoryDisplay(
        breakdown: StatsCategoryBreakdown,
        hideAmounts: Boolean,
    ): CategoryDisplayBundle {
        val subtitle = if (breakdown.isEmpty) {
            breakdown.direction.titleLabel
        } else {
            "${breakdown.direction.titleLabel} · 共 ${breakdown.items.size} 个分类"
        }
        val emptyMessage = if (breakdown.isEmpty) {
            val dirText = if (breakdown.direction == StatsCategoryDirection.EXPENSE) "支出" else "收入"
            "当前周期暂无${dirText}分类统计数据"
        } else {
            null
        }
        val centerLabel = if (
            !hideAmounts &&
            breakdown.direction == StatsCategoryDirection.EXPENSE &&
            breakdown.netTotal.isNegative
        ) {
            "净退款"
        } else {
            breakdown.direction.centerTotalLabel
        }
        val centerTone = resolveCategoryTone(
            direction = breakdown.direction,
            money = breakdown.netTotal,
            hideAmounts = hideAmounts,
        )
        val visibleItems = breakdown.items.take(MAX_CATEGORY_ROWS)
        val rows = visibleItems.map { item ->
            toCategoryRowDisplay(
                item = item,
                direction = breakdown.direction,
                hideAmounts = hideAmounts,
            )
        }
        val remainingCount = (breakdown.items.size - visibleItems.size).coerceAtLeast(0)
        val overflowSummary = if (remainingCount > 0) {
            val remainingTx = breakdown.items.drop(MAX_CATEGORY_ROWS).sumOf { it.transactionCount }
            "其余 $remainingCount 个分类共 $remainingTx 笔记录"
        } else {
            null
        }
        val negativeHint = if (breakdown.hasNegativeNetItems && !hideAmounts) {
            "含退款超出支出的净退款分类，环形图按正额分类占比绘制"
        } else {
            null
        }

        return CategoryDisplayBundle(
            subtitle = subtitle,
            emptyMessage = emptyMessage,
            centerLabel = centerLabel,
            centerValueText = formatReportMoney(
                money = breakdown.netTotal,
                hideAmounts = hideAmounts,
                showSign = breakdown.netTotal.isNegative,
            ),
            centerTone = centerTone,
            centerCountText = "${breakdown.totalTransactionCount} 笔",
            negativeHint = negativeHint,
            rows = rows,
            overflowSummary = overflowSummary,
        )
    }

    private fun toCategoryRowDisplay(
        item: StatsCategoryRankItem,
        direction: StatsCategoryDirection,
        hideAmounts: Boolean,
    ): ReportCategoryRowDisplay {
        val shareText = if (hideAmounts && item.isNegativeNet) {
            MoneyMaskFormatter.MASKED_PLACEHOLDER
        } else {
            item.formattedShare
        }
        return ReportCategoryRowDisplay(
            rankLabel = "${item.rank}",
            name = if (item.isArchived) "${item.categoryName}（已停用）" else item.categoryName,
            isArchived = item.isArchived,
            shareAndCountText = "$shareText · ${item.transactionCount} 笔",
            formattedValueText = formatReportMoney(
                money = item.amount,
                hideAmounts = hideAmounts,
                showSign = item.isNegativeNet,
            ),
            valueTone = resolveCategoryTone(
                direction = direction,
                money = item.amount,
                hideAmounts = hideAmounts,
            ),
            colorArgb = item.colorArgb,
            barProgress = item.barProgress,
        )
    }

    private fun resolveCategoryTone(
        direction: StatsCategoryDirection,
        money: Money,
        hideAmounts: Boolean,
    ): ReportMetricTone = when {
        hideAmounts -> ReportMetricTone.NEUTRAL
        money.isNegative -> resolveSignedTone(money, hideAmounts = false)
        direction == StatsCategoryDirection.EXPENSE -> ReportMetricTone.EXPENSE
        else -> ReportMetricTone.INCOME
    }

    private fun buildMonthlyDistributionDisplay(
        distribution: StatsMonthlyDailyDistribution,
        hideAmounts: Boolean,
    ): ReportMonthlyDistDisplay {
        val subtitle = "${distribution.year}年${distribution.month}月 · " +
            "有记录 ${distribution.activeDayCount}/${distribution.cells.size} 天 · ${distribution.metric.label}"
        val peakSummary = distribution.peakCell?.let { peak ->
            val valueText = formatReportMoney(
                money = peak.metricAmount,
                hideAmounts = hideAmounts,
                showSign = distribution.metric == StatsDailyDistributionMetric.NET_BALANCE,
            )
            "单日峰值：${distribution.month}月${peak.dayOfMonth}日 · $valueText"
        } ?: "本月暂无每日收支分布数据"
        val legendHint = when (distribution.metric) {
            StatsDailyDistributionMetric.EXPENSE -> "颜色越深表示当日支出越高"
            StatsDailyDistributionMetric.INCOME -> "颜色越深表示当日收入越高"
            StatsDailyDistributionMetric.NET_BALANCE -> "绿为正结余，红为负结余"
        }
        val yLabels = distribution.barYAxisTicks.map { tick ->
            if (hideAmounts) MoneyMaskFormatter.MASKED_PLACEHOLDER else tick.label
        }
        return ReportMonthlyDistDisplay(
            title = "月度每日分布",
            subtitle = subtitle,
            peakSummaryText = peakSummary,
            legendHint = legendHint,
            yAxisLabels = yLabels,
        )
    }

    private fun formatReportMoney(
        money: Money,
        hideAmounts: Boolean,
        showSign: Boolean,
    ): String = MoneyMaskFormatter.format(
        money = money,
        hideAmounts = hideAmounts,
        showSign = showSign,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )

    private fun resolveExpenseTone(
        money: Money,
        hideAmounts: Boolean,
    ): ReportMetricTone = when {
        hideAmounts -> ReportMetricTone.NEUTRAL
        money.isNegative -> ReportMetricTone.INCOME
        else -> ReportMetricTone.EXPENSE
    }

    private fun resolveSignedTone(
        money: Money,
        hideAmounts: Boolean,
    ): ReportMetricTone = when {
        hideAmounts -> ReportMetricTone.NEUTRAL
        money.isPositive -> ReportMetricTone.INCOME
        money.isNegative -> ReportMetricTone.EXPENSE
        else -> ReportMetricTone.NEUTRAL
    }
}
