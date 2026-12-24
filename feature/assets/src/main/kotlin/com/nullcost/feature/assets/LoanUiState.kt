package com.nullcost.feature.assets

import com.nullcost.core.model.Account
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.model.LoanRepayment
import com.nullcost.core.model.Money
import com.nullcost.core.model.SavingsPlanProgress
import com.nullcost.core.model.sumOfMoney

enum class LoanDirectionFilter {
    ALL,
    LEND,
    BORROW,
}

/**
 * UI projection pairing a [LoanRepayment] installment with its resolved linked account name.
 */
data class LoanRepaymentItemUiModel(
    val repayment: LoanRepayment,
    val linkedAccountName: String?,
    val linkedAccountArchived: Boolean,
)

/**
 * UI projection pairing a [LoanRecord] with its repayment installments, exact integer progress,
 * overdue status, and resolved linked account metadata.
 */
data class LoanItemUiModel(
    val loan: LoanRecord,
    val repayments: List<LoanRepaymentItemUiModel>,
    val linkedAccountName: String?,
    val linkedAccountArchived: Boolean,
    val progressBasisPoints: Int,
    val isOverdue: Boolean,
    val overdueDays: Long,
    val isDueToday: Boolean,
) {
    val remainingAmount: Money
        get() = loan.remainingAmount

    val installmentCount: Int
        get() = repayments.size
}

/**
 * Dialog state for creating or editing a lending/borrowing record.
 */
data class LoanEditorState(
    val editingLoanId: Long? = null,
    val direction: LoanDirection = LoanDirection.LEND,
    val existingPrincipal: Money? = null,
    val existingRepaidAmount: Money = Money.ZERO,
    val counterparty: String = "",
    val principalText: String = "",
    val occurredDateEpochDay: Long,
    val dueDateEpochDay: Long? = null,
    val selectedAccountId: Long? = null,
    val note: String = "",
    val errors: LoanFieldErrors = LoanFieldErrors(),
    val submitError: String? = null,
    val isSaving: Boolean = false,
) {
    val isEditing: Boolean
        get() = editingLoanId != null

    fun toCreateInput(): LoanCreateInput = LoanCreateInput(
        direction = direction,
        counterparty = counterparty,
        principalText = principalText,
        occurredDateEpochDay = occurredDateEpochDay,
        dueDateEpochDay = dueDateEpochDay,
        accountId = selectedAccountId,
        note = note,
    )

    fun toUpdateInput(loanId: Long): LoanUpdateInput = LoanUpdateInput(
        loanId = loanId,
        counterparty = counterparty,
        occurredDateEpochDay = occurredDateEpochDay,
        dueDateEpochDay = dueDateEpochDay,
        note = note,
    )
}

/**
 * Dialog state for recording a partial or full repayment against an active unsettled loan.
 */
data class LoanRepaymentDialogState(
    val loanId: Long,
    val direction: LoanDirection,
    val counterparty: String,
    val principal: Money,
    val repaidAmount: Money,
    val remainingAmount: Money,
    val amountText: String = "",
    val settleInFull: Boolean = false,
    val repaidDateEpochDay: Long,
    val selectedAccountId: Long? = null,
    val note: String = "",
    val errors: LoanRepaymentFieldErrors = LoanRepaymentFieldErrors(),
    val submitError: String? = null,
    val isSaving: Boolean = false,
) {
    fun toRepaymentInput(): LoanRepaymentInput = LoanRepaymentInput(
        loanId = loanId,
        remainingAmount = remainingAmount,
        amountText = amountText,
        settleInFull = settleInFull,
        repaidDateEpochDay = repaidDateEpochDay,
        accountId = selectedAccountId,
        note = note,
    )
}

/**
 * Immutable UI state for the Lending & Borrowing Ledger tab inside `:feature:assets`.
 */
data class LoanUiState(
    val isLoading: Boolean = true,
    val filter: LoanDirectionFilter = LoanDirectionFilter.ALL,
    val unsettledLendLoans: List<LoanItemUiModel> = emptyList(),
    val unsettledBorrowLoans: List<LoanItemUiModel> = emptyList(),
    val settledLoans: List<LoanItemUiModel> = emptyList(),
    val deletedLoans: List<LoanItemUiModel> = emptyList(),
    val unsettledLendTotal: Money = Money.ZERO,
    val unsettledBorrowTotal: Money = Money.ZERO,
    val availableAccounts: List<Account> = emptyList(),
    val isSettledExpanded: Boolean = false,
    val isDeletedExpanded: Boolean = false,
    val editor: LoanEditorState? = null,
    val repaymentDialog: LoanRepaymentDialogState? = null,
    val detailLoan: LoanItemUiModel? = null,
    val pendingDeleteLoan: LoanRecord? = null,
    val statusMessage: String? = null,
    val statusMessageId: Long = 0L,
) {
    val activeUnsettledCount: Int
        get() = unsettledLendLoans.size + unsettledBorrowLoans.size

    val visibleUnsettledLendLoans: List<LoanItemUiModel>
        get() = if (filter == LoanDirectionFilter.BORROW) emptyList() else unsettledLendLoans

    val visibleUnsettledBorrowLoans: List<LoanItemUiModel>
        get() = if (filter == LoanDirectionFilter.LEND) emptyList() else unsettledBorrowLoans

    val visibleSettledLoans: List<LoanItemUiModel>
        get() = when (filter) {
            LoanDirectionFilter.ALL -> settledLoans
            LoanDirectionFilter.LEND -> settledLoans.filter { it.loan.direction == LoanDirection.LEND }
            LoanDirectionFilter.BORROW -> settledLoans.filter { it.loan.direction == LoanDirection.BORROW }
        }

    val hasAnyActiveUnsettledLoans: Boolean
        get() = activeUnsettledCount > 0

    val hasVisibleUnsettledLoans: Boolean
        get() = visibleUnsettledLendLoans.isNotEmpty() || visibleUnsettledBorrowLoans.isNotEmpty()
}

internal data class LoanInteractionState(
    val filter: LoanDirectionFilter = LoanDirectionFilter.ALL,
    val isSettledExpanded: Boolean = false,
    val isDeletedExpanded: Boolean = false,
    val editor: LoanEditorState? = null,
    val repaymentDialog: LoanRepaymentDialogState? = null,
    val detailLoanId: Long? = null,
    val pendingDeleteLoan: LoanRecord? = null,
    val statusMessage: String? = null,
    val statusMessageId: Long = 0L,
)

internal fun LoanInteractionState.withStatusMessage(message: String): LoanInteractionState = copy(
    statusMessage = message,
    statusMessageId = statusMessageId + 1L,
)

internal sealed interface LoanEditorSubmitValidation {
    data class Create(val draft: LoanCreateDraft) : LoanEditorSubmitValidation
    data class Update(val draft: LoanUpdateDraft) : LoanEditorSubmitValidation
    data class InvalidFields(val errors: LoanFieldErrors) : LoanEditorSubmitValidation
    data class Failed(val message: String) : LoanEditorSubmitValidation
}

internal fun computeLoanProgressBasisPoints(
    repaidCents: Long,
    principalCents: Long,
): Int {
    val maxBps = SavingsPlanProgress.MAX_BASIS_POINTS
    return when {
        principalCents <= 0L || repaidCents <= 0L -> 0
        repaidCents >= principalCents -> maxBps
        else -> {
            val maxBpsLong = maxBps.toLong()
            val scaled = if (repaidCents <= Long.MAX_VALUE / maxBpsLong) {
                (repaidCents * maxBpsLong) / principalCents
            } else {
                ((repaidCents / principalCents) * maxBpsLong) +
                    (((repaidCents % principalCents) * maxBpsLong) / principalCents)
            }
            scaled.coerceIn(0L, maxBpsLong).toInt()
        }
    }
}

internal fun validateLoanEditorSubmission(editor: LoanEditorState): LoanEditorSubmitValidation {
    val editingId = editor.editingLoanId
    return if (editingId == null) {
        runCatching { LoanFormValidator.validateForCreate(editor.toCreateInput()) }.fold(
            onSuccess = { result ->
                when (result) {
                    is LoanCreateValidationResult.Valid -> LoanEditorSubmitValidation.Create(result.draft)
                    is LoanCreateValidationResult.Invalid -> LoanEditorSubmitValidation.InvalidFields(result.errors)
                }
            },
            onFailure = { error ->
                LoanEditorSubmitValidation.Failed(error.message ?: "保存借支记录失败")
            },
        )
    } else {
        runCatching { LoanFormValidator.validateForUpdate(editor.toUpdateInput(editingId)) }.fold(
            onSuccess = { result ->
                when (result) {
                    is LoanUpdateValidationResult.Valid -> LoanEditorSubmitValidation.Update(result.draft)
                    is LoanUpdateValidationResult.Invalid -> LoanEditorSubmitValidation.InvalidFields(result.errors)
                }
            },
            onFailure = { error ->
                LoanEditorSubmitValidation.Failed(error.message ?: "更新借支记录失败")
            },
        )
    }
}

internal fun LoanFieldErrors.clearChanged(
    counterpartyChanged: Boolean = false,
    principalChanged: Boolean = false,
    occurredDateChanged: Boolean = false,
    dueDateChanged: Boolean = false,
    noteChanged: Boolean = false,
): LoanFieldErrors = copy(
    counterpartyError = if (counterpartyChanged) null else counterpartyError,
    principalError = if (principalChanged) null else principalError,
    occurredDateError = if (occurredDateChanged) null else occurredDateError,
    dueDateError = if (dueDateChanged || occurredDateChanged) null else dueDateError,
    noteError = if (noteChanged) null else noteError,
)

internal fun reconcileLoanDialogsWithActiveLoans(
    state: LoanInteractionState,
    activeLoans: List<LoanRecord>,
): LoanInteractionState {
    val activeById = activeLoans.associateBy { it.id }
    val afterRepayment = reconcileRepaymentDialog(state, activeById)
    val afterEditor = reconcileEditorDialog(afterRepayment, activeById)
    return reconcilePendingDeleteLoan(afterEditor, activeById)
}

private fun reconcileRepaymentDialog(
    state: LoanInteractionState,
    activeById: Map<Long, LoanRecord>,
): LoanInteractionState {
    val openRepayment = state.repaymentDialog ?: return state
    if (openRepayment.isSaving) return state
    val live = activeById[openRepayment.loanId]
    return when {
        live == null -> state.copy(repaymentDialog = null)
            .withStatusMessage("该借支记录已移除，已关闭核销窗口")
        live.settled -> state.copy(repaymentDialog = null)
            .withStatusMessage("该借支已结清，已关闭核销窗口")
        live.repaidAmount != openRepayment.repaidAmount ||
            live.counterparty != openRepayment.counterparty -> state.copy(
            repaymentDialog = openRepayment.copy(
                counterparty = live.counterparty,
                principal = live.principal,
                repaidAmount = live.repaidAmount,
                remainingAmount = live.remainingAmount,
                errors = openRepayment.errors.copy(amountError = null),
                submitError = null,
            ),
        )
        else -> state
    }
}

private fun reconcileEditorDialog(
    state: LoanInteractionState,
    activeById: Map<Long, LoanRecord>,
): LoanInteractionState {
    val openEditor = state.editor ?: return state
    if (!openEditor.isEditing || openEditor.isSaving) return state
    val live = openEditor.editingLoanId?.let { activeById[it] }
    return if (live == null) {
        state.copy(editor = null).withStatusMessage("该借支记录已移除，已关闭编辑窗口")
    } else {
        state
    }
}

private fun reconcilePendingDeleteLoan(
    state: LoanInteractionState,
    activeById: Map<Long, LoanRecord>,
): LoanInteractionState {
    val pending = state.pendingDeleteLoan ?: return state
    return if (activeById[pending.id] == null) {
        state.copy(pendingDeleteLoan = null).withStatusMessage("该借支记录已移除")
    } else {
        state
    }
}

internal fun reconcileLoanDialogsWithAccounts(
    state: LoanInteractionState,
    allAccounts: List<Account>,
): LoanInteractionState {
    val activeAccountIds = allAccounts.asSequence().filterNot { it.archived }.mapTo(HashSet()) { it.id }
    val staleNotice = "原联动账户已归档或不存在，已切换为不联动账户"
    var next = state

    val openEditor = next.editor
    if (openEditor != null && !openEditor.isEditing && !openEditor.isSaving) {
        val selected = openEditor.selectedAccountId
        if (selected != null && selected !in activeAccountIds) {
            next = next.copy(editor = openEditor.copy(selectedAccountId = null, submitError = staleNotice))
        }
    }

    val openRepayment = next.repaymentDialog
    if (openRepayment != null && !openRepayment.isSaving) {
        val selected = openRepayment.selectedAccountId
        if (selected != null && selected !in activeAccountIds) {
            next = next.copy(
                repaymentDialog = openRepayment.copy(selectedAccountId = null, submitError = staleNotice),
            )
        }
    }

    return next
}

internal fun buildLoanUiState(
    activeLoans: List<LoanRecord>,
    deletedLoans: List<LoanRecord>,
    allRepayments: List<LoanRepayment>,
    allAccounts: List<Account>,
    local: LoanInteractionState,
    todayEpochDay: Long,
): LoanUiState {
    val accountsById = allAccounts.associateBy { it.id }
    val availableAccounts = allAccounts.filterNot { it.archived }
    val repaymentsByLoanId = allRepayments.groupBy { it.loanId }

    val activeItems = activeLoans.map { loan ->
        buildLoanItemUiModel(loan, repaymentsByLoanId[loan.id].orEmpty(), accountsById, todayEpochDay)
    }
    val deletedItems = deletedLoans.map { loan ->
        buildLoanItemUiModel(loan, repaymentsByLoanId[loan.id].orEmpty(), accountsById, todayEpochDay)
    }
    val unsettledItems = activeItems.filterNot { it.loan.settled }
    val unsettledLend = unsettledItems.filter { it.loan.direction == LoanDirection.LEND }
    val unsettledBorrow = unsettledItems.filter { it.loan.direction == LoanDirection.BORROW }
    val settledItems = activeItems.filter { it.loan.settled }

    val allItemsById = (activeItems + deletedItems).associateBy { it.loan.id }
    val liveDetail = local.detailLoanId?.let { allItemsById[it] }
    val liveRepaymentDialog = resolveLiveRepaymentDialog(local.repaymentDialog, activeItems)

    return LoanUiState(
        isLoading = false,
        filter = local.filter,
        unsettledLendLoans = unsettledLend,
        unsettledBorrowLoans = unsettledBorrow,
        settledLoans = settledItems,
        deletedLoans = deletedItems,
        unsettledLendTotal = unsettledLend.sumOfMoney { it.remainingAmount },
        unsettledBorrowTotal = unsettledBorrow.sumOfMoney { it.remainingAmount },
        availableAccounts = availableAccounts,
        isSettledExpanded = local.isSettledExpanded,
        isDeletedExpanded = local.isDeletedExpanded,
        editor = local.editor,
        repaymentDialog = liveRepaymentDialog,
        detailLoan = liveDetail,
        pendingDeleteLoan = local.pendingDeleteLoan,
        statusMessage = local.statusMessage,
        statusMessageId = local.statusMessageId,
    )
}

private fun buildLoanItemUiModel(
    loan: LoanRecord,
    repayments: List<LoanRepayment>,
    accountsById: Map<Long, Account>,
    todayEpochDay: Long,
): LoanItemUiModel {
    val loanAccount = loan.accountId?.let { accountsById[it] }
    val repaymentModels = repayments.map { repayment ->
        val repAccount = repayment.accountId?.let { accountsById[it] }
        LoanRepaymentItemUiModel(
            repayment = repayment,
            linkedAccountName = repAccount?.name,
            linkedAccountArchived = repAccount?.archived == true,
        )
    }
    val dueDay = loan.dueDateEpochDay
    val isActiveUnsettled = !loan.settled && !loan.isDeleted
    val isOverdue = isActiveUnsettled && dueDay != null && todayEpochDay > dueDay
    val overdueDays = if (isOverdue) (todayEpochDay - dueDay).coerceAtLeast(1L) else 0L
    val isDueToday = isActiveUnsettled && dueDay != null && todayEpochDay == dueDay
    val progressBps = if (loan.settled) {
        SavingsPlanProgress.MAX_BASIS_POINTS
    } else {
        computeLoanProgressBasisPoints(loan.repaidAmount.cents, loan.principal.cents)
    }
    return LoanItemUiModel(
        loan = loan,
        repayments = repaymentModels,
        linkedAccountName = loanAccount?.name,
        linkedAccountArchived = loanAccount?.archived == true,
        progressBasisPoints = progressBps,
        isOverdue = isOverdue,
        overdueDays = overdueDays,
        isDueToday = isDueToday,
    )
}

private fun resolveLiveRepaymentDialog(
    dialog: LoanRepaymentDialogState?,
    activeItems: List<LoanItemUiModel>,
): LoanRepaymentDialogState? {
    if (dialog == null) return null
    val live = activeItems.firstOrNull { it.loan.id == dialog.loanId }?.loan
    return when {
        live != null && !live.settled -> dialog.copy(
            counterparty = live.counterparty,
            principal = live.principal,
            repaidAmount = live.repaidAmount,
            remainingAmount = live.remainingAmount,
        )
        dialog.isSaving -> dialog
        else -> null
    }
}

@Suppress("LongParameterList")
internal fun applyLoanEditorUpdate(
    current: LoanEditorState,
    direction: LoanDirection?,
    counterparty: String?,
    principalText: String?,
    occurredDateEpochDay: Long?,
    dueDateEpochDay: Long?,
    clearDueDate: Boolean,
    accountId: Long?,
    clearAccount: Boolean,
    note: String?,
): LoanEditorState {
    val nextDueDate = if (clearDueDate) null else (dueDateEpochDay ?: current.dueDateEpochDay)
    val mutableFields = resolveCreateOnlyEditorFields(
        current = current,
        direction = direction,
        principalText = principalText,
        accountId = accountId,
        clearAccount = clearAccount,
    )
    return current.copy(
        direction = mutableFields.first,
        counterparty = counterparty ?: current.counterparty,
        principalText = mutableFields.second,
        occurredDateEpochDay = occurredDateEpochDay ?: current.occurredDateEpochDay,
        dueDateEpochDay = nextDueDate,
        selectedAccountId = mutableFields.third,
        note = note ?: current.note,
        errors = current.errors.clearChanged(
            counterpartyChanged = counterparty != null,
            principalChanged = principalText != null,
            occurredDateChanged = occurredDateEpochDay != null,
            dueDateChanged = dueDateEpochDay != null || clearDueDate,
            noteChanged = note != null,
        ),
        submitError = null,
    )
}

private fun resolveCreateOnlyEditorFields(
    current: LoanEditorState,
    direction: LoanDirection?,
    principalText: String?,
    accountId: Long?,
    clearAccount: Boolean,
): Triple<LoanDirection, String, Long?> = if (current.isEditing) {
    Triple(current.direction, current.principalText, current.selectedAccountId)
} else {
    val nextAccountId = if (clearAccount) null else (accountId ?: current.selectedAccountId)
    Triple(direction ?: current.direction, principalText ?: current.principalText, nextAccountId)
}

internal fun applyLoanRepaymentUpdate(
    current: LoanRepaymentDialogState,
    amountText: String?,
    settleInFull: Boolean?,
    repaidDateEpochDay: Long?,
    accountId: Long?,
    clearAccount: Boolean,
    note: String?,
): LoanRepaymentDialogState {
    val nextSettle = settleInFull ?: current.settleInFull
    val nextAmount = if (nextSettle && settleInFull == true) "" else (amountText ?: current.amountText)
    val nextAccount = if (clearAccount) null else (accountId ?: current.selectedAccountId)
    val amountChanged = amountText != null || settleInFull != null
    return current.copy(
        amountText = nextAmount,
        settleInFull = nextSettle,
        repaidDateEpochDay = repaidDateEpochDay ?: current.repaidDateEpochDay,
        selectedAccountId = nextAccount,
        note = note ?: current.note,
        errors = current.errors.copy(
            amountError = if (amountChanged) null else current.errors.amountError,
            repaidDateError = if (repaidDateEpochDay != null) null else current.errors.repaidDateError,
            noteError = if (note != null) null else current.errors.noteError,
        ),
        submitError = null,
    )
}
