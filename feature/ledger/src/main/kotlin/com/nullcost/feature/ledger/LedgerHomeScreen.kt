package com.nullcost.feature.ledger

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.nullcost.core.ui.TransactionAmountText
import com.nullcost.core.ui.components.CategoryIconBadge
import com.nullcost.core.ui.components.DailySummaryBar
import com.nullcost.core.ui.components.EmptyStateView

const val LEDGER_HOME_SCREEN_TAG: String = "ledger_home_screen"
const val LEDGER_HOME_LIST_TAG: String = "ledger_home_list"
const val LEDGER_HOME_ADD_FAB_TAG: String = "ledger_home_add_fab"
const val LEDGER_HOME_RECYCLE_BIN_BUTTON_TAG: String = "ledger_home_recycle_bin_button"
const val LEDGER_HOME_RECYCLE_BIN_BADGE_TAG: String = "ledger_home_recycle_bin_badge"
const val LEDGER_MONTH_PREV_TAG: String = "ledger_month_prev"
const val LEDGER_MONTH_NEXT_TAG: String = "ledger_month_next"
const val LEDGER_MONTH_LABEL_TAG: String = "ledger_month_label"
const val LEDGER_MONTH_TODAY_CHIP_TAG: String = "ledger_month_today_chip"
const val LEDGER_MONTHLY_SUMMARY_CARD_TAG: String = "ledger_monthly_summary_card"
const val LEDGER_MONTHLY_EXPENSE_TAG: String = "ledger_monthly_expense"
const val LEDGER_MONTHLY_INCOME_TAG: String = "ledger_monthly_income"
const val LEDGER_MONTHLY_NET_TAG: String = "ledger_monthly_net"

fun ledgerDayHeaderTag(epochDay: Long): String = "ledger_day_header_$epochDay"

fun ledgerTransactionRowTag(transactionId: Long): String = "ledger_tx_row_$transactionId"

fun ledgerTransactionAmountTag(transactionId: Long): String = "ledger_tx_amount_$transactionId"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerHomeScreen(
    uiState: LedgerHomeUiState,
    snackbarHostState: SnackbarHostState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectYearMonth: (Int, Int) -> Unit,
    onJumpToCurrentMonth: () -> Unit,
    onTransactionClick: (Long) -> Unit,
    onDismissDetail: () -> Unit,
    onEditTransaction: (Long) -> Unit,
    onSoftDeleteTransaction: (Long) -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenRefundDialog: (Long) -> Unit,
    onDismissRefundDialog: () -> Unit,
    onRefundAmountChange: (String) -> Unit,
    onSelectFullRefund: () -> Unit,
    onRefundAccountSelected: (Long?) -> Unit,
    onRefundDateSelected: (Long) -> Unit,
    onRefundTimeSelected: (Int, Int) -> Unit,
    onRefundExcludeFromStatsChanged: (Boolean) -> Unit,
    onRefundNoteChange: (String) -> Unit,
    onSubmitRefund: () -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMonthPicker by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(LEDGER_HOME_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "账单") },
                actions = {
                    RecycleBinActionButton(
                        deletedCount = uiState.deletedTransactionCount,
                        onClick = onOpenRecycleBin,
                    )
                    PrivacyEyeToggleButton()
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddClick,
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                    )
                },
                text = { Text(text = "记一笔") },
                modifier = Modifier.testTag(LEDGER_HOME_ADD_FAB_TAG),
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LedgerHomeBodyContent(
            uiState = uiState,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth,
            onOpenMonthPicker = { showMonthPicker = true },
            onJumpToCurrentMonth = onJumpToCurrentMonth,
            onTransactionClick = onTransactionClick,
            onAddClick = onAddClick,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }

    LedgerHomeDialogsHost(
        uiState = uiState,
        showMonthPicker = showMonthPicker,
        onDismissMonthPicker = { showMonthPicker = false },
        onSelectYearMonth = onSelectYearMonth,
        onJumpToCurrentMonth = onJumpToCurrentMonth,
        onDismissDetail = onDismissDetail,
        onEditTransaction = onEditTransaction,
        onSoftDeleteTransaction = onSoftDeleteTransaction,
        onOpenRefundDialog = onOpenRefundDialog,
        onDismissRefundDialog = onDismissRefundDialog,
        onRefundAmountChange = onRefundAmountChange,
        onSelectFullRefund = onSelectFullRefund,
        onRefundAccountSelected = onRefundAccountSelected,
        onRefundDateSelected = onRefundDateSelected,
        onRefundTimeSelected = onRefundTimeSelected,
        onRefundExcludeFromStatsChanged = onRefundExcludeFromStatsChanged,
        onRefundNoteChange = onRefundNoteChange,
        onSubmitRefund = onSubmitRefund,
    )
}

@Composable
private fun LedgerHomeDialogsHost(
    uiState: LedgerHomeUiState,
    showMonthPicker: Boolean,
    onDismissMonthPicker: () -> Unit,
    onSelectYearMonth: (Int, Int) -> Unit,
    onJumpToCurrentMonth: () -> Unit,
    onDismissDetail: () -> Unit,
    onEditTransaction: (Long) -> Unit,
    onSoftDeleteTransaction: (Long) -> Unit,
    onOpenRefundDialog: (Long) -> Unit,
    onDismissRefundDialog: () -> Unit,
    onRefundAmountChange: (String) -> Unit,
    onSelectFullRefund: () -> Unit,
    onRefundAccountSelected: (Long?) -> Unit,
    onRefundDateSelected: (Long) -> Unit,
    onRefundTimeSelected: (Int, Int) -> Unit,
    onRefundExcludeFromStatsChanged: (Boolean) -> Unit,
    onRefundNoteChange: (String) -> Unit,
    onSubmitRefund: () -> Unit,
) {
    if (showMonthPicker) {
        YearMonthPickerDialog(
            selectedYearMonth = uiState.selectedYearMonth,
            currentYearMonth = uiState.currentYearMonth,
            onSelectYearMonth = onSelectYearMonth,
            onJumpToCurrentMonth = onJumpToCurrentMonth,
            onDismiss = onDismissMonthPicker,
        )
    }

    if (uiState.refundDialog == null) {
        uiState.inspectedTransaction?.let { inspected ->
            TransactionDetailDialog(
                item = inspected,
                refundContext = uiState.inspectedRefundContext,
                isDeleting = uiState.isDeletingTransaction,
                onEdit = {
                    onDismissDetail()
                    onEditTransaction(inspected.transaction.id)
                },
                onSoftDelete = { onSoftDeleteTransaction(inspected.transaction.id) },
                onRegisterRefund = { onOpenRefundDialog(inspected.transaction.id) },
                onDismiss = onDismissDetail,
            )
        }
    }

    uiState.refundDialog?.let { refundState ->
        RefundEntryDialog(
            state = refundState,
            onAmountChange = onRefundAmountChange,
            onSelectFullRefund = onSelectFullRefund,
            onAccountSelected = onRefundAccountSelected,
            onDateSelected = onRefundDateSelected,
            onTimeSelected = onRefundTimeSelected,
            onExcludeFromStatsChanged = onRefundExcludeFromStatsChanged,
            onNoteChange = onRefundNoteChange,
            onConfirm = onSubmitRefund,
            onDismiss = onDismissRefundDialog,
        )
    }
}

@Composable
private fun RecycleBinActionButton(
    deletedCount: Int,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(LEDGER_HOME_RECYCLE_BIN_BUTTON_TAG),
    ) {
        BadgedBox(
            badge = {
                if (deletedCount > 0) {
                    val badgeText = if (deletedCount > MAX_RECYCLE_BIN_BADGE_COUNT) {
                        "$MAX_RECYCLE_BIN_BADGE_COUNT+"
                    } else {
                        deletedCount.toString()
                    }
                    Badge {
                        Text(
                            text = badgeText,
                            modifier = Modifier.testTag(LEDGER_HOME_RECYCLE_BIN_BADGE_TAG),
                        )
                    }
                }
            },
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = if (deletedCount > 0) "回收站（$deletedCount 条）" else "回收站",
            )
        }
    }
}

private const val MAX_RECYCLE_BIN_BADGE_COUNT: Int = 99

@Composable
private fun LedgerHomeBodyContent(
    uiState: LedgerHomeUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenMonthPicker: () -> Unit,
    onJumpToCurrentMonth: () -> Unit,
    onTransactionClick: (Long) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    LazyColumn(
        modifier = modifier.testTag(LEDGER_HOME_LIST_TAG),
        contentPadding = PaddingValues(
            start = spacing.lg,
            top = spacing.sm,
            end = spacing.lg,
            bottom = 88.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "month_switcher_and_summary") {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                MonthSwitcherBar(
                    monthLabel = uiState.selectedMonthLabel,
                    showBackToCurrent = !uiState.isCurrentMonth,
                    onPreviousMonth = onPreviousMonth,
                    onNextMonth = onNextMonth,
                    onOpenMonthPicker = onOpenMonthPicker,
                    onJumpToCurrentMonth = onJumpToCurrentMonth,
                )
                MonthlySummaryBannerCard(uiState = uiState)
            }
        }

        if (uiState.dayGroups.isEmpty()) {
            item(key = "empty_month_state") {
                EmptyStateView(
                    title = "${uiState.selectedMonthLabel}暂无流水",
                    description = "点击「记一笔」记录收入、支出、转账或还款，或切换至其他月份查看历史账单。",
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    actionLabel = "记一笔",
                    onActionClick = onAddClick,
                )
            }
        } else {
            uiState.dayGroups.forEach { dayGroup ->
                val epochDay = dayGroup.summary.localDateEpochDay
                item(key = "day_header_$epochDay") {
                    Box(modifier = Modifier.testTag(ledgerDayHeaderTag(epochDay))) {
                        DailySummaryBar(
                            summary = dayGroup.summary,
                            todayEpochDay = uiState.todayEpochDay,
                            includeYear = uiState.includeYearInDayHeaders,
                        )
                    }
                }
                item(key = "day_entries_$epochDay") {
                    DayTransactionsCard(
                        items = dayGroup.items,
                        onTransactionClick = onTransactionClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthSwitcherBar(
    monthLabel: String,
    showBackToCurrent: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenMonthPicker: () -> Unit,
    onJumpToCurrentMonth: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onPreviousMonth,
                modifier = Modifier.testTag(LEDGER_MONTH_PREV_TAG),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = "上个月",
                )
            }
            TextButton(
                onClick = onOpenMonthPicker,
                modifier = Modifier.testTag(LEDGER_MONTH_LABEL_TAG),
            ) {
                Text(
                    text = monthLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = "选择年月",
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onNextMonth,
                modifier = Modifier.testTag(LEDGER_MONTH_NEXT_TAG),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = "下个月",
                )
            }
        }

        if (showBackToCurrent) {
            AssistChip(
                onClick = onJumpToCurrentMonth,
                label = { Text(text = "本月") },
                modifier = Modifier.testTag(LEDGER_MONTH_TODAY_CHIP_TAG),
            )
        }
    }
}

@Composable
private fun MonthlySummaryBannerCard(uiState: LedgerHomeUiState) {
    val spacing = NullCostTheme.spacing
    val summary = uiState.monthlySummary

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LEDGER_MONTHLY_SUMMARY_CARD_TAG),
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
                        text = "${uiState.selectedMonthLabel}支出",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MoneyText(
                        money = summary.totalExpense,
                        tone = MoneyTone.EXPENSE,
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.testTag(LEDGER_MONTHLY_EXPENSE_TAG),
                    )
                }
                if (uiState.totalTransactionCount > 0) {
                    Text(
                        text = "共 ${uiState.totalTransactionCount} 笔",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

            val periodPrefix = if (uiState.isCurrentMonth) "本月" else "当月"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.lg),
            ) {
                MonthlyMetricColumn(
                    label = "${periodPrefix}收入",
                    amount = summary.totalIncome,
                    tone = MoneyTone.INCOME,
                    showSign = false,
                    tag = LEDGER_MONTHLY_INCOME_TAG,
                    modifier = Modifier.weight(1f),
                )
                MonthlyMetricColumn(
                    label = "${periodPrefix}结余",
                    amount = summary.netBalance,
                    tone = MoneyTone.AUTO_SIGNED,
                    showSign = true,
                    tag = LEDGER_MONTHLY_NET_TAG,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MonthlyMetricColumn(
    label: String,
    amount: Money,
    tone: MoneyTone,
    showSign: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MoneyText(
            money = amount,
            tone = tone,
            showSign = showSign,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun DayTransactionsCard(
    items: List<LedgerTransactionItem>,
    onTransactionClick: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.padding(vertical = spacing.xs)) {
            items.forEachIndexed { index, item ->
                LedgerTransactionRow(
                    item = item,
                    onClick = { onTransactionClick(item.transaction.id) },
                )
                if (index < items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = spacing.lg),
                        color = NullCostTheme.colors.subtleDivider,
                    )
                }
            }
        }
    }
}

@Composable
private fun LedgerTransactionRow(
    item: LedgerTransactionItem,
    onClick: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val subtitleParts = buildList {
        add(item.timeLabel)
        add(item.accountSummary)
        if (item.transaction.note.isNotBlank()) add(item.transaction.note)
        if (item.tagNames.isNotEmpty()) add(item.tagNames.joinToString(" ") { "#$it" })
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ledgerTransactionRowTag(item.transaction.id))
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIconBadge(
            iconKey = item.iconKey,
            colorArgb = item.colorArgb,
            size = 40.dp,
            iconSize = 20.dp,
        )
        Spacer(modifier = Modifier.width(spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.isExcludedBadgeVisible) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = item.excludedBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = subtitleParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(spacing.sm))
        TransactionAmountText(
            amount = item.transaction.amount,
            type = item.transaction.type,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.testTag(ledgerTransactionAmountTag(item.transaction.id)),
        )
    }
}
