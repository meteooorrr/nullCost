package com.nullcost.feature.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.ui.NullCostTheme

const val CHAT_ENTRY_CARD_TAG: String = "chat_entry_card"
const val CHAT_ENTRY_INPUT_TAG: String = "chat_entry_input"
const val CHAT_ENTRY_CLEAR_BUTTON_TAG: String = "chat_entry_clear_button"
const val CHAT_ENTRY_PARSE_BUTTON_TAG: String = "chat_entry_parse_button"
const val CHAT_ENTRY_ERROR_TEXT_TAG: String = "chat_entry_error_text"
const val OCR_ENTRY_BUTTON_TAG: String = "ocr_entry_button"
const val OCR_ENTRY_LOADING_TAG: String = "ocr_entry_loading"
const val OCR_ENTRY_ERROR_TEXT_TAG: String = "ocr_entry_error_text"

/**
 * Grouped callbacks for the conversational quick-entry bar, offline OCR entry, and confirmation dialog.
 */
data class ChatQuickEntryCallbacks(
    val onInputChange: (String) -> Unit = {},
    val onClearInput: () -> Unit = {},
    val onParseClick: () -> Unit = {},
    val onOcrPickClick: () -> Unit = {},
    val onToggleArchiveReceipt: (Boolean) -> Unit = {},
    val onDismissConfirmation: () -> Unit = {},
    val onItemSelectedToggle: (Long, Boolean) -> Unit = { _, _ -> },
    val onItemRemove: (Long) -> Unit = {},
    val onItemTypeChange: (Long, QuickEntryType) -> Unit = { _, _ -> },
    val onItemAmountChange: (Long, String) -> Unit = { _, _ -> },
    val onItemCategoryChange: (Long, Long) -> Unit = { _, _ -> },
    val onItemAccountChange: (Long, Long?) -> Unit = { _, _ -> },
    val onItemDateChange: (Long, Long) -> Unit = { _, _ -> },
    val onItemNoteChange: (Long, String) -> Unit = { _, _ -> },
    val onItemExcludeFromStatsChange: (Long, Boolean) -> Unit = { _, _ -> },
    val onConfirmAll: () -> Unit = {},
)

@Composable
internal fun ChatQuickEntryCard(
    state: ChatQuickEntryState,
    onInputChange: (String) -> Unit,
    onClearInput: () -> Unit,
    onParseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(CHAT_ENTRY_CARD_TAG),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.md, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                ChatQuickEntryInputField(
                    value = state.input,
                    isError = state.inputError != null,
                    onValueChange = onInputChange,
                    onClearInput = onClearInput,
                    onParseClick = onParseClick,
                    modifier = Modifier.weight(1f),
                )

                FilledTonalButton(
                    onClick = onParseClick,
                    enabled = !state.isParsing && !state.isOcrRecognizing,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier.testTag(CHAT_ENTRY_PARSE_BUTTON_TAG),
                ) {
                    Text(
                        text = if (state.isParsing) "解析中" else "智能解析",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }

            if (state.inputError != null) {
                Text(
                    text = state.inputError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(CHAT_ENTRY_ERROR_TEXT_TAG),
                )
            }

            if (state.ocrError != null) {
                Text(
                    text = state.ocrError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(OCR_ENTRY_ERROR_TEXT_TAG),
                )
            }
        }
    }
}

@Composable
private fun ChatQuickEntryInputField(
    value: String,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    onClearInput: () -> Unit,
    onParseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.testTag(CHAT_ENTRY_INPUT_TAG),
        singleLine = true,
        placeholder = {
            Text(
                text = "一句话记账：如 午饭28 奶茶15 微信",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = onClearInput,
                    modifier = Modifier.testTag(CHAT_ENTRY_CLEAR_BUTTON_TAG),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "清空对话输入",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        isError = isError,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onParseClick() }),
    )
}
