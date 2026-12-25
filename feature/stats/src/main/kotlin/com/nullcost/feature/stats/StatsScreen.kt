package com.nullcost.feature.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Money
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PrivacyEyeToggleButton
import com.nullcost.core.ui.components.EmptyStateView

const val STATS_SCREEN_TAG: String = "stats_screen"
const val STATS_LIST_TAG: String = "stats_list"
const val STATS_GRANULARITY_WEEK_TAG: String = "stats_granularity_week"
const val STATS_GRANULARITY_MONTH_TAG: String = "stats_granularity_month"
const val STATS_GRANULARITY_YEAR_TAG: String = "stats_granularity_year"
const val STATS_PERIOD_PREV_TAG: String = "stats_period_prev"
const val STATS_PERIOD_NEXT_TAG: String = "stats_period_next"
const val STATS_PERIOD_LABEL_TAG: String = "stats_period_label"
const val STATS_PERIOD_SUBTITLE_TAG: String = "stats_period_subtitle"
const val STATS_PERIOD_TODAY_CHIP_TAG: String = "stats_period_today_chip"
const val STATS_SUMMARY_CARD_TAG: String = "stats_summary_card"
const val STATS_SUMMARY_EXPENSE_TAG: String = "stats_summary_expense"
const val STATS_SUMMARY_INCOME_TAG: String = "stats_summary_income"
const val STATS_SUMMARY_NET_TAG: String = "stats_summary_net"
const val STATS_SUMMARY_COUNT_TAG: String = "stats_summary_count"
const val STATS_BUCKET_HEADER_TAG: String = "stats_bucket_header"
const val STATS_BUCKET_TOGGLE_EMPTY_TAG: String = "stats_bucket_toggle_empty"

fun statsBucketRowTag(bucketKey: String): String = "stats_bucket_row_$bucketKey"

fun statsBucketExpenseTag(bucketKey: String): String = "stats_bucket_expense_$bucketKey"

fun statsBucketIncomeTag(bucketKey: String): String = "stats_bucket_income_$bucketKey"

fun statsBucketNetTag(bucketKey: String): String = "stats_bucket_net_$bucketKey"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    uiState: StatsUiState,
    onSelectGranularity: (StatsGranularity) -> Unit,
    onPreviousPeriod: () -> Unit,
    onNextPeriod: () -> Unit,
    onOpenPeriodPicker: () -> Unit,
    onJumpToCurrentPeriod: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectChartType: (StatsTrendChartType) -> Unit = {},
    onSelectSeriesMode: (StatsTrendSeriesMode) -> Unit = {},
    onSelectBucketAt: (Int) -> Unit = {},
    onStepSelectedBucket: (Int) -> Unit = {},
    onClearSelectedBucket: () -> Unit = {},
    onCategoryAction: (StatsCategoryAction) -> Unit = {},
    onDailyDistributionAction: (StatsDailyDistributionAction) -> Unit = {},
    onOpenExportDialog: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    var showEmptyBuckets by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(STATS_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "统计") },
                actions = {
                    IconButton(
                        onClick = onOpenExportDialog,
                        enabled = !uiState.isLoading,
                        modifier = Modifier.testTag(STATS_EXPORT_BUTTON_TAG),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "导出报表",
                        )
                    }
                    PrivacyEyeToggleButton()
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            StatsContentList(
                uiState = uiState,
                showEmptyBuckets = showEmptyBuckets,
                onToggleShowEmptyBuckets = { showEmptyBuckets = !showEmptyBuckets },
                onSelectGranularity = onSelectGranularity,
                onPreviousPeriod = onPreviousPeriod,
                onNextPeriod = onNextPeriod,
                onOpenPeriodPicker = onOpenPeriodPicker,
                onJumpToCurrentPeriod = onJumpToCurrentPeriod,
                onSelectChartType = onSelectChartType,
                onSelectSeriesMode = onSelectSeriesMode,
                onSelectBucketAt = onSelectBucketAt,
                onStepSelectedBucket = onStepSelectedBucket,
                onClearSelectedBucket = onClearSelectedBucket,
                onCategoryAction = onCategoryAction,
                onDailyDistributionAction = onDailyDistributionAction,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }

    uiState.categoryDetail?.let { detail ->
        StatsCategoryDetailDialog(
            detail = detail,
            onDismiss = { onCategoryAction(StatsCategoryAction.DismissDetail) },
        )
    }
}

@Composable
private fun StatsContentList(
    uiState: StatsUiState,
    showEmptyBuckets: Boolean,
    onToggleShowEmptyBuckets: () -> Unit,
    onSelectGranularity: (StatsGranularity) -> Unit,
    onPreviousPeriod: () -> Unit,
    onNextPeriod: () -> Unit,
    onOpenPeriodPicker: () -> Unit,
    onJumpToCurrentPeriod: () -> Unit,
    onSelectChartType: (StatsTrendChartType) -> Unit,
    onSelectSeriesMode: (StatsTrendSeriesMode) -> Unit,
    onSelectBucketAt: (Int) -> Unit,
    onStepSelectedBucket: (Int) -> Unit,
    onClearSelectedBucket: () -> Unit,
    onCategoryAction: (StatsCategoryAction) -> Unit,
    onDailyDistributionAction: (StatsDailyDistributionAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val displayedBuckets = if (showEmptyBuckets) {
        uiState.buckets
    } else {
        uiState.buckets.filter { it.hasActivity }
    }

    LazyColumn(
        modifier = modifier.testTag(STATS_LIST_TAG),
        contentPadding = PaddingValues(
            start = spacing.lg,
            top = spacing.sm,
            end = spacing.lg,
            bottom = spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "granularity_switcher") {
            StatsGranularitySwitcher(selected = uiState.granularity, onSelect = onSelectGranularity)
        }
        item(key = "period_navigation_bar") {
            StatsPeriodNavigationBar(
                period = uiState.selectedPeriod,
                isCurrentPeriod = uiState.isCurrentPeriod,
                canStepPrevious = uiState.canStepPrevious,
                canStepNext = uiState.canStepNext,
                rangeHint = uiState.activeDateBounds.formatRangeHint(),
                onPreviousPeriod = onPreviousPeriod,
                onNextPeriod = onNextPeriod,
                onOpenPeriodPicker = onOpenPeriodPicker,
                onJumpToCurrentPeriod = onJumpToCurrentPeriod,
            )
        }
        item(key = "period_summary_card") {
            StatsPeriodSummaryCard(uiState = uiState)
        }
        item(key = "period_comparison_section") {
            StatsComparisonSection(
                granularity = uiState.granularity,
                comparison = uiState.comparison,
            )
        }
        item(key = "trend_chart_card") {
            StatsTrendChartCard(
                uiState = uiState,
                onSelectChartType = onSelectChartType,
                onSelectSeriesMode = onSelectSeriesMode,
                onSelectBucketAt = onSelectBucketAt,
                onStepSelectedBucket = onStepSelectedBucket,
                onClearSelectedBucket = onClearSelectedBucket,
            )
        }
        item(key = "category_breakdown_card") {
            StatsCategoryBreakdownCard(
                breakdown = uiState.categoryBreakdown,
                onSelectDirection = { onCategoryAction(StatsCategoryAction.SelectDirection(it)) },
                onSelectCategory = { onCategoryAction(StatsCategoryAction.OpenDetail(it)) },
            )
        }
        uiState.monthlyDailyDistribution?.let { distribution ->
            item(key = "monthly_daily_distribution_card") {
                StatsMonthlyDailyDistributionCard(
                    distribution = distribution,
                    viewMode = uiState.dailyDistributionViewMode,
                    selectedCell = uiState.selectedDistributionCell,
                    selectedDayIndex = uiState.selectedDistributionDayIndex,
                    onAction = onDailyDistributionAction,
                )
            }
        }
        statsBreakdownSection(
            uiState = uiState,
            displayedBuckets = displayedBuckets,
            showEmptyBuckets = showEmptyBuckets,
            onToggleShowEmptyBuckets = onToggleShowEmptyBuckets,
            onOpenPeriodPicker = onOpenPeriodPicker,
        )
    }
}

private fun LazyListScope.statsBreakdownSection(
    uiState: StatsUiState,
    displayedBuckets: List<StatsPeriodBucket>,
    showEmptyBuckets: Boolean,
    onToggleShowEmptyBuckets: () -> Unit,
    onOpenPeriodPicker: () -> Unit,
) {
    if (!uiState.hasDataInPeriod) {
        item(key = "empty_period_state") {
            EmptyStateView(
                title = "${uiState.selectedPeriod.label}暂无统计数据",
                description = "当前周期暂无计入收支的流水（转账、还款、不计入收支及回收站记录不计入统计），可切换历史周期查看。",
                icon = Icons.Outlined.BarChart,
                actionLabel = "选择历史周期",
                onActionClick = onOpenPeriodPicker,
            )
        }
        return
    }
    item(key = "bucket_section_header") {
        StatsBucketSectionHeader(
            granularity = uiState.granularity,
            activeCount = uiState.activeBucketCount,
            totalCount = uiState.buckets.size,
            showEmptyBuckets = showEmptyBuckets,
            onToggleShowEmptyBuckets = onToggleShowEmptyBuckets,
        )
    }
    items(items = displayedBuckets, key = { bucket -> "bucket_${bucket.key}" }) { bucket ->
        StatsBucketRowCard(
            bucket = bucket,
            isSelected = bucket.key == uiState.selectedBucketKey,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsGranularitySwitcher(
    selected: StatsGranularity,
    onSelect: (StatsGranularity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = StatsGranularity.entries
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        entries.forEachIndexed { index, granularity ->
            val tag = when (granularity) {
                StatsGranularity.WEEK -> STATS_GRANULARITY_WEEK_TAG
                StatsGranularity.MONTH -> STATS_GRANULARITY_MONTH_TAG
                StatsGranularity.YEAR -> STATS_GRANULARITY_YEAR_TAG
            }
            SegmentedButton(
                selected = selected == granularity,
                onClick = { onSelect(granularity) },
                icon = {},
                shape = SegmentedButtonDefaults.itemShape(index = index, count = entries.size),
                modifier = Modifier.testTag(tag),
                label = {
                    Text(
                        text = granularity.displayLabel,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun StatsPeriodNavigationBar(
    period: StatsPeriod,
    isCurrentPeriod: Boolean,
    canStepPrevious: Boolean,
    canStepNext: Boolean,
    rangeHint: String?,
    onPreviousPeriod: () -> Unit,
    onNextPeriod: () -> Unit,
    onOpenPeriodPicker: () -> Unit,
    onJumpToCurrentPeriod: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        PeriodStepperRow(
            periodLabel = period.label,
            canStepPrevious = canStepPrevious,
            canStepNext = canStepNext,
            onPreviousPeriod = onPreviousPeriod,
            onNextPeriod = onNextPeriod,
            onOpenPeriodPicker = onOpenPeriodPicker,
        )
        PeriodMetadataRow(
            period = period,
            isCurrentPeriod = isCurrentPeriod,
            rangeHint = rangeHint,
            onJumpToCurrentPeriod = onJumpToCurrentPeriod,
        )
    }
}

@Composable
private fun PeriodStepperRow(
    periodLabel: String,
    canStepPrevious: Boolean,
    canStepNext: Boolean,
    onPreviousPeriod: () -> Unit,
    onNextPeriod: () -> Unit,
    onOpenPeriodPicker: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(
            onClick = onPreviousPeriod,
            enabled = canStepPrevious,
            modifier = Modifier.testTag(STATS_PERIOD_PREV_TAG),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = "上一周期",
            )
        }

        TextButton(
            onClick = onOpenPeriodPicker,
            modifier = Modifier
                .weight(1f)
                .testTag(STATS_PERIOD_LABEL_TAG),
        ) {
            Text(
                text = periodLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Outlined.ArrowDropDown,
                contentDescription = "选择历史周期",
                modifier = Modifier.size(20.dp),
            )
        }

        IconButton(
            onClick = onNextPeriod,
            enabled = canStepNext,
            modifier = Modifier.testTag(STATS_PERIOD_NEXT_TAG),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "下一周期",
            )
        }
    }
}

@Composable
private fun PeriodMetadataRow(
    period: StatsPeriod,
    isCurrentPeriod: Boolean,
    rangeHint: String?,
    onJumpToCurrentPeriod: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = period.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(STATS_PERIOD_SUBTITLE_TAG),
            )
            if (rangeHint != null) {
                Text(
                    text = rangeHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!isCurrentPeriod) {
            AssistChip(
                onClick = onJumpToCurrentPeriod,
                label = {
                    Text(
                        text = period.granularity.backToCurrentLabel,
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                modifier = Modifier.testTag(STATS_PERIOD_TODAY_CHIP_TAG),
            )
        }
    }
}

@Composable
private fun StatsPeriodSummaryCard(uiState: StatsUiState) {
    val spacing = NullCostTheme.spacing
    val summary = uiState.summary

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STATS_SUMMARY_CARD_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(
                        text = "${uiState.selectedPeriod.label} 净支出",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MoneyText(
                        money = summary.totalExpense,
                        tone = MoneyTone.EXPENSE,
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.testTag(STATS_SUMMARY_EXPENSE_TAG),
                    )
                }

                Text(
                    text = "计入 ${summary.transactionCount} 笔",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(STATS_SUMMARY_COUNT_TAG),
                )
            }

            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

            SummarySecondaryMetricsRow(
                totalIncome = summary.totalIncome,
                netBalance = summary.netBalance,
            )

            Text(
                text = "净支出口径：已冲抵退款，自动排除转账、还款、不计入收支及回收站记录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SummarySecondaryMetricsRow(
    totalIncome: Money,
    netBalance: Money,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.lg),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = "总收入",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MoneyText(
                money = totalIncome,
                tone = MoneyTone.INCOME,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(STATS_SUMMARY_INCOME_TAG),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = "净结余",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MoneyText(
                money = netBalance,
                tone = MoneyTone.AUTO_SIGNED,
                showSign = true,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(STATS_SUMMARY_NET_TAG),
            )
        }
    }
}

@Composable
private fun StatsBucketSectionHeader(
    granularity: StatsGranularity,
    activeCount: Int,
    totalCount: Int,
    showEmptyBuckets: Boolean,
    onToggleShowEmptyBuckets: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(STATS_BUCKET_HEADER_TAG),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = granularity.breakdownTitle,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "有记录 $activeCount / $totalCount ${granularity.bucketUnitLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (activeCount < totalCount) {
            FilterChip(
                selected = showEmptyBuckets,
                onClick = onToggleShowEmptyBuckets,
                label = {
                    Text(
                        text = if (showEmptyBuckets) "显示全部" else "仅看有记录",
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                modifier = Modifier.testTag(STATS_BUCKET_TOGGLE_EMPTY_TAG),
            )
        }
    }
}

@Composable
private fun StatsBucketRowCard(
    bucket: StatsPeriodBucket,
    isSelected: Boolean,
) {
    val spacing = NullCostTheme.spacing
    val border = if (isSelected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(statsBucketRowTag(bucket.key)),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.lg, vertical = spacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = bucket.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (bucket.hasActivity) "${bucket.summary.transactionCount} 笔" else "无记录",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            BucketAmountsColumn(bucket = bucket)
        }
    }
}

@Composable
private fun BucketAmountsColumn(bucket: StatsPeriodBucket) {
    val spacing = NullCostTheme.spacing
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        LabeledAmountInline(
            prefix = "支",
            money = bucket.summary.totalExpense,
            tone = MoneyTone.EXPENSE,
            showSign = false,
            style = MaterialTheme.typography.bodyMedium,
            amountTag = statsBucketExpenseTag(bucket.key),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LabeledAmountInline(
                prefix = "收",
                money = bucket.summary.totalIncome,
                tone = MoneyTone.INCOME,
                showSign = false,
                style = MaterialTheme.typography.labelMedium,
                amountTag = statsBucketIncomeTag(bucket.key),
            )
            LabeledAmountInline(
                prefix = "余",
                money = bucket.summary.netBalance,
                tone = MoneyTone.AUTO_SIGNED,
                showSign = true,
                style = MaterialTheme.typography.labelMedium,
                amountTag = statsBucketNetTag(bucket.key),
            )
        }
    }
}

@Composable
private fun LabeledAmountInline(
    prefix: String,
    money: Money,
    tone: MoneyTone,
    showSign: Boolean,
    style: androidx.compose.ui.text.TextStyle,
    amountTag: String,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = prefix,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MoneyText(
            money = money,
            tone = tone,
            showSign = showSign,
            style = style,
            modifier = Modifier.testTag(amountTag),
        )
    }
}
