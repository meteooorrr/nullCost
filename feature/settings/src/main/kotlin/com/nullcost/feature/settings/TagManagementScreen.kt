package com.nullcost.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Tag
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.EmptyStateView

const val TAG_SCREEN_TAG: String = "tag_management_screen"
const val TAG_ADD_FAB_TAG: String = "tag_add_fab"
const val TAG_ARCHIVED_TOGGLE_TAG: String = "tag_archived_toggle"

fun tagItemTag(id: Long): String = "tag_item_$id"

fun tagMoveUpTag(id: Long): String = "tag_move_up_$id"

fun tagMoveDownTag(id: Long): String = "tag_move_down_$id"

fun tagEditTag(id: Long): String = "tag_edit_$id"

fun tagArchiveTag(id: Long): String = "tag_archive_$id"

fun tagArchivedItemTag(id: Long): String = "tag_archived_item_$id"

fun tagRestoreTag(id: Long): String = "tag_restore_$id"

fun tagDeleteTag(id: Long): String = "tag_delete_$id"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagManagementScreen(
    uiState: CategoryTagUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onAddTag: () -> Unit,
    onEditTag: (Tag) -> Unit,
    onMoveTag: (Long, MoveDirection) -> Unit,
    onArchiveTag: (Tag) -> Unit,
    onRestoreTag: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onDeleteTag: (Tag) -> Unit = {},
) {
    var showArchived by rememberSaveable { mutableStateOf(true) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TAG_SCREEN_TAG),
        topBar = {
            TopAppBar(
                title = { Text(text = "可选标签管理") },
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
                onClick = onAddTag,
                modifier = Modifier.testTag(TAG_ADD_FAB_TAG),
            ) {
                Icon(imageVector = Icons.Outlined.Add, contentDescription = "新增标签")
            }
        },
    ) { innerPadding ->
        if (uiState.activeTags.isEmpty() && uiState.archivedTags.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                EmptyStateView(
                    title = "暂无可选标签",
                    description = "为账单附加跨分类标签，如「出差报销」「旅行」「聚餐」",
                    icon = Icons.AutoMirrored.Outlined.Label,
                    actionLabel = "新增标签",
                    onActionClick = onAddTag,
                )
            }
        } else {
            TagListBody(
                activeTags = uiState.activeTags,
                archivedTags = uiState.archivedTags,
                showArchived = showArchived,
                onToggleArchived = { showArchived = !showArchived },
                onAddTag = onAddTag,
                onEditTag = onEditTag,
                onMoveTag = onMoveTag,
                onArchiveTag = onArchiveTag,
                onRestoreTag = onRestoreTag,
                onDeleteTag = onDeleteTag,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}

@Composable
private fun TagListBody(
    activeTags: List<Tag>,
    archivedTags: List<Tag>,
    showArchived: Boolean,
    onToggleArchived: () -> Unit,
    onAddTag: () -> Unit,
    onEditTag: (Tag) -> Unit,
    onMoveTag: (Long, MoveDirection) -> Unit,
    onArchiveTag: (Tag) -> Unit,
    onRestoreTag: (Long) -> Unit,
    onDeleteTag: (Tag) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = spacing.lg,
            end = spacing.lg,
            top = spacing.sm,
            bottom = 120.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        item(key = "active_tag_header") {
            Text(
                text = "已启用标签（${activeTags.size}）",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = spacing.xs),
            )
        }

        if (activeTags.isEmpty()) {
            item(key = "empty_active_tags") {
                EmptyActiveTagsHint(onAddTag = onAddTag)
            }
        } else {
            itemsIndexed(
                items = activeTags,
                key = { _, item -> "active_tag_${item.id}" },
            ) { index, tag ->
                ActiveTagRow(
                    tag = tag,
                    canMoveUp = index > 0,
                    canMoveDown = index < activeTags.lastIndex,
                    onMoveUp = { onMoveTag(tag.id, MoveDirection.UP) },
                    onMoveDown = { onMoveTag(tag.id, MoveDirection.DOWN) },
                    onEdit = { onEditTag(tag) },
                    onArchive = { onArchiveTag(tag) },
                )
            }
        }

        if (archivedTags.isNotEmpty()) {
            item(key = "archived_tag_header") {
                ArchivedSectionHeader(
                    title = "已停用标签（${archivedTags.size}）",
                    subtitle = "停用后不影响历史关联账单",
                    expanded = showArchived,
                    onToggle = onToggleArchived,
                    toggleTag = TAG_ARCHIVED_TOGGLE_TAG,
                )
            }

            if (showArchived) {
                itemsIndexed(
                    items = archivedTags,
                    key = { _, item -> "archived_tag_${item.id}" },
                ) { _, tag ->
                    ArchivedTagRow(
                        tag = tag,
                        onRestore = { onRestoreTag(tag.id) },
                        onDelete = { onDeleteTag(tag) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveTagRow(
    tag: Tag,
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
            .testTag(tagItemTag(tag.id)),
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
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color(tag.colorArgb)),
            )
            Text(
                text = tag.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            ManagementItemActions(
                itemName = tag.name,
                canMoveUp = canMoveUp,
                canMoveDown = canMoveDown,
                moveUpTag = tagMoveUpTag(tag.id),
                moveDownTag = tagMoveDownTag(tag.id),
                editTag = tagEditTag(tag.id),
                archiveTag = tagArchiveTag(tag.id),
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onEdit = onEdit,
                onArchive = onArchive,
            )
        }
    }
}

@Composable
private fun ArchivedTagRow(
    tag: Tag,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tagArchivedItemTag(tag.id)),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .alpha(0.45f)
                    .clip(CircleShape)
                    .background(Color(tag.colorArgb)),
            )
            Text(
                text = tag.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(
                onClick = onRestore,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag(tagRestoreTag(tag.id)),
            ) {
                Text(text = "恢复启用", maxLines = 1, softWrap = false)
            }
            TextButton(
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag(tagDeleteTag(tag.id)),
            ) {
                Text(text = "删除", maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun EmptyActiveTagsHint(
    onAddTag: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "当前没有启用中的标签",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onAddTag) {
                Text(text = "新增标签")
            }
        }
    }
}
