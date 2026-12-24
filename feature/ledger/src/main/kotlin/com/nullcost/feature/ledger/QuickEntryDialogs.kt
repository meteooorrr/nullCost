package com.nullcost.feature.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

const val QUICK_ENTRY_SOURCE_ACCOUNT_CARD_TAG: String = "quick_entry_source_account_card"
const val QUICK_ENTRY_TARGET_ACCOUNT_CARD_TAG: String = "quick_entry_target_account_card"
const val QUICK_ENTRY_SWAP_ACCOUNTS_TAG: String = "quick_entry_swap_accounts"
const val QUICK_ENTRY_TRANSFER_HINT_TAG: String = "quick_entry_transfer_hint"
const val QUICK_ENTRY_ACCOUNT_DIALOG_TAG: String = "quick_entry_account_dialog"
const val QUICK_ENTRY_ACCOUNT_NONE_OPTION_TAG: String = "quick_entry_account_none_option"
const val QUICK_ENTRY_DATE_DIALOG_TAG: String = "quick_entry_date_dialog"
const val QUICK_ENTRY_TIME_DIALOG_TAG: String = "quick_entry_time_dialog"

fun quickEntryAccountOptionTag(accountId: Long): String = "quick_entry_account_option_$accountId"

internal enum class AccountPickerMode {
    SINGLE,
    TRANSFER_SOURCE,
    TRANSFER_TARGET,
}

@Composable
internal fun QuickEntryDialogsHost(
    uiState: QuickEntryUiState,
    showDatePicker: Boolean,
    showTimePicker: Boolean,
    accountPickerMode: AccountPickerMode?,
    onDateSelected: (Long) -> Unit,
    onDismissDatePicker: () -> Unit,
    onTimeSelected: (Int, Int) -> Unit,
    onDismissTimePicker: () -> Unit,
    onSelectAccount: (Long?) -> Unit,
    onSelectSourceAccount: (Long) -> Unit,
    onSelectTargetAccount: (Long) -> Unit,
    onDismissAccountPicker: () -> Unit,
) {
    if (showDatePicker) {
        QuickEntryDatePickerDialog(
            initialEpochDay = uiState.selectedDateEpochDay,
            onDateSelected = onDateSelected,
            onDismiss = onDismissDatePicker,
        )
    }

    if (showTimePicker) {
        QuickEntryTimePickerDialog(
            initialHour = uiState.selectedHour,
            initialMinute = uiState.selectedMinute,
            onTimeSelected = onTimeSelected,
            onDismiss = onDismissTimePicker,
        )
    }

    when (accountPickerMode) {
        AccountPickerMode.SINGLE -> QuickEntryAccountPickerDialog(
            title = "选择关联账户（可选）",
            accounts = uiState.activeAccounts,
            selectedAccountId = uiState.selectedAccountId,
            allowUnlinked = true,
            prioritizeLiabilities = false,
            onSelectAccount = onSelectAccount,
            onDismiss = onDismissAccountPicker,
        )

        AccountPickerMode.TRANSFER_SOURCE -> QuickEntryAccountPickerDialog(
            title = if (uiState.selectedType == QuickEntryType.DEBT_REPAYMENT) "选择还款来源账户" else "选择转出账户",
            accounts = uiState.activeAccounts,
            selectedAccountId = uiState.sourceAccountId,
            allowUnlinked = false,
            prioritizeLiabilities = false,
            onSelectAccount = { id -> if (id != null) onSelectSourceAccount(id) },
            onDismiss = onDismissAccountPicker,
        )

        AccountPickerMode.TRANSFER_TARGET -> QuickEntryAccountPickerDialog(
            title = if (uiState.selectedType == QuickEntryType.DEBT_REPAYMENT) "选择待还负债账户" else "选择转入账户",
            accounts = uiState.activeAccounts,
            selectedAccountId = uiState.targetAccountId,
            allowUnlinked = false,
            prioritizeLiabilities = uiState.selectedType == QuickEntryType.DEBT_REPAYMENT,
            onSelectAccount = { id -> if (id != null) onSelectTargetAccount(id) },
            onDismiss = onDismissAccountPicker,
        )

        null -> Unit
    }
}

@Composable
internal fun TransferAccountSection(
    uiState: QuickEntryUiState,
    onPickSource: () -> Unit,
    onPickTarget: () -> Unit,
    onSwap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val isRepayment = uiState.selectedType == QuickEntryType.DEBT_REPAYMENT
    val sectionTitle = if (isRepayment) "还信用卡 / 花呗账户联动" else "双边账户转账"
    val sourceLabel = if (isRepayment) "还款来源账户" else "转出账户"
    val targetLabel = if (isRepayment) "待还负债账户" else "转入账户"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = sectionTitle,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                TransferAccountSlotCard(
                    label = sourceLabel,
                    account = uiState.sourceAccount,
                    placeholder = "选择账户",
                    onClick = onPickSource,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(QUICK_ENTRY_SOURCE_ACCOUNT_CARD_TAG),
                )

                FilledTonalIconButton(
                    onClick = onSwap,
                    modifier = Modifier.testTag(QUICK_ENTRY_SWAP_ACCOUNTS_TAG),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = "互换转出与转入账户",
                    )
                }

                TransferAccountSlotCard(
                    label = targetLabel,
                    account = uiState.targetAccount,
                    placeholder = if (isRepayment) "选信用卡/花呗" else "选择账户",
                    highlightLiability = isRepayment,
                    onClick = onPickTarget,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(QUICK_ENTRY_TARGET_ACCOUNT_CARD_TAG),
                )
            }

            val warningText = when {
                uiState.activeAccounts.size < 2 ->
                    "当前启用账户不足 2 个，请先在「资产」页创建账户后再使用${uiState.selectedType.shortLabel}。"
                isRepayment && uiState.liabilityAccounts.isEmpty() ->
                    "暂无信用卡/花呗等负债账户，可先在「资产」页添加负债账户后再记录还款。"
                else -> null
            }

            if (warningText != null) {
                TransferWarningBanner(message = warningText)
            }

            Text(
                text = "转账与还款自动双边同步余额，不计入日常收支统计",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TransferWarningBanner(message: String) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(QUICK_ENTRY_TRANSFER_HINT_TAG),
        shape = MaterialTheme.shapes.medium,
        color = NullCostTheme.colors.warningContainer,
    ) {
        Row(
            modifier = Modifier.padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = NullCostTheme.colors.warning,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun TransferAccountSlotCard(
    label: String,
    account: Account?,
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlightLiability: Boolean = false,
) {
    val spacing = NullCostTheme.spacing
    val borderColor = when {
        account != null && highlightLiability && account.isLiability -> NullCostTheme.colors.expense
        account != null -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = account?.name ?: placeholder,
                style = MaterialTheme.typography.titleSmall,
                color = if (account != null) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (account != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (account.isLiability) "待还 " else "余额 ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MoneyText(
                        money = account.balance,
                        tone = if (account.isLiability) MoneyTone.EXPENSE else MoneyTone.DEFAULT,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            } else {
                Text(
                    text = "点击选择",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
internal fun QuickEntryAccountPickerDialog(
    title: String,
    accounts: List<Account>,
    selectedAccountId: Long?,
    allowUnlinked: Boolean,
    prioritizeLiabilities: Boolean,
    onSelectAccount: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val orderedAccounts = if (prioritizeLiabilities) {
        accounts.sortedWith(compareByDescending<Account> { it.isLiability }.thenBy { it.sortOrder }.thenBy { it.id })
    } else {
        accounts
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(QUICK_ENTRY_ACCOUNT_DIALOG_TAG),
        title = { Text(text = title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                if (allowUnlinked) {
                    AccountUnlinkedOptionRow(
                        selected = selectedAccountId == null,
                        onClick = { onSelectAccount(null) },
                    )
                    if (orderedAccounts.isNotEmpty()) {
                        HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                    }
                }

                if (orderedAccounts.isEmpty()) {
                    Text(
                        text = if (allowUnlinked) {
                            "暂无已创建账户。当前可不关联账户直接记账，后续在「资产」页创建账户后即可联动余额。"
                        } else {
                            "暂无可用账户，请先在「资产」页创建账户。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = spacing.sm),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                    ) {
                        items(orderedAccounts, key = { it.id }) { account ->
                            AccountPickerOptionRow(
                                account = account,
                                selected = account.id == selectedAccountId,
                                highlightLiability = prioritizeLiabilities && account.isLiability,
                                onClick = { onSelectAccount(account.id) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "关闭")
            }
        },
    )
}

@Composable
private fun AccountUnlinkedOptionRow(
    selected: Boolean,
    onClick: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(QUICK_ENTRY_ACCOUNT_NONE_OPTION_TAG)
            .clickable(onClick = onClick)
            .padding(vertical = spacing.sm, horizontal = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.AccountBalanceWallet,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "不关联账户",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "仅记录收支流水，不联动账户余额",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun AccountPickerOptionRow(
    account: Account,
    selected: Boolean,
    highlightLiability: Boolean,
    onClick: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(quickEntryAccountOptionTag(account.id))
            .clickable(onClick = onClick)
            .padding(vertical = spacing.sm, horizontal = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (account.isLiability) {
                Icons.Outlined.CreditCard
            } else {
                Icons.Outlined.AccountBalanceWallet
            },
            contentDescription = null,
            tint = if (highlightLiability) NullCostTheme.colors.expense else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (account.isLiability) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = NullCostTheme.colors.expenseContainer,
                    ) {
                        Text(
                            text = if (highlightLiability) "推荐待还" else "负债",
                            style = MaterialTheme.typography.labelSmall,
                            color = NullCostTheme.colors.expense,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = accountTypeLabel(account.type),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            MoneyText(
                money = account.balance,
                tone = if (account.isLiability) MoneyTone.EXPENSE else MoneyTone.DEFAULT,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (account.isLiability) {
                Text(
                    text = "当前待还",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (selected) {
            Spacer(modifier = Modifier.width(spacing.xs))
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickEntryDatePickerDialog(
    initialEpochDay: Long,
    onDateSelected: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialUtcMillis = LocalDate.ofEpochDay(initialEpochDay)
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()
    val state = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(QUICK_ENTRY_DATE_DIALOG_TAG),
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        val pickedEpochDay = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toEpochDay()
                        onDateSelected(pickedEpochDay)
                    }
                    onDismiss()
                },
            ) {
                Text(text = "确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消")
            }
        },
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickEntryTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onTimeSelected: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(QUICK_ENTRY_TIME_DIALOG_TAG),
        title = { Text(text = "选择时间") },
        text = {
            TimePicker(state = state)
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onTimeSelected(state.hour, state.minute)
                    onDismiss()
                },
            ) {
                Text(text = "确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消")
            }
        },
    )
}

internal fun accountTypeLabel(type: AccountType): String = when (type) {
    AccountType.BANK_CARD -> "银行卡"
    AccountType.ALIPAY -> "支付宝"
    AccountType.WECHAT -> "微信"
    AccountType.CASH -> "现金"
    AccountType.INVESTMENT -> "理财/投资"
    AccountType.CREDIT_CARD -> "信用卡"
    AccountType.HUABEI -> "花呗"
    AccountType.OTHER_ASSET -> "其他资产"
    AccountType.OTHER_LIABILITY -> "其他负债"
}
