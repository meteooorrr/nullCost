package com.nullcost.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.parser.CustomBillTablePreview
import com.nullcost.core.parser.CustomColumnMapping
import com.nullcost.core.parser.CustomDirectionMode
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.NullCostTheme

private enum class ColumnMappingField(
    val label: String,
    val required: Boolean,
) {
    DATE("日期/时间列", required = true),
    AMOUNT("金额列", required = true),
    EXPENSE_AMOUNT("支出金额列", required = true),
    INCOME_AMOUNT("收入金额列", required = true),
    DIRECTION("收支方向列", required = false),
    CATEGORY("分类列", required = false),
    COUNTERPARTY("交易对方/商户列", required = false),
    NOTE("备注/摘要列", required = false),
    TAGS("标签列", required = false),
    ACCOUNT_HINT("支付方式列（仅作备注提示）", required = false),
}

@Composable
internal fun BillImportCustomMappingStep(
    fileName: String,
    tablePreview: CustomBillTablePreview,
    mapping: CustomColumnMapping,
    isBusy: Boolean,
    errorMessage: String?,
    onSelectSheet: (Int) -> Unit,
    onUpdateHeaderRow: (Int) -> Unit,
    onUpdateMapping: ((CustomColumnMapping) -> CustomColumnMapping) -> Unit,
    onToggleSplitAmountMode: (Boolean) -> Unit,
    onParsePreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    var activePickerField by remember { mutableStateOf<ColumnMappingField?>(null) }
    val validationIssues = remember(mapping) { mapping.validate() }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag(BILL_IMPORT_CUSTOM_MAPPING_LIST_TAG),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "custom_header_info") {
            CustomTableMetadataCard(
                fileName = fileName,
                tablePreview = tablePreview,
                mapping = mapping,
                isBusy = isBusy,
                onSelectSheet = onSelectSheet,
                onUpdateHeaderRow = onUpdateHeaderRow,
                onUpdateDataStartRow = { newStart ->
                    onUpdateMapping { it.copy(dataStartRowIndex = newStart.coerceAtLeast(0)) }
                },
            )
        }

        item(key = "custom_column_selectors") {
            CustomColumnMappingCard(
                headers = tablePreview.headers,
                mapping = mapping,
                isBusy = isBusy,
                onToggleSplitAmountMode = onToggleSplitAmountMode,
                onSelectDirectionMode = { mode ->
                    onUpdateMapping { it.copy(directionMode = mode) }
                },
                onPickField = { activePickerField = it },
            )
        }

        item(key = "custom_sample_table") {
            CustomSampleTableCard(
                tablePreview = tablePreview,
                mapping = mapping,
            )
        }

        if (validationIssues.isNotEmpty() || errorMessage != null) {
            item(key = "custom_validation_error") {
                val combined = errorMessage ?: validationIssues.joinToString("；")
                ImportErrorBanner(message = combined)
            }
        }

        item(key = "custom_parse_cta") {
            Button(
                onClick = onParsePreview,
                enabled = !isBusy && validationIssues.isEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(BILL_IMPORT_CUSTOM_PARSE_BUTTON_TAG),
            ) {
                Text(text = "开始解析预览")
            }
        }
    }

    activePickerField?.let { field ->
        ColumnPickerDialog(
            field = field,
            headers = tablePreview.headers,
            selectedColumnIndex = selectedIndexForField(mapping, field),
            onSelectColumn = { selected ->
                onUpdateMapping { applyFieldSelection(it, field, selected) }
                activePickerField = null
            },
            onDismiss = { activePickerField = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomTableMetadataCard(
    fileName: String,
    tablePreview: CustomBillTablePreview,
    mapping: CustomColumnMapping,
    isBusy: Boolean,
    onSelectSheet: (Int) -> Unit,
    onUpdateHeaderRow: (Int) -> Unit,
    onUpdateDataStartRow: (Int) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                text = "第二步：配置列映射（$fileName）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            val charsetNote = tablePreview.detectedCharset?.let { " · 编码 $it" }.orEmpty()
            Text(
                text = "共 ${tablePreview.totalRowCount} 行 · ${tablePreview.columnCount} 列$charsetNote",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (tablePreview.sheetNames.size > 1) {
                Text(
                    text = "选择工作表",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    tablePreview.sheetNames.forEachIndexed { idx, name ->
                        FilterChip(
                            selected = idx == tablePreview.sheetIndex,
                            enabled = !isBusy,
                            onClick = { onSelectSheet(idx) },
                            label = { Text(text = name) },
                            modifier = Modifier.testTag(billImportCustomSheetChipTag(idx)),
                        )
                    }
                }
            }

            RowIndexStepper(
                label = "表头所在行",
                zeroBasedIndex = mapping.headerRowIndex,
                maxIndex = (tablePreview.totalRowCount - 1).coerceAtLeast(0),
                enabled = !isBusy,
                onChange = onUpdateHeaderRow,
            )
            RowIndexStepper(
                label = "数据起始行",
                zeroBasedIndex = mapping.dataStartRowIndex,
                maxIndex = (tablePreview.totalRowCount - 1).coerceAtLeast(0),
                enabled = !isBusy,
                onChange = onUpdateDataStartRow,
            )
        }
    }
}

@Composable
private fun RowIndexStepper(
    label: String,
    zeroBasedIndex: Int,
    maxIndex: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { onChange((zeroBasedIndex - 1).coerceAtLeast(0)) },
                enabled = enabled && zeroBasedIndex > 0,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Remove,
                    contentDescription = "减少行号",
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "第 ${zeroBasedIndex + 1} 行",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            IconButton(
                onClick = { onChange((zeroBasedIndex + 1).coerceAtMost(maxIndex)) },
                enabled = enabled && zeroBasedIndex < maxIndex,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "增加行号",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun CustomColumnMappingCard(
    headers: List<String>,
    mapping: CustomColumnMapping,
    isBusy: Boolean,
    onToggleSplitAmountMode: (Boolean) -> Unit,
    onSelectDirectionMode: (CustomDirectionMode) -> Unit,
    onPickField: (ColumnMappingField) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            RequiredAmountMappingFields(
                headers = headers,
                mapping = mapping,
                isBusy = isBusy,
                onToggleSplitAmountMode = onToggleSplitAmountMode,
                onPickField = onPickField,
            )

            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)

            DirectionModeSelector(
                selectedMode = mapping.directionMode,
                enabled = !isBusy,
                onSelectDirectionMode = onSelectDirectionMode,
            )

            val optionalFields = listOf(
                ColumnMappingField.DIRECTION,
                ColumnMappingField.CATEGORY,
                ColumnMappingField.COUNTERPARTY,
                ColumnMappingField.NOTE,
                ColumnMappingField.TAGS,
                ColumnMappingField.ACCOUNT_HINT,
            )
            optionalFields.forEach { field ->
                MappingFieldRow(
                    field = field,
                    selectedLabel = formatColumnChoice(headers, selectedIndexForField(mapping, field)),
                    enabled = !isBusy,
                    onClick = { onPickField(field) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequiredAmountMappingFields(
    headers: List<String>,
    mapping: CustomColumnMapping,
    isBusy: Boolean,
    onToggleSplitAmountMode: (Boolean) -> Unit,
    onPickField: (ColumnMappingField) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Text(
        text = "金额列模式",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
        FilterChip(
            selected = !mapping.usesSplitAmountColumns,
            enabled = !isBusy,
            onClick = { onToggleSplitAmountMode(false) },
            label = { Text(text = "单一金额列") },
        )
        FilterChip(
            selected = mapping.usesSplitAmountColumns,
            enabled = !isBusy,
            onClick = { onToggleSplitAmountMode(true) },
            label = { Text(text = "支出 / 收入拆分列") },
        )
    }

    MappingFieldRow(
        field = ColumnMappingField.DATE,
        selectedLabel = formatColumnChoice(headers, mapping.dateColumnIndex),
        enabled = !isBusy,
        onClick = { onPickField(ColumnMappingField.DATE) },
    )
    if (mapping.usesSplitAmountColumns) {
        MappingFieldRow(
            field = ColumnMappingField.EXPENSE_AMOUNT,
            selectedLabel = formatColumnChoice(headers, mapping.expenseAmountColumnIndex),
            enabled = !isBusy,
            onClick = { onPickField(ColumnMappingField.EXPENSE_AMOUNT) },
        )
        MappingFieldRow(
            field = ColumnMappingField.INCOME_AMOUNT,
            selectedLabel = formatColumnChoice(headers, mapping.incomeAmountColumnIndex),
            enabled = !isBusy,
            onClick = { onPickField(ColumnMappingField.INCOME_AMOUNT) },
        )
    } else {
        MappingFieldRow(
            field = ColumnMappingField.AMOUNT,
            selectedLabel = formatColumnChoice(headers, mapping.amountColumnIndex),
            enabled = !isBusy,
            onClick = { onPickField(ColumnMappingField.AMOUNT) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectionModeSelector(
    selectedMode: CustomDirectionMode,
    enabled: Boolean,
    onSelectDirectionMode: (CustomDirectionMode) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Text(
        text = "收支方向识别方式",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        val modeLabels = listOf(
            CustomDirectionMode.AUTO to "自动识别",
            CustomDirectionMode.DIRECTION_COLUMN to "按方向列",
            CustomDirectionMode.SIGNED_AMOUNT to "按正负号",
            CustomDirectionMode.DEFAULT_DIRECTION to "默认支出",
        )
        modeLabels.forEach { (mode, label) ->
            FilterChip(
                selected = selectedMode == mode,
                enabled = enabled,
                onClick = { onSelectDirectionMode(mode) },
                label = { Text(text = label) },
            )
        }
    }
}

@Composable
private fun MappingFieldRow(
    field: ColumnMappingField,
    selectedLabel: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text(
            text = if (field.required) "${field.label} *" else field.label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = selectedLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CustomSampleTableCard(
    tablePreview: CustomBillTablePreview,
    mapping: CustomColumnMapping,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val maskedAmountColumns = remember(
        mapping.amountColumnIndex,
        mapping.expenseAmountColumnIndex,
        mapping.incomeAmountColumnIndex,
    ) {
        setOfNotNull(
            mapping.amountColumnIndex,
            mapping.expenseAmountColumnIndex,
            mapping.incomeAmountColumnIndex,
        )
    }
    val displayedRows = remember(tablePreview.sampleRows) { tablePreview.sampleRows.take(5) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text(
                text = "表格样本预览（前 ${displayedRows.size} 行）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    tablePreview.headers.forEachIndexed { idx, header ->
                        Text(
                            text = header.ifBlank { "第 ${idx + 1} 列" },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(96.dp),
                        )
                    }
                }
                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                displayedRows.forEach { sampleRow ->
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        for (col in 0 until tablePreview.columnCount) {
                            val rawText = sampleRow.cells.getOrNull(col).orEmpty()
                            val cellText = when {
                                rawText.isBlank() -> "—"
                                hideAmounts && col in maskedAmountColumns -> MoneyMaskFormatter.MASKED_PLACEHOLDER
                                else -> rawText
                            }
                            Text(
                                text = cellText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(96.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnPickerDialog(
    field: ColumnMappingField,
    headers: List<String>,
    selectedColumnIndex: Int?,
    onSelectColumn: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "选择${field.label}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                if (!field.required) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectColumn(null) }
                            .padding(vertical = spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (selectedColumnIndex == null) "✓ 不映射" else "不映射",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                headers.forEachIndexed { idx, header ->
                    val label = "第 ${idx + 1} 列：${header.ifBlank { "未命名列" }}"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectColumn(idx) }
                            .padding(vertical = spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(modifier = Modifier.size(2.dp))
                        Text(
                            text = if (selectedColumnIndex == idx) "✓ $label" else label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selectedColumnIndex == idx) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消")
            }
        },
    )
}

private fun formatColumnChoice(headers: List<String>, index: Int?): String {
    if (index == null) return "未映射"
    val headerName = headers.getOrNull(index).orEmpty().ifBlank { "未命名列" }
    return "第 ${index + 1} 列 · $headerName"
}

private fun selectedIndexForField(
    mapping: CustomColumnMapping,
    field: ColumnMappingField,
): Int? = when (field) {
    ColumnMappingField.DATE -> mapping.dateColumnIndex
    ColumnMappingField.AMOUNT -> mapping.amountColumnIndex
    ColumnMappingField.EXPENSE_AMOUNT -> mapping.expenseAmountColumnIndex
    ColumnMappingField.INCOME_AMOUNT -> mapping.incomeAmountColumnIndex
    ColumnMappingField.DIRECTION -> mapping.directionColumnIndex
    ColumnMappingField.CATEGORY -> mapping.categoryColumnIndex
    ColumnMappingField.COUNTERPARTY -> mapping.counterpartyColumnIndex
    ColumnMappingField.NOTE -> mapping.noteColumnIndex
    ColumnMappingField.TAGS -> mapping.tagColumnIndex
    ColumnMappingField.ACCOUNT_HINT -> mapping.accountColumnIndex
}

private fun applyFieldSelection(
    mapping: CustomColumnMapping,
    field: ColumnMappingField,
    selected: Int?,
): CustomColumnMapping = when (field) {
    ColumnMappingField.DATE -> mapping.copy(dateColumnIndex = selected ?: mapping.dateColumnIndex)
    ColumnMappingField.AMOUNT -> mapping.copy(amountColumnIndex = selected)
    ColumnMappingField.EXPENSE_AMOUNT -> mapping.copy(expenseAmountColumnIndex = selected)
    ColumnMappingField.INCOME_AMOUNT -> mapping.copy(incomeAmountColumnIndex = selected)
    ColumnMappingField.DIRECTION -> mapping.copy(directionColumnIndex = selected)
    ColumnMappingField.CATEGORY -> mapping.copy(categoryColumnIndex = selected)
    ColumnMappingField.COUNTERPARTY -> mapping.copy(counterpartyColumnIndex = selected)
    ColumnMappingField.NOTE -> mapping.copy(noteColumnIndex = selected)
    ColumnMappingField.TAGS -> mapping.copy(tagColumnIndex = selected)
    ColumnMappingField.ACCOUNT_HINT -> mapping.copy(accountColumnIndex = selected)
}
