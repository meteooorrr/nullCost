package com.nullcost.feature.assets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.NullCostTheme

@Composable
fun SavingsPlanEditorDialog(
    editor: SavingsPlanEditorState,
    availableAccounts: List<Account>,
    todayEpochDay: Long,
    onNameChange: (String) -> Unit,
    onTargetAmountChange: (String) -> Unit,
    onTargetDateChange: (Long?) -> Unit,
    onApplyDatePreset: (Long) -> Unit,
    onToggleAccount: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onSave: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val hideAmounts = LocalHideAmounts.current
    var showDatePicker by remember { mutableStateOf(false) }
    val title = if (editor.isEditing) "编辑存款计划" else "新建存款计划"

    AlertDialog(
        onDismissRequest = { if (!editor.isSaving) onDismiss() },
        modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_DIALOG_TAG),
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            SavingsPlanEditorFormContent(
                editor = editor,
                availableAccounts = availableAccounts,
                hideAmounts = hideAmounts,
                onNameChange = onNameChange,
                onTargetAmountChange = onTargetAmountChange,
                onOpenDatePicker = { if (!editor.isSaving) showDatePicker = true },
                onClearTargetDate = { onTargetDateChange(null) },
                onApplyDatePreset = onApplyDatePreset,
                onToggleAccount = onToggleAccount,
                onNoteChange = onNoteChange,
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(hideAmounts) },
                enabled = !editor.isSaving,
                modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_SAVE_BUTTON_TAG),
            ) {
                Text(text = "保存")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !editor.isSaving,
                modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )

    if (showDatePicker && !editor.isSaving) {
        SavingsPlanDatePickerModal(
            initialEpochDay = editor.targetDateEpochDay ?: todayEpochDay,
            onConfirmEpochDay = { selected ->
                onTargetDateChange(selected)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }
}

@Composable
private fun SavingsPlanEditorFormContent(
    editor: SavingsPlanEditorState,
    availableAccounts: List<Account>,
    hideAmounts: Boolean,
    onNameChange: (String) -> Unit,
    onTargetAmountChange: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onClearTargetDate: () -> Unit,
    onApplyDatePreset: (Long) -> Unit,
    onToggleAccount: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val inputsEnabled = !editor.isSaving
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 440.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        OutlinedTextField(
            value = editor.name,
            onValueChange = onNameChange,
            enabled = inputsEnabled,
            label = { Text(text = "计划名称") },
            placeholder = { Text(text = "例如：买房首付、旅游基金、应急储备") },
            singleLine = true,
            isError = editor.errors.nameError != null,
            supportingText = editor.errors.nameError?.let { error -> { Text(text = error) } },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(SAVINGS_PLAN_EDITOR_NAME_INPUT_TAG),
        )

        SavingsPlanTargetAmountField(
            editor = editor,
            hideAmounts = hideAmounts,
            enabled = inputsEnabled,
            onTargetAmountChange = onTargetAmountChange,
        )

        SavingsPlanTargetDateSection(
            targetDateEpochDay = editor.targetDateEpochDay,
            dateError = editor.errors.targetDateError,
            enabled = inputsEnabled,
            onOpenDatePicker = onOpenDatePicker,
            onClearTargetDate = onClearTargetDate,
            onApplyDatePreset = onApplyDatePreset,
        )

        SavingsPlanAccountPickerSection(
            availableAccounts = availableAccounts,
            archivedLinkedAccounts = editor.archivedLinkedAccounts,
            selectedAccountIds = editor.selectedAccountIds,
            hideAmounts = hideAmounts,
            enabled = inputsEnabled,
            onToggleAccount = onToggleAccount,
        )

        OutlinedTextField(
            value = editor.note,
            onValueChange = onNoteChange,
            enabled = inputsEnabled,
            label = { Text(text = "备注（选填）") },
            placeholder = { Text(text = "例如：每月发薪日固定转入") },
            singleLine = true,
            isError = editor.errors.noteError != null,
            supportingText = editor.errors.noteError?.let { error -> { Text(text = error) } },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(SAVINGS_PLAN_EDITOR_NOTE_INPUT_TAG),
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
private fun SavingsPlanTargetAmountField(
    editor: SavingsPlanEditorState,
    hideAmounts: Boolean,
    enabled: Boolean,
    onTargetAmountChange: (String) -> Unit,
) {
    if (editor.isEditing && hideAmounts) {
        SavingsPlanTargetAmountMaskedBox()
    } else {
        OutlinedTextField(
            value = editor.targetAmountText,
            onValueChange = onTargetAmountChange,
            enabled = enabled,
            label = { Text(text = "目标金额") },
            placeholder = { Text(text = "例如：50000.00") },
            prefix = { Text(text = "¥") },
            singleLine = true,
            isError = editor.errors.targetAmountError != null,
            supportingText = editor.errors.targetAmountError?.let { error -> { Text(text = error) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(SAVINGS_PLAN_EDITOR_TARGET_INPUT_TAG),
        )
    }
}

@Composable
private fun SavingsPlanTargetAmountMaskedBox() {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SAVINGS_PLAN_EDITOR_TARGET_MASKED_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                    text = "目标金额",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = MoneyMaskFormatter.MASKED_PLACEHOLDER,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "隐私模式下已隐藏目标金额，关闭小眼睛后可修改",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SavingsPlanTargetDateSection(
    targetDateEpochDay: Long?,
    dateError: String?,
    enabled: Boolean,
    onOpenDatePicker: () -> Unit,
    onClearTargetDate: () -> Unit,
    onApplyDatePreset: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = "目标日期（选填）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SavingsPlanTargetDateSelectorCard(
            targetDateEpochDay = targetDateEpochDay,
            enabled = enabled,
            onOpenDatePicker = onOpenDatePicker,
            onClearTargetDate = onClearTargetDate,
        )
        SavingsPlanDatePresetRow(
            enabled = enabled,
            onApplyDatePreset = onApplyDatePreset,
        )
        dateError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun SavingsPlanTargetDateSelectorCard(
    targetDateEpochDay: Long?,
    enabled: Boolean,
    onOpenDatePicker: () -> Unit,
    onClearTargetDate: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val dateDisplay = targetDateEpochDay?.let(SavingsPlanFormValidator::formatEpochDay) ?: "未设置目标日期"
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
                text = dateDisplay,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = if (targetDateEpochDay != null) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .testTag(SAVINGS_PLAN_EDITOR_DATE_DISPLAY_TAG),
            )
            OutlinedButton(
                onClick = onOpenDatePicker,
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_PICK_DATE_BUTTON_TAG),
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
            if (targetDateEpochDay != null) {
                IconButton(
                    onClick = onClearTargetDate,
                    enabled = enabled,
                    modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_CLEAR_DATE_BUTTON_TAG),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "清除目标日期",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavingsPlanDatePresetRow(
    enabled: Boolean,
    onApplyDatePreset: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        AssistChip(
            onClick = { onApplyDatePreset(3L) },
            enabled = enabled,
            label = { Text(text = "3个月后") },
            modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_PRESET_3M_TAG),
        )
        AssistChip(
            onClick = { onApplyDatePreset(6L) },
            enabled = enabled,
            label = { Text(text = "6个月后") },
            modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_PRESET_6M_TAG),
        )
        AssistChip(
            onClick = { onApplyDatePreset(12L) },
            enabled = enabled,
            label = { Text(text = "1年后") },
            modifier = Modifier.testTag(SAVINGS_PLAN_EDITOR_PRESET_1Y_TAG),
        )
    }
}

@Composable
private fun SavingsPlanAccountPickerSection(
    availableAccounts: List<Account>,
    archivedLinkedAccounts: List<Account>,
    selectedAccountIds: Set<Long>,
    hideAmounts: Boolean,
    enabled: Boolean,
    onToggleAccount: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(
            text = "计入账户（已选 ${selectedAccountIds.size} 个）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (availableAccounts.isEmpty() && archivedLinkedAccounts.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = "暂无可用账户，可先保存计划，添加账户后再回来关联",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(spacing.md),
                )
            }
        } else {
            availableAccounts.forEach { account ->
                SavingsPlanAccountChoiceRow(
                    account = account,
                    selected = account.id in selectedAccountIds,
                    hideAmounts = hideAmounts,
                    enabled = enabled,
                    archivedNotice = false,
                    onToggle = { onToggleAccount(account.id) },
                )
            }
            if (archivedLinkedAccounts.isNotEmpty()) {
                Text(
                    text = "已关联的已归档账户（不计入进度）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = spacing.xs),
                )
                archivedLinkedAccounts.forEach { account ->
                    SavingsPlanAccountChoiceRow(
                        account = account,
                        selected = account.id in selectedAccountIds,
                        hideAmounts = hideAmounts,
                        enabled = enabled,
                        archivedNotice = true,
                        onToggle = { onToggleAccount(account.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SavingsPlanAccountChoiceRow(
    account: Account,
    selected: Boolean,
    hideAmounts: Boolean,
    enabled: Boolean,
    archivedNotice: Boolean,
    onToggle: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val spec = AccountTypeCatalog.specFor(account.type)
    val subtitle = when {
        archivedNotice -> "${spec.label} · 已归档"
        account.isLiability -> "${spec.label} · 负债"
        else -> spec.label
    }
    val balanceTone = resolveAccountBalanceTone(
        isLiability = account.isLiability,
        balance = account.balance,
        hideAmounts = hideAmounts,
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = selected,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            )
            .testTag(savingsPlanEditorAccountRowTag(account.id)),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.sm, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                enabled = enabled,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = account.name,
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
            MoneyText(
                money = account.balance,
                hideAmounts = hideAmounts,
                tone = balanceTone,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.testTag(savingsPlanEditorAccountBalanceTag(account.id)),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavingsPlanDatePickerModal(
    initialEpochDay: Long,
    onConfirmEpochDay: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = SavingsPlanFormValidator.epochDayToUtcMillis(initialEpochDay),
        yearRange = SavingsPlanFormValidator.MIN_TARGET_YEAR..SavingsPlanFormValidator.MAX_TARGET_YEAR,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    datePickerState.selectedDateMillis?.let { utcMillis ->
                        onConfirmEpochDay(SavingsPlanFormValidator.utcMillisToEpochDay(utcMillis))
                    } ?: onDismiss()
                },
                modifier = Modifier.testTag(SAVINGS_PLAN_DATE_PICKER_CONFIRM_TAG),
            ) {
                Text(text = "确定")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(SAVINGS_PLAN_DATE_PICKER_CANCEL_TAG),
            ) {
                Text(text = "取消")
            }
        },
        modifier = Modifier.testTag(SAVINGS_PLAN_DATE_PICKER_DIALOG_TAG),
    ) {
        DatePicker(state = datePickerState)
    }
}
