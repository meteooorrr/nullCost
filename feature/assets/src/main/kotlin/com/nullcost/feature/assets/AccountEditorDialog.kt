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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.AccountType
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.NullCostTheme

@Composable
fun AccountEditorDialog(
    editor: AccountEditorState,
    onSelectType: (AccountType) -> Unit,
    onNameChange: (String) -> Unit,
    onInitialBalanceChange: (String) -> Unit,
    onInitialBalanceNegativeChange: (Boolean) -> Unit,
    onCreditLimitChange: (String) -> Unit,
    onBillingDayChange: (String) -> Unit,
    onDueDayChange: (String) -> Unit,
    onIncludeInNetWorthChange: (Boolean) -> Unit,
    onColorSelect: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onCalibrateBalance: (() -> Unit)? = null,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = if (editor.isEditing) "编辑账户" else "新增账户"

    AlertDialog(
        onDismissRequest = { if (!editor.isSaving) onDismiss() },
        modifier = Modifier.testTag(ACCOUNT_EDITOR_DIALOG_TAG),
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            AccountEditorFormContent(
                editor = editor,
                onSelectType = onSelectType,
                onNameChange = onNameChange,
                onInitialBalanceChange = onInitialBalanceChange,
                onInitialBalanceNegativeChange = onInitialBalanceNegativeChange,
                onCreditLimitChange = onCreditLimitChange,
                onBillingDayChange = onBillingDayChange,
                onDueDayChange = onDueDayChange,
                onIncludeInNetWorthChange = onIncludeInNetWorthChange,
                onColorSelect = onColorSelect,
                onNoteChange = onNoteChange,
                onCalibrateBalance = onCalibrateBalance,
            )
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !editor.isSaving,
                modifier = Modifier.testTag(ACCOUNT_EDITOR_SAVE_BUTTON_TAG),
            ) {
                Text(text = "保存")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !editor.isSaving,
                modifier = Modifier.testTag(ACCOUNT_EDITOR_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )
}

@Composable
private fun AccountEditorFormContent(
    editor: AccountEditorState,
    onSelectType: (AccountType) -> Unit,
    onNameChange: (String) -> Unit,
    onInitialBalanceChange: (String) -> Unit,
    onInitialBalanceNegativeChange: (Boolean) -> Unit,
    onCreditLimitChange: (String) -> Unit,
    onBillingDayChange: (String) -> Unit,
    onDueDayChange: (String) -> Unit,
    onIncludeInNetWorthChange: (Boolean) -> Unit,
    onColorSelect: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onCalibrateBalance: (() -> Unit)?,
) {
    val spacing = NullCostTheme.spacing
    val spec = AccountTypeCatalog.specFor(editor.type)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        AccountTypeSelectorSection(editor = editor, onSelectType = onSelectType)

        OutlinedTextField(
            value = editor.name,
            onValueChange = onNameChange,
            label = { Text(text = "账户名称") },
            placeholder = { Text(text = spec.placeholderName) },
            singleLine = true,
            isError = editor.errors.nameError != null,
            supportingText = editor.errors.nameError?.let { error -> { Text(text = error) } },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ACCOUNT_EDITOR_NAME_INPUT_TAG),
        )

        AccountBalanceSection(
            editor = editor,
            onInitialBalanceChange = onInitialBalanceChange,
            onInitialBalanceNegativeChange = onInitialBalanceNegativeChange,
            onCalibrateBalance = onCalibrateBalance,
        )

        if (editor.isLiability) {
            LiabilityFieldsSection(
                editor = editor,
                onCreditLimitChange = onCreditLimitChange,
                onBillingDayChange = onBillingDayChange,
                onDueDayChange = onDueDayChange,
            )
        }

        IncludeInNetWorthRow(
            checked = editor.includeInNetWorth,
            onCheckedChange = onIncludeInNetWorthChange,
        )

        AccountColorPalettePicker(
            selectedColorArgb = editor.colorArgb,
            onColorSelect = onColorSelect,
        )

        OutlinedTextField(
            value = editor.note,
            onValueChange = onNoteChange,
            label = { Text(text = "备注（选填）") },
            placeholder = { Text(text = "例如：尾号 8888、工资卡") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ACCOUNT_EDITOR_NOTE_INPUT_TAG),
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
private fun AccountTypeSelectorSection(
    editor: AccountEditorState,
    onSelectType: (AccountType) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        if (editor.isEditing) {
            val polarityTitle = if (editor.isLiability) "负债账户类型" else "资产账户类型"
            Text(
                text = polarityTitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AccountTypeChipGroup(
                specs = AccountTypeCatalog.typesForPolarity(editor.isLiability),
                selectedType = editor.type,
                onSelectType = onSelectType,
            )
            Text(
                text = "编辑时支持同类别内切换，暂不支持跨资产/负债转换",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = "资产账户",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AccountTypeChipGroup(
                specs = AccountTypeCatalog.assetSpecs,
                selectedType = editor.type,
                onSelectType = onSelectType,
            )
            Text(
                text = "负债账户",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = spacing.xs),
            )
            AccountTypeChipGroup(
                specs = AccountTypeCatalog.liabilitySpecs,
                selectedType = editor.type,
                onSelectType = onSelectType,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountTypeChipGroup(
    specs: List<AccountTypeSpec>,
    selectedType: AccountType,
    onSelectType: (AccountType) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        specs.forEach { spec ->
            FilterChip(
                selected = spec.type == selectedType,
                onClick = { onSelectType(spec.type) },
                label = { Text(text = spec.label) },
                leadingIcon = {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag(accountTypeChipTag(spec.type)),
            )
        }
    }
}

@Composable
private fun AccountBalanceSection(
    editor: AccountEditorState,
    onInitialBalanceChange: (String) -> Unit,
    onInitialBalanceNegativeChange: (Boolean) -> Unit,
    onCalibrateBalance: (() -> Unit)?,
) {
    if (editor.isEditing) {
        ReadOnlyAccountBalanceCard(
            editor = editor,
            onCalibrateBalance = onCalibrateBalance,
        )
    } else {
        InitialBalanceInputSection(
            editor = editor,
            onInitialBalanceChange = onInitialBalanceChange,
            onInitialBalanceNegativeChange = onInitialBalanceNegativeChange,
        )
    }
}

@Composable
private fun ReadOnlyAccountBalanceCard(
    editor: AccountEditorState,
    onCalibrateBalance: (() -> Unit)?,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val balanceLabel = when {
        hideAmounts -> "当前余额"
        editor.isLiability && editor.existingBalance.isNegative -> "当前溢缴"
        editor.isLiability -> "当前待还"
        else -> "当前余额"
    }
    val balanceTone = resolveAccountBalanceTone(
        isLiability = editor.isLiability,
        balance = editor.existingBalance,
        hideAmounts = hideAmounts,
    )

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
                    text = balanceLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(ACCOUNT_EDITOR_READONLY_BALANCE_LABEL_TAG),
                )
                MoneyText(
                    money = editor.existingBalance,
                    hideAmounts = hideAmounts,
                    tone = balanceTone,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag(ACCOUNT_EDITOR_READONLY_BALANCE_TAG),
                )
            }
            Text(
                text = "余额随记账流水自动更新，如需手工对账可点击下方按钮校准余额",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onCalibrateBalance != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onCalibrateBalance,
                        enabled = !editor.isSaving,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag(ACCOUNT_EDITOR_CALIBRATE_BUTTON_TAG),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "校准余额",
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InitialBalanceInputSection(
    editor: AccountEditorState,
    onInitialBalanceChange: (String) -> Unit,
    onInitialBalanceNegativeChange: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val positiveChipLabel = if (editor.isLiability) "待还欠款" else "正余额"
    val negativeChipLabel = if (editor.isLiability) "溢缴款" else "透支/负余额"
    val inputLabel = when {
        editor.isLiability && editor.isInitialBalanceNegative -> "初始溢缴款（选填）"
        editor.isLiability -> "当前欠款（选填）"
        editor.isInitialBalanceNegative -> "初始负余额（选填）"
        else -> "初始余额（选填）"
    }
    val helper = if (editor.isLiability) {
        "留空默认为 0.00，支持选择待还欠款或溢缴款"
    } else {
        "留空默认为 0.00，支持最多两位小数"
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            FilterChip(
                selected = !editor.isInitialBalanceNegative,
                onClick = { onInitialBalanceNegativeChange(false) },
                label = { Text(text = positiveChipLabel) },
                modifier = Modifier.testTag(ACCOUNT_EDITOR_BALANCE_SIGN_POSITIVE_TAG),
            )
            FilterChip(
                selected = editor.isInitialBalanceNegative,
                onClick = { onInitialBalanceNegativeChange(true) },
                label = { Text(text = negativeChipLabel) },
                modifier = Modifier.testTag(ACCOUNT_EDITOR_BALANCE_SIGN_NEGATIVE_TAG),
            )
        }
        OutlinedTextField(
            value = editor.initialBalanceText,
            onValueChange = onInitialBalanceChange,
            label = { Text(text = inputLabel) },
            placeholder = { Text(text = "0.00") },
            prefix = { Text(text = if (editor.isInitialBalanceNegative) "-¥" else "¥") },
            singleLine = true,
            isError = editor.errors.balanceError != null,
            supportingText = { Text(text = editor.errors.balanceError ?: helper) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ACCOUNT_EDITOR_BALANCE_INPUT_TAG),
        )
    }
}

@Composable
private fun LiabilityFieldsSection(
    editor: AccountEditorState,
    onCreditLimitChange: (String) -> Unit,
    onBillingDayChange: (String) -> Unit,
    onDueDayChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        if (editor.isEditing && hideAmounts) {
            CreditLimitMaskedBox()
        } else {
            OutlinedTextField(
                value = editor.creditLimitText,
                onValueChange = onCreditLimitChange,
                label = { Text(text = "信用额度（选填）") },
                placeholder = { Text(text = "例如：20000.00") },
                prefix = { Text(text = "¥") },
                singleLine = true,
                isError = editor.errors.creditLimitError != null,
                supportingText = editor.errors.creditLimitError?.let { error -> { Text(text = error) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ACCOUNT_EDITOR_CREDIT_LIMIT_INPUT_TAG),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            OutlinedTextField(
                value = editor.billingDayText,
                onValueChange = onBillingDayChange,
                label = { Text(text = "账单日") },
                placeholder = { Text(text = "1-31") },
                singleLine = true,
                isError = editor.errors.billingDayError != null,
                supportingText = editor.errors.billingDayError?.let { error -> { Text(text = error) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag(ACCOUNT_EDITOR_BILLING_DAY_INPUT_TAG),
            )
            OutlinedTextField(
                value = editor.dueDayText,
                onValueChange = onDueDayChange,
                label = { Text(text = "还款日") },
                placeholder = { Text(text = "1-31") },
                singleLine = true,
                isError = editor.errors.dueDayError != null,
                supportingText = editor.errors.dueDayError?.let { error -> { Text(text = error) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag(ACCOUNT_EDITOR_DUE_DAY_INPUT_TAG),
            )
        }
    }
}

@Composable
private fun CreditLimitMaskedBox() {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ACCOUNT_EDITOR_CREDIT_LIMIT_MASKED_TAG),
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
                    text = "信用额度",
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
                text = "隐私模式下已隐藏信用额度，关闭小眼睛后可修改",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun IncludeInNetWorthRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "计入净资产",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "关闭后仅记录余额明细，不计入净资产统计",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(ACCOUNT_EDITOR_INCLUDE_NET_WORTH_SWITCH_TAG),
        )
    }
}

@Composable
private fun AccountColorPalettePicker(
    selectedColorArgb: Long,
    onColorSelect: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(
            text = "账户颜色",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AccountTypeCatalog.paletteColors.withIndex().chunked(6).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                rowItems.forEach { indexedColor ->
                    val swatchColor = Color(indexedColor.value)
                    val isSelected = indexedColor.value == selectedColorArgb
                    Surface(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { onColorSelect(indexedColor.value) }
                            .testTag(accountColorSwatchTag(indexedColor.index))
                            .semantics {
                                contentDescription = "账户颜色选项 ${indexedColor.index + 1}"
                            },
                        shape = CircleShape,
                        color = swatchColor,
                        border = if (isSelected) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)
                        } else {
                            null
                        },
                    ) {
                        if (isSelected) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = if (swatchColor.luminance() > 0.55f) {
                                        Color(0xFF151A1E)
                                    } else {
                                        Color.White
                                    },
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
