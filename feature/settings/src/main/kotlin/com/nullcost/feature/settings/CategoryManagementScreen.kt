package com.nullcost.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.CategoryIconBadge
import com.nullcost.core.ui.components.EmptyStateView

const val CATEGORY_SCREEN_TAG: String = "category_management_screen"
const val CATEGORY_LIST_TAG: String = "category_management_list"
const val CATEGORY_TYPE_EXPENSE_TAG: String = "category_type_expense"
const val CATEGORY_TYPE_INCOME_TAG: String = "category_type_income"
const val CATEGORY_ADD_FAB_TAG: String = "category_add_fab"
const val CATEGORY_ARCHIVED_TOGGLE_TAG: String = "category_archived_toggle"

fun categoryItemTag(id: Long): String = "category_item_$id"

fun categoryMoveUpTag(id: Long): String = "category_move_up_$id"

fun categoryMoveDownTag(id: Long): String = "category_move_down_$id"

fun categoryEditTag(id: Long): String = "category_edit_$id"

fun categoryArchiveTag(id: Long): String = "category_archive_$id"

fun categoryArchivedItemTag(id: Long): String = "category_archived_item_$id"

fun categoryRestoreTag(id: Long): String = "category_restore_$id"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryManagementScreen(
    uiState: CategoryTagUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectType: (CategoryType) -> Unit,
    onAddCategory: () -> Unit,
    onEditCategory: (Category) -> Unit,
    onMoveCategory: (Long, MoveDirection) -> Unit,
    onArchiveCategory: (Category) -> Unit,
    onRestoreCategory: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    var showArchived by rememberSaveable { mutableStateOf(true) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(CATEGORY_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "快捷分类管理") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag(SETTINGS_BACK_BUTTON_TAG),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddCategory,
                modifier = Modifier.testTag(CATEGORY_ADD_FAB_TAG),
            ) {
                Icon(imageVector = Icons.Outlined.Add, contentDescription = "新增分类")
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            CategoryTypeSelector(
                selectedType = uiState.selectedCategoryType,
                onSelectType = onSelectType,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.lg, vertical = spacing.sm),
            )

            CategoryListBody(
                activeCategories = uiState.activeCategories,
                archivedCategories = uiState.archivedCategories,
                showArchived = showArchived,
                onToggleArchived = { showArchived = !showArchived },
                onAddCategory = onAddCategory,
                onEditCategory = onEditCategory,
                onMoveCategory = onMoveCategory,
                onArchiveCategory = onArchiveCategory,
                onRestoreCategory = onRestoreCategory,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryTypeSelector(
    selectedType: CategoryType,
    onSelectType: (CategoryType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val types = listOf(
        CategoryType.EXPENSE to ("支出" to CATEGORY_TYPE_EXPENSE_TAG),
        CategoryType.INCOME to ("收入" to CATEGORY_TYPE_INCOME_TAG),
    )
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        types.forEachIndexed { index, (type, labelAndTag) ->
            SegmentedButton(
                selected = selectedType == type,
                onClick = { onSelectType(type) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = types.size),
                modifier = Modifier.testTag(labelAndTag.second),
            ) {
                Text(text = labelAndTag.first)
            }
        }
    }
}

@Composable
private fun CategoryListBody(
    activeCategories: List<Category>,
    archivedCategories: List<Category>,
    showArchived: Boolean,
    onToggleArchived: () -> Unit,
    onAddCategory: () -> Unit,
    onEditCategory: (Category) -> Unit,
    onMoveCategory: (Long, MoveDirection) -> Unit,
    onArchiveCategory: (Category) -> Unit,
    onRestoreCategory: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(CATEGORY_LIST_TAG),
        contentPadding = PaddingValues(
            start = spacing.lg,
            end = spacing.lg,
            top = spacing.sm,
            bottom = 120.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        item(key = "active_header") {
            Text(
                text = "已启用分类（${activeCategories.size}）",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = spacing.xs),
            )
        }

        if (activeCategories.isEmpty()) {
            item(key = "empty_active") {
                EmptyStateView(
                    title = "暂无启用中的分类",
                    description = "可点击新增快捷分类，或恢复下方已停用的分类",
                    icon = Icons.Outlined.Category,
                    actionLabel = "新增分类",
                    onActionClick = onAddCategory,
                )
            }
        } else {
            itemsIndexed(
                items = activeCategories,
                key = { _, item -> "active_${item.id}" },
            ) { index, category ->
                ActiveCategoryRow(
                    category = category,
                    canMoveUp = index > 0,
                    canMoveDown = index < activeCategories.lastIndex,
                    onMoveUp = { onMoveCategory(category.id, MoveDirection.UP) },
                    onMoveDown = { onMoveCategory(category.id, MoveDirection.DOWN) },
                    onEdit = { onEditCategory(category) },
                    onArchive = { onArchiveCategory(category) },
                )
            }
        }

        if (archivedCategories.isNotEmpty()) {
            item(key = "archived_header") {
                ArchivedSectionHeader(
                    title = "已停用分类（${archivedCategories.size}）",
                    subtitle = "停用后历史账单与统计不受影响",
                    expanded = showArchived,
                    onToggle = onToggleArchived,
                    toggleTag = CATEGORY_ARCHIVED_TOGGLE_TAG,
                )
            }

            if (showArchived) {
                itemsIndexed(
                    items = archivedCategories,
                    key = { _, item -> "archived_${item.id}" },
                ) { _, category ->
                    ArchivedCategoryRow(
                        category = category,
                        onRestore = { onRestoreCategory(category.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveCategoryRow(
    category: Category,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(categoryItemTag(category.id)),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            CategoryIconBadge(category = category, size = 38.dp, iconSize = 19.dp)

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (category.isBuiltIn) {
                    Text(
                        text = "默认内置",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            ManagementItemActions(
                itemName = category.name,
                canMoveUp = canMoveUp,
                canMoveDown = canMoveDown,
                moveUpTag = categoryMoveUpTag(category.id),
                moveDownTag = categoryMoveDownTag(category.id),
                editTag = categoryEditTag(category.id),
                archiveTag = categoryArchiveTag(category.id),
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onEdit = onEdit,
                onArchive = onArchive,
            )
        }
    }
}

@Composable
internal fun ManagementItemActions(
    itemName: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    moveUpTag: String,
    moveDownTag: String,
    editTag: String,
    archiveTag: String,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onMoveUp,
            enabled = canMoveUp,
            modifier = Modifier
                .size(36.dp)
                .testTag(moveUpTag),
        ) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowUp,
                contentDescription = "上移 $itemName",
            )
        }
        IconButton(
            onClick = onMoveDown,
            enabled = canMoveDown,
            modifier = Modifier
                .size(36.dp)
                .testTag(moveDownTag),
        ) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = "下移 $itemName",
            )
        }
        IconButton(
            onClick = onEdit,
            modifier = Modifier
                .size(36.dp)
                .testTag(editTag),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "编辑 $itemName",
            )
        }
        IconButton(
            onClick = onArchive,
            modifier = Modifier
                .size(36.dp)
                .testTag(archiveTag),
        ) {
            Icon(
                imageVector = Icons.Outlined.Archive,
                contentDescription = "停用 $itemName",
            )
        }
    }
}

@Composable
private fun ArchivedCategoryRow(
    category: Category,
    onRestore: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(categoryArchivedItemTag(category.id)),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            CategoryIconBadge(category = category, size = 36.dp, iconSize = 18.dp)
            Text(
                text = category.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(
                onClick = onRestore,
                modifier = Modifier.testTag(categoryRestoreTag(category.id)),
            ) {
                Text(text = "恢复启用")
            }
        }
    }
}

@Composable
internal fun ArchivedSectionHeader(
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    toggleTag: String,
) {
    val spacing = NullCostTheme.spacing
    Column(modifier = Modifier.padding(top = spacing.md)) {
        HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(vertical = spacing.sm)
                .testTag(toggleTag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.size(spacing.sm))
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "收起已停用列表" else "展开已停用列表",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
