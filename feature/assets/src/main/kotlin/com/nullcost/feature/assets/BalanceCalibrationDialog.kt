package com.nullcost.feature.assets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Money
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme

@Composable
fun BalanceCalibrationDialog(
    state: BalanceCalibrationState,
    onTargetBalanceChange: (String) -> Unit,
    onTargetBalanceNegativeChange: (Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        modifier = Modifier.testTag(BALANCE_CALIBRATION_DIALOG_TAG),
        title = {
            Text(text = "余额校准", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            BalanceCalibrationFormContent(
                state = state,
                onTargetBalanceChange = onTargetBalanceChange,
                onTargetBalanceNegativeChange = onTargetBalanceNegativeChange,
                onNoteChange = onNoteChange,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSaving,
                modifier = Modifier.testTag(BALANCE_CALIBRATION_CONFIRM_BUTTON_TAG),
            ) {
                Text(text = "确认校准")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier.testTag(BALANCE_CALIBRATION_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )
}

@Composable
private fun BalanceCalibrationFormContent(
    state: BalanceCalibrationState,
    onTargetBalanceChange: (String) -> Unit,
    onTargetBalanceNegativeChange: (Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val spec = AccountTypeCatalog.specFor(state.accountType)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        CalibrationAccountSummaryBox(
            accountName = state.accountName,
            typeLabel = spec.label,
            isLiability = state.isLiability,
            currentBalance = state.currentBalance,
            hideAmounts = hideAmounts,
        )

        TargetBalanceInputSection(
            state = state,
            onTargetBalanceChange = onTargetBalanceChange,
            onTargetBalanceNegativeChange = onTargetBalanceNegativeChange,
        )

        CalibrationDeltaPreviewBox(
            previewDelta = state.previewDelta,
            isLiability = state.isLiability,
            hideAmounts = hideAmounts,
        )

        OutlinedTextField(
            value = state.note,
            onValueChange = onNoteChange,
            label = { Text(text = "备注（选填）") },
            placeholder = { Text(text = "例如：月末对账盘点") },
            singleLine = true,
            isError = state.errors.noteError != null,
            supportingText = state.errors.noteError?.let { error -> { Text(text = error) } },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(BALANCE_CALIBRATION_NOTE_INPUT_TAG),
        )

        Text(
            text = "将自动生成一条独立的「余额校准」记录，绝不篡改历史流水，也不计入日常收支统计。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun CalibrationAccountSummaryBox(
    accountName: String,
    typeLabel: String,
    isLiability: Boolean,
    currentBalance: Money,
    hideAmounts: Boolean,
) {
    val spacing = NullCostTheme.spacing
    val balanceLabel = when {
        hideAmounts -> "当前余额"
        isLiability && currentBalance.isNegative -> "当前溢缴"
        isLiability -> "当前待还"
        else -> "当前余额"
    }
    val balanceTone = resolveAccountBalanceTone(
        isLiability = isLiability,
        balance = currentBalance,
        hideAmounts = hideAmounts,
    )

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = accountName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = typeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = balanceLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = currentBalance,
                    hideAmounts = hideAmounts,
                    tone = balanceTone,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag(BALANCE_CALIBRATION_CURRENT_BALANCE_TAG),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetBalanceInputSection(
    state: BalanceCalibrationState,
    onTargetBalanceChange: (String) -> Unit,
    onTargetBalanceNegativeChange: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val positiveChipLabel = if (state.isLiability) "待还欠款" else "正余额"
    val negativeChipLabel = if (state.isLiability) "溢缴款" else "透支/负余额"
    val inputLabel = when {
        state.isLiability && state.isTargetBalanceNegative -> "目标溢缴款"
        state.isLiability -> "目标待还欠款"
        state.isTargetBalanceNegative -> "目标负余额"
        else -> "目标余额"
    }
    val helper = if (state.isLiability) {
        "输入对账后的实际欠款或溢缴款，最多两位小数"
    } else {
        "输入对账后的实际余额，最多两位小数"
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            FilterChip(
                selected = !state.isTargetBalanceNegative,
                onClick = { onTargetBalanceNegativeChange(false) },
                label = { Text(text = positiveChipLabel, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag(BALANCE_CALIBRATION_SIGN_POSITIVE_TAG),
            )
            FilterChip(
                selected = state.isTargetBalanceNegative,
                onClick = { onTargetBalanceNegativeChange(true) },
                label = { Text(text = negativeChipLabel, maxLines = 1, softWrap = false) },
                modifier = Modifier.testTag(BALANCE_CALIBRATION_SIGN_NEGATIVE_TAG),
            )
        }
        OutlinedTextField(
            value = state.targetBalanceText,
            onValueChange = onTargetBalanceChange,
            label = { Text(text = inputLabel) },
            placeholder = { Text(text = "0.00") },
            prefix = { Text(text = if (state.isTargetBalanceNegative) "-¥" else "¥") },
            singleLine = true,
            isError = state.errors.targetBalanceError != null,
            supportingText = { Text(text = state.errors.targetBalanceError ?: helper) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(BALANCE_CALIBRATION_TARGET_INPUT_TAG),
        )
    }
}

@Composable
private fun CalibrationDeltaPreviewBox(
    previewDelta: Money?,
    isLiability: Boolean,
    hideAmounts: Boolean,
) {
    val spacing = NullCostTheme.spacing
    val deltaTone = when {
        hideAmounts || previewDelta == null || previewDelta.isZero -> MoneyTone.DEFAULT
        isLiability && previewDelta.isPositive -> MoneyTone.EXPENSE
        isLiability && previewDelta.isNegative -> MoneyTone.INCOME
        previewDelta.isPositive -> MoneyTone.INCOME
        else -> MoneyTone.EXPENSE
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
            Text(
                text = "预计差额",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (previewDelta == null) {
                Text(
                    text = "--",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(BALANCE_CALIBRATION_DELTA_PREVIEW_TAG),
                )
            } else {
                MoneyText(
                    money = previewDelta,
                    hideAmounts = hideAmounts,
                    showSign = true,
                    tone = deltaTone,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.testTag(BALANCE_CALIBRATION_DELTA_PREVIEW_TAG),
                )
            }
        }
    }
}
