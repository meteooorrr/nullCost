package com.nullcost.feature.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme

const val LEDGER_REFUND_DIALOG_TAG: String = "ledger_refund_dialog"
const val LEDGER_REFUND_ORIGINAL_AMOUNT_TAG: String = "ledger_refund_original_amount"
const val LEDGER_REFUND_REMAINING_AMOUNT_TAG: String = "ledger_refund_remaining_amount"
const val LEDGER_REFUND_AMOUNT_INPUT_TAG: String = "ledger_refund_amount_input"
const val LEDGER_REFUND_AMOUNT_MASKED_TAG: String = "ledger_refund_amount_masked"
const val LEDGER_REFUND_FULL_CHIP_TAG: String = "ledger_refund_full_chip"
const val LEDGER_REFUND_ACCOUNT_CHIP_TAG: String = "ledger_refund_account_chip"
const val LEDGER_REFUND_DATE_CHIP_TAG: String = "ledger_refund_date_chip"
const val LEDGER_REFUND_TIME_CHIP_TAG: String = "ledger_refund_time_chip"
const val LEDGER_REFUND_EXCLUDE_STATS_CHIP_TAG: String = "ledger_refund_exclude_stats_chip"
const val LEDGER_REFUND_NOTE_INPUT_TAG: String = "ledger_refund_note_input"
const val LEDGER_REFUND_ERROR_TEXT_TAG: String = "ledger_refund_error_text"
const val LEDGER_REFUND_CONFIRM_BUTTON_TAG: String = "ledger_refund_confirm_button"
const val LEDGER_REFUND_CANCEL_BUTTON_TAG: String = "ledger_refund_cancel_button"

@Composable
internal fun RefundEntryDialog(
    state: RefundDialogUiState,
    onAmountChange: (String) -> Unit,
    onSelectFullRefund: () -> Unit,
    onAccountSelected: (Long?) -> Unit,
    onDateSelected: (Long) -> Unit,
    onTimeSelected: (Int, Int) -> Unit,
    onExcludeFromStatsChanged: (Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showAccountPicker by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onDismiss() },
        modifier = Modifier.testTag(LEDGER_REFUND_DIALOG_TAG),
        title = { Text(text = "登记退款 · ${state.originalTitle}") },
        text = {
            RefundDialogBodyContent(
                state = state,
                onAmountChange = onAmountChange,
                onSelectFullRefund = onSelectFullRefund,
                onAccountClick = { showAccountPicker = true },
                onDateClick = { showDatePicker = true },
                onTimeClick = { showTimePicker = true },
                onExcludeFromStatsChanged = onExcludeFromStatsChanged,
                onNoteChange = onNoteChange,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSubmitting,
                modifier = Modifier.testTag(LEDGER_REFUND_CONFIRM_BUTTON_TAG),
            ) {
                Text(text = if (state.isSubmitting) "保存中…" else "确认退款")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSubmitting,
                modifier = Modifier.testTag(LEDGER_REFUND_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )

    RefundEntrySubDialogs(
        state = state,
        showAccountPicker = showAccountPicker,
        showDatePicker = showDatePicker,
        showTimePicker = showTimePicker,
        onAccountSelected = { id ->
            onAccountSelected(id)
            showAccountPicker = false
        },
        onDismissAccountPicker = { showAccountPicker = false },
        onDateSelected = onDateSelected,
        onDismissDatePicker = { showDatePicker = false },
        onTimeSelected = onTimeSelected,
        onDismissTimePicker = { showTimePicker = false },
    )
}

@Composable
private fun RefundDialogBodyContent(
    state: RefundDialogUiState,
    onAmountChange: (String) -> Unit,
    onSelectFullRefund: () -> Unit,
    onAccountClick: () -> Unit,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
    onExcludeFromStatsChanged: (Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        RefundSummaryHeaderCard(state = state)
        RefundAmountSection(
            state = state,
            onAmountChange = onAmountChange,
            onSelectFullRefund = onSelectFullRefund,
        )
        RefundMetadataChipsRow(
            state = state,
            onAccountClick = onAccountClick,
            onDateClick = onDateClick,
            onTimeClick = onTimeClick,
            onExcludeFromStatsChanged = onExcludeFromStatsChanged,
        )
        OutlinedTextField(
            value = state.note,
            onValueChange = onNoteChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(LEDGER_REFUND_NOTE_INPUT_TAG),
            singleLine = true,
            label = { Text(text = "退款备注（可选）") },
            placeholder = { Text(text = "例如：退货部分退款") },
        )
        if (state.errorMessage != null) {
            Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(LEDGER_REFUND_ERROR_TEXT_TAG),
            )
        }
    }
}

@Composable
private fun RefundSummaryHeaderCard(state: RefundDialogUiState) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "原支出金额",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = state.originalExpense.amount,
                    tone = MoneyTone.EXPENSE,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(LEDGER_REFUND_ORIGINAL_AMOUNT_TAG),
                )
            }
            if (state.alreadyRefundedAmount.isPositive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "累计已退",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MoneyText(
                        money = state.alreadyRefundedAmount,
                        tone = MoneyTone.INCOME,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "剩余可退",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                MoneyText(
                    money = state.remainingRefundableAmount,
                    tone = MoneyTone.DEFAULT,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.testTag(LEDGER_REFUND_REMAINING_AMOUNT_TAG),
                )
            }
        }
    }
}

@Composable
private fun RefundAmountSection(
    state: RefundDialogUiState,
    onAmountChange: (String) -> Unit,
    onSelectFullRefund: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "本次退款金额",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!hideAmounts) {
                AssistChip(
                    onClick = onSelectFullRefund,
                    label = { Text(text = "全额退款") },
                    modifier = Modifier.testTag(LEDGER_REFUND_FULL_CHIP_TAG),
                )
            }
        }
        if (hideAmounts) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text(
                        text = MoneyMaskFormatter.MASKED_PLACEHOLDER,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(LEDGER_REFUND_AMOUNT_MASKED_TAG),
                    )
                    Text(
                        text = "隐私模式已开启，已默认填入剩余可退金额，关闭小眼睛后可修改",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            OutlinedTextField(
                value = state.amountInput,
                onValueChange = onAmountChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LEDGER_REFUND_AMOUNT_INPUT_TAG),
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall,
                prefix = { Text(text = "¥ ", style = MaterialTheme.typography.headlineSmall) },
                placeholder = { Text(text = "0.00") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = state.errorMessage != null,
            )
        }
    }
}

@Composable
private fun RefundMetadataChipsRow(
    state: RefundDialogUiState,
    onAccountClick: () -> Unit,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
    onExcludeFromStatsChanged: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val account = state.selectedAccount
    val accountLabel = when {
        account == null -> "不关联账户"
        account.archived -> "${account.name}（已归档）"
        else -> account.name
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = account != null,
            onClick = onAccountClick,
            label = { Text(text = accountLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.AccountBalanceWallet,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(LEDGER_REFUND_ACCOUNT_CHIP_TAG),
        )
        AssistChip(
            onClick = onDateClick,
            label = { Text(text = state.dateDisplayLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(LEDGER_REFUND_DATE_CHIP_TAG),
        )
        AssistChip(
            onClick = onTimeClick,
            label = { Text(text = state.timeDisplayLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(LEDGER_REFUND_TIME_CHIP_TAG),
        )
        FilterChip(
            selected = state.excludeFromStats,
            onClick = { onExcludeFromStatsChanged(!state.excludeFromStats) },
            label = { Text(text = "报销/不计收支") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(LEDGER_REFUND_EXCLUDE_STATS_CHIP_TAG),
        )
    }
}

@Composable
private fun RefundEntrySubDialogs(
    state: RefundDialogUiState,
    showAccountPicker: Boolean,
    showDatePicker: Boolean,
    showTimePicker: Boolean,
    onAccountSelected: (Long?) -> Unit,
    onDismissAccountPicker: () -> Unit,
    onDateSelected: (Long) -> Unit,
    onDismissDatePicker: () -> Unit,
    onTimeSelected: (Int, Int) -> Unit,
    onDismissTimePicker: () -> Unit,
) {
    if (showAccountPicker) {
        QuickEntryAccountPickerDialog(
            title = "选择退款回退账户（可选）",
            accounts = state.selectableAccounts,
            selectedAccountId = state.selectedAccountId,
            allowUnlinked = true,
            prioritizeLiabilities = false,
            onSelectAccount = onAccountSelected,
            onDismiss = onDismissAccountPicker,
        )
    }
    if (showDatePicker) {
        QuickEntryDatePickerDialog(
            initialEpochDay = state.selectedDateEpochDay,
            onDateSelected = onDateSelected,
            onDismiss = onDismissDatePicker,
        )
    }
    if (showTimePicker) {
        QuickEntryTimePickerDialog(
            initialHour = state.selectedHour,
            initialMinute = state.selectedMinute,
            onTimeSelected = onTimeSelected,
            onDismiss = onDismissTimePicker,
        )
    }
}
