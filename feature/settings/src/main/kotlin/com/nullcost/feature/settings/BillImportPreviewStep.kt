package com.nullcost.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.BillRowError
import com.nullcost.core.parser.DuplicateOrigin
import com.nullcost.core.parser.DuplicateStatus
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.TransactionAmountText
import com.nullcost.core.ui.components.CategoryIconBadge
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PREVIEW_DATE_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)
private val PREVIEW_DATE_ONLY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA)

@Composable
internal fun BillImportPreviewStep(
    preview: BillImportSessionPreview,
    duplicateFilter: ImportDuplicateFilter,
    activeCategories: List<Category>,
    isBusy: Boolean,
    onToggleRowSkip: (Int) -> Unit,
    onSkipAllDuplicates: () -> Unit,
    onIncludeAllRows: () -> Unit,
    onSetDuplicateFilter: (ImportDuplicateFilter) -> Unit,
    onMapUnknownCategory: (UnknownCategoryKey, Long) -> Unit,
    onCreateNewUnknownCategory: (UnknownCategoryKey) -> Unit,
    onLeaveUnknownCategoryUncategorized: (UnknownCategoryKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val categoriesById = remember(activeCategories) { activeCategories.associateBy { it.id } }
    val unknownByKey = remember(preview.unknownCategories) { preview.unknownCategories.associateBy { it.key } }
    var pickingCategoryForGroup by remember { mutableStateOf<UnknownCategoryGroup?>(null) }

    val filteredRows = remember(preview, duplicateFilter) {
        preview.filterRows(duplicateFilter)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag(BILL_IMPORT_PREVIEW_LIST_TAG),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "preview_summary") {
            ImportPreviewSummaryCard(preview = preview)
        }

        if (preview.unknownCategories.isNotEmpty()) {
            unknownCategoryItems(
                groups = preview.unknownCategories,
                categoriesById = categoriesById,
                isBusy = isBusy,
                onOpenPicker = { pickingCategoryForGroup = it },
                onMapUnknownCategory = onMapUnknownCategory,
                onCreateNewUnknownCategory = onCreateNewUnknownCategory,
                onLeaveUnknownCategoryUncategorized = onLeaveUnknownCategoryUncategorized,
            )
        }

        item(key = "duplicate_filter_row") {
            DuplicateFilterRow(
                preview = preview,
                activeFilter = duplicateFilter,
                isBusy = isBusy,
                onSelectFilter = onSetDuplicateFilter,
                onSkipAllDuplicates = onSkipAllDuplicates,
                onIncludeAllRows = onIncludeAllRows,
            )
        }

        if (preview.malformedRows.isNotEmpty()) {
            item(key = "malformed_rows_card") {
                MalformedRowsCard(malformedRows = preview.malformedRows)
            }
        }

        items(
            items = filteredRows,
            key = { row -> row.sourceIndex },
        ) { row ->
            ImportPreviewRowCard(
                row = row,
                categoryLabel = resolvePreviewCategoryLabel(row, unknownByKey, categoriesById),
                isBusy = isBusy,
                onToggleSkip = { onToggleRowSkip(row.sourceIndex) },
            )
        }
    }

    pickingCategoryForGroup?.let { group ->
        CategoryPickerDialog(
            group = group,
            categories = activeCategories.filter { it.type == group.targetCategoryType },
            onSelectCategory = { categoryId ->
                onMapUnknownCategory(group.key, categoryId)
                pickingCategoryForGroup = null
            },
            onDismiss = { pickingCategoryForGroup = null },
        )
    }
}

@Suppress("LongParameterList")
private fun LazyListScope.unknownCategoryItems(
    groups: List<UnknownCategoryGroup>,
    categoriesById: Map<Long, Category>,
    isBusy: Boolean,
    onOpenPicker: (UnknownCategoryGroup) -> Unit,
    onMapUnknownCategory: (UnknownCategoryKey, Long) -> Unit,
    onCreateNewUnknownCategory: (UnknownCategoryKey) -> Unit,
    onLeaveUnknownCategoryUncategorized: (UnknownCategoryKey) -> Unit,
) {
    item(key = "unknown_categories_header") {
        UnknownCategoriesHeader(count = groups.size)
    }
    items(
        items = groups,
        key = { group -> "unknown_${group.key.targetCategoryType}_${group.key.normalizedName}" },
    ) { group ->
        UnknownCategoryCard(
            group = group,
            categoriesById = categoriesById,
            isBusy = isBusy,
            onOpenPicker = { onOpenPicker(group) },
            onToggleCreateNew = {
                handleToggleCreateNew(
                    group = group,
                    onMapUnknownCategory = onMapUnknownCategory,
                    onCreateNewUnknownCategory = onCreateNewUnknownCategory,
                    onLeaveUnknownCategoryUncategorized = onLeaveUnknownCategoryUncategorized,
                )
            },
            onLeaveUncategorized = { onLeaveUnknownCategoryUncategorized(group.key) },
        )
    }
}

private fun handleToggleCreateNew(
    group: UnknownCategoryGroup,
    onMapUnknownCategory: (UnknownCategoryKey, Long) -> Unit,
    onCreateNewUnknownCategory: (UnknownCategoryKey) -> Unit,
    onLeaveUnknownCategoryUncategorized: (UnknownCategoryKey) -> Unit,
) {
    if (group.resolution is CategoryResolutionAction.CreateNew) {
        val suggestedId = group.suggestedCategoryId
        if (suggestedId != null) {
            onMapUnknownCategory(group.key, suggestedId)
        } else {
            onLeaveUnknownCategoryUncategorized(group.key)
        }
    } else {
        onCreateNewUnknownCategory(group.key)
    }
}

@Composable
private fun ImportPreviewSummaryCard(preview: BillImportSessionPreview) {
    val spacing = NullCostTheme.spacing
    val duplicateTotal = preview.exactDuplicateCount + preview.likelyDuplicateCount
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = preview.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = "共解析 ${preview.totalParsedCount} 笔 · 待导入 ${preview.selectedImportCount} 笔 · " +
                    "疑似重复 $duplicateTotal 笔（已跳过 ${preview.skippedDuplicateCount} 笔）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (preview.skippedNonSettledCount > 0) {
                Text(
                    text = "已自动过滤 ${preview.skippedNonSettledCount} 笔关闭/未支付/失败订单",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            SummaryMoneyTotalsRow(preview = preview)
        }
    }
}

@Composable
private fun SummaryMoneyTotalsRow(preview: BillImportSessionPreview) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "待导入净支出",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MoneyText(
                money = preview.selectedExpenseNetTotal,
                tone = MoneyTone.EXPENSE,
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "待导入收入",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MoneyText(
                money = preview.selectedIncomeTotal,
                tone = MoneyTone.INCOME,
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}

@Composable
private fun UnknownCategoriesHeader(count: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "未知分类处理（$count 项）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "可映射到已有分类，或点击「一键新建」在确认导入时自动创建对应快捷分类。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnknownCategoryCard(
    group: UnknownCategoryGroup,
    categoriesById: Map<Long, Category>,
    isBusy: Boolean,
    onOpenPicker: () -> Unit,
    onToggleCreateNew: () -> Unit,
    onLeaveUncategorized: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val typeLabel = if (group.targetCategoryType == CategoryType.INCOME) "收入" else "支出"
    val statusText = formatUnknownCategoryStatus(group.resolution, categoriesById)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(billImportUnknownCategoryTag(group.sourceCategoryName)),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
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
                    text = "${group.sourceCategoryName}（$typeLabel · ${group.affectedRowCount} 笔）",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                FilterChip(
                    selected = group.resolution is CategoryResolutionAction.MapToExisting,
                    enabled = !isBusy,
                    onClick = onOpenPicker,
                    label = { Text(text = "映射已有") },
                    modifier = Modifier.testTag(billImportUnknownMapTag(group.sourceCategoryName)),
                )
                FilterChip(
                    selected = group.resolution is CategoryResolutionAction.CreateNew,
                    enabled = !isBusy,
                    onClick = onToggleCreateNew,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.AddCircleOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text(text = "一键新建") },
                    modifier = Modifier.testTag(billImportUnknownCreateTag(group.sourceCategoryName)),
                )
                FilterChip(
                    selected = group.resolution is CategoryResolutionAction.LeaveUncategorized,
                    enabled = !isBusy,
                    onClick = onLeaveUncategorized,
                    label = { Text(text = "不分类") },
                    modifier = Modifier.testTag(billImportUnknownUncategorizedTag(group.sourceCategoryName)),
                )
            }
        }
    }
}

@Composable
private fun CategoryPickerDialog(
    group: UnknownCategoryGroup,
    categories: List<Category>,
    onSelectCategory: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "为「${group.sourceCategoryName}」选择已有分类") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                if (categories.isEmpty()) {
                    Text(
                        text = "当前没有可用的同类型分类，您可以点击「一键新建」创建。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    categories.forEach { category ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectCategory(category.id) }
                                .padding(vertical = spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            CategoryIconBadge(category = category, size = 32.dp, iconSize = 16.dp)
                            Text(
                                text = category.name,
                                style = MaterialTheme.typography.bodyMedium,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuplicateFilterRow(
    preview: BillImportSessionPreview,
    activeFilter: ImportDuplicateFilter,
    isBusy: Boolean,
    onSelectFilter: (ImportDuplicateFilter) -> Unit,
    onSkipAllDuplicates: () -> Unit,
    onIncludeAllRows: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val dupCount = preview.exactDuplicateCount + preview.likelyDuplicateCount
    val needsCategoryCount = preview.rows.count { preview.isRowNeedsCategory(it) }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            val filters = listOf(
                ImportDuplicateFilter.ALL to "全部 (${preview.totalParsedCount})",
                ImportDuplicateFilter.WILL_IMPORT to "待导入 (${preview.selectedImportCount})",
                ImportDuplicateFilter.DUPLICATES to "疑似重复 ($dupCount)",
                ImportDuplicateFilter.NEEDS_CATEGORY to "待分类 ($needsCategoryCount)",
            )
            filters.forEach { (filter, label) ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(text = label) },
                    modifier = Modifier.testTag(billImportFilterTag(filter)),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            TextButton(
                onClick = onSkipAllDuplicates,
                enabled = !isBusy,
                modifier = Modifier.testTag(BILL_IMPORT_SKIP_ALL_DUP_BUTTON_TAG),
            ) {
                Text(text = "一键跳过重复项")
            }
            TextButton(
                onClick = onIncludeAllRows,
                enabled = !isBusy,
                modifier = Modifier.testTag(BILL_IMPORT_INCLUDE_ALL_BUTTON_TAG),
            ) {
                Text(text = "全部保留导入")
            }
        }
    }
}

@Composable
private fun ImportPreviewRowCard(
    row: ImportPreviewRow,
    categoryLabel: String,
    isBusy: Boolean,
    onToggleSkip: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val alpha = if (row.skipImport) 0.65f else 1f
    val title = row.merchant.ifBlank { row.note.ifBlank { "第 ${row.rowNumber} 行交易" } }
    val dateText = formatPreviewTimestamp(row.occurredAtEpochMillis, row.localDateEpochDay, row.hasExplicitTime)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(alpha)
            .testTag(billImportRowTag(row.sourceIndex)),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$dateText · $categoryLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                TransactionAmountText(
                    amount = row.amount,
                    type = row.type,
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (row.note.isNotBlank() && row.note != title) {
                Text(
                    text = row.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            PreviewRowFooter(row = row, isBusy = isBusy, onToggleSkip = onToggleSkip)

            if (row.duplicateAssessment.reasons.isNotEmpty()) {
                Text(
                    text = row.duplicateAssessment.reasons.joinToString("；"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun PreviewRowFooter(
    row: ImportPreviewRow,
    isBusy: Boolean,
    onToggleSkip: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            modifier = Modifier.weight(1f),
        ) {
            if (row.duplicateAssessment.status != DuplicateStatus.UNIQUE) {
                DuplicateStatusBadge(row = row)
            }
            if (row.excludeFromStats || row.type.isInternalTransfer) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = "不计收支",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(enabled = !isBusy, onClick = onToggleSkip),
        ) {
            Text(
                text = if (row.skipImport) "已跳过" else "跳过",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Checkbox(
                checked = row.skipImport,
                enabled = !isBusy,
                onCheckedChange = { onToggleSkip() },
                modifier = Modifier.testTag(billImportRowCheckboxTag(row.sourceIndex)),
            )
        }
    }
}

@Composable
private fun DuplicateStatusBadge(row: ImportPreviewRow) {
    val assessment = row.duplicateAssessment
    val prefix = when {
        DuplicateOrigin.INTRA_BATCH in assessment.origins &&
            DuplicateOrigin.EXISTING_LEDGER !in assessment.origins -> "同批重复"
        assessment.status == DuplicateStatus.EXACT_DUPLICATE -> "高度重复"
        else -> "疑似重复"
    }
    val containerColor = if (assessment.status == DuplicateStatus.EXACT_DUPLICATE) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = if (assessment.status == DuplicateStatus.EXACT_DUPLICATE) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
    ) {
        Text(
            text = "$prefix ${assessment.confidence}%",
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun MalformedRowsCard(malformedRows: List<BillRowError>) {
    val spacing = NullCostTheme.spacing
    var expanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "有 ${malformedRows.size} 行数据格式异常已自动忽略",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                )
            }
            if (expanded) {
                Spacer(modifier = Modifier.height(spacing.xs))
                malformedRows.take(20).forEach { error ->
                    Text(
                        text = "• 第 ${error.rowNumber} 行：${error.reason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (malformedRows.size > 20) {
                    Text(
                        text = "… 其余 ${malformedRows.size - 20} 行已省略",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PreviewBottomActionBar(
    preview: BillImportSessionPreview,
    isBusy: Boolean,
    onConfirmImport: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 3.dp,
    ) {
        Column {
            HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.lg, vertical = spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "待导入 ${preview.selectedImportCount} 笔",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "不改动账户余额 · 跳过重复 ${preview.skippedDuplicateCount} 笔",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onConfirmImport,
                    enabled = !isBusy && preview.selectedImportCount > 0,
                    modifier = Modifier.testTag(BILL_IMPORT_COMMIT_BUTTON_TAG),
                ) {
                    Text(text = "确认导入")
                }
            }
        }
    }
}

private fun formatUnknownCategoryStatus(
    resolution: CategoryResolutionAction,
    categoriesById: Map<Long, Category>,
): String = when (resolution) {
    is CategoryResolutionAction.MapToExisting ->
        "映射到「${categoriesById[resolution.categoryId]?.name ?: "已有分类"}」"
    is CategoryResolutionAction.CreateNew ->
        "将一键新建「${resolution.name}」"
    CategoryResolutionAction.LeaveUncategorized ->
        "暂不分类"
}

private fun resolvePreviewCategoryLabel(
    row: ImportPreviewRow,
    unknownByKey: Map<UnknownCategoryKey, UnknownCategoryGroup>,
    categoriesById: Map<Long, Category>,
): String {
    if (row.type.isInternalTransfer) {
        return when (row.type) {
            TransactionType.DEBT_REPAYMENT -> "信用还款（不计收支）"
            else -> "内部转账（不计收支）"
        }
    }
    val key = row.unknownCategoryKey
    if (key != null) {
        return when (val resolution = unknownByKey[key]?.resolution) {
            is CategoryResolutionAction.MapToExisting ->
                categoriesById[resolution.categoryId]?.name ?: "已映射分类"
            is CategoryResolutionAction.CreateNew ->
                "待新建：${resolution.name}"
            CategoryResolutionAction.LeaveUncategorized,
            null,
            -> "未分类（原：${row.rawCategoryName}）"
        }
    }
    return row.matchedCategoryId?.let { categoriesById[it]?.name } ?: "未分类"
}

private fun formatPreviewTimestamp(
    occurredAtEpochMillis: Long,
    localDateEpochDay: Long,
    hasExplicitTime: Boolean,
    zoneId: ZoneId = ZoneId.of("Asia/Shanghai"),
): String = if (hasExplicitTime) {
    Instant.ofEpochMilli(occurredAtEpochMillis).atZone(zoneId).format(PREVIEW_DATE_TIME_FORMATTER)
} else {
    LocalDate.ofEpochDay(localDateEpochDay).format(PREVIEW_DATE_ONLY_FORMATTER)
}
