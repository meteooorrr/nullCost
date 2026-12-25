package com.nullcost.feature.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.TransactionAmountText
import com.nullcost.core.ui.components.CategoryIconBadge

const val STATS_CATEGORY_DETAIL_DIALOG_TAG: String = "stats_category_detail_dialog"
const val STATS_CATEGORY_DETAIL_TITLE_TAG: String = "stats_category_detail_title"
const val STATS_CATEGORY_DETAIL_NET_AMOUNT_TAG: String = "stats_category_detail_net_amount"
const val STATS_CATEGORY_DETAIL_COUNT_TAG: String = "stats_category_detail_count"
const val STATS_CATEGORY_DETAIL_EMPTY_TAG: String = "stats_category_detail_empty"
const val STATS_CATEGORY_DETAIL_CLOSE_TAG: String = "stats_category_detail_close"

fun statsCategoryDetailItemTag(transactionId: Long): String =
    "stats_category_detail_item_$transactionId"

fun statsCategoryDetailItemAmountTag(transactionId: Long): String =
    "stats_category_detail_item_amount_$transactionId"

@Composable
internal fun StatsCategoryDetailDialog(
    detail: StatsCategoryDetailState,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(STATS_CATEGORY_DETAIL_DIALOG_TAG),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                CategoryDetailHeader(detail = detail, onDismiss = onDismiss)

                CategoryDetailSummaryBanner(detail = detail)

                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

                if (detail.transactions.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = spacing.xl)
                            .testTag(STATS_CATEGORY_DETAIL_EMPTY_TAG),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "该分类在当前周期暂无计入统计的明细",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        itemsIndexed(
                            items = detail.transactions,
                            key = { _, item -> item.transaction.id },
                        ) { index, item ->
                            if (index > 0) {
                                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                            }
                            CategoryDetailTransactionRow(item = item)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag(STATS_CATEGORY_DETAIL_CLOSE_TAG),
                    ) {
                        Text(text = "关闭")
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryDetailHeader(
    detail: StatsCategoryDetailState,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val selection = detail.selection
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        CategoryIconBadge(
            iconKey = selection.iconKey,
            colorArgb = selection.colorArgb,
            contentDescription = selection.categoryName,
            size = 38.dp,
            iconSize = 20.dp,
            archived = selection.isArchived,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "${selection.categoryName} · ${selection.direction.detailTitleSuffix}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag(STATS_CATEGORY_DETAIL_TITLE_TAG),
                )
                if (selection.isArchived) {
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
            Text(
                text = detail.period.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "关闭分类明细",
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun CategoryDetailSummaryBanner(detail: StatsCategoryDetailState) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val tone = when {
        detail.netAmount.isNegative -> MoneyTone.AUTO_SIGNED
        detail.selection.direction == StatsCategoryDirection.EXPENSE -> MoneyTone.EXPENSE
        else -> MoneyTone.INCOME
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (detail.selection.direction == StatsCategoryDirection.EXPENSE) {
                        "净支出合计"
                    } else {
                        "收入合计"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = detail.netAmount,
                    tone = tone,
                    color = if (hideAmounts) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag(STATS_CATEGORY_DETAIL_NET_AMOUNT_TAG),
                )
            }

            Text(
                text = "共 ${detail.transactionCount} 笔",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(STATS_CATEGORY_DETAIL_COUNT_TAG),
            )
        }
    }
}

@Composable
private fun CategoryDetailTransactionRow(item: StatsCategoryTransactionItem) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val date = item.localDate
    val dateText = "${date.year}-${date.monthValue.padTwo()}-${date.dayOfMonth.padTwo()}"
    val subtitle = if (item.accountName != null) "$dateText · ${item.accountName}" else dateText

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.sm)
            .testTag(statsCategoryDetailItemTag(item.transaction.id)),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.isRefundOffset) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = NullCostTheme.colors.incomeContainer,
                    ) {
                        Text(
                            text = "退款冲抵",
                            style = MaterialTheme.typography.labelSmall,
                            color = NullCostTheme.colors.income,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        TransactionAmountText(
            amount = item.transaction.amount,
            type = item.transaction.type,
            color = if (hideAmounts) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(statsCategoryDetailItemAmountTag(item.transaction.id)),
        )
    }
}
