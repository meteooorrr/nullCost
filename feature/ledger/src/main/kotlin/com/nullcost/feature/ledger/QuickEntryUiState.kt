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
 * The four manual quick bookkeeping transaction types supported by F-005.
 */
enum class QuickEntryType(
    val transactionType: TransactionType,
    val label: String,
    val shortLabel: String,
) {
    EXPENSE(TransactionType.EXPENSE, label = "支出", shortLabel = "支出"),
    INCOME(TransactionType.INCOME, label = "收入", shortLabel = "收入"),
    TRANSFER(TransactionType.TRANSFER, label = "转账", shortLabel = "转账"),
    DEBT_REPAYMENT(TransactionType.DEBT_REPAYMENT, label = "还信用卡/花呗", shortLabel = "还款"),
    ;

    val usesCategoryGrid: Boolean
        get() = this == EXPENSE || this == INCOME

    val requiresDualAccounts: Boolean
        get() = this == TRANSFER || this == DEBT_REPAYMENT
}

/**
 * Presentation model for a recently recorded transaction shown on the quick-entry screen.
 */
data class RecentTransactionItem(
    val id: Long,
    val type: TransactionType,
    val amount: Money,
    val title: String,
    val iconKey: String,
    val colorArgb: Long,
    val accountSummary: String,
    val note: String,
    val tagNames: List<String>,
    val timeLabel: String,
    val excludeFromStats: Boolean = false,
)

/**
 * Immutable UI state for the manual quick bookkeeping screen.
 */
data class QuickEntryUiState(
    val selectedType: QuickEntryType = QuickEntryType.EXPENSE,
    val amountInput: String = "",
    val parsedAmount: Money? = null,
    val expenseCategories: List<Category> = emptyList(),
    val incomeCategories: List<Category> = emptyList(),
    val selectedCategoryId: Long? = null,
    val tapCategoryToSave: Boolean = true,
    val activeTags: List<Tag> = emptyList(),
    val selectedTagIds: Set<Long> = emptySet(),
    val activeAccounts: List<Account> = emptyList(),
    val selectedAccountId: Long? = null,
    val sourceAccountId: Long? = null,
    val targetAccountId: Long? = null,
    val selectedDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val selectedHour: Int = 0,
    val selectedMinute: Int = 0,
    val todayEpochDay: Long = selectedDateEpochDay,
    val excludeFromStats: Boolean = false,
    val note: String = "",
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val recentTransactions: List<RecentTransactionItem> = emptyList(),
    val chat: ChatQuickEntryState = ChatQuickEntryState(),
) {
    val currentCategories: List<Category>
        get() = when (selectedType) {
            QuickEntryType.EXPENSE -> expenseCategories
            QuickEntryType.INCOME -> incomeCategories
            QuickEntryType.TRANSFER,
            QuickEntryType.DEBT_REPAYMENT,
            -> emptyList()
        }

    val assetAccounts: List<Account>
        get() = activeAccounts.filterNot { it.isLiability }

    val liabilityAccounts: List<Account>
        get() = activeAccounts.filter { it.isLiability }

    val repaymentTargetCandidates: List<Account>
        get() = liabilityAccounts + assetAccounts

    val selectedAccount: Account?
        get() = activeAccounts.firstOrNull { it.id == selectedAccountId }

    val sourceAccount: Account?
        get() = activeAccounts.firstOrNull { it.id == sourceAccountId }

    val targetAccount: Account?
        get() = activeAccounts.firstOrNull { it.id == targetAccountId }

    val hasPositiveAmount: Boolean
        get() = parsedAmount?.isPositive == true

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

internal data class LocalQuickEntryDraftState(
    val selectedType: QuickEntryType = QuickEntryType.EXPENSE,
    val amountInput: String = "",
    val selectedCategoryId: Long? = null,
    val tapCategoryToSave: Boolean = true,
    val selectedTagIds: Set<Long> = emptySet(),
    val selectedAccountId: Long? = null,
    val sourceAccountId: Long? = null,
    val targetAccountId: Long? = null,
    val selectedDateEpochDay: Long,
    val selectedHour: Int,
    val selectedMinute: Int,
    val hasCustomDateTime: Boolean = false,
    val excludeFromStats: Boolean = false,
    val note: String = "",
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
)

internal data class DraftValidationResult(
    val txDraft: QuickTransactionDraft? = null,
    val successMessage: String? = null,
    val errorMessage: String? = null,
)

internal fun validateAndBuildQuickEntryDraft(
    state: QuickEntryUiState,
    draft: LocalQuickEntryDraftState,
    overrideCategoryId: Long?,
    nowMillis: Long,
    zoneId: ZoneId,
): DraftValidationResult {
    val amount = AmountInputFormatter.parsePositiveAmount(draft.amountInput)
        ?: return DraftValidationResult(errorMessage = "请输入大于 0 的金额")

    val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
    val effectiveEpochDay = if (draft.hasCustomDateTime) {
        draft.selectedDateEpochDay
    } else {
        nowZoned.toLocalDate().toEpochDay()
    }
    val occurredAt = if (draft.hasCustomDateTime) {
        LocalDate.ofEpochDay(draft.selectedDateEpochDay)
            .atTime(draft.selectedHour, draft.selectedMinute)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
    } else {
        nowMillis
    }

    val validTagIds = draft.selectedTagIds
        .filter { id -> state.activeTags.any { it.id == id } }
        .sorted()

    return if (draft.selectedType.usesCategoryGrid) {
        validateStandardQuickDraft(
            state = state,
            draft = draft,
            amount = amount,
            occurredAt = occurredAt,
            localDateEpochDay = effectiveEpochDay,
            categoryId = overrideCategoryId ?: draft.selectedCategoryId,
            tagIds = validTagIds,
        )
    } else {
        validateTransferQuickDraft(
            state = state,
            draft = draft,
            amount = amount,
            occurredAt = occurredAt,
            localDateEpochDay = effectiveEpochDay,
            tagIds = validTagIds,
        )
    }
}

private fun validateStandardQuickDraft(
    state: QuickEntryUiState,
    draft: LocalQuickEntryDraftState,
    amount: Money,
    occurredAt: Long,
    localDateEpochDay: Long,
    categoryId: Long?,
    tagIds: List<Long>,
): DraftValidationResult {
    val category = state.currentCategories.firstOrNull { it.id == categoryId }
        ?: return DraftValidationResult(errorMessage = "请选择分类")
    val linkedAccount = state.activeAccounts.firstOrNull { it.id == draft.selectedAccountId }
    val accountSuffix = linkedAccount?.let { "（${it.name}）" }.orEmpty()
    val excludedSuffix = if (draft.excludeFromStats) "（不计入收支）" else ""
    val formattedAmount = amount.formatYuan(currencySymbol = "¥", withGrouping = true)

    return DraftValidationResult(
        txDraft = QuickTransactionDraft(
            type = draft.selectedType.transactionType,
            amount = amount,
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = localDateEpochDay,
            categoryId = category.id,
            accountId = linkedAccount?.id,
            targetAccountId = null,
            note = draft.note,
            tagIds = tagIds,
            excludeFromStats = draft.excludeFromStats,
        ),
        successMessage = "已记${draft.selectedType.shortLabel}：${category.name} " +
            "$formattedAmount$accountSuffix$excludedSuffix",
    )
}

private fun validateTransferQuickDraft(
    state: QuickEntryUiState,
    draft: LocalQuickEntryDraftState,
    amount: Money,
    occurredAt: Long,
    localDateEpochDay: Long,
    tagIds: List<Long>,
): DraftValidationResult {
    val source = state.activeAccounts.firstOrNull { it.id == draft.sourceAccountId }
        ?: return DraftValidationResult(errorMessage = "请选择转出账户")
    val targetPrompt = if (draft.selectedType == QuickEntryType.DEBT_REPAYMENT) {
        "请选择待还负债账户"
    } else {
        "请选择转入账户"
    }
    val target = state.activeAccounts.firstOrNull { it.id == draft.targetAccountId }
        ?: return DraftValidationResult(errorMessage = targetPrompt)
    if (source.id == target.id) {
        return DraftValidationResult(errorMessage = "转出账户与转入账户不能相同")
    }

    val formattedAmount = amount.formatYuan(currencySymbol = "¥", withGrouping = true)
    return DraftValidationResult(
        txDraft = QuickTransactionDraft(
            type = draft.selectedType.transactionType,
            amount = amount,
            occurredAtEpochMillis = occurredAt,
            localDateEpochDay = localDateEpochDay,
            categoryId = null,
            accountId = source.id,
            targetAccountId = target.id,
            note = draft.note,
            tagIds = tagIds,
        ),
        successMessage = "已记${draft.selectedType.shortLabel}：${source.name} → ${target.name} $formattedAmount",
    )
}

internal fun buildQuickEntryUiState(
    allCategories: List<Category>,
    activeTags: List<Tag>,
    allAccounts: List<Account>,
    recentTransactions: List<Transaction>,
    draft: LocalQuickEntryDraftState,
    todayEpochDay: Long,
    zoneId: ZoneId,
    chat: ChatQuickEntryState = ChatQuickEntryState(),
): QuickEntryUiState {
    val activeExpense = allCategories.filter { !it.archived && it.type == CategoryType.EXPENSE }
    val activeIncome = allCategories.filter { !it.archived && it.type == CategoryType.INCOME }
    val activeAccounts = allAccounts.filterNot { it.archived }
    val categoriesById = allCategories.associateBy { it.id }
    val accountsById = allAccounts.associateBy { it.id }
    val tagsById = activeTags.associateBy { it.id }

    val recentItems = recentTransactions.map { tx ->
        tx.toRecentItem(
            categoriesById = categoriesById,
            accountsById = accountsById,
            tagsById = tagsById,
            todayEpochDay = todayEpochDay,
            zoneId = zoneId,
        )
    }

    return QuickEntryUiState(
        selectedType = draft.selectedType,
        amountInput = draft.amountInput,
        parsedAmount = AmountInputFormatter.parseAmount(draft.amountInput),
        expenseCategories = activeExpense,
        incomeCategories = activeIncome,
        selectedCategoryId = draft.selectedCategoryId,
        tapCategoryToSave = draft.tapCategoryToSave,
        activeTags = activeTags,
        selectedTagIds = draft.selectedTagIds,
        activeAccounts = activeAccounts,
        selectedAccountId = draft.selectedAccountId,
        sourceAccountId = draft.sourceAccountId,
        targetAccountId = draft.targetAccountId,
        selectedDateEpochDay = draft.selectedDateEpochDay,
        selectedHour = draft.selectedHour,
        selectedMinute = draft.selectedMinute,
        todayEpochDay = todayEpochDay,
        excludeFromStats = draft.excludeFromStats,
        note = draft.note,
        isSubmitting = draft.isSubmitting,
        errorMessage = draft.errorMessage,
        statusMessage = draft.statusMessage,
        recentTransactions = recentItems,
        chat = chat,
    )
}

private fun Transaction.toRecentItem(
    categoriesById: Map<Long, Category>,
    accountsById: Map<Long, Account>,
    tagsById: Map<Long, Tag>,
    todayEpochDay: Long,
    zoneId: ZoneId,
): RecentTransactionItem {
    val presentation = resolveRecentPresentation(type = type, category = categoryId?.let(categoriesById::get))
    return RecentTransactionItem(
        id = id,
        type = type,
        amount = amount,
        title = presentation.title,
        iconKey = presentation.iconKey,
        colorArgb = presentation.colorArgb,
        accountSummary = formatRecentAccountSummary(accountsById),
        note = note,
        tagNames = tagIds.mapNotNull { tagsById[it]?.name },
        timeLabel = formatRecentTimeLabel(todayEpochDay = todayEpochDay, zoneId = zoneId),
        excludeFromStats = excludeFromStats,
    )
}

private data class RecentPresentation(
    val title: String,
    val iconKey: String,
    val colorArgb: Long,
)

private fun resolveRecentPresentation(
    type: TransactionType,
    category: Category?,
): RecentPresentation = when (type) {
    TransactionType.EXPENSE,
    TransactionType.INCOME,
    -> RecentPresentation(
        title = category?.name ?: if (type == TransactionType.EXPENSE) "支出" else "收入",
        iconKey = category?.iconKey ?: "other",
        colorArgb = category?.colorArgb ?: DEFAULT_TRANSFER_COLOR_ARGB,
    )
    TransactionType.TRANSFER -> RecentPresentation("转账", "refund", DEFAULT_TRANSFER_COLOR_ARGB)
    TransactionType.DEBT_REPAYMENT -> RecentPresentation("还信用卡/花呗", "reimbursement", DEFAULT_REPAYMENT_COLOR_ARGB)
    TransactionType.REFUND -> RecentPresentation(
        title = category?.let { "退款 · ${it.name}" } ?: "退款",
        iconKey = category?.iconKey ?: "refund",
        colorArgb = category?.colorArgb ?: DEFAULT_REPAYMENT_COLOR_ARGB,
    )
    TransactionType.BALANCE_ADJUSTMENT -> RecentPresentation("余额校准", "other", DEFAULT_TRANSFER_COLOR_ARGB)
}

private fun Transaction.formatRecentAccountSummary(accountsById: Map<Long, Account>): String {
    val sourceName = accountId?.let { accountsById[it]?.name }
    val targetName = targetAccountId?.let { accountsById[it]?.name }
    return if (type.requiresTargetAccount) {
        "${sourceName ?: "未选账户"} → ${targetName ?: "未选账户"}"
    } else {
        sourceName ?: "不关联账户"
    }
}

private fun Transaction.formatRecentTimeLabel(
    todayEpochDay: Long,
    zoneId: ZoneId,
): String {
    val zonedTime = Instant.ofEpochMilli(occurredAtEpochMillis).atZone(zoneId)
    val datePrefix = when (localDateEpochDay) {
        todayEpochDay -> "今天"
        todayEpochDay - 1L -> "昨天"
        else -> "%02d-%02d".format(zonedTime.monthValue, zonedTime.dayOfMonth)
    }
    return "$datePrefix %02d:%02d".format(zonedTime.hour, zonedTime.minute)
}

private const val DEFAULT_TRANSFER_COLOR_ARGB: Long = 0xFF3F6C94L
private const val DEFAULT_REPAYMENT_COLOR_ARGB: Long = 0xFF1F6E5CL
