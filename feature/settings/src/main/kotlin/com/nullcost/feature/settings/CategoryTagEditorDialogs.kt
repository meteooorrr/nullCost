package com.nullcost.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.CategoryType
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.CategoryIconBadge
import com.nullcost.core.ui.components.CategoryIconCatalog

const val CATEGORY_EDITOR_DIALOG_TAG: String = "category_editor_dialog"
const val CATEGORY_NAME_INPUT_TAG: String = "category_name_input"
const val CATEGORY_SAVE_BUTTON_TAG: String = "category_save_button"
const val CATEGORY_CANCEL_BUTTON_TAG: String = "category_cancel_button"

const val TAG_EDITOR_DIALOG_TAG: String = "tag_editor_dialog"
const val TAG_NAME_INPUT_TAG: String = "tag_name_input"
const val TAG_SAVE_BUTTON_TAG: String = "tag_save_button"
const val TAG_CANCEL_BUTTON_TAG: String = "tag_cancel_button"

fun categoryIconOptionTag(iconKey: String): String = "icon_option_$iconKey"

fun colorSwatchTag(index: Int): String = "color_swatch_$index"

@Composable
fun CategoryEditorDialog(
    editor: CategoryEditorState,
    onNameChange: (String) -> Unit,
    onIconSelect: (String) -> Unit,
    onColorSelect: (Long) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val typeLabel = if (editor.type == CategoryType.EXPENSE) "支出" else "收入"
    val title = if (editor.isEditing) "编辑${typeLabel}分类" else "新增${typeLabel}分类"

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(CATEGORY_EDITOR_DIALOG_TAG),
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                CategoryPreviewHeader(
                    name = editor.name,
                    iconKey = editor.iconKey,
                    colorArgb = editor.colorArgb,
                )

                OutlinedTextField(
                    value = editor.name,
                    onValueChange = onNameChange,
                    label = { Text(text = "分类名称") },
                    placeholder = { Text(text = "例如：早餐、宠物、兼职") },
                    singleLine = true,
                    isError = editor.errorMessage != null,
                    supportingText = editor.errorMessage?.let { error ->
                        { Text(text = error) }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(CATEGORY_NAME_INPUT_TAG),
                )

                ColorSwatchPicker(
                    selectedColorArgb = editor.colorArgb,
                    onColorSelect = onColorSelect,
                )

                CategoryIconPicker(
                    selectedIconKey = editor.iconKey,
                    selectedColorArgb = editor.colorArgb,
                    onIconSelect = onIconSelect,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                modifier = Modifier.testTag(CATEGORY_SAVE_BUTTON_TAG),
            ) {
                Text(text = "保存")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(CATEGORY_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )
}

@Composable
fun TagEditorDialog(
    editor: TagEditorState,
    onNameChange: (String) -> Unit,
    onColorSelect: (Long) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val title = if (editor.isEditing) "编辑标签" else "新增标签"

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(TAG_EDITOR_DIALOG_TAG),
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                TagPreviewChip(name = editor.name, colorArgb = editor.colorArgb)

                OutlinedTextField(
                    value = editor.name,
                    onValueChange = onNameChange,
                    label = { Text(text = "标签名称") },
                    placeholder = { Text(text = "例如：出差报销、旅行、聚餐") },
                    singleLine = true,
                    isError = editor.errorMessage != null,
                    supportingText = editor.errorMessage?.let { error ->
                        { Text(text = error) }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TAG_NAME_INPUT_TAG),
                )

                ColorSwatchPicker(
                    selectedColorArgb = editor.colorArgb,
                    onColorSelect = onColorSelect,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                modifier = Modifier.testTag(TAG_SAVE_BUTTON_TAG),
            ) {
                Text(text = "保存")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(TAG_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
        },
    )
}

@Composable
private fun CategoryPreviewHeader(
    name: String,
    iconKey: String,
    colorArgb: Long,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            CategoryIconBadge(
                iconKey = iconKey,
                colorArgb = colorArgb,
                selected = true,
                size = 42.dp,
                iconSize = 22.dp,
            )
            Text(
                text = name.trim().ifBlank { "分类预览" },
                style = MaterialTheme.typography.titleMedium,
                color = if (name.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun TagPreviewChip(
    name: String,
    colorArgb: Long,
) {
    val accent = Color(colorArgb)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Text(
                text = name.trim().ifBlank { "标签预览" },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ColorSwatchPicker(
    selectedColorArgb: Long,
    onColorSelect: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(
            text = "选择颜色",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CategoryColorPalette.colors.withIndex().chunked(8).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                rowItems.forEach { indexedColor ->
                    val swatchColor = Color(indexedColor.value)
                    val isSelected = indexedColor.value == selectedColorArgb
                    Surface(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { onColorSelect(indexedColor.value) }
                            .testTag(colorSwatchTag(indexedColor.index))
                            .semantics {
                                contentDescription = "颜色选项 ${indexedColor.index + 1}"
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

@Composable
private fun CategoryIconPicker(
    selectedIconKey: String,
    selectedColorArgb: Long,
    onIconSelect: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(
            text = "选择图标",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CategoryIconCatalog.allOptions.chunked(5).forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                rowOptions.forEach { option ->
                    val isSelected = option.key == selectedIconKey
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onIconSelect(option.key) }
                            .testTag(categoryIconOptionTag(option.key)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CategoryIconBadge(
                            iconKey = option.key,
                            colorArgb = selectedColorArgb,
                            contentDescription = "图标 ${option.label}",
                            size = 42.dp,
                            iconSize = 20.dp,
                            selected = isSelected,
                        )
                    }
                }
                repeat(5 - rowOptions.size) {
                    Spacer(modifier = Modifier.size(42.dp))
                }
            }
        }
        Spacer(modifier = Modifier.height(spacing.xs))
    }
}
