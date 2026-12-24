package com.nullcost.feature.assets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.SavingsPlanProgress
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.NullCostTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SavingsPlanOverviewBanner(
    activeCount: Int,
    completedCount: Int,
    overdueCount: Int,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val inProgressCount = (activeCount - completedCount).coerceAtLeast(0)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(SAVINGS_PLAN_OVERVIEW_BANNER_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            PlanBadgePill(
                label = "进行中 $inProgressCount",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            PlanBadgePill(
                label = "已完成 $completedCount",
                containerColor = NullCostTheme.colors.incomeContainer,
                contentColor = NullCostTheme.colors.income,
            )
            if (overdueCount > 0) {
                PlanBadgePill(
                    label = "已逾期 $overdueCount",
                    containerColor = NullCostTheme.colors.expenseContainer,
                    contentColor = NullCostTheme.colors.expense,
                )
            }
        }
    }
}

@Composable
internal fun SavingsPlanCard(
    item: SavingsPlanItemUiModel,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val plan = item.plan

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(savingsPlanCardTag(plan.id)),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            SavingsPlanCardHeader(item = item)
            SavingsPlanProgressSection(item = item)
            SavingsPlanGapStrip(item = item)
            SavingsPlanLinkedAccountsStrip(item = item)

            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

            SavingsPlanCardActions(
                planId = plan.id,
                onEdit = onEdit,
                onArchive = onArchive,
            )
        }
    }
}

@Composable
private fun SavingsPlanCardHeader(item: SavingsPlanItemUiModel) {
    val plan = item.plan
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = plan.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (plan.note.isNotBlank()) {
                Text(
                    text = plan.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SavingsPlanStatusBadge(item = item)
    }
}

@Composable
private fun SavingsPlanStatusBadge(item: SavingsPlanItemUiModel) {
    val extended = NullCostTheme.colors
    val (label, containerColor, contentColor) = when {
        item.progress.isCompleted -> Triple("已完成", extended.incomeContainer, extended.income)
        item.progress.isOverdue -> Triple(
            "已逾期 ${item.overdueDays} 天",
            extended.expenseContainer,
            extended.expense,
        )
        item.isDueToday -> Triple("今日到期", extended.warningContainer, extended.warning)
        else -> Triple(
            "进行中",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
    PlanBadgePill(
        label = label,
        containerColor = containerColor,
        contentColor = contentColor,
        modifier = Modifier.testTag(savingsPlanStatusBadgeTag(item.plan.id)),
    )
}

@Composable
private fun SavingsPlanProgressSection(item: SavingsPlanItemUiModel) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val progress = item.progress
    val formattedSaved = MoneyMaskFormatter.format(
        money = progress.currentSaved,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )
    val formattedTarget = MoneyMaskFormatter.format(
        money = progress.targetAmount,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )
    val barColor = when {
        hideAmounts -> MaterialTheme.colorScheme.primary
        progress.isCompleted -> NullCostTheme.colors.income
        progress.isOverdue -> NullCostTheme.colors.expense
        else -> MaterialTheme.colorScheme.primary
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已存 $formattedSaved / 目标 $formattedTarget",
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .testTag(savingsPlanAmountsTag(item.plan.id)),
            )
            Text(
                text = formatProgressPercentage(progress.progressBasisPoints),
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                color = barColor,
                modifier = Modifier
                    .padding(start = spacing.sm)
                    .testTag(savingsPlanProgressPercentTag(item.plan.id)),
            )
        }
        LinearProgressIndicator(
            progress = { progress.progressBasisPoints / SavingsPlanProgress.MAX_BASIS_POINTS.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(MaterialTheme.shapes.small)
                .testTag(savingsPlanProgressBarTag(item.plan.id)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }
}

@Composable
private fun SavingsPlanGapStrip(item: SavingsPlanItemUiModel) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val progress = item.progress
    val formattedRemaining = MoneyMaskFormatter.format(
        money = progress.remainingAmount,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )
    val formattedMonthly = progress.requiredMonthlySavings?.let { monthly ->
        MoneyMaskFormatter.format(
            money = monthly,
            hideAmounts = hideAmounts,
            currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
            withGrouping = true,
        )
    }

    val remainingLabel = if (progress.isCompleted) {
        "已达成目标"
    } else {
        "还差 $formattedRemaining"
    }
    val remainingColor = when {
        hideAmounts -> MaterialTheme.colorScheme.onSurface
        progress.isCompleted -> NullCostTheme.colors.income
        progress.isOverdue -> NullCostTheme.colors.expense
        else -> MaterialTheme.colorScheme.onSurface
    }
    val gapLabel = buildSavingsGapSummary(item = item, formattedMonthly = formattedMonthly)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = remainingLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = remainingColor,
                modifier = Modifier.testTag(savingsPlanRemainingTag(item.plan.id)),
            )
            Text(
                text = gapLabel,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(savingsPlanGapTag(item.plan.id)),
            )
        }
    }
}

internal fun buildSavingsGapSummary(
    item: SavingsPlanItemUiModel,
    formattedMonthly: String?,
): String {
    val progress = item.progress
    val targetDate = item.plan.targetDateEpochDay
    val formattedDate = targetDate?.let(SavingsPlanFormValidator::formatEpochDay)
    val amountText = formattedMonthly ?: MoneyMaskFormatter.MASKED_PLACEHOLDER

    return when {
        progress.isCompleted && formattedDate != null -> "目标日期 $formattedDate · 已达成目标"
        progress.isCompleted -> "目标已达成"
        progress.isOverdue && formattedDate != null ->
            "已逾期 ${item.overdueDays} 天（$formattedDate）· 需一次性补足 $amountText"
        item.isDueToday && formattedDate != null ->
            "今日到期（$formattedDate）· 需补足 $amountText"
        formattedDate != null && progress.monthsRemaining != null && progress.monthsRemaining!! > 0 ->
            "目标 $formattedDate · 剩余 ${progress.monthsRemaining} 个月 · 月均需存 $amountText/月"
        else -> "未设目标日期 · 可随时补充"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavingsPlanLinkedAccountsStrip(item: SavingsPlanItemUiModel) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(savingsPlanLinkedAccountsTag(item.plan.id)),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        if (item.linkedAccounts.isEmpty() && item.archivedLinkedAccountCount == 0) {
            Text(
                text = "暂未关联账户",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (item.linkedAccounts.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    item.linkedAccounts.forEach { account ->
                        val chipText = if (account.isLiability) {
                            "${account.name}（负债）"
                        } else {
                            account.name
                        }
                        PlanBadgePill(
                            label = chipText,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (item.archivedLinkedAccountCount > 0) {
                Text(
                    text = "含 ${item.archivedLinkedAccountCount} 个已归档账户（未计入）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SavingsPlanCardActions(
    planId: Long,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(
            onClick = onEdit,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(savingsPlanEditButtonTag(planId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "编辑",
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        TextButton(
            onClick = onArchive,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag(savingsPlanArchiveButtonTag(planId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.Archive,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "归档",
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
internal fun ArchivedSavingsPlanSectionHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag(SAVINGS_PLAN_ARCHIVED_TOGGLE_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已归档计划 ($count)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "收起已归档计划" else "展开已归档计划",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ArchivedSavingsPlanCard(
    item: SavingsPlanItemUiModel,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val formattedTarget = MoneyMaskFormatter.format(
        money = item.plan.targetAmount,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(savingsPlanCardTag(item.plan.id)),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.plan.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "目标 $formattedTarget · ${formatProgressPercentage(item.progress.progressBasisPoints)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onRestore,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag(savingsPlanRestoreButtonTag(item.plan.id)),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Restore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "恢复",
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun PlanBadgePill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
