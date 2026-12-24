package com.nullcost.feature.assets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Account
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme

private enum class LoanEditorDateTarget {
    OCCURRED,
    DUE,
}

@Composable
fun LoanEditorDialog(
    editor: LoanEditorState,
    availableAccounts: List<Account>,
    todayEpochDay: Long,
    onDirectionChange: (LoanDirection) -> Unit,
    onCounterpartyChange: (String) -> Unit,
    onPrincipalChange: (String) -> Unit,
    onOccurredDateChange: (Long) -> Unit,
    onDueDateChange: (Long?) -> Unit,
    onAccountSelect: (Long?) -> Unit,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hideAmounts = LocalHideAmounts.current
    var activeDateTarget by remember { mutableStateOf<LoanEditorDateTarget?>(null) }
    val title = if (editor.isEditing) "编辑借支记录" else "记一笔借支"

    AlertDialog(
        onDismissRequest = { if (!editor.isSaving) onDismiss() },
        modifier = Modifier.testTag(LOAN_EDITOR_DIALOG_TAG),
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = {
            LoanEditorFormContent(
                editor = editor,
                availableAccounts = availableAccounts,
                hideAmounts = hideAmounts,
                onDirectionChange = onDirectionChange,
                onCounterpartyChange = onCounterpartyChange,
                onPrincipalChange = onPrincipalChange,
                onOpenOccurredDatePicker = {
                    if (!editor.isSaving) activeDateTarget = LoanEditorDateTarget.OCCURRED
                },
                onOpenDueDatePicker = {
                    if (!editor.isSaving) activeDateTarget = LoanEditorDateTarget.DUE
                },
                onClearDueDate = { onDueDateChange(null) },
                onAccountSelect = onAccountSelect,
                onNoteChange = onNoteChange,
            )
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !editor.isSaving,
                modifier = Modifier.testTag(LOAN_EDITOR_SAVE_BUTTON_TAG),
            ) {
                Text(text = "保存")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !editor.isSaving,
                modifier = Modifier.testTag(LOAN_EDITOR_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )

    activeDateTarget?.let { target ->
        if (!editor.isSaving) {
            val initialDay = when (target) {
                LoanEditorDateTarget.OCCURRED -> editor.occurredDateEpochDay
                LoanEditorDateTarget.DUE -> editor.dueDateEpochDay ?: editor.occurredDateEpochDay.coerceAtLeast(
                    todayEpochDay,
                )
            }
            LoanDatePickerModal(
                initialEpochDay = initialDay,
                onConfirmEpochDay = { selected ->
                    when (target) {
                        LoanEditorDateTarget.OCCURRED -> onOccurredDateChange(selected)
                        LoanEditorDateTarget.DUE -> onDueDateChange(selected)
                    }
                    activeDateTarget = null
                },
                onDismiss = { activeDateTarget = null },
            )
        }
    }
}

@Composable
private fun LoanEditorFormContent(
    editor: LoanEditorState,
    availableAccounts: List<Account>,
    hideAmounts: Boolean,
    onDirectionChange: (LoanDirection) -> Unit,
    onCounterpartyChange: (String) -> Unit,
    onPrincipalChange: (String) -> Unit,
    onOpenOccurredDatePicker: () -> Unit,
    onOpenDueDatePicker: () -> Unit,
    onClearDueDate: () -> Unit,
    onAccountSelect: (Long?) -> Unit,
    onNoteChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val enabled = !editor.isSaving
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        LoanDirectionSelector(editor.direction, editor.isEditing, enabled, onDirectionChange)
        OutlinedTextField(
            value = editor.counterparty,
            onValueChange = onCounterpartyChange,
            enabled = enabled,
            label = { Text(text = "往来人") },
            placeholder = { Text(text = "例如：张三、同事小李") },
            singleLine = true,
            isError = editor.errors.counterpartyError != null,
            supportingText = editor.errors.counterpartyError?.let { err -> { Text(text = err) } },
            modifier = Modifier.fillMaxWidth().testTag(LOAN_EDITOR_COUNTERPARTY_INPUT_TAG),
        )
        LoanPrincipalField(editor, hideAmounts, enabled, onPrincipalChange)
        LoanEditorDatesSection(editor, enabled, onOpenOccurredDatePicker, onOpenDueDatePicker, onClearDueDate)
        if (!editor.isEditing) {
            LoanAccountPickerSection(
                title = "资金联动账户（选填）",
                direction = editor.direction,
                isRepayment = false,
                availableAccounts = availableAccounts,
                selectedAccountId = editor.selectedAccountId,
                hideAmounts = hideAmounts,
                enabled = enabled,
                noneRowTag = LOAN_EDITOR_ACCOUNT_NONE_TAG,
                hintTag = LOAN_EDITOR_ACCOUNT_HINT_TAG,
                accountRowTag = ::loanEditorAccountRowTag,
                accountBalanceTag = ::loanEditorAccountBalanceTag,
                onSelectAccount = onAccountSelect,
            )
        } else {
            Text(
                text = "为保持账户资金流与分次核销一致，方向、本金与初始联动账户创建后锁定。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = editor.note,
            onValueChange = onNoteChange,
            enabled = enabled,
            label = { Text(text = "备注（选填）") },
            placeholder = { Text(text = "例如：垫付团建餐费、应急周转") },
            singleLine = true,
            isError = editor.errors.noteError != null,
            supportingText = editor.errors.noteError?.let { err -> { Text(text = err) } },
            modifier = Modifier.fillMaxWidth().testTag(LOAN_EDITOR_NOTE_INPUT_TAG),
        )
        editor.submitError?.let { submitError ->
            Text(
                text = submitError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun LoanEditorDatesSection(
    editor: LoanEditorState,
    enabled: Boolean,
    onOpenOccurredDatePicker: () -> Unit,
    onOpenDueDatePicker: () -> Unit,
    onClearDueDate: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(NullCostTheme.spacing.md)) {
        LoanDateFieldRow(
            label = "借支日期",
            epochDay = editor.occurredDateEpochDay,
            emptyText = "未选择",
            errorText = editor.errors.occurredDateError,
            enabled = enabled,
            displayTag = LOAN_EDITOR_OCCURRED_DATE_DISPLAY_TAG,
            pickButtonTag = LOAN_EDITOR_PICK_OCCURRED_DATE_TAG,
            clearButtonTag = null,
            onPick = onOpenOccurredDatePicker,
            onClear = null,
        )
        LoanDateFieldRow(
            label = "约定还款日（选填）",
            epochDay = editor.dueDateEpochDay,
            emptyText = "未设置约定还款日",
            errorText = editor.errors.dueDateError,
            enabled = enabled,
            displayTag = LOAN_EDITOR_DUE_DATE_DISPLAY_TAG,
            pickButtonTag = LOAN_EDITOR_PICK_DUE_DATE_TAG,
            clearButtonTag = LOAN_EDITOR_CLEAR_DUE_DATE_TAG,
            onPick = onOpenDueDatePicker,
            onClear = onClearDueDate,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanDirectionSelector(
    direction: LoanDirection,
    isEditing: Boolean,
    enabled: Boolean,
    onDirectionChange: (LoanDirection) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = "借支方向",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (isEditing) {
            val label = if (direction == LoanDirection.LEND) "借出（别人欠我）" else "借入（我欠别人）"
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(spacing.md),
                )
            }
        } else {
            val directionHint = if (direction == LoanDirection.LEND) {
                "借出：别人欠我，计入资产"
            } else {
                "借入：我欠别人，计入负债"
            }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = direction == LoanDirection.LEND,
                    onClick = { onDirectionChange(LoanDirection.LEND) },
                    enabled = enabled,
                    icon = {},
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag(LOAN_EDITOR_DIRECTION_LEND_TAG),
                    label = { Text(text = "借出", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                )
                SegmentedButton(
                    selected = direction == LoanDirection.BORROW,
                    onClick = { onDirectionChange(LoanDirection.BORROW) },
                    enabled = enabled,
                    icon = {},
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag(LOAN_EDITOR_DIRECTION_BORROW_TAG),
                    label = { Text(text = "借入", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                )
            }
            Text(
                text = directionHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LoanPrincipalField(
    editor: LoanEditorState,
    hideAmounts: Boolean,
    enabled: Boolean,
    onPrincipalChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    if (editor.isEditing && editor.existingPrincipal != null) {
        val formattedPrincipal = MoneyMaskFormatter.format(
            money = editor.existingPrincipal,
            hideAmounts = hideAmounts,
            currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
            withGrouping = true,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(spacing.md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "借支本金",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formattedPrincipal,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(LOAN_EDITOR_READONLY_PRINCIPAL_TAG),
                )
            }
        }
    } else {
        OutlinedTextField(
            value = editor.principalText,
            onValueChange = onPrincipalChange,
            enabled = enabled,
            label = { Text(text = "借支金额") },
            placeholder = { Text(text = "例如：1000.00") },
            prefix = { Text(text = "¥") },
            singleLine = true,
            isError = editor.errors.principalError != null,
            supportingText = editor.errors.principalError?.let { err -> { Text(text = err) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(LOAN_EDITOR_PRINCIPAL_INPUT_TAG),
        )
    }
}

@Composable
fun LoanRepaymentDialog(
    state: LoanRepaymentDialogState,
    availableAccounts: List<Account>,
    onAmountChange: (String) -> Unit,
    onSettleInFullChange: (Boolean) -> Unit,
    onRepaidDateChange: (Long) -> Unit,
    onAccountSelect: (Long?) -> Unit,
    onNoteChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hideAmounts = LocalHideAmounts.current
    var showDatePicker by remember { mutableStateOf(false) }
    val title = if (state.direction == LoanDirection.LEND) "登记收款核销" else "登记还款核销"

    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        modifier = Modifier.testTag(LOAN_REPAYMENT_DIALOG_TAG),
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = {
            LoanRepaymentFormContent(
                state = state,
                availableAccounts = availableAccounts,
                hideAmounts = hideAmounts,
                onAmountChange = onAmountChange,
                onSettleInFullChange = onSettleInFullChange,
                onOpenDatePicker = { if (!state.isSaving) showDatePicker = true },
                onAccountSelect = onAccountSelect,
                onNoteChange = onNoteChange,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving,
                modifier = Modifier.testTag(LOAN_REPAYMENT_SAVE_BUTTON_TAG),
            ) {
                Text(text = "确认核销")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier.testTag(LOAN_REPAYMENT_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )

    if (showDatePicker && !state.isSaving) {
        LoanDatePickerModal(
            initialEpochDay = state.repaidDateEpochDay,
            onConfirmEpochDay = { selected ->
                onRepaidDateChange(selected)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }
}

@Composable
private fun LoanRepaymentFormContent(
    state: LoanRepaymentDialogState,
    availableAccounts: List<Account>,
    hideAmounts: Boolean,
    onAmountChange: (String) -> Unit,
    onSettleInFullChange: (Boolean) -> Unit,
    onOpenDatePicker: () -> Unit,
    onAccountSelect: (Long?) -> Unit,
    onNoteChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val enabled = !state.isSaving
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        LoanRepaymentRemainingHeader(state = state, hideAmounts = hideAmounts)
        LoanRepaymentAmountSection(
            state = state,
            enabled = enabled,
            onAmountChange = onAmountChange,
            onSettleInFullChange = onSettleInFullChange,
        )
        LoanDateFieldRow(
            label = "核销日期",
            epochDay = state.repaidDateEpochDay,
            emptyText = "未选择",
            errorText = state.errors.repaidDateError,
            enabled = enabled,
            displayTag = LOAN_REPAYMENT_DATE_DISPLAY_TAG,
            pickButtonTag = LOAN_REPAYMENT_PICK_DATE_TAG,
            clearButtonTag = null,
            onPick = onOpenDatePicker,
            onClear = null,
        )
        LoanAccountPickerSection(
            title = "资金联动账户（选填）",
            direction = state.direction,
            isRepayment = true,
            availableAccounts = availableAccounts,
            selectedAccountId = state.selectedAccountId,
            hideAmounts = hideAmounts,
            enabled = enabled,
            noneRowTag = LOAN_REPAYMENT_ACCOUNT_NONE_TAG,
            hintTag = LOAN_REPAYMENT_ACCOUNT_HINT_TAG,
            accountRowTag = ::loanRepaymentAccountRowTag,
            accountBalanceTag = ::loanRepaymentAccountBalanceTag,
            onSelectAccount = onAccountSelect,
        )
        OutlinedTextField(
            value = state.note,
            onValueChange = onNoteChange,
            enabled = enabled,
            label = { Text(text = "备注（选填）") },
            placeholder = { Text(text = "例如：第一期微信转账") },
            singleLine = true,
            isError = state.errors.noteError != null,
            supportingText = state.errors.noteError?.let { err -> { Text(text = err) } },
            modifier = Modifier.fillMaxWidth().testTag(LOAN_REPAYMENT_NOTE_INPUT_TAG),
        )
        state.submitError?.let { submitError ->
            Text(
                text = submitError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun LoanRepaymentRemainingHeader(
    state: LoanRepaymentDialogState,
    hideAmounts: Boolean,
) {
    val remainingLabel = if (state.direction == LoanDirection.LEND) "当前待收回" else "当前待归还"
    val remainingTone = when {
        hideAmounts -> MoneyTone.DEFAULT
        state.direction == LoanDirection.LEND -> MoneyTone.INCOME
        else -> MoneyTone.EXPENSE
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(NullCostTheme.spacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = state.counterparty,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = remainingLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MoneyText(
                money = state.remainingAmount,
                hideAmounts = hideAmounts,
                tone = remainingTone,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(LOAN_REPAYMENT_REMAINING_TAG),
            )
        }
    }
}

@Composable
private fun LoanRepaymentAmountSection(
    state: LoanRepaymentDialogState,
    enabled: Boolean,
    onAmountChange: (String) -> Unit,
    onSettleInFullChange: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "按剩余金额全额核销",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "自动结清全部未结清余额，隐私模式下不暴露数字",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.settleInFull,
                    onCheckedChange = onSettleInFullChange,
                    enabled = enabled,
                    modifier = Modifier.testTag(LOAN_REPAYMENT_SETTLE_FULL_TOGGLE_TAG),
                )
            }
        }

        if (state.settleInFull) {
            Text(
                text = "确认后将按当前全部未结清余额一次性核销并标记为已结清。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            state.errors.amountError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        } else {
            OutlinedTextField(
                value = state.amountText,
                onValueChange = onAmountChange,
                enabled = enabled,
                label = { Text(text = "本次核销金额") },
                placeholder = { Text(text = "例如：500.00") },
                prefix = { Text(text = "¥") },
                singleLine = true,
                isError = state.errors.amountError != null,
                supportingText = state.errors.amountError?.let { err -> { Text(text = err) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(LOAN_REPAYMENT_AMOUNT_INPUT_TAG),
            )
        }
    }
}

@Composable
fun LoanDetailDialog(
    item: LoanItemUiModel,
    onRepay: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val loan = item.loan
    val repayLabel = if (loan.direction == LoanDirection.LEND) "登记收款" else "登记还款"

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(LOAN_DETAIL_DIALOG_TAG),
        title = {
            Text(
                text = "${loan.counterparty} · ${loanDirectionLabel(loan.direction)}明细",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                LoanDetailOverviewSection(item = item, hideAmounts = hideAmounts)
                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                Text(
                    text = "核销记录（${item.repayments.size} 次）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (item.repayments.isEmpty()) {
                    Text(
                        text = "暂无还款核销记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    item.repayments.forEach { repaymentItem ->
                        LoanDetailRepaymentRow(
                            repaymentItem = repaymentItem,
                            hideAmounts = hideAmounts,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!loan.settled && !loan.isDeleted) {
                Button(
                    onClick = onRepay,
                    modifier = Modifier.testTag(LOAN_DETAIL_REPAY_BUTTON_TAG),
                ) {
                    Text(text = repayLabel)
                }
            } else {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(LOAN_DETAIL_CLOSE_BUTTON_TAG),
                ) {
                    Text(text = "关闭")
                }
            }
        },
        dismissButton = {
            if (!loan.settled && !loan.isDeleted) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(LOAN_DETAIL_CLOSE_BUTTON_TAG),
                ) {
                    Text(text = "关闭")
                }
            }
        },
    )
}

@Composable
private fun LoanDetailOverviewSection(
    item: LoanItemUiModel,
    hideAmounts: Boolean,
) {
    val spacing = NullCostTheme.spacing
    val loan = item.loan
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            LoanDetailMetricRow("借支本金", loan.principal, hideAmounts, LOAN_DETAIL_PRINCIPAL_TAG, false)
            LoanDetailMetricRow("累计已还", loan.repaidAmount, hideAmounts, LOAN_DETAIL_REPAID_TAG, false)
            LoanDetailMetricRow("未结清余额", item.remainingAmount, hideAmounts, LOAN_DETAIL_REMAINING_TAG, true)
            Text(
                text = "借支日期：${LoanFormValidator.formatEpochDay(loan.occurredDateEpochDay)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            loan.dueDateEpochDay?.let { due ->
                Text(
                    text = "约定还款日：${LoanFormValidator.formatEpochDay(due)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item.linkedAccountName?.let { name ->
                val suffix = if (item.linkedAccountArchived) "（已归档）" else ""
                Text(
                    text = "初始联动账户：$name$suffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (loan.note.isNotBlank()) {
                Text(
                    text = "备注：${loan.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LoanDetailMetricRow(
    label: String,
    amount: com.nullcost.core.model.Money,
    hideAmounts: Boolean,
    tag: String,
    emphasized: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall)
        MoneyText(
            money = amount,
            hideAmounts = hideAmounts,
            tone = MoneyTone.DEFAULT,
            style = if (emphasized) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun LoanDetailRepaymentRow(
    repaymentItem: LoanRepaymentItemUiModel,
    hideAmounts: Boolean,
) {
    val spacing = NullCostTheme.spacing
    val rep = repaymentItem.repayment
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(loanDetailRepaymentRowTag(rep.id)),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = LoanFormValidator.formatEpochDay(rep.repaidDateEpochDay),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = rep.amount,
                    hideAmounts = hideAmounts,
                    tone = MoneyTone.DEFAULT,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.testTag(loanDetailRepaymentAmountTag(rep.id)),
                )
            }
            repaymentItem.linkedAccountName?.let { name ->
                val suffix = if (repaymentItem.linkedAccountArchived) "（已归档）" else ""
                Text(
                    text = "联动账户：$name$suffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (rep.note.isNotBlank()) {
                Text(
                    text = rep.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LoanDateFieldRow(
    label: String,
    epochDay: Long?,
    emptyText: String,
    errorText: String?,
    enabled: Boolean,
    displayTag: String,
    pickButtonTag: String,
    clearButtonTag: String?,
    onPick: () -> Unit,
    onClear: (() -> Unit)?,
) {
    val spacing = NullCostTheme.spacing
    val display = epochDay?.let(LoanFormValidator::formatEpochDay) ?: emptyText
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = display,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (epochDay != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(displayTag),
                )
                OutlinedButton(
                    onClick = onPick,
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.testTag(pickButtonTag),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "选择",
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (epochDay != null && onClear != null && clearButtonTag != null) {
                    IconButton(
                        onClick = onClear,
                        enabled = enabled,
                        modifier = Modifier.testTag(clearButtonTag),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清除日期",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        errorText?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun LoanAccountPickerSection(
    title: String,
    direction: LoanDirection,
    isRepayment: Boolean,
    availableAccounts: List<Account>,
    selectedAccountId: Long?,
    hideAmounts: Boolean,
    enabled: Boolean,
    noneRowTag: String,
    hintTag: String,
    accountRowTag: (Long) -> String,
    accountBalanceTag: (Long) -> String,
    onSelectAccount: (Long?) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val selectedAccount = availableAccounts.firstOrNull { it.id == selectedAccountId }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LoanAccountChoiceRow(
            title = "不联动账户",
            subtitle = "仅记录借支台账，不变动账户余额",
            account = null,
            selected = selectedAccountId == null,
            hideAmounts = hideAmounts,
            enabled = enabled,
            rowTag = noneRowTag,
            balanceTag = null,
            onSelect = { onSelectAccount(null) },
        )
        availableAccounts.forEach { account ->
            val spec = AccountTypeCatalog.specFor(account.type)
            val subtitle = if (account.isLiability) "${spec.label} · 负债" else spec.label
            LoanAccountChoiceRow(
                title = account.name,
                subtitle = subtitle,
                account = account,
                selected = selectedAccountId == account.id,
                hideAmounts = hideAmounts,
                enabled = enabled,
                rowTag = accountRowTag(account.id),
                balanceTag = accountBalanceTag(account.id),
                onSelect = { onSelectAccount(account.id) },
            )
        }
        selectedAccount?.let { account ->
            Text(
                text = loanAccountCashflowHint(account, direction, isRepayment),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(hintTag),
            )
        }
    }
}

@Composable
private fun LoanAccountChoiceRow(
    title: String,
    subtitle: String,
    account: Account?,
    selected: Boolean,
    hideAmounts: Boolean,
    enabled: Boolean,
    rowTag: String,
    balanceTag: String?,
    onSelect: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .testTag(rowTag),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.sm, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (account != null && balanceTag != null) {
                val tone = resolveAccountBalanceTone(
                    isLiability = account.isLiability,
                    balance = account.balance,
                    hideAmounts = hideAmounts,
                )
                MoneyText(
                    money = account.balance,
                    hideAmounts = hideAmounts,
                    tone = tone,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.testTag(balanceTag),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanDatePickerModal(
    initialEpochDay: Long,
    onConfirmEpochDay: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = LoanFormValidator.epochDayToUtcMillis(initialEpochDay),
        yearRange = LoanFormValidator.MIN_DATE_YEAR..LoanFormValidator.MAX_DATE_YEAR,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    datePickerState.selectedDateMillis?.let { utcMillis ->
                        onConfirmEpochDay(LoanFormValidator.utcMillisToEpochDay(utcMillis))
                    } ?: onDismiss()
                },
                modifier = Modifier.testTag(LOAN_DATE_PICKER_CONFIRM_TAG),
            ) {
                Text(text = "确定")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(LOAN_DATE_PICKER_CANCEL_TAG),
            ) {
                Text(text = "取消")
            }
        },
        modifier = Modifier.testTag(LOAN_DATE_PICKER_DIALOG_TAG),
    ) {
        DatePicker(state = datePickerState)
    }
}

internal fun loanAccountCashflowHint(
    account: Account,
    direction: LoanDirection,
    isRepayment: Boolean,
): String {
    val isOutflow = (direction == LoanDirection.LEND) != isRepayment
    val action = loanCashflowActionLabel(direction, isRepayment)
    val netWorthNote = if (account.includeInNetWorth) "（净资产守恒）" else "（该账户不计入净资产）"
    val balanceChange = if (account.isLiability) {
        if (isOutflow) "增加「${account.name}」待还余额" else "扣减「${account.name}」待还余额"
    } else {
        if (isOutflow) "从「${account.name}」扣减余额" else "向「${account.name}」增加余额"
    }
    return "${action}将$balanceChange$netWorthNote"
}

private fun loanCashflowActionLabel(
    direction: LoanDirection,
    isRepayment: Boolean,
): String = if (isRepayment) {
    if (direction == LoanDirection.LEND) "收款核销" else "还款核销"
} else {
    loanDirectionLabel(direction)
}
