package com.nullcost.feature.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Category
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PrivacyEyeToggleButton
import com.nullcost.core.ui.TransactionAmountText
import com.nullcost.core.ui.components.CategoryIconBadge

const val QUICK_ENTRY_SCREEN_TAG: String = "quick_entry_screen"
const val QUICK_ENTRY_BACK_BUTTON_TAG: String = "quick_entry_back_button"
const val QUICK_ENTRY_LIST_TAG: String = "quick_entry_list"
const val QUICK_ENTRY_AMOUNT_INPUT_TAG: String = "quick_entry_amount_input"
const val QUICK_ENTRY_AMOUNT_BACKSPACE_TAG: String = "quick_entry_amount_backspace"
const val QUICK_ENTRY_AMOUNT_CLEAR_TAG: String = "quick_entry_amount_clear"
const val QUICK_ENTRY_KEYPAD_TOGGLE_TAG: String = "quick_entry_keypad_toggle"
const val QUICK_ENTRY_KEYPAD_TAG: String = "quick_entry_keypad"
const val QUICK_ENTRY_TAP_TO_SAVE_CHIP_TAG: String = "quick_entry_tap_to_save_chip"
const val QUICK_ENTRY_DATE_CHIP_TAG: String = "quick_entry_date_chip"
const val QUICK_ENTRY_TIME_CHIP_TAG: String = "quick_entry_time_chip"
const val QUICK_ENTRY_ACCOUNT_CHIP_TAG: String = "quick_entry_account_chip"
const val QUICK_ENTRY_EXCLUDE_STATS_CHIP_TAG: String = "quick_entry_exclude_stats_chip"
const val QUICK_ENTRY_NOTE_INPUT_TAG: String = "quick_entry_note_input"
const val QUICK_ENTRY_SUBMIT_BUTTON_TAG: String = "quick_entry_submit_button"
const val QUICK_ENTRY_ERROR_TEXT_TAG: String = "quick_entry_error_text"
const val QUICK_ENTRY_RECENT_SECTION_TAG: String = "quick_entry_recent_section"

fun quickEntryTypeTabTag(type: QuickEntryType): String = "quick_entry_type_${type.name}"

fun quickEntryCategoryTag(categoryId: Long): String = "quick_entry_category_$categoryId"

fun quickEntryTagChipTag(tagId: Long): String = "quick_entry_tag_$tagId"

fun quickEntryRecentItemTag(transactionId: Long): String = "quick_entry_recent_$transactionId"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickEntryScreen(
    uiState: QuickEntryUiState,
    snackbarHostState: SnackbarHostState,
    onSelectType: (QuickEntryType) -> Unit,
    onAmountInputChange: (String) -> Unit,
    onAmountDigit: (Char) -> Unit,
    onAmountDecimalPoint: () -> Unit,
    onAmountBackspace: () -> Unit,
    onAmountClear: () -> Unit,
    onCategoryTapped: (Long) -> Unit,
    onToggleTapCategoryToSave: (Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
    onToggleTag: (Long) -> Unit,
    onSelectAccount: (Long?) -> Unit,
    onSelectSourceAccount: (Long) -> Unit,
    onSelectTargetAccount: (Long) -> Unit,
    onSwapTransferAccounts: () -> Unit,
    onDateSelected: (Long) -> Unit,
    onTimeSelected: (Int, Int) -> Unit,
    onToggleExcludeFromStats: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    chatCallbacks: ChatQuickEntryCallbacks = ChatQuickEntryCallbacks(),
    onNavigateBack: (() -> Unit)? = null,
) {
    var showKeypad by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }
    var accountPickerMode by rememberSaveable { mutableStateOf<AccountPickerMode?>(null) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(QUICK_ENTRY_SCREEN_TAG),
        topBar = {
            QuickEntryTopBar(
                isOcrRecognizing = uiState.chat.isOcrRecognizing,
                isOcrBusy = uiState.chat.isOcrRecognizing || uiState.chat.isParsing,
                onOcrPickClick = chatCallbacks.onOcrPickClick,
                onNavigateBack = onNavigateBack,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        QuickEntryBodyContent(
            uiState = uiState,
            showKeypad = showKeypad,
            onToggleKeypad = { showKeypad = !showKeypad },
            chatCallbacks = chatCallbacks,
            onSelectType = onSelectType,
            onAmountInputChange = onAmountInputChange,
            onAmountDigit = onAmountDigit,
            onAmountDecimalPoint = onAmountDecimalPoint,
            onAmountBackspace = onAmountBackspace,
            onAmountClear = onAmountClear,
            onCategoryTapped = onCategoryTapped,
            onToggleTapCategoryToSave = onToggleTapCategoryToSave,
            onPickTransferSource = { accountPickerMode = AccountPickerMode.TRANSFER_SOURCE },
            onPickTransferTarget = { accountPickerMode = AccountPickerMode.TRANSFER_TARGET },
            onSwapTransferAccounts = onSwapTransferAccounts,
            onDateClick = { showDatePicker = true },
            onTimeClick = { showTimePicker = true },
            onAccountClick = { accountPickerMode = AccountPickerMode.SINGLE },
            onToggleExcludeFromStats = onToggleExcludeFromStats,
            onToggleTag = onToggleTag,
            onNoteChange = onNoteChange,
            onSubmit = onSubmit,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }

    QuickEntryDialogsHost(
        uiState = uiState,
        showDatePicker = showDatePicker,
        showTimePicker = showTimePicker,
        accountPickerMode = accountPickerMode,
        onDateSelected = onDateSelected,
        onDismissDatePicker = { showDatePicker = false },
        onTimeSelected = onTimeSelected,
        onDismissTimePicker = { showTimePicker = false },
        onSelectAccount = { id ->
            onSelectAccount(id)
            accountPickerMode = null
        },
        onSelectSourceAccount = { id ->
            onSelectSourceAccount(id)
            accountPickerMode = null
        },
        onSelectTargetAccount = { id ->
            onSelectTargetAccount(id)
            accountPickerMode = null
        },
        onDismissAccountPicker = { accountPickerMode = null },
    )

    if (uiState.chat.isConfirmationOpen && uiState.chat.draftItems.isNotEmpty()) {
        ChatConfirmationDialog(
            uiState = uiState,
            callbacks = chatCallbacks,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickEntryTopBar(
    isOcrRecognizing: Boolean,
    isOcrBusy: Boolean,
    onOcrPickClick: () -> Unit,
    onNavigateBack: (() -> Unit)?,
) {
    TopAppBar(
        title = { Text(text = "记账") },
        navigationIcon = {
            if (onNavigateBack != null) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag(QUICK_ENTRY_BACK_BUTTON_TAG),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回账单",
                    )
                }
            }
        },
        actions = {
            TextButton(
                onClick = onOcrPickClick,
                enabled = !isOcrBusy,
                modifier = Modifier.testTag(OCR_ENTRY_BUTTON_TAG),
            ) {
                if (isOcrRecognizing) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier
                            .size(14.dp)
                            .testTag(OCR_ENTRY_LOADING_TAG),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "识别中", style = MaterialTheme.typography.labelLarge)
                } else {
                    Icon(
                        imageVector = Icons.Outlined.DocumentScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "截图识别", style = MaterialTheme.typography.labelLarge)
                }
            }
            PrivacyEyeToggleButton()
        },
    )
}

@Composable
private fun QuickEntryBodyContent(
    uiState: QuickEntryUiState,
    showKeypad: Boolean,
    onToggleKeypad: () -> Unit,
    chatCallbacks: ChatQuickEntryCallbacks,
    onSelectType: (QuickEntryType) -> Unit,
    onAmountInputChange: (String) -> Unit,
    onAmountDigit: (Char) -> Unit,
    onAmountDecimalPoint: () -> Unit,
    onAmountBackspace: () -> Unit,
    onAmountClear: () -> Unit,
    onCategoryTapped: (Long) -> Unit,
    onToggleTapCategoryToSave: (Boolean) -> Unit,
    onPickTransferSource: () -> Unit,
    onPickTransferTarget: () -> Unit,
    onSwapTransferAccounts: () -> Unit,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
    onAccountClick: () -> Unit,
    onToggleExcludeFromStats: (Boolean) -> Unit,
    onToggleTag: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    LazyColumn(
        modifier = modifier.testTag(QUICK_ENTRY_LIST_TAG),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        item(key = "chat_quick_entry") {
            ChatQuickEntryCard(
                state = uiState.chat,
                onInputChange = chatCallbacks.onInputChange,
                onClearInput = chatCallbacks.onClearInput,
                onParseClick = chatCallbacks.onParseClick,
            )
        }
        item(key = "type_selector") {
            QuickEntryTypeSelector(
                selectedType = uiState.selectedType,
                onSelectType = onSelectType,
            )
        }
        item(key = "amount_card") {
            AmountInputCard(
                uiState = uiState,
                showKeypad = showKeypad,
                onToggleKeypad = onToggleKeypad,
                onAmountInputChange = onAmountInputChange,
                onAmountDigit = onAmountDigit,
                onAmountDecimalPoint = onAmountDecimalPoint,
                onAmountBackspace = onAmountBackspace,
                onAmountClear = onAmountClear,
            )
        }
        item(key = "category_or_transfer") {
            if (uiState.selectedType.usesCategoryGrid) {
                CategoryGridCard(
                    categories = uiState.currentCategories,
                    selectedCategoryId = uiState.selectedCategoryId,
                    tapCategoryToSave = uiState.tapCategoryToSave,
                    hasPositiveAmount = uiState.hasPositiveAmount,
                    onCategoryTapped = onCategoryTapped,
                    onToggleTapCategoryToSave = onToggleTapCategoryToSave,
                )
            } else {
                TransferAccountSection(
                    uiState = uiState,
                    onPickSource = onPickTransferSource,
                    onPickTarget = onPickTransferTarget,
                    onSwap = onSwapTransferAccounts,
                )
            }
        }
        item(key = "metadata_and_tags") {
            MetadataAndTagsSection(
                uiState = uiState,
                onDateClick = onDateClick,
                onTimeClick = onTimeClick,
                onAccountClick = onAccountClick,
                onToggleExcludeFromStats = onToggleExcludeFromStats,
                onToggleTag = onToggleTag,
            )
        }
        item(key = "note_and_submit") {
            NoteAndSubmitSection(
                note = uiState.note,
                isSubmitting = uiState.isSubmitting,
                onNoteChange = onNoteChange,
                onSubmit = onSubmit,
            )
        }
        item(key = "recent_transactions") {
            RecentTransactionsCard(items = uiState.recentTransactions)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickEntryTypeSelector(
    selectedType: QuickEntryType,
    onSelectType: (QuickEntryType) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        QuickEntryType.entries.forEachIndexed { index, type ->
            SegmentedButton(
                selected = selectedType == type,
                onClick = { onSelectType(type) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = QuickEntryType.entries.size,
                ),
                modifier = Modifier.testTag(quickEntryTypeTabTag(type)),
            ) {
                Text(
                    text = type.shortLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AmountInputCard(
    uiState: QuickEntryUiState,
    showKeypad: Boolean,
    onToggleKeypad: () -> Unit,
    onAmountInputChange: (String) -> Unit,
    onAmountDigit: (Char) -> Unit,
    onAmountDecimalPoint: () -> Unit,
    onAmountBackspace: () -> Unit,
    onAmountClear: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val accentColor = when (uiState.selectedType) {
        QuickEntryType.EXPENSE -> NullCostTheme.colors.expense
        QuickEntryType.INCOME -> NullCostTheme.colors.income
        QuickEntryType.TRANSFER,
        QuickEntryType.DEBT_REPAYMENT,
        -> NullCostTheme.colors.transfer
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            AmountCardHeaderRow(
                label = "${uiState.selectedType.label}金额",
                accentColor = accentColor,
                showKeypad = showKeypad,
                onToggleKeypad = onToggleKeypad,
            )

            OutlinedTextField(
                value = uiState.amountInput,
                onValueChange = onAmountInputChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(QUICK_ENTRY_AMOUNT_INPUT_TAG),
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineMedium.copy(color = accentColor),
                prefix = {
                    Text(
                        text = "¥ ",
                        style = MaterialTheme.typography.headlineMedium,
                        color = accentColor,
                    )
                },
                placeholder = {
                    Text(
                        text = "0.00",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    )
                },
                trailingIcon = {
                    if (uiState.amountInput.isNotEmpty()) {
                        AmountTrailingActions(
                            onBackspace = onAmountBackspace,
                            onClear = onAmountClear,
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = uiState.errorMessage != null,
            )

            if (uiState.errorMessage != null) {
                Text(
                    text = uiState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(QUICK_ENTRY_ERROR_TEXT_TAG),
                )
            }

            if (showKeypad) {
                CompactAmountKeypad(
                    onDigit = onAmountDigit,
                    onDecimalPoint = onAmountDecimalPoint,
                    onBackspace = onAmountBackspace,
                    onClear = onAmountClear,
                )
            }
        }
    }
}

@Composable
private fun AmountCardHeaderRow(
    label: String,
    accentColor: Color,
    showKeypad: Boolean,
    onToggleKeypad: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = accentColor,
        )
        IconButton(
            onClick = onToggleKeypad,
            modifier = Modifier
                .size(32.dp)
                .testTag(QUICK_ENTRY_KEYPAD_TOGGLE_TAG),
        ) {
            val iconTint = if (showKeypad) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Icon(
                imageVector = Icons.Outlined.Dialpad,
                contentDescription = if (showKeypad) "收起数字键盘" else "展开数字键盘",
                tint = iconTint,
            )
        }
    }
}

@Composable
private fun AmountTrailingActions(
    onBackspace: () -> Unit,
    onClear: () -> Unit,
) {
    Row {
        IconButton(
            onClick = onBackspace,
            modifier = Modifier.testTag(QUICK_ENTRY_AMOUNT_BACKSPACE_TAG),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                contentDescription = "退格",
            )
        }
        IconButton(
            onClick = onClear,
            modifier = Modifier.testTag(QUICK_ENTRY_AMOUNT_CLEAR_TAG),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "清空金额",
            )
        }
    }
}

@Composable
private fun CompactAmountKeypad(
    onDigit: (Char) -> Unit,
    onDecimalPoint: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf(".", "0", "⌫"),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(QUICK_ENTRY_KEYPAD_TAG),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        rows.forEach { keys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                keys.forEach { key ->
                    FilledTonalButton(
                        onClick = {
                            when (key) {
                                "." -> onDecimalPoint()
                                "⌫" -> onBackspace()
                                else -> onDigit(key.first())
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        Text(text = key, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        FilledTonalButton(
            onClick = onClear,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            Text(text = "清空金额", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun CategoryGridCard(
    categories: List<Category>,
    selectedCategoryId: Long?,
    tapCategoryToSave: Boolean,
    hasPositiveAmount: Boolean,
    onCategoryTapped: (Long) -> Unit,
    onToggleTapCategoryToSave: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "快捷分类",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (tapCategoryToSave && hasPositiveAmount) {
                        Text(
                            text = "已输入金额，点击任意分类立即入账",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                FilterChip(
                    selected = tapCategoryToSave,
                    onClick = { onToggleTapCategoryToSave(!tapCategoryToSave) },
                    label = { Text(text = "点选即记") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.FlashOn,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    modifier = Modifier.testTag(QUICK_ENTRY_TAP_TO_SAVE_CHIP_TAG),
                )
            }

            if (categories.isEmpty()) {
                Text(
                    text = "暂无可用分类，请先在「设置」中启用或新增分类。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val rows = categories.chunked(CATEGORY_GRID_COLUMNS)
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            rowItems.forEach { category ->
                                CategoryGridCell(
                                    category = category,
                                    selected = category.id == selectedCategoryId,
                                    onClick = { onCategoryTapped(category.id) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(CATEGORY_GRID_COLUMNS - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryGridCell(
    category: Category,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = modifier
            .testTag(quickEntryCategoryTag(category.id))
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(vertical = spacing.sm, horizontal = spacing.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            CategoryIconBadge(
                category = category,
                size = 38.dp,
                iconSize = 19.dp,
                selected = selected,
            )
            Text(
                text = category.name,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MetadataAndTagsSection(
    uiState: QuickEntryUiState,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
    onAccountClick: () -> Unit,
    onToggleExcludeFromStats: (Boolean) -> Unit,
    onToggleTag: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        MetadataChipsRow(
            uiState = uiState,
            onDateClick = onDateClick,
            onTimeClick = onTimeClick,
            onAccountClick = onAccountClick,
            onToggleExcludeFromStats = onToggleExcludeFromStats,
        )
        if (uiState.activeTags.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "标签",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = spacing.xs),
                )
                uiState.activeTags.forEach { tag ->
                    FilterChip(
                        selected = tag.id in uiState.selectedTagIds,
                        onClick = { onToggleTag(tag.id) },
                        label = { Text(text = "#${tag.name}") },
                        modifier = Modifier.testTag(quickEntryTagChipTag(tag.id)),
                    )
                }
            }
        }
    }
}

@Composable
private fun MetadataChipsRow(
    uiState: QuickEntryUiState,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
    onAccountClick: () -> Unit,
    onToggleExcludeFromStats: (Boolean) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AssistChip(
            onClick = onDateClick,
            label = { Text(text = uiState.dateDisplayLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(QUICK_ENTRY_DATE_CHIP_TAG),
        )

        AssistChip(
            onClick = onTimeClick,
            label = { Text(text = uiState.timeDisplayLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            modifier = Modifier.testTag(QUICK_ENTRY_TIME_CHIP_TAG),
        )

        if (uiState.selectedType.usesCategoryGrid) {
            val accountLabel = uiState.selectedAccount?.name ?: "不关联账户"
            FilterChip(
                selected = uiState.selectedAccount != null,
                onClick = onAccountClick,
                label = { Text(text = accountLabel) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.AccountBalanceWallet,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag(QUICK_ENTRY_ACCOUNT_CHIP_TAG),
            )

            FilterChip(
                selected = uiState.excludeFromStats,
                onClick = { onToggleExcludeFromStats(!uiState.excludeFromStats) },
                label = { Text(text = "报销/不计收支") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag(QUICK_ENTRY_EXCLUDE_STATS_CHIP_TAG),
            )
        }
    }
}

@Composable
private fun NoteAndSubmitSection(
    note: String,
    isSubmitting: Boolean,
    onNoteChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        OutlinedTextField(
            value = note,
            onValueChange = onNoteChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(QUICK_ENTRY_NOTE_INPUT_TAG),
            singleLine = true,
            label = { Text(text = "备注（可选）") },
            placeholder = { Text(text = "例如：午饭、打车、还招行账单") },
        )

        Button(
            onClick = onSubmit,
            enabled = !isSubmitting,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag(QUICK_ENTRY_SUBMIT_BUTTON_TAG),
        ) {
            Text(
                text = if (isSubmitting) "保存中…" else "记一笔",
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun RecentTransactionsCard(items: List<RecentTransactionItem>) {
    val spacing = NullCostTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(QUICK_ENTRY_RECENT_SECTION_TAG),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text(
            text = "最近记录",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            if (items.isEmpty()) {
                Text(
                    text = "暂无记录，输入金额并点击分类即可快速记一笔。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(spacing.lg),
                )
            } else {
                Column(modifier = Modifier.padding(vertical = spacing.xs)) {
                    items.forEachIndexed { index, item ->
                        RecentTransactionRow(item = item)
                        if (index < items.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = spacing.lg),
                                color = NullCostTheme.colors.subtleDivider,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTransactionRow(item: RecentTransactionItem) {
    val spacing = NullCostTheme.spacing
    val subtitleParts = buildList {
        add(item.timeLabel)
        add(item.accountSummary)
        if (item.note.isNotBlank()) add(item.note)
        if (item.tagNames.isNotEmpty()) add(item.tagNames.joinToString(" ") { "#$it" })
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(quickEntryRecentItemTag(item.id))
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIconBadge(
            iconKey = item.iconKey,
            colorArgb = item.colorArgb,
            size = 36.dp,
            iconSize = 18.dp,
        )
        Spacer(modifier = Modifier.width(spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.excludeFromStats) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = "报销/不计收支",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = subtitleParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(spacing.sm))
        TransactionAmountText(
            amount = item.amount,
            type = item.type,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

private const val CATEGORY_GRID_COLUMNS: Int = 4
