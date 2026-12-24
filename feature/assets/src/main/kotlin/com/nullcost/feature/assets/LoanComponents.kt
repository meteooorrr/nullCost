package com.nullcost.feature.assets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.FilterChip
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
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.model.SavingsPlanProgress
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme

/**
 * Summary card embedded in the `账户明细` Asset / Liability detail sections reflecting unsettled
 * lending (`借出应收`) or borrowing (`借入应付`) totals, tapping straight into the Loans tab.
 */
@Composable
internal fun UnsettledLoanDetailCard(
    direction: LoanDirection,
    count: Int,
    totalRemaining: Money,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val isLend = direction == LoanDirection.LEND
    val accent = when {
        hideAmounts -> MaterialTheme.colorScheme.onSurfaceVariant
        isLend -> NullCostTheme.colors.income
        else -> NullCostTheme.colors.expense
    }
    val container = when {
        hideAmounts -> MaterialTheme.colorScheme.surfaceContainerHigh
        isLend -> NullCostTheme.colors.incomeContainer
        else -> NullCostTheme.colors.expenseContainer
    }
    val tone = if (hideAmounts) MoneyTone.DEFAULT else if (isLend) MoneyTone.INCOME else MoneyTone.EXPENSE

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(if (isLend) ASSETS_UNSETTLED_LEND_CARD_TAG else ASSETS_UNSETTLED_BORROW_CARD_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Surface(modifier = Modifier.size(40.dp), shape = CircleShape, color = container) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isLend) {
                            Icons.AutoMirrored.Outlined.CallMade
                        } else {
                            Icons.AutoMirrored.Outlined.CallReceived
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isLend) "借出应收（别人欠我）" else "借入应付（我欠别人）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$count 笔未结清 · 点击查看借支台账",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MoneyText(
                money = totalRemaining,
                hideAmounts = hideAmounts,
                tone = tone,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.testTag(
                    if (isLend) ASSETS_UNSETTLED_LEND_AMOUNT_TAG else ASSETS_UNSETTLED_BORROW_AMOUNT_TAG,
                ),
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = "查看借支台账",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun LoanSummaryCard(
    unsettledLendTotal: Money,
    unsettledLendCount: Int,
    unsettledBorrowTotal: Money,
    unsettledBorrowCount: Int,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val lendTone = if (hideAmounts || unsettledLendTotal.isZero) MoneyTone.DEFAULT else MoneyTone.INCOME
    val borrowTone = if (hideAmounts || unsettledBorrowTotal.isZero) MoneyTone.DEFAULT else MoneyTone.EXPENSE

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(LOAN_SUMMARY_CARD_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "未结清借出 · 计入资产",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = unsettledLendTotal,
                    hideAmounts = hideAmounts,
                    tone = lendTone,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag(LOAN_SUMMARY_LEND_VALUE_TAG),
                )
                Text(
                    text = "$unsettledLendCount 笔待收回",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "未结清借入 · 计入负债",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = unsettledBorrowTotal,
                    hideAmounts = hideAmounts,
                    tone = borrowTone,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag(LOAN_SUMMARY_BORROW_VALUE_TAG),
                )
                Text(
                    text = "$unsettledBorrowCount 笔待归还",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun LoanDirectionFilterRow(
    selectedFilter: LoanDirectionFilter,
    onSelectFilter: (LoanDirectionFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(LOAN_FILTER_ROW_TAG),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        FilterChip(
            selected = selectedFilter == LoanDirectionFilter.ALL,
            onClick = { onSelectFilter(LoanDirectionFilter.ALL) },
            label = { Text(text = "全部") },
            modifier = Modifier.testTag(LOAN_FILTER_ALL_TAG),
        )
        FilterChip(
            selected = selectedFilter == LoanDirectionFilter.LEND,
            onClick = { onSelectFilter(LoanDirectionFilter.LEND) },
            label = { Text(text = "借出") },
            modifier = Modifier.testTag(LOAN_FILTER_LEND_TAG),
        )
        FilterChip(
            selected = selectedFilter == LoanDirectionFilter.BORROW,
            onClick = { onSelectFilter(LoanDirectionFilter.BORROW) },
            label = { Text(text = "借入") },
            modifier = Modifier.testTag(LOAN_FILTER_BORROW_TAG),
        )
    }
}

@Composable
internal fun LoanSectionHeader(
    title: String,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = spacing.xs)
            .testTag(tag),
    )
}

@Composable
internal fun LoanCard(
    item: LoanItemUiModel,
    onRepay: () -> Unit,
    onOpenDetail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val loan = item.loan

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(loanCardTag(loan.id)),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            LoanCardHeader(item = item)
            LoanCardProgressSection(item = item)
            LoanCardMetadataStrip(item = item)
            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
            LoanCardActions(
                item = item,
                onRepay = onRepay,
                onOpenDetail = onOpenDetail,
                onEdit = onEdit,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun LoanCardHeader(item: LoanItemUiModel) {
    val loan = item.loan
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val extended = NullCostTheme.colors
    val isLend = loan.direction == LoanDirection.LEND
    val remainingLabel = when {
        loan.settled -> "已结清"
        isLend -> "待收回"
        else -> "待归还"
    }
    val remainingTone = when {
        hideAmounts || loan.settled -> MoneyTone.DEFAULT
        isLend -> MoneyTone.INCOME
        else -> MoneyTone.EXPENSE
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = loan.counterparty,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                LoanBadgePill(
                    label = loanDirectionLabel(loan.direction),
                    containerColor = if (isLend) extended.incomeContainer else extended.expenseContainer,
                    contentColor = if (isLend) extended.income else extended.expense,
                    modifier = Modifier.testTag(loanDirectionBadgeTag(loan.id)),
                )
                LoanStatusBadge(item = item)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = remainingLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MoneyText(
                money = item.remainingAmount,
                hideAmounts = hideAmounts,
                tone = remainingTone,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(loanRemainingTag(loan.id)),
            )
        }
    }
}

@Composable
private fun LoanStatusBadge(item: LoanItemUiModel) {
    val extended = NullCostTheme.colors
    val (statusLabel, statusBg, statusFg) = when {
        item.loan.settled -> Triple("已结清", extended.incomeContainer, extended.income)
        item.isOverdue -> Triple("已逾期 ${item.overdueDays} 天", extended.expenseContainer, extended.expense)
        item.isDueToday -> Triple("今日到期", extended.warningContainer, extended.warning)
        else -> Triple(
            "未结清",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
    LoanBadgePill(
        label = statusLabel,
        containerColor = statusBg,
        contentColor = statusFg,
        modifier = Modifier.testTag(loanStatusBadgeTag(item.loan.id)),
    )
}

@Composable
private fun LoanCardProgressSection(item: LoanItemUiModel) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val loan = item.loan
    val formattedRepaid = MoneyMaskFormatter.format(
        money = loan.repaidAmount,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )
    val formattedPrincipal = MoneyMaskFormatter.format(
        money = loan.principal,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )
    val barColor = when {
        hideAmounts -> MaterialTheme.colorScheme.primary
        loan.settled -> NullCostTheme.colors.income
        item.isOverdue -> NullCostTheme.colors.expense
        else -> MaterialTheme.colorScheme.primary
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已还 $formattedRepaid / 本金 $formattedPrincipal",
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .testTag(loanAmountsTag(loan.id)),
            )
            Text(
                text = formatProgressPercentage(item.progressBasisPoints),
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                color = barColor,
                modifier = Modifier
                    .padding(start = spacing.sm)
                    .testTag(loanProgressPercentTag(loan.id)),
            )
        }
        LinearProgressIndicator(
            progress = { item.progressBasisPoints / SavingsPlanProgress.MAX_BASIS_POINTS.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(MaterialTheme.shapes.small)
                .testTag(loanProgressBarTag(loan.id)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoanCardMetadataStrip(item: LoanItemUiModel) {
    val spacing = NullCostTheme.spacing
    val loan = item.loan
    val occurredText = "借支 ${LoanFormValidator.formatEpochDay(loan.occurredDateEpochDay)}"
    val dueText = loan.dueDateEpochDay?.let { "约定 ${LoanFormValidator.formatEpochDay(it)}" }
    val accountLabel = item.linkedAccountName?.let { name ->
        if (item.linkedAccountArchived) "联动：$name（已归档）" else "联动：$name"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                LoanBadgePill(
                    label = occurredText,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                dueText?.let {
                    LoanBadgePill(
                        label = it,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                accountLabel?.let {
                    LoanBadgePill(
                        label = it,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LoanBadgePill(
                    label = "核销 ${item.installmentCount} 次",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (loan.note.isNotBlank()) {
                Text(
                    text = loan.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoanCardActions(
    item: LoanItemUiModel,
    onRepay: () -> Unit,
    onOpenDetail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val loan = item.loan
    val repayLabel = if (loan.direction == LoanDirection.LEND) "登记收款" else "登记还款"

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (!loan.settled) {
            LoanActionButton(
                label = repayLabel,
                icon = Icons.Outlined.Payments,
                tag = loanRepayButtonTag(loan.id),
                onClick = onRepay,
            )
        }
        LoanActionButton(
            label = "明细",
            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            tag = loanDetailButtonTag(loan.id),
            onClick = onOpenDetail,
        )
        LoanActionButton(
            label = "编辑",
            icon = Icons.Outlined.Edit,
            tag = loanEditButtonTag(loan.id),
            onClick = onEdit,
        )
        LoanActionButton(
            label = "移除",
            icon = Icons.Outlined.DeleteOutline,
            tag = loanDeleteButtonTag(loan.id),
            onClick = onDelete,
        )
    }
}

@Composable
private fun LoanActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tag: String,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.testTag(tag),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(text = label, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
internal fun LoanCollapsibleSectionHeader(
    title: String,
    expanded: Boolean,
    tag: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag(tag),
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
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun DeletedLoanCard(
    item: LoanItemUiModel,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val loan = item.loan
    val formattedPrincipal = MoneyMaskFormatter.format(
        money = loan.principal,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )
    val formattedRepaid = MoneyMaskFormatter.format(
        money = loan.repaidAmount,
        hideAmounts = hideAmounts,
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(loanCardTag(loan.id)),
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = loan.counterparty,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LoanBadgePill(
                        label = loanDirectionLabel(loan.direction),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "本金 $formattedPrincipal · 已还 $formattedRepaid",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(loanDeletedAmountsTag(loan.id)),
                )
            }
            TextButton(
                onClick = onRestore,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag(loanRestoreButtonTag(loan.id)),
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
internal fun LoanBadgePill(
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
