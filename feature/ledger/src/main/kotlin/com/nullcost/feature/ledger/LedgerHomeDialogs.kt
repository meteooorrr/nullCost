package com.nullcost.feature.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.TransactionAmountText
import com.nullcost.core.ui.components.CategoryIconBadge
import java.time.YearMonth

const val LEDGER_MONTH_PICKER_DIALOG_TAG: String = "ledger_month_picker_dialog"
const val LEDGER_MONTH_PICKER_PREV_YEAR_TAG: String = "ledger_month_picker_prev_year"
const val LEDGER_MONTH_PICKER_NEXT_YEAR_TAG: String = "ledger_month_picker_next_year"
const val LEDGER_MONTH_PICKER_YEAR_TEXT_TAG: String = "ledger_month_picker_year_text"
const val LEDGER_MONTH_PICKER_TODAY_TAG: String = "ledger_month_picker_today"

const val LEDGER_TRANSACTION_DETAIL_DIALOG_TAG: String = "ledger_transaction_detail_dialog"
const val LEDGER_DETAIL_AMOUNT_TAG: String = "ledger_detail_amount"
const val LEDGER_DETAIL_EDIT_BUTTON_TAG: String = "ledger_detail_edit_button"
const val LEDGER_DETAIL_DELETE_BUTTON_TAG: String = "ledger_detail_delete_button"
const val LEDGER_DETAIL_CLOSE_BUTTON_TAG: String = "ledger_detail_close_button"
const val LEDGER_DETAIL_REFUND_BUTTON_TAG: String = "ledger_detail_refund_button"
const val LEDGER_DETAIL_FULLY_REFUNDED_TAG: String = "ledger_detail_fully_refunded"
const val LEDGER_DETAIL_REFUNDED_AMOUNT_TAG: String = "ledger_detail_refunded_amount"
const val LEDGER_DETAIL_NET_EXPENSE_TAG: String = "ledger_detail_net_expense"
const val LEDGER_DETAIL_ORIGINAL_EXPENSE_AMOUNT_TAG: String = "ledger_detail_original_expense_amount"

fun ledgerMonthPickerOptionTag(month: Int): String = "ledger_month_picker_month_$month"

@Composable
internal fun YearMonthPickerDialog(
    selectedYearMonth: YearMonth,
    currentYearMonth: YearMonth,
    onSelectYearMonth: (Int, Int) -> Unit,
    onJumpToCurrentMonth: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    var displayedYear by rememberSaveable(selectedYearMonth) {
        mutableIntStateOf(selectedYearMonth.year)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(LEDGER_MONTH_PICKER_DIALOG_TAG),
        title = { Text(text = "选择月份") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                YearStepperRow(
                    displayedYear = displayedYear,
                    onPreviousYear = {
                        if (displayedYear > LedgerHomeViewModel.MIN_PICKER_YEAR) displayedYear--
                    },
                    onNextYear = {
                        if (displayedYear < LedgerHomeViewModel.MAX_PICKER_YEAR) displayedYear++
                    },
                )
                MonthSelectionGrid(
                    displayedYear = displayedYear,
                    selectedYearMonth = selectedYearMonth,
                    currentYearMonth = currentYearMonth,
                    onPickMonth = { month ->
                        onSelectYearMonth(displayedYear, month)
                        onDismiss()
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onJumpToCurrentMonth()
                    onDismiss()
                },
                modifier = Modifier.testTag(LEDGER_MONTH_PICKER_TODAY_TAG),
            ) {
                Text(text = "回到本月")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消")
            }
        },
    )
}

@Composable
private fun YearStepperRow(
    displayedYear: Int,
    onPreviousYear: () -> Unit,
    onNextYear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onPreviousYear,
            enabled = displayedYear > LedgerHomeViewModel.MIN_PICKER_YEAR,
            modifier = Modifier.testTag(LEDGER_MONTH_PICKER_PREV_YEAR_TAG),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = "上一年",
            )
        }
        Text(
            text = "${displayedYear}年",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag(LEDGER_MONTH_PICKER_YEAR_TEXT_TAG),
        )
        IconButton(
            onClick = onNextYear,
            enabled = displayedYear < LedgerHomeViewModel.MAX_PICKER_YEAR,
            modifier = Modifier.testTag(LEDGER_MONTH_PICKER_NEXT_YEAR_TAG),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "下一年",
            )
        }
    }
}

@Composable
private fun MonthSelectionGrid(
    displayedYear: Int,
    selectedYearMonth: YearMonth,
    currentYearMonth: YearMonth,
    onPickMonth: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val monthRows = (1..12).chunked(MONTH_GRID_COLUMNS)
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        monthRows.forEach { rowMonths ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                rowMonths.forEach { month ->
                    val isSelected =
                        displayedYear == selectedYearMonth.year && month == selectedYearMonth.monthValue
                    val isTodayMonth =
                        displayedYear == currentYearMonth.year && month == currentYearMonth.monthValue
                    MonthGridCell(
                        month = month,
                        selected = isSelected,
                        isCurrentMonth = isTodayMonth,
                        onClick = { onPickMonth(month) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthGridCell(
    month: Int,
    selected: Boolean,
    isCurrentMonth: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val textColor = when {
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        isCurrentMonth -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = when {
        selected -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        isCurrentMonth -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        else -> null
    }

    Surface(
        modifier = modifier
            .testTag(ledgerMonthPickerOptionTag(month))
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        border = border,
    ) {
        Text(
            text = "${month}月",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected || isCurrentMonth) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 10.dp),
        )
    }
}

@Composable
internal fun TransactionDetailDialog(
    item: LedgerTransactionItem,
    refundContext: InspectedTransactionRefundContext?,
    isDeleting: Boolean = false,
    onEdit: () -> Unit,
    onSoftDelete: () -> Unit,
    onRegisterRefund: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        modifier = Modifier.testTag(LEDGER_TRANSACTION_DETAIL_DIALOG_TAG),
        title = { TransactionDetailDialogHeader(item = item) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                TransactionAmountText(
                    amount = item.transaction.amount,
                    type = item.transaction.type,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.testTag(LEDGER_DETAIL_AMOUNT_TAG),
                )
                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                Spacer(modifier = Modifier.height(2.dp))
                DetailInfoRow(label = "分类/类型", value = item.categoryDisplayLabel)
                DetailInfoRow(label = "发生时间", value = item.fullDateTimeLabel)
                DetailInfoRow(label = "关联账户", value = item.accountSummary)
                DetailInfoRow(
                    label = "标签",
                    value = if (item.tagNames.isEmpty()) "无" else item.tagNames.joinToString(" ") { "#$it" },
                )
                DetailInfoRow(
                    label = "备注",
                    value = item.transaction.note.ifBlank { "无" },
                )
                DetailInfoRow(label = "统计状态", value = item.statsStatusLabel)
                DetailRefundContextRows(
                    item = item,
                    refundContext = refundContext,
                )
                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                DetailSoftDeleteAction(
                    isDeleting = isDeleting,
                    onClick = onSoftDelete,
                )
            }
        },
        confirmButton = {
            DetailConfirmActions(
                item = item,
                refundContext = refundContext,
                enabled = !isDeleting,
                onEdit = onEdit,
                onRegisterRefund = onRegisterRefund,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDeleting,
                modifier = Modifier.testTag(LEDGER_DETAIL_CLOSE_BUTTON_TAG),
            ) {
                Text(text = "关闭")
            }
        },
    )
}

@Composable
private fun DetailSoftDeleteAction(
    isDeleting: Boolean,
    onClick: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val enabled = !isDeleting
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LEDGER_DETAIL_DELETE_BUTTON_TAG),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.error,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            },
        ),
    ) {
        Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(spacing.xs))
        Text(text = if (isDeleting) "正在移入回收站…" else "移入回收站")
    }
}

@Composable
private fun TransactionDetailDialogHeader(item: LedgerTransactionItem) {
    val spacing = NullCostTheme.spacing
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        CategoryIconBadge(
            iconKey = item.iconKey,
            colorArgb = item.colorArgb,
            size = 40.dp,
            iconSize = 20.dp,
        )
        Spacer(modifier = Modifier.width(spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = transactionTypeLabel(item.transaction.type),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DetailRefundContextRows(
    item: LedgerTransactionItem,
    refundContext: InspectedTransactionRefundContext?,
) {
    if (refundContext == null) return
    val spacing = NullCostTheme.spacing
    if (item.transaction.type == TransactionType.EXPENSE && refundContext.hasRefunds) {
        HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
        DetailMoneyInfoRow(
            label = "已退金额",
            amount = refundContext.refundedAmount,
            tone = MoneyTone.INCOME,
            amountTag = LEDGER_DETAIL_REFUNDED_AMOUNT_TAG,
        )
        DetailMoneyInfoRow(
            label = "净支出",
            amount = refundContext.netExpenseAmount,
            tone = MoneyTone.EXPENSE,
            amountTag = LEDGER_DETAIL_NET_EXPENSE_TAG,
        )
        if (refundContext.isFullyRefunded) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = "已全额退款",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = spacing.sm, vertical = spacing.xs)
                        .testTag(LEDGER_DETAIL_FULLY_REFUNDED_TAG),
                )
            }
        }
    } else if (item.transaction.type == TransactionType.REFUND && refundContext.originalExpense != null) {
        val original = refundContext.originalExpense
        HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = "原支出记录",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(76.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "${original.title} · ${original.dateLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                )
                MoneyText(
                    money = original.amount,
                    tone = MoneyTone.EXPENSE,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(LEDGER_DETAIL_ORIGINAL_EXPENSE_AMOUNT_TAG),
                )
            }
        }
    }
}

@Composable
private fun DetailConfirmActions(
    item: LedgerTransactionItem,
    refundContext: InspectedTransactionRefundContext?,
    enabled: Boolean,
    onEdit: () -> Unit,
    onRegisterRefund: (() -> Unit)?,
) {
    val spacing = NullCostTheme.spacing
    val canRegisterRefund = item.transaction.type == TransactionType.EXPENSE &&
        onRegisterRefund != null &&
        refundContext != null &&
        refundContext.remainingRefundableAmount.isPositive

    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
        if (canRegisterRefund) {
            FilledTonalButton(
                onClick = onRegisterRefund!!,
                enabled = enabled,
                modifier = Modifier.testTag(LEDGER_DETAIL_REFUND_BUTTON_TAG),
            ) {
                Text(text = "登记退款")
            }
        }
        Button(
            onClick = onEdit,
            enabled = enabled,
            modifier = Modifier.testTag(LEDGER_DETAIL_EDIT_BUTTON_TAG),
        ) {
            Text(text = "编辑")
        }
    }
}

@Composable
private fun DetailMoneyInfoRow(
    label: String,
    amount: Money,
    tone: MoneyTone,
    amountTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        MoneyText(
            money = amount,
            tone = tone,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(amountTag),
        )
    }
}

@Composable
private fun DetailInfoRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

private const val MONTH_GRID_COLUMNS: Int = 4
