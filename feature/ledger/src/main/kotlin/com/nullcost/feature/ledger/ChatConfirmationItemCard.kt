package com.nullcost.feature.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.components.CategoryIconBadge

fun chatConfirmCardTag(draftId: Long): String = "chat_confirm_card_$draftId"

fun chatConfirmCheckboxTag(draftId: Long): String = "chat_confirm_checkbox_$draftId"

fun chatConfirmRemoveTag(draftId: Long): String = "chat_confirm_remove_$draftId"

fun chatConfirmTypeTag(draftId: Long, type: QuickEntryType): String = "chat_confirm_type_${draftId}_${type.name}"

fun chatConfirmAmountTag(draftId: Long): String = "chat_confirm_amount_$draftId"

fun chatConfirmCategoryChipTag(draftId: Long, categoryId: Long): String = "chat_confirm_cat_${draftId}_$categoryId"

fun chatConfirmDateChipTag(draftId: Long): String = "chat_confirm_date_$draftId"

fun chatConfirmAccountChipTag(draftId: Long): String = "chat_confirm_account_$draftId"

fun chatConfirmExcludeChipTag(draftId: Long): String = "chat_confirm_exclude_$draftId"

fun chatConfirmNoteTag(draftId: Long): String = "chat_confirm_note_$draftId"

fun chatConfirmLearnedBadgeTag(draftId: Long): String = "chat_confirm_learned_$draftId"

fun chatConfirmOcrBadgeTag(draftId: Long): String = "chat_confirm_ocr_badge_$draftId"

@Composable
internal fun ChatConfirmationItemCard(
    item: ChatConfirmationDraftItem,
    categories: List<Category>,
    account: Account?,
    todayEpochDay: Long,
    callbacks: ChatQuickEntryCallbacks,
    onPickDate: () -> Unit,
    onPickAccount: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val borderColor = if (item.isSelected) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(chatConfirmCardTag(item.draftId)),
        shape = MaterialTheme.shapes.large,
        color = if (item.isSelected) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            ChatCardTopControlsRow(
                item = item,
                onSelectedToggle = { callbacks.onItemSelectedToggle(item.draftId, it) },
                onTypeChange = { callbacks.onItemTypeChange(item.draftId, it) },
                onRemove = { callbacks.onItemRemove(item.draftId) },
            )

            if (item.ocrSourceBadge != null) {
                ChatCardOcrSourceBadge(
                    draftId = item.draftId,
                    badge = item.ocrSourceBadge,
                    detail = item.ocrSourceDetail,
                )
            }

            ChatCardAmountField(
                item = item,
                onAmountChange = { callbacks.onItemAmountChange(item.draftId, it) },
            )

            ChatCardCategorySelector(
                draftId = item.draftId,
                selectedCategoryId = item.categoryId,
                categories = categories,
                onSelectCategory = { callbacks.onItemCategoryChange(item.draftId, it) },
            )

            ChatCardHintsSection(item = item)

            ChatCardMetadataRow(
                item = item,
                accountName = account?.name,
                todayEpochDay = todayEpochDay,
                onPickDate = onPickDate,
                onPickAccount = onPickAccount,
                onToggleExclude = { callbacks.onItemExcludeFromStatsChange(item.draftId, !item.excludeFromStats) },
            )

            OutlinedTextField(
                value = item.note,
                onValueChange = { callbacks.onItemNoteChange(item.draftId, it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(chatConfirmNoteTag(item.draftId)),
                singleLine = true,
                label = { Text(text = "备注") },
                placeholder = { Text(text = item.sourceCandidate.rawSegment) },
            )
        }
    }
}

@Composable
private fun ChatCardTopControlsRow(
    item: ChatConfirmationDraftItem,
    onSelectedToggle: (Boolean) -> Unit,
    onTypeChange: (QuickEntryType) -> Unit,
    onRemove: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Checkbox(
            checked = item.isSelected,
            onCheckedChange = onSelectedToggle,
            modifier = Modifier.testTag(chatConfirmCheckboxTag(item.draftId)),
        )
        FilterChip(
            selected = item.entryType == QuickEntryType.EXPENSE,
            onClick = { onTypeChange(QuickEntryType.EXPENSE) },
            label = { Text(text = "支出") },
            modifier = Modifier.testTag(chatConfirmTypeTag(item.draftId, QuickEntryType.EXPENSE)),
        )
        FilterChip(
            selected = item.entryType == QuickEntryType.INCOME,
            onClick = { onTypeChange(QuickEntryType.INCOME) },
            label = { Text(text = "收入") },
            modifier = Modifier.testTag(chatConfirmTypeTag(item.draftId, QuickEntryType.INCOME)),
        )
        Spacer(modifier = Modifier.weight(1f))
        IconButton(
            onClick = onRemove,
            modifier = Modifier.testTag(chatConfirmRemoveTag(item.draftId)),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "移除此条",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ChatCardAmountField(
    item: ChatConfirmationDraftItem,
    onAmountChange: (String) -> Unit,
) {
    val accentColor = if (item.entryType == QuickEntryType.INCOME) {
        NullCostTheme.colors.income
    } else {
        NullCostTheme.colors.expense
    }
    OutlinedTextField(
        value = item.amountInput,
        onValueChange = onAmountChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(chatConfirmAmountTag(item.draftId)),
        singleLine = true,
        label = { Text(text = "${item.entryType.shortLabel}金额") },
        prefix = {
            Text(
                text = "¥ ",
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
            )
        },
        textStyle = MaterialTheme.typography.titleMedium.copy(color = accentColor),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = item.isSelected && item.parsedAmount == null,
    )
}

@Composable
private fun ChatCardCategorySelector(
    draftId: Long,
    selectedCategoryId: Long?,
    categories: List<Category>,
    onSelectCategory: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = "分类",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (selectedCategoryId == null) {
                Text(
                    text = "请选择分类",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            categories.forEach { category ->
                val isSelected = category.id == selectedCategoryId
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectCategory(category.id) },
                    leadingIcon = {
                        CategoryIconBadge(
                            category = category,
                            size = 20.dp,
                            iconSize = 12.dp,
                            selected = isSelected,
                        )
                    },
                    label = {
                        Text(
                            text = category.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.testTag(chatConfirmCategoryChipTag(draftId, category.id)),
                )
            }
        }
    }
}

@Composable
private fun ChatCardHintsSection(item: ChatConfirmationDraftItem) {
    val spacing = NullCostTheme.spacing
    if (item.learnedFeedback != null) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(chatConfirmLearnedBadgeTag(item.draftId)),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = spacing.sm, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = item.learnedFeedback,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    } else if (item.matchReason != null) {
        Text(
            text = item.matchReason,
            style = MaterialTheme.typography.labelSmall,
            color = if (item.isUserCorrectedMatch) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }

    if (item.wasDetectedAsRefund) {
        Text(
            text = "识别为退款，默认按收入入账（如需冲抵原支出可在账单详情登记退款）",
            style = MaterialTheme.typography.labelSmall,
            color = NullCostTheme.colors.warning,
        )
    }

    if (item.excludeFromStatsReason != null) {
        Text(
            text = item.excludeFromStatsReason,
            style = MaterialTheme.typography.labelSmall,
            color = NullCostTheme.colors.warning,
        )
    }
}

@Composable
private fun ChatCardOcrSourceBadge(
    draftId: Long,
    badge: String,
    detail: String?,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(chatConfirmOcrBadgeTag(draftId)),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = spacing.sm, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Icon(
                imageVector = Icons.Outlined.DocumentScanner,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(16.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (detail != null) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatCardMetadataRow(
    item: ChatConfirmationDraftItem,
    accountName: String?,
    todayEpochDay: Long,
    onPickDate: () -> Unit,
    onPickAccount: () -> Unit,
    onToggleExclude: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AssistChip(
            onClick = onPickDate,
            label = { Text(text = item.dateDisplayLabel(todayEpochDay)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(chatConfirmDateChipTag(item.draftId)),
        )

        FilterChip(
            selected = accountName != null,
            onClick = onPickAccount,
            label = { Text(text = accountName ?: "不关联账户") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.AccountBalanceWallet,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(chatConfirmAccountChipTag(item.draftId)),
        )

        FilterChip(
            selected = item.excludeFromStats,
            onClick = onToggleExclude,
            label = { Text(text = "不计入收支") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(chatConfirmExcludeChipTag(item.draftId)),
        )
    }
}
