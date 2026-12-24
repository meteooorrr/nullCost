package com.nullcost.feature.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullcost.core.model.Category
import com.nullcost.core.model.Tag
import com.nullcost.core.model.TransactionType
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.NullCostTheme
import com.nullcost.core.ui.PrivacyEyeToggleButton
import com.nullcost.core.ui.components.CategoryIconBadge
import com.nullcost.core.ui.components.EmptyStateView

const val EDIT_TX_SCREEN_TAG: String = "edit_tx_screen"
const val EDIT_TX_LIST_TAG: String = "edit_tx_list"
const val EDIT_TX_BACK_BUTTON_TAG: String = "edit_tx_back_button"
const val EDIT_TX_AMOUNT_INPUT_TAG: String = "edit_tx_amount_input"
const val EDIT_TX_AMOUNT_MASKED_TAG: String = "edit_tx_amount_masked"
const val EDIT_TX_DATE_CHIP_TAG: String = "edit_tx_date_chip"
const val EDIT_TX_TIME_CHIP_TAG: String = "edit_tx_time_chip"
const val EDIT_TX_ACCOUNT_CHIP_TAG: String = "edit_tx_account_chip"
const val EDIT_TX_EXCLUDE_STATS_CHIP_TAG: String = "edit_tx_exclude_stats_chip"
const val EDIT_TX_NOTE_INPUT_TAG: String = "edit_tx_note_input"
const val EDIT_TX_SAVE_BUTTON_TAG: String = "edit_tx_save_button"
const val EDIT_TX_ERROR_TEXT_TAG: String = "edit_tx_error_text"
const val EDIT_TX_SPECIAL_BANNER_TAG: String = "edit_tx_special_banner"

fun editTxTypeTabTag(type: QuickEntryType): String = "edit_tx_type_${type.name}"

fun editTxCategoryTag(categoryId: Long): String = "edit_tx_category_$categoryId"

fun editTxTagChipTag(tagId: Long): String = "edit_tx_tag_$tagId"

private enum class EditAccountPickerMode {
    SINGLE,
    TRANSFER_SOURCE,
    TRANSFER_TARGET,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditScreen(
    uiState: TransactionEditUiState,
    onNavigateBack: () -> Unit,
    onSelectType: (QuickEntryType) -> Unit,
    onAmountInputChange: (String) -> Unit,
    onCategorySelected: (Long?) -> Unit,
    onNoteChange: (String) -> Unit,
    onToggleTag: (Long) -> Unit,
    onSelectAccount: (Long?) -> Unit,
    onSelectSourceAccount: (Long) -> Unit,
    onSelectTargetAccount: (Long) -> Unit,
    onSwapTransferAccounts: () -> Unit,
    onDateSelected: (Long) -> Unit,
    onTimeSelected: (Int, Int) -> Unit,
    onToggleExcludeFromStats: (Boolean) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }
    var accountPickerMode by rememberSaveable { mutableStateOf<EditAccountPickerMode?>(null) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(EDIT_TX_SCREEN_TAG),
        topBar = {
            TransactionEditTopBar(onNavigateBack = onNavigateBack)
        },
    ) { innerPadding ->
        when {
            uiState.isLoading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            uiState.originalTransaction == null -> EmptyStateView(
                title = "未找到该流水记录",
                description = uiState.errorMessage ?: "该记录可能已被移除或移入回收站。",
                actionLabel = "返回账单",
                onActionClick = onNavigateBack,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )

            else -> TransactionEditBody(
                uiState = uiState,
                onSelectType = onSelectType,
                onAmountInputChange = onAmountInputChange,
                onCategorySelected = onCategorySelected,
                onPickTransferSource = { accountPickerMode = EditAccountPickerMode.TRANSFER_SOURCE },
                onPickTransferTarget = { accountPickerMode = EditAccountPickerMode.TRANSFER_TARGET },
                onSwapTransferAccounts = onSwapTransferAccounts,
                onDateClick = { showDatePicker = true },
                onTimeClick = { showTimePicker = true },
                onAccountClick = { accountPickerMode = EditAccountPickerMode.SINGLE },
                onToggleExcludeFromStats = onToggleExcludeFromStats,
                onToggleTag = onToggleTag,
                onNoteChange = onNoteChange,
                onSave = onSave,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }

    TransactionEditDialogsHost(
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransactionEditTopBar(onNavigateBack: () -> Unit) {
    TopAppBar(
        title = { Text(text = "编辑流水") },
        navigationIcon = {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.testTag(EDIT_TX_BACK_BUTTON_TAG),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回账单",
                )
            }
        },
        actions = { PrivacyEyeToggleButton() },
    )
}

@Composable
private fun TransactionEditBody(
    uiState: TransactionEditUiState,
    onSelectType: (QuickEntryType) -> Unit,
    onAmountInputChange: (String) -> Unit,
    onCategorySelected: (Long?) -> Unit,
    onPickTransferSource: () -> Unit,
    onPickTransferTarget: () -> Unit,
    onSwapTransferAccounts: () -> Unit,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
    onAccountClick: () -> Unit,
    onToggleExcludeFromStats: (Boolean) -> Unit,
    onToggleTag: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    LazyColumn(
        modifier = modifier.testTag(EDIT_TX_LIST_TAG),
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "edit_type_header") {
            if (uiState.isSpecialTypeLocked) {
                SpecialTypeLockedBanner(type = uiState.lockedSpecialType!!)
            } else {
                EditManualTypeSelector(
                    selectedType = uiState.selectedManualType,
                    onSelectType = onSelectType,
                )
            }
        }
        item(key = "edit_amount") {
            EditAmountCard(
                uiState = uiState,
                onAmountInputChange = onAmountInputChange,
            )
        }
        if (uiState.usesCategoryGrid) {
            item(key = "edit_categories") {
                EditCategoryGridCard(
                    categories = uiState.currentCategories,
                    selectedCategoryId = uiState.selectedCategoryId,
                    onCategorySelected = onCategorySelected,
                )
            }
        } else if (uiState.requiresDualAccounts) {
            item(key = "edit_transfer_accounts") {
                TransferAccountSection(
                    uiState = QuickEntryUiState(
                        selectedType = uiState.selectedManualType,
                        activeAccounts = uiState.selectableAccounts,
                        sourceAccountId = uiState.sourceAccountId,
                        targetAccountId = uiState.targetAccountId,
                    ),
                    onPickSource = onPickTransferSource,
                    onPickTarget = onPickTransferTarget,
                    onSwap = onSwapTransferAccounts,
                )
            }
        }
        item(key = "edit_metadata") {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                EditMetadataChipsRow(
                    uiState = uiState,
                    onDateClick = onDateClick,
                    onTimeClick = onTimeClick,
                    onAccountClick = onAccountClick,
                    onToggleExcludeFromStats = onToggleExcludeFromStats,
                )
                if (uiState.selectableTags.isNotEmpty()) {
                    EditTagsRow(
                        tags = uiState.selectableTags,
                        selectedTagIds = uiState.selectedTagIds,
                        onToggleTag = onToggleTag,
                    )
                }
            }
        }
        item(key = "edit_note_and_save") {
            EditNoteAndSaveSection(
                note = uiState.note,
                isSaving = uiState.isSaving,
                enabled = uiState.originalTransaction != null && !uiState.isSaving,
                onNoteChange = onNoteChange,
                onSave = onSave,
            )
        }
    }
}

@Composable
private fun SpecialTypeLockedBanner(type: TransactionType) {
    val spacing = NullCostTheme.spacing
    val message = when (type) {
        TransactionType.REFUND ->
            "退款冲抵记录：类型已锁定以保障冲抵关系，可安全修改金额、分类、账户、时间、标签与备注。"
        TransactionType.BALANCE_ADJUSTMENT ->
            "余额校准记录：类型、校准金额与关联账户已锁定，可安全修改时间、标签与备注。"
        else -> "当前记录类型已锁定。"
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(EDIT_TX_SPECIAL_BANNER_TAG),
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
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditManualTypeSelector(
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
                modifier = Modifier.testTag(editTxTypeTabTag(type)),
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
private fun EditAmountCard(
    uiState: TransactionEditUiState,
    onAmountInputChange: (String) -> Unit,
) {
    val spacing = NullCostTheme.spacing
    val hideAmounts = LocalHideAmounts.current
    val label = uiState.lockedSpecialType?.let { "${transactionTypeLabel(it)}金额" }
        ?: "${uiState.selectedManualType.label}金额"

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
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hideAmounts) {
                EditAmountMaskedBox()
            } else {
                OutlinedTextField(
                    value = uiState.amountInput,
                    onValueChange = onAmountInputChange,
                    enabled = !uiState.isAmountLocked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(EDIT_TX_AMOUNT_INPUT_TAG),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium,
                    prefix = {
                        Text(
                            text = "¥ ",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                    },
                    placeholder = { Text(text = "0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = uiState.errorMessage != null,
                )
            }
            if (uiState.errorMessage != null) {
                Text(
                    text = uiState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(EDIT_TX_ERROR_TEXT_TAG),
                )
            }
        }
    }
}

@Composable
private fun EditAmountMaskedBox() {
    val spacing = NullCostTheme.spacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = MoneyMaskFormatter.MASKED_PLACEHOLDER,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(EDIT_TX_AMOUNT_MASKED_TAG),
            )
            Text(
                text = "隐私模式已开启，点击右上角小眼睛显示并编辑金额",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EditCategoryGridCard(
    categories: List<Category>,
    selectedCategoryId: Long?,
    onCategorySelected: (Long?) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = "分类",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val rows = categories.chunked(EDIT_CATEGORY_GRID_COLUMNS)
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        rowItems.forEach { category ->
                            EditCategoryCell(
                                category = category,
                                selected = category.id == selectedCategoryId,
                                onClick = { onCategorySelected(category.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(EDIT_CATEGORY_GRID_COLUMNS - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditCategoryCell(
    category: Category,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = NullCostTheme.spacing
    val displayName = if (category.archived) "${category.name}(停)" else category.name
    Surface(
        modifier = modifier
            .testTag(editTxCategoryTag(category.id))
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
                text = displayName,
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
private fun EditMetadataChipsRow(
    uiState: TransactionEditUiState,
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
            modifier = Modifier.testTag(EDIT_TX_DATE_CHIP_TAG),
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
            modifier = Modifier.testTag(EDIT_TX_TIME_CHIP_TAG),
        )
        if (uiState.allowsSingleAccountSelection) {
            val account = uiState.selectedAccount
            val accountLabel = when {
                account == null -> "不关联账户"
                account.archived -> "${account.name}（已归档）"
                else -> account.name
            }
            FilterChip(
                selected = account != null,
                onClick = onAccountClick,
                label = { Text(text = accountLabel) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.AccountBalanceWallet,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag(EDIT_TX_ACCOUNT_CHIP_TAG),
            )
        }
        if (uiState.usesCategoryGrid) {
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
                modifier = Modifier.testTag(EDIT_TX_EXCLUDE_STATS_CHIP_TAG),
            )
        }
    }
}

@Composable
private fun EditTagsRow(
    tags: List<Tag>,
    selectedTagIds: Set<Long>,
    onToggleTag: (Long) -> Unit,
) {
    val spacing = NullCostTheme.spacing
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
        tags.forEach { tag ->
            val label = if (tag.archived) "#${tag.name}(停)" else "#${tag.name}"
            FilterChip(
                selected = tag.id in selectedTagIds,
                onClick = { onToggleTag(tag.id) },
                label = { Text(text = label) },
                modifier = Modifier.testTag(editTxTagChipTag(tag.id)),
            )
        }
    }
}

@Composable
private fun EditNoteAndSaveSection(
    note: String,
    isSaving: Boolean,
    enabled: Boolean,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    val spacing = NullCostTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        OutlinedTextField(
            value = note,
            onValueChange = onNoteChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(EDIT_TX_NOTE_INPUT_TAG),
            singleLine = true,
            label = { Text(text = "备注（可选）") },
        )
        Button(
            onClick = onSave,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag(EDIT_TX_SAVE_BUTTON_TAG),
        ) {
            Text(
                text = if (isSaving) "保存中…" else "保存修改",
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun TransactionEditDialogsHost(
    uiState: TransactionEditUiState,
    showDatePicker: Boolean,
    showTimePicker: Boolean,
    accountPickerMode: EditAccountPickerMode?,
    onDateSelected: (Long) -> Unit,
    onDismissDatePicker: () -> Unit,
    onTimeSelected: (Int, Int) -> Unit,
    onDismissTimePicker: () -> Unit,
    onSelectAccount: (Long?) -> Unit,
    onSelectSourceAccount: (Long) -> Unit,
    onSelectTargetAccount: (Long) -> Unit,
    onDismissAccountPicker: () -> Unit,
) {
    if (showDatePicker) {
        QuickEntryDatePickerDialog(
            initialEpochDay = uiState.selectedDateEpochDay,
            onDateSelected = onDateSelected,
            onDismiss = onDismissDatePicker,
        )
    }
    if (showTimePicker) {
        QuickEntryTimePickerDialog(
            initialHour = uiState.selectedHour,
            initialMinute = uiState.selectedMinute,
            onTimeSelected = onTimeSelected,
            onDismiss = onDismissTimePicker,
        )
    }
    when (accountPickerMode) {
        EditAccountPickerMode.SINGLE -> QuickEntryAccountPickerDialog(
            title = "选择关联账户（可选）",
            accounts = uiState.selectableAccounts,
            selectedAccountId = uiState.selectedAccountId,
            allowUnlinked = true,
            prioritizeLiabilities = false,
            onSelectAccount = onSelectAccount,
            onDismiss = onDismissAccountPicker,
        )
        EditAccountPickerMode.TRANSFER_SOURCE -> QuickEntryAccountPickerDialog(
            title = if (uiState.selectedManualType == QuickEntryType.DEBT_REPAYMENT) {
                "选择还款来源账户"
            } else {
                "选择转出账户"
            },
            accounts = uiState.selectableAccounts,
            selectedAccountId = uiState.sourceAccountId,
            allowUnlinked = false,
            prioritizeLiabilities = false,
            onSelectAccount = { id -> if (id != null) onSelectSourceAccount(id) },
            onDismiss = onDismissAccountPicker,
        )
        EditAccountPickerMode.TRANSFER_TARGET -> QuickEntryAccountPickerDialog(
            title = if (uiState.selectedManualType == QuickEntryType.DEBT_REPAYMENT) {
                "选择待还负债账户"
            } else {
                "选择转入账户"
            },
            accounts = uiState.selectableAccounts,
            selectedAccountId = uiState.targetAccountId,
            allowUnlinked = false,
            prioritizeLiabilities = uiState.selectedManualType == QuickEntryType.DEBT_REPAYMENT,
            onSelectAccount = { id -> if (id != null) onSelectTargetAccount(id) },
            onDismiss = onDismissAccountPicker,
        )
        null -> Unit
    }
}

private const val EDIT_CATEGORY_GRID_COLUMNS: Int = 4
