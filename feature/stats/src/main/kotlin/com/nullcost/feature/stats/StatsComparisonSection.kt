package com.nullcost.feature.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.NullCostTheme

const val STATS_COMPARISON_SECTION_TAG: String = "stats_comparison_section"
const val STATS_COMPARISON_SEQUENTIAL_TAG: String = "stats_comparison_sequential"
const val STATS_COMPARISON_YOY_TAG: String = "stats_comparison_yoy"
const val STATS_COMPARISON_SEQUENTIAL_UNAVAILABLE_TAG: String = "stats_comparison_sequential_unavailable"
const val STATS_COMPARISON_YOY_UNAVAILABLE_TAG: String = "stats_comparison_yoy_unavailable"

fun statsComparisonBadgeTag(
    scope: String,
    metric: StatsComparisonMetricType,
): String = "stats_comparison_${scope}_${metric.name.lowercase()}_badge"

fun statsComparisonDeltaTag(
    scope: String,
    metric: StatsComparisonMetricType,
): String = "stats_comparison_${scope}_${metric.name.lowercase()}_delta"

@Composable
internal fun StatsComparisonSection(
    granularity: StatsGranularity,
    comparison: StatsPeriodComparison,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val sectionTitle = if (granularity == StatsGranularity.YEAR) {
        "年度同比对比"
    } else {
        "环比 / 同比对比"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(STATS_COMPARISON_SECTION_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = sectionTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (granularity != StatsGranularity.YEAR) {
                ComparisonScopeBlock(
                    scope = "sequential",
                    item = comparison.sequential,
                    unavailableReason = comparison.sequentialUnavailableReason,
                    blockTag = STATS_COMPARISON_SEQUENTIAL_TAG,
                    unavailableTag = STATS_COMPARISON_SEQUENTIAL_UNAVAILABLE_TAG,
                )
                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
            }

            ComparisonScopeBlock(
                scope = "yoy",
                item = comparison.yearOverYear,
                unavailableReason = comparison.yearOverYearUnavailableReason,
                blockTag = STATS_COMPARISON_YOY_TAG,
                unavailableTag = STATS_COMPARISON_YOY_UNAVAILABLE_TAG,
            )
        }
    }
}

@Composable
private fun ComparisonScopeBlock(
    scope: String,
    item: StatsPeriodComparisonItem?,
    unavailableReason: String?,
    blockTag: String,
    unavailableTag: String,
) {
    val spacing = NullCostTheme.spacing
    if (item == null) {
        Text(
            text = unavailableReason ?: "暂无可比周期",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(unavailableTag),
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(blockTag),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "对比 ${item.baselinePeriod.label}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            ComparisonMetricColumn(
                scope = scope,
                metric = item.expense,
                modifier = Modifier.weight(1f),
            )
            ComparisonMetricColumn(
                scope = scope,
                metric = item.income,
                modifier = Modifier.weight(1f),
            )
            ComparisonMetricColumn(
                scope = scope,
                metric = item.netBalance,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ComparisonMetricColumn(
    scope: String,
    metric: StatsMetricComparison,
    modifier: Modifier = Modifier,
) {
    val hideAmounts = LocalHideAmounts.current
    val spacing = NullCostTheme.spacing
    val colors = resolveDeltaColors(emphasis = metric.emphasis, hideAmounts = hideAmounts)
    val badgeText = if (hideAmounts) MoneyMaskFormatter.MASKED_PLACEHOLDER else metric.formattedChangeBadge
    val deltaText = if (hideAmounts) MoneyMaskFormatter.MASKED_PLACEHOLDER else metric.formattedDeltaText

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.sm, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = metric.metricType.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = colors.container,
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag(statsComparisonBadgeTag(scope, metric.metricType)),
                )
            }
            Text(
                text = deltaText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = if (hideAmounts) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(statsComparisonDeltaTag(scope, metric.metricType)),
            )
        }
    }
}

private data class DeltaColorPair(
    val container: Color,
    val content: Color,
)

@Composable
private fun resolveDeltaColors(
    emphasis: StatsDeltaEmphasis,
    hideAmounts: Boolean,
): DeltaColorPair {
    if (hideAmounts || emphasis == StatsDeltaEmphasis.NEUTRAL) {
        return DeltaColorPair(
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val extended = NullCostTheme.colors
    return when (emphasis) {
        StatsDeltaEmphasis.FAVORABLE -> DeltaColorPair(
            container = extended.incomeContainer,
            content = extended.income,
        )

        StatsDeltaEmphasis.UNFAVORABLE -> DeltaColorPair(
            container = extended.expenseContainer,
            content = extended.expense,
        )

        StatsDeltaEmphasis.NEUTRAL -> DeltaColorPair(
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
