package com.nullcost.feature.ledger

import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Immutable UI state for editing an existing ledger transaction.
 */
data class TransactionEditUiState(
    val transactionId: Long = 0L,
    val isLoading: Boolean = true,
    val originalTransaction: Transaction? = null,
    val selectedManualType: QuickEntryType = QuickEntryType.EXPENSE,
    val lockedSpecialType: TransactionType? = null,
    val amountInput: String = "",
    val parsedAmount: Money? = null,
    val selectableExpenseCategories: List<Category> = emptyList(),
    val selectableIncomeCategories: List<Category> = emptyList(),
    val selectedCategoryId: Long? = null,
    val selectableTags: List<Tag> = emptyList(),
    val selectedTagIds: Set<Long> = emptySet(),
    val selectableAccounts: List<Account> = emptyList(),
    val selectedAccountId: Long? = null,
    val sourceAccountId: Long? = null,
    val targetAccountId: Long? = null,
    val selectedDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val selectedHour: Int = 0,
    val selectedMinute: Int = 0,
    val todayEpochDay: Long = selectedDateEpochDay,
    val excludeFromStats: Boolean = false,
    val note: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val saveCompletedMessage: String? = null,
) {
    val isSpecialTypeLocked: Boolean
        get() = lockedSpecialType != null

    val isAmountLocked: Boolean
        get() = lockedSpecialType == TransactionType.BALANCE_ADJUSTMENT

    val usesCategoryGrid: Boolean
        get() = when (lockedSpecialType) {
            null -> selectedManualType.usesCategoryGrid
            TransactionType.REFUND -> true
            else -> false
        }

    val requiresDualAccounts: Boolean
        get() = lockedSpecialType == null && selectedManualType.requiresDualAccounts

    val allowsSingleAccountSelection: Boolean
        get() = when (lockedSpecialType) {
            null -> selectedManualType.usesCategoryGrid
            TransactionType.REFUND -> true
            else -> false
        }

    val currentCategories: List<Category>
        get() = when (lockedSpecialType) {
            TransactionType.REFUND -> selectableExpenseCategories
            null -> when (selectedManualType) {
                QuickEntryType.EXPENSE -> selectableExpenseCategories
                QuickEntryType.INCOME -> selectableIncomeCategories
                QuickEntryType.TRANSFER,
                QuickEntryType.DEBT_REPAYMENT,
                -> emptyList()
            }
            else -> emptyList()
        }

    val liabilityAccounts: List<Account>
        get() = selectableAccounts.filter { it.isLiability }

    val selectedAccount: Account?
        get() = selectableAccounts.firstOrNull { it.id == selectedAccountId }

    val sourceAccount: Account?
        get() = selectableAccounts.firstOrNull { it.id == sourceAccountId }

    val targetAccount: Account?
        get() = selectableAccounts.firstOrNull { it.id == targetAccountId }

    val dateDisplayLabel: String
        get() {
            val date = LocalDate.ofEpochDay(selectedDateEpochDay)
            return when (selectedDateEpochDay) {
                todayEpochDay -> "今天"
                todayEpochDay - 1L -> "昨天"
                else -> "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)
            }
        }

    val timeDisplayLabel: String
        get() = "%02d:%02d".format(selectedHour, selectedMinute)
}

internal data class LocalEditDraftState(
    val transactionId: Long = 0L,
    val isLoading: Boolean = true,
    val originalTransaction: Transaction? = null,
    val selectedManualType: QuickEntryType = QuickEntryType.EXPENSE,
    val lockedSpecialType: TransactionType? = null,
    val amountInput: String = "",
    val selectedCategoryId: Long? = null,
    val selectedTagIds: Set<Long> = emptySet(),
    val selectedAccountId: Long? = null,
    val sourceAccountId: Long? = null,
    val targetAccountId: Long? = null,
    val selectedDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val selectedHour: Int = 0,
    val selectedMinute: Int = 0,
    val excludeFromStats: Boolean = false,
    val note: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val saveCompletedMessage: String? = null,
)

internal fun Transaction.toLocalEditDraftState(zoneId: ZoneId): LocalEditDraftState {
    val zoned = Instant.ofEpochMilli(occurredAtEpochMillis).atZone(zoneId)
    val manualType = QuickEntryType.entries.firstOrNull { it.transactionType == type }
    val lockedSpecial = if (manualType == null) type else null
    val initialAmountInput = if (type == TransactionType.BALANCE_ADJUSTMENT) {
        amount.formatYuan(showSign = true, currencySymbol = "", withGrouping = false)
    } else {
        amount.formatYuan(showSign = false, currencySymbol = "", withGrouping = false)
    }

    return LocalEditDraftState(
        transactionId = id,
        isLoading = false,
        originalTransaction = this,
        selectedManualType = manualType ?: QuickEntryType.EXPENSE,
        lockedSpecialType = lockedSpecial,
        amountInput = initialAmountInput,
        selectedCategoryId = categoryId,
        selectedTagIds = tagIds.toSet(),
        selectedAccountId = if (type.requiresTargetAccount) null else accountId,
        sourceAccountId = if (type.requiresTargetAccount) accountId else null,
        targetAccountId = if (type.requiresTargetAccount) targetAccountId else null,
        selectedDateEpochDay = localDateEpochDay,
        selectedHour = zoned.hour,
        selectedMinute = zoned.minute,
        excludeFromStats = excludeFromStats,
        note = note,
        isSaving = false,
        errorMessage = null,
        saveCompletedMessage = null,
    )
}

internal fun buildTransactionEditUiState(
    catalog: LedgerCatalogSnapshot,
    draft: LocalEditDraftState,
    todayEpochDay: Long,
): TransactionEditUiState {
    val original = draft.originalTransaction
    val allowedArchivedCategoryId = original?.categoryId
    val allowedArchivedAccountIds = original
        ?.let { setOfNotNull(it.accountId, it.targetAccountId) }
        .orEmpty()
    val allowedArchivedTagIds = original?.tagIds?.toSet().orEmpty()

    val selectableExpense = catalog.allCategories.filter { category ->
        category.type == CategoryType.EXPENSE &&
            (!category.archived || category.id == allowedArchivedCategoryId)
    }
    val selectableIncome = catalog.allCategories.filter { category ->
        category.type == CategoryType.INCOME &&
            (!category.archived || category.id == allowedArchivedCategoryId)
    }
    val selectableAccounts = catalog.allAccounts.filter { account ->
        !account.archived || account.id in allowedArchivedAccountIds
    }
    val selectableTags = catalog.allTags.filter { tag ->
        !tag.archived || tag.id in allowedArchivedTagIds
    }

    val parsedAmount = if (draft.lockedSpecialType == TransactionType.BALANCE_ADJUSTMENT) {
        original?.amount
    } else {
        AmountInputFormatter.parseAmount(draft.amountInput)
    }

    return TransactionEditUiState(
        transactionId = draft.transactionId,
        isLoading = draft.isLoading,
        originalTransaction = original,
        selectedManualType = draft.selectedManualType,
        lockedSpecialType = draft.lockedSpecialType,
        amountInput = draft.amountInput,
        parsedAmount = parsedAmount,
        selectableExpenseCategories = selectableExpense,
        selectableIncomeCategories = selectableIncome,
        selectedCategoryId = draft.selectedCategoryId,
        selectableTags = selectableTags,
        selectedTagIds = draft.selectedTagIds,
        selectableAccounts = selectableAccounts,
        selectedAccountId = draft.selectedAccountId,
        sourceAccountId = draft.sourceAccountId,
        targetAccountId = draft.targetAccountId,
        selectedDateEpochDay = draft.selectedDateEpochDay,
        selectedHour = draft.selectedHour,
        selectedMinute = draft.selectedMinute,
        todayEpochDay = todayEpochDay,
        excludeFromStats = draft.excludeFromStats,
        note = draft.note,
        isSaving = draft.isSaving,
        errorMessage = draft.errorMessage,
        saveCompletedMessage = draft.saveCompletedMessage,
    )
}

internal fun validateAndBuildEditDraft(
    state: TransactionEditUiState,
    draft: LocalEditDraftState,
    zoneId: ZoneId,
): DraftValidationResult {
    val original = draft.originalTransaction
        ?: return DraftValidationResult(errorMessage = "流水记录不存在或尚未加载")

    val occurredAt = LocalDate.ofEpochDay(draft.selectedDateEpochDay)
        .atTime(draft.selectedHour, draft.selectedMinute)
        .atZone(zoneId)
        .toInstant()
        .toEpochMilli()

    val validTagIds = draft.selectedTagIds
        .filter { id -> state.selectableTags.any { it.id == id } }
        .sorted()

    return when (draft.lockedSpecialType) {
        TransactionType.REFUND -> buildRefundEditDraft(
            state = state,
            draft = draft,
            occurredAt = occurredAt,
            tagIds = validTagIds,
        )
        TransactionType.BALANCE_ADJUSTMENT -> DraftValidationResult(
            txDraft = QuickTransactionDraft(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amount = original.amount,
                occurredAtEpochMillis = occurredAt,
                localDateEpochDay = draft.selectedDateEpochDay,
                categoryId = null,
                accountId = original.accountId,
                targetAccountId = null,
                note = draft.note,
                tagIds = validTagIds,
            ),
            successMessage = "已更新余额校准记录",
        )
        null -> buildManualEditDraft(
            state = state,
            draft = draft,
            occurredAt = occurredAt,
            tagIds = validTagIds,
        )
        else -> DraftValidationResult(errorMessage = "当前流水类型不支持编辑")
    }
}

private fun buildRefundEditDraft(
    state: TransactionEditUiState,
    draft: LocalEditDraftState,
    occurredAt: Long,
    tagIds: List<Long>,
): DraftValidationResult {
    val amount = AmountInputFormatter.parsePositiveAmount(draft.amountInput)
        ?: return DraftValidationResult(errorMessage = "请输入大于 0 的金额")
    val category = draft.selectedCategoryId?.let { id ->
        state.selectableExpenseCategories.firstOrNull { it.id == id }
    }
    val account = draft.selectedAccountId?.let { id ->
        state.selectableAccounts.firstOrNull { it.id == id }
    }
    val formatted = amount.formatYuan(currencySymbol = "¥", withGrouping = true)
    val excludedSuffix = if (draft.excludeFromStats) "（不计入收支）" else ""
    return DraftValidationResult(
        txDraft = QuickTransactionDraft(
            type = TransactionType.REFUND,
            amount = amount,
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = draft.selectedDateEpochDay,
            categoryId = category?.id,
            accountId = account?.id,
            targetAccountId = null,
            note = draft.note,
            tagIds = tagIds,
            excludeFromStats = draft.excludeFromStats,
        ),
        successMessage = "已更新退款：$formatted$excludedSuffix",
    )
}

private fun buildManualEditDraft(
    state: TransactionEditUiState,
    draft: LocalEditDraftState,
    occurredAt: Long,
    tagIds: List<Long>,
): DraftValidationResult {
    val amount = AmountInputFormatter.parsePositiveAmount(draft.amountInput)
        ?: return DraftValidationResult(errorMessage = "请输入大于 0 的金额")
    return if (draft.selectedManualType.usesCategoryGrid) {
        buildStandardEditDraft(state, draft, amount, occurredAt, tagIds)
    } else {
        buildTransferEditDraft(state, draft, amount, occurredAt, tagIds)
    }
}

private fun buildStandardEditDraft(
    state: TransactionEditUiState,
    draft: LocalEditDraftState,
    amount: Money,
    occurredAt: Long,
    tagIds: List<Long>,
): DraftValidationResult {
    val category = state.currentCategories.firstOrNull { it.id == draft.selectedCategoryId }
        ?: return DraftValidationResult(errorMessage = "请选择分类")
    val linkedAccount = state.selectableAccounts.firstOrNull { it.id == draft.selectedAccountId }
    val formatted = amount.formatYuan(currencySymbol = "¥", withGrouping = true)
    val excludedSuffix = if (draft.excludeFromStats) "（不计入收支）" else ""
    return DraftValidationResult(
        txDraft = QuickTransactionDraft(
            type = draft.selectedManualType.transactionType,
            amount = amount,
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = draft.selectedDateEpochDay,
            categoryId = category.id,
            accountId = linkedAccount?.id,
            targetAccountId = null,
            note = draft.note,
            tagIds = tagIds,
            excludeFromStats = draft.excludeFromStats,
        ),
        successMessage = "已更新${draft.selectedManualType.shortLabel}：${category.name} $formatted$excludedSuffix",
    )
}

private fun buildTransferEditDraft(
    state: TransactionEditUiState,
    draft: LocalEditDraftState,
    amount: Money,
    occurredAt: Long,
    tagIds: List<Long>,
): DraftValidationResult {
    val source = state.selectableAccounts.firstOrNull { it.id == draft.sourceAccountId }
        ?: return DraftValidationResult(errorMessage = "请选择转出账户")
    val targetPrompt = if (draft.selectedManualType == QuickEntryType.DEBT_REPAYMENT) {
        "请选择待还负债账户"
    } else {
        "请选择转入账户"
    }
    val target = state.selectableAccounts.firstOrNull { it.id == draft.targetAccountId }
        ?: return DraftValidationResult(errorMessage = targetPrompt)
    if (source.id == target.id) {
        return DraftValidationResult(errorMessage = "转出账户与转入账户不能相同")
    }
    val formatted = amount.formatYuan(currencySymbol = "¥", withGrouping = true)
    return DraftValidationResult(
        txDraft = QuickTransactionDraft(
            type = draft.selectedManualType.transactionType,
            amount = amount,
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = draft.selectedDateEpochDay,
            categoryId = null,
            accountId = source.id,
            targetAccountId = target.id,
            note = draft.note,
            tagIds = tagIds,
        ),
        successMessage = "已更新${draft.selectedManualType.shortLabel}：${source.name} → ${target.name} $formatted",
    )
}
