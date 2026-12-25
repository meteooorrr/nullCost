package com.nullcost.feature.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.CategoryIconBadge

const val STATS_CATEGORY_BREAKDOWN_CARD_TAG: String = "stats_category_breakdown_card"
const val STATS_CATEGORY_DIR_EXPENSE_TAG: String = "stats_category_dir_expense"
const val STATS_CATEGORY_DIR_INCOME_TAG: String = "stats_category_dir_income"
const val STATS_CATEGORY_PIE_CANVAS_TAG: String = "stats_category_pie_canvas"
const val STATS_CATEGORY_PIE_CENTER_LABEL_TAG: String = "stats_category_pie_center_label"
const val STATS_CATEGORY_PIE_CENTER_AMOUNT_TAG: String = "stats_category_pie_center_amount"
const val STATS_CATEGORY_EMPTY_TAG: String = "stats_category_empty"
const val STATS_CATEGORY_NEGATIVE_HINT_TAG: String = "stats_category_negative_hint"

fun statsCategoryRowTag(categoryId: Long?): String =
    "stats_category_row_${categoryId?.toString() ?: "uncategorized"}"

fun statsCategoryShareTag(categoryId: Long?): String =
    "stats_category_share_${categoryId?.toString() ?: "uncategorized"}"

fun statsCategoryCountTag(categoryId: Long?): String =
    "stats_category_count_${categoryId?.toString() ?: "uncategorized"}"

fun statsCategoryAmountTag(categoryId: Long?): String =
    "stats_category_amount_${categoryId?.toString() ?: "uncategorized"}"

private val PIE_DIAMETER = 164.dp
private val PIE_STROKE_WIDTH = 24.dp

@Composable
internal fun StatsCategoryBreakdownCard(
    breakdown: StatsCategoryBreakdown,
    onSelectDirection: (StatsCategoryDirection) -> Unit,
    onSelectCategory: (StatsCategoryRankItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(STATS_CATEGORY_BREAKDOWN_CARD_TAG),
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
            CategoryBreakdownHeaderRow(
                breakdown = breakdown,
                onSelectDirection = onSelectDirection,
            )

            if (breakdown.isEmpty) {
                CategoryBreakdownEmptyBody(direction = breakdown.direction)
            } else {
                StatsCategoryPieChart(
                    breakdown = breakdown,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                if (breakdown.hasNegativeNetItems && !hideAmounts) {
                    Text(
                        text = "含退款超出支出的净退款分类，饼图按正额分类占比绘制",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(STATS_CATEGORY_NEGATIVE_HINT_TAG),
                    )
                }

                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    breakdown.items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                        }
                        StatsCategoryRankRow(
                            item = item,
                            direction = breakdown.direction,
                            onClick = { onSelectCategory(item) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryBreakdownHeaderRow(
    breakdown: StatsCategoryBreakdown,
    onSelectDirection: (StatsCategoryDirection) -> Unit,
) {
    val entries = StatsCategoryDirection.entries
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "分类占比与排行",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (breakdown.isEmpty) {
                    breakdown.direction.titleLabel
                } else {
                    "${breakdown.direction.titleLabel} · 共 ${breakdown.items.size} 个分类"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        SingleChoiceSegmentedButtonRow(modifier = Modifier.width(128.dp)) {
            entries.forEachIndexed { index, dir ->
                val tag = when (dir) {
                    StatsCategoryDirection.EXPENSE -> STATS_CATEGORY_DIR_EXPENSE_TAG
                    StatsCategoryDirection.INCOME -> STATS_CATEGORY_DIR_INCOME_TAG
                }
                SegmentedButton(
                    selected = breakdown.direction == dir,
                    onClick = { onSelectDirection(dir) },
                    icon = {},
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = entries.size),
                    modifier = Modifier.testTag(tag),
                    label = {
                        Text(
                            text = dir.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun CategoryBreakdownEmptyBody(direction: StatsCategoryDirection) {
    val label = if (direction == StatsCategoryDirection.EXPENSE) "支出" else "收入"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = NullCostTheme.spacing.lg)
            .testTag(STATS_CATEGORY_EMPTY_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "当前周期暂无${label}分类统计数据",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StatsCategoryPieChart(
    breakdown: StatsCategoryBreakdown,
    modifier: Modifier = Modifier,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val separatorColor = MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier.size(PIE_DIAMETER),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .size(PIE_DIAMETER)
                .testTag(STATS_CATEGORY_PIE_CANVAS_TAG),
        ) {
            drawCategoryDonutSlices(
                slices = breakdown.pieSlices,
                trackColor = trackColor,
                separatorColor = separatorColor,
            )
        }
        CategoryPieCenterSummary(breakdown = breakdown)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCategoryDonutSlices(
    slices: List<StatsCategoryPieSlice>,
    trackColor: Color,
    separatorColor: Color,
) {
    val strokePx = PIE_STROKE_WIDTH.toPx()
    val inset = strokePx / 2f
    val arcSize = Size(
        width = (size.width - strokePx).coerceAtLeast(1f),
        height = (size.height - strokePx).coerceAtLeast(1f),
    )
    val topLeft = Offset(inset, inset)
    val strokeStyle = Stroke(width = strokePx, cap = StrokeCap.Butt)

    if (slices.isEmpty()) {
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = strokeStyle,
        )
        return
    }

    val minSweep = slices.minOfOrNull { it.sweepAngleDeg } ?: 0f
    val useGap = slices.size > 1 && minSweep >= 4f
    val gapDeg = if (useGap) 1.5f else 0f

    slices.forEach { slice ->
        val drawSweep = (slice.sweepAngleDeg - gapDeg).coerceAtLeast(0.5f)
        drawArc(
            color = Color(slice.colorArgb),
            startAngle = slice.startAngleDeg + gapDeg / 2f,
            sweepAngle = drawSweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = strokeStyle,
        )
    }

    if (!useGap && slices.size > 1) {
        drawCircle(
            color = separatorColor,
            radius = (arcSize.width / 2f - strokePx / 2f).coerceAtLeast(0f),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}

@Composable
private fun CategoryPieCenterSummary(breakdown: StatsCategoryBreakdown) {
    val hideAmounts = LocalHideAmounts.current
    val centerLabel = if (
        !hideAmounts &&
        breakdown.direction == StatsCategoryDirection.EXPENSE &&
        breakdown.netTotal.isNegative
    ) {
        "净退款"
    } else {
        breakdown.direction.centerTotalLabel
    }
    val centerTone = when {
        breakdown.netTotal.isNegative -> MoneyTone.AUTO_SIGNED
        breakdown.direction == StatsCategoryDirection.EXPENSE -> MoneyTone.EXPENSE
        else -> MoneyTone.INCOME
    }

    Column(
        modifier = Modifier.widthIn(max = 104.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = centerLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag(STATS_CATEGORY_PIE_CENTER_LABEL_TAG),
        )
        MoneyText(
            money = breakdown.netTotal,
            tone = centerTone,
            color = if (hideAmounts) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(STATS_CATEGORY_PIE_CENTER_AMOUNT_TAG),
        )
        Text(
            text = "${breakdown.totalTransactionCount} 笔",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatsCategoryRankRow(
    item: StatsCategoryRankItem,
    direction: StatsCategoryDirection,
    onClick: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val amountTone = when {
        item.isNegativeNet -> MoneyTone.AUTO_SIGNED
        direction == StatsCategoryDirection.EXPENSE -> MoneyTone.EXPENSE
        else -> MoneyTone.INCOME
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = spacing.sm)
            .testTag(statsCategoryRowTag(item.categoryId)),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                text = "${item.rank}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(20.dp),
            )
            CategoryIconBadge(
                iconKey = item.iconKey,
                colorArgb = item.colorArgb,
                contentDescription = item.categoryName,
                size = 34.dp,
                iconSize = 18.dp,
                archived = item.isArchived,
            )
            CategoryRankIdentityColumn(
                item = item,
                modifier = Modifier.weight(1f),
            )
            MoneyText(
                money = item.amount,
                tone = amountTone,
                color = if (hideAmounts) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(statsCategoryAmountTag(item.categoryId)),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "查看${item.categoryName}明细",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        CategoryShareBar(
            progress = item.barProgress,
            barColor = Color(item.colorArgb),
            modifier = Modifier.padding(start = 28.dp),
        )
    }
}

@Composable
private fun CategoryRankIdentityColumn(
    item: StatsCategoryRankItem,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = item.categoryName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (item.isArchived) {
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = "已停用",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.xs),
        ) {
            val hideAmounts = LocalHideAmounts.current
            val shareText = if (hideAmounts && item.isNegativeNet) {
                MoneyMaskFormatter.MASKED_PLACEHOLDER
            } else {
                item.formattedShare
            }
            Text(
                text = shareText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(statsCategoryShareTag(item.categoryId)),
            )
            Text(
                text = "· ${item.transactionCount} 笔",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(statsCategoryCountTag(item.categoryId)),
            )
        }
    }
}

@Composable
private fun CategoryShareBar(
    progress: Float,
    barColor: Color,
    modifier: Modifier = Modifier,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = clamped.coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(barColor),
            )
        }
    }
}
