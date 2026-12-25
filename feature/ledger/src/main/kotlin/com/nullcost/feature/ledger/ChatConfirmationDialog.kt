package com.nullcost.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nullcost.core.model.Account
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyText
import com.nullcost.core.ui.MoneyTone
import com.nullcost.core.ui.NullCostTheme

const val CHAT_CONFIRM_DIALOG_TAG: String = "chat_confirm_dialog"
const val CHAT_CONFIRM_LIST_TAG: String = "chat_confirm_list"
const val CHAT_CONFIRM_SUMMARY_TAG: String = "chat_confirm_summary"
const val CHAT_CONFIRM_LEARNING_BANNER_TAG: String = "chat_confirm_learning_banner"
const val CHAT_CONFIRM_UNRECOGNIZED_BANNER_TAG: String = "chat_confirm_unrecognized_banner"
const val CHAT_CONFIRM_ERROR_TEXT_TAG: String = "chat_confirm_error_text"
const val CHAT_CONFIRM_CANCEL_BUTTON_TAG: String = "chat_confirm_cancel_button"
const val CHAT_CONFIRM_SUBMIT_BUTTON_TAG: String = "chat_confirm_submit_button"
const val CHAT_CONFIRM_ARCHIVE_RECEIPT_TOGGLE_TAG: String = "chat_confirm_archive_receipt_toggle"

@Composable
internal fun ChatConfirmationDialog(
    uiState: QuickEntryUiState,
    callbacks: ChatQuickEntryCallbacks,
) {
    val chat = uiState.chat
    var editingDateDraftId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingAccountDraftId by rememberSaveable { mutableStateOf<Long?>(null) }
    val accountsById = uiState.activeAccounts.associateBy { it.id }

    Dialog(
        onDismissRequest = callbacks.onDismissConfirmation,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 20.dp)
                .heightIn(max = 680.dp)
                .testTag(CHAT_CONFIRM_DIALOG_TAG),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                ChatConfirmationHeader(
                    chat = chat,
                    onClose = callbacks.onDismissConfirmation,
                )
                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                ChatConfirmationItemsList(
                    uiState = uiState,
                    accountsById = accountsById,
                    callbacks = callbacks,
                    onPickDate = { editingDateDraftId = it },
                    onPickAccount = { editingAccountDraftId = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
                HorizontalDivider(color = NullCostTheme.colors.subtleDivider)
                ChatConfirmationFooter(
                    chat = chat,
                    onCancel = callbacks.onDismissConfirmation,
                    onConfirmAll = callbacks.onConfirmAll,
                )
            }
        }
    }

    ChatConfirmationSubDialogs(
        chat = chat,
        activeAccounts = uiState.activeAccounts,
        editingDateDraftId = editingDateDraftId,
        editingAccountDraftId = editingAccountDraftId,
        onDateSelected = { draftId, epochDay ->
            callbacks.onItemDateChange(draftId, epochDay)
            editingDateDraftId = null
        },
        onDismissDate = { editingDateDraftId = null },
        onAccountSelected = { draftId, accountId ->
            callbacks.onItemAccountChange(draftId, accountId)
            editingAccountDraftId = null
        },
        onDismissAccount = { editingAccountDraftId = null },
    )
}

@Composable
private fun ChatConfirmationItemsList(
    uiState: QuickEntryUiState,
    accountsById: Map<Long, Account>,
    callbacks: ChatQuickEntryCallbacks,
    onPickDate: (Long) -> Unit,
    onPickAccount: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chat = uiState.chat
    LazyColumn(
        modifier = modifier.testTag(CHAT_CONFIRM_LIST_TAG),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (chat.learningBannerMessage != null) {
            item(key = "learning_banner") {
                ChatLearningBanner(message = chat.learningBannerMessage)
            }
        }
        if (chat.unrecognizedSegments.isNotEmpty()) {
            item(key = "unrecognized_banner") {
                ChatUnrecognizedBanner(segments = chat.unrecognizedSegments)
            }
        }
        if (chat.pendingReceiptUri != null && chat.canArchiveReceipt) {
            item(key = "archive_receipt_toggle") {
                OcrArchiveReceiptToggleRow(
                    checked = chat.archiveReceiptOnConfirm,
                    enabled = !chat.isConfirming,
                    onCheckedChange = callbacks.onToggleArchiveReceipt,
                )
            }
        }
        items(chat.draftItems, key = { it.draftId }) { item ->
            val categories = if (item.entryType == QuickEntryType.INCOME) {
                uiState.incomeCategories
            } else {
                uiState.expenseCategories
            }
            ChatConfirmationItemCard(
                item = item,
                categories = categories,
                account = item.accountId?.let(accountsById::get),
                todayEpochDay = uiState.todayEpochDay,
                callbacks = callbacks,
                onPickDate = { onPickDate(item.draftId) },
                onPickAccount = { onPickAccount(item.draftId) },
            )
        }
    }
}

@Composable
private fun ChatConfirmationHeader(
    chat: ChatQuickEntryState,
    onClose: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = spacing.lg, top = spacing.md, end = spacing.sm, bottom = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "确认入账（已选 ${chat.selectedCount}/${chat.draftItems.size} 笔）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "核对或修改分类后将自动记住偏好，全程纯离线",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = onClose,
                enabled = !chat.isConfirming,
            ) {
                Icon(imageVector = Icons.Outlined.Close, contentDescription = "关闭确认卡片")
            }
        }

        ChatSelectedSummaryRow(chat = chat)
    }
}

@Composable
private fun ChatSelectedSummaryRow(chat: ChatQuickEntryState) {
    val spacing = NullCostTheme.spacing
    val hasExpense = chat.selectedExpenseTotal.isPositive
    val hasIncome = chat.selectedIncomeTotal.isPositive
    if (!hasExpense && !hasIncome) return
    val maskedNeutralColor = if (LocalHideAmounts.current) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color.Unspecified
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(CHAT_CONFIRM_SUMMARY_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        if (hasExpense) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "合计支出 ",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = chat.selectedExpenseTotal,
                    tone = MoneyTone.EXPENSE,
                    color = maskedNeutralColor,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        if (hasIncome) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "合计收入 ",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MoneyText(
                    money = chat.selectedIncomeTotal,
                    tone = MoneyTone.INCOME,
                    color = maskedNeutralColor,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun ChatLearningBanner(message: String) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(CHAT_CONFIRM_LEARNING_BANNER_TAG),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
    ) {
        Row(
            modifier = Modifier.padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun ChatUnrecognizedBanner(segments: List<String>) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(CHAT_CONFIRM_UNRECOGNIZED_BANNER_TAG),
        shape = MaterialTheme.shapes.medium,
        color = NullCostTheme.colors.warningContainer,
    ) {
        Row(
            modifier = Modifier.padding(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = NullCostTheme.colors.warning,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "以下片段未识别到有效金额：${segments.joinToString("、")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun OcrArchiveReceiptToggleRow(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.sm, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = Modifier.testTag(CHAT_CONFIRM_ARCHIVE_RECEIPT_TOGGLE_TAG),
            )
            Icon(
                imageVector = Icons.Outlined.FolderCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "同时归档原截图到公共目录 receipts/YYYY/MM/",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ChatConfirmationFooter(
    chat: ChatQuickEntryState,
    onCancel: () -> Unit,
    onConfirmAll: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        if (chat.confirmationError != null) {
            Text(
                text = chat.confirmationError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(CHAT_CONFIRM_ERROR_TEXT_TAG),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onCancel,
                enabled = !chat.isConfirming,
                modifier = Modifier.testTag(CHAT_CONFIRM_CANCEL_BUTTON_TAG),
            ) {
                Text(text = "取消")
            }
            Spacer(modifier = Modifier.width(spacing.sm))
            Button(
                onClick = onConfirmAll,
                enabled = !chat.isConfirming && chat.selectedCount > 0,
                modifier = Modifier.testTag(CHAT_CONFIRM_SUBMIT_BUTTON_TAG),
            ) {
                Text(
                    text = if (chat.isConfirming) {
                        "入账中…"
                    } else {
                        "确认入账 (${chat.selectedCount} 笔)"
                    },
                )
            }
        }
    }
}

@Composable
private fun ChatConfirmationSubDialogs(
    chat: ChatQuickEntryState,
    activeAccounts: List<Account>,
    editingDateDraftId: Long?,
    editingAccountDraftId: Long?,
    onDateSelected: (Long, Long) -> Unit,
    onDismissDate: () -> Unit,
    onAccountSelected: (Long, Long?) -> Unit,
    onDismissAccount: () -> Unit,
) {
    val dateItem = editingDateDraftId?.let { id -> chat.draftItems.firstOrNull { it.draftId == id } }
    if (dateItem != null) {
        QuickEntryDatePickerDialog(
            initialEpochDay = dateItem.localDateEpochDay,
            onDateSelected = { pickedEpochDay -> onDateSelected(dateItem.draftId, pickedEpochDay) },
            onDismiss = onDismissDate,
        )
    }

    val accountItem = editingAccountDraftId?.let { id -> chat.draftItems.firstOrNull { it.draftId == id } }
    if (accountItem != null) {
        QuickEntryAccountPickerDialog(
            title = "选择关联账户（可选）",
            accounts = activeAccounts,
            selectedAccountId = accountItem.accountId,
            allowUnlinked = true,
            prioritizeLiabilities = false,
            onSelectAccount = { pickedId -> onAccountSelected(accountItem.draftId, pickedId) },
            onDismiss = onDismissAccount,
        )
    }
}
