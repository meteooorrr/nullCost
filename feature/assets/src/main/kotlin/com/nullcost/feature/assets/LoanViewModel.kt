package com.nullcost.feature.assets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.ui.MoneyMaskFormatter
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for the Lending & Borrowing Ledger (`借出` / `借入`) with incremental repayment
 * settlement, optional linked account cashflow, soft-delete/restore, and double-tap guards.
 */
class LoanViewModel(
    private val repository: LoanRepository,
    private val todayEpochDayProvider: () -> Long = { LocalDate.now().toEpochDay() },
) : ViewModel() {
    private val interactionState = MutableStateFlow(LoanInteractionState())
    private val editorSaveInFlight = AtomicBoolean(false)
    private val repaymentSaveInFlight = AtomicBoolean(false)
    private val deleteInFlight = AtomicBoolean(false)
    private val restoreInFlight = AtomicBoolean(false)

    init {
        viewModelScope.launch {
            repository.observeActiveLoans().collect { activeLoans ->
                interactionState.update { state ->
                    reconcileLoanDialogsWithActiveLoans(state = state, activeLoans = activeLoans)
                }
            }
        }
        viewModelScope.launch {
            repository.observeAllAccounts().collect { allAccounts ->
                interactionState.update { state ->
                    reconcileLoanDialogsWithAccounts(state = state, allAccounts = allAccounts)
                }
            }
        }
    }

    val uiState: StateFlow<LoanUiState> = combine(
        repository.observeActiveLoans(),
        repository.observeDeletedLoans(),
        repository.observeAllRepayments(),
        repository.observeAllAccounts(),
        interactionState,
    ) { activeLoans, deletedLoans, allRepayments, allAccounts, local ->
        buildLoanUiState(
            activeLoans = activeLoans,
            deletedLoans = deletedLoans,
            allRepayments = allRepayments,
            allAccounts = allAccounts,
            local = local,
            todayEpochDay = todayEpochDayProvider(),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LoanUiState(),
    )

    fun selectFilter(filter: LoanDirectionFilter) {
        interactionState.update { it.copy(filter = filter) }
    }

    fun openCreateDialog(initialDirection: LoanDirection = LoanDirection.LEND) {
        val defaultDirection = when (interactionState.value.filter) {
            LoanDirectionFilter.BORROW -> LoanDirection.BORROW
            LoanDirectionFilter.LEND -> LoanDirection.LEND
            LoanDirectionFilter.ALL -> initialDirection
        }
        interactionState.update {
            it.copy(
                repaymentDialog = null,
                editor = LoanEditorState(
                    direction = defaultDirection,
                    occurredDateEpochDay = todayEpochDayProvider(),
                ),
            )
        }
    }

    fun openEditDialog(loan: LoanRecord) {
        if (loan.isDeleted) return
        interactionState.update {
            it.copy(
                repaymentDialog = null,
                editor = LoanEditorState(
                    editingLoanId = loan.id,
                    direction = loan.direction,
                    existingPrincipal = loan.principal,
                    existingRepaidAmount = loan.repaidAmount,
                    counterparty = loan.counterparty,
                    occurredDateEpochDay = loan.occurredDateEpochDay,
                    dueDateEpochDay = loan.dueDateEpochDay,
                    selectedAccountId = loan.accountId,
                    note = loan.note,
                ),
            )
        }
    }

    fun dismissEditor() {
        interactionState.update { state ->
            if (state.editor?.isSaving == true) state else state.copy(editor = null)
        }
    }

    @Suppress("LongParameterList")
    fun updateEditor(
        direction: LoanDirection? = null,
        counterparty: String? = null,
        principalText: String? = null,
        occurredDateEpochDay: Long? = null,
        dueDateEpochDay: Long? = null,
        clearDueDate: Boolean = false,
        accountId: Long? = null,
        clearAccount: Boolean = false,
        note: String? = null,
    ) {
        interactionState.update { state ->
            val current = state.editor ?: return@update state
            if (current.isSaving) return@update state
            state.copy(
                editor = applyLoanEditorUpdate(
                    current = current,
                    direction = direction,
                    counterparty = counterparty,
                    principalText = principalText,
                    occurredDateEpochDay = occurredDateEpochDay,
                    dueDateEpochDay = dueDateEpochDay,
                    clearDueDate = clearDueDate,
                    accountId = accountId,
                    clearAccount = clearAccount,
                    note = note,
                ),
            )
        }
    }

    fun saveEditor() {
        val current = interactionState.value.editor ?: return
        if (current.isSaving) return
        when (val validation = validateLoanEditorSubmission(current)) {
            is LoanEditorSubmitValidation.InvalidFields -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(errors = validation.errors, submitError = null))
                }
            }

            is LoanEditorSubmitValidation.Failed -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(isSaving = false, submitError = validation.message))
                }
            }

            is LoanEditorSubmitValidation.Create -> {
                val directionLabel = loanDirectionLabel(validation.draft.direction)
                launchEditorSave(
                    editingLoanId = null,
                    successMessage = "已新增${directionLabel}记录「${validation.draft.counterparty}」",
                    fallbackError = "保存借支记录失败",
                ) {
                    repository.createLoan(validation.draft)
                }
            }

            is LoanEditorSubmitValidation.Update -> launchEditorSave(
                editingLoanId = validation.draft.id,
                successMessage = "已更新借支记录「${validation.draft.counterparty}」",
                fallbackError = "更新借支记录失败",
            ) {
                repository.updateLoan(validation.draft)
            }
        }
    }

    fun openRepaymentDialog(loan: LoanRecord) {
        if (loan.isDeleted || loan.settled) return
        val activeAccountIds = uiState.value.availableAccounts.mapTo(HashSet()) { it.id }
        val defaultAccountId = loan.accountId?.takeIf { it in activeAccountIds }
        interactionState.update {
            it.copy(
                editor = null,
                detailLoanId = null,
                repaymentDialog = LoanRepaymentDialogState(
                    loanId = loan.id,
                    direction = loan.direction,
                    counterparty = loan.counterparty,
                    principal = loan.principal,
                    repaidAmount = loan.repaidAmount,
                    remainingAmount = loan.remainingAmount,
                    repaidDateEpochDay = todayEpochDayProvider(),
                    selectedAccountId = defaultAccountId,
                ),
            )
        }
    }

    fun dismissRepaymentDialog() {
        interactionState.update { state ->
            if (state.repaymentDialog?.isSaving == true) state else state.copy(repaymentDialog = null)
        }
    }

    fun updateRepaymentDialog(
        amountText: String? = null,
        settleInFull: Boolean? = null,
        repaidDateEpochDay: Long? = null,
        accountId: Long? = null,
        clearAccount: Boolean = false,
        note: String? = null,
    ) {
        interactionState.update { state ->
            val current = state.repaymentDialog ?: return@update state
            if (current.isSaving) return@update state
            state.copy(
                repaymentDialog = applyLoanRepaymentUpdate(
                    current = current,
                    amountText = amountText,
                    settleInFull = settleInFull,
                    repaidDateEpochDay = repaidDateEpochDay,
                    accountId = accountId,
                    clearAccount = clearAccount,
                    note = note,
                ),
            )
        }
    }

    fun saveRepayment() {
        val local = interactionState.value.repaymentDialog ?: return
        if (local.isSaving) return
        val live = uiState.value.repaymentDialog?.takeIf { it.loanId == local.loanId } ?: local
        val effective = local.copy(
            counterparty = live.counterparty,
            principal = live.principal,
            repaidAmount = live.repaidAmount,
            remainingAmount = live.remainingAmount,
        )
        when (val validation = LoanFormValidator.validateRepayment(effective.toRepaymentInput())) {
            is LoanRepaymentValidationResult.Invalid -> {
                interactionState.update { state ->
                    state.copy(
                        repaymentDialog = state.repaymentDialog?.copy(
                            errors = validation.errors,
                            submitError = null,
                        ),
                    )
                }
            }

            is LoanRepaymentValidationResult.Valid -> {
                if (!repaymentSaveInFlight.compareAndSet(false, true)) return
                interactionState.update { state ->
                    state.copy(repaymentDialog = state.repaymentDialog?.copy(isSaving = true, submitError = null))
                }
                viewModelScope.launch {
                    try {
                        val outcome = repository.recordRepayment(validation.draft)
                        val message = formatRepaymentSuccessMessage(effective.counterparty, outcome)
                        interactionState.update {
                            it.copy(repaymentDialog = null).withStatusMessage(message)
                        }
                    } catch (error: IllegalArgumentException) {
                        val message = error.message ?: "登记核销失败"
                        val stale = isLoanMissingDeletedOrSettled(repository, effective.loanId)
                        interactionState.update { applyRepaymentFailureState(it, message, closeStaleDialog = stale) }
                    } catch (error: IllegalStateException) {
                        val message = error.message ?: "登记核销失败"
                        val stale = isLoanMissingDeletedOrSettled(repository, effective.loanId)
                        interactionState.update { applyRepaymentFailureState(it, message, closeStaleDialog = stale) }
                    } finally {
                        repaymentSaveInFlight.set(false)
                    }
                }
            }
        }
    }

    fun openDetail(loanId: Long) {
        interactionState.update { it.copy(detailLoanId = loanId) }
    }

    fun dismissDetail() {
        interactionState.update { it.copy(detailLoanId = null) }
    }

    fun requestSoftDelete(loan: LoanRecord?) {
        interactionState.update { it.copy(pendingDeleteLoan = loan) }
    }

    fun confirmSoftDelete() {
        val target = interactionState.value.pendingDeleteLoan ?: return
        if (!deleteInFlight.compareAndSet(false, true)) return
        interactionState.update { state ->
            state.copy(
                pendingDeleteLoan = null,
                detailLoanId = if (state.detailLoanId == target.id) null else state.detailLoanId,
            )
        }
        viewModelScope.launch {
            try {
                repository.softDeleteLoan(target.id)
                interactionState.update {
                    it.withStatusMessage("已移除「${target.counterparty}」借支记录，可在已移除列表中恢复")
                }
            } catch (error: IllegalArgumentException) {
                interactionState.update {
                    it.withStatusMessage(error.message ?: "移除借支记录失败")
                }
            } catch (error: IllegalStateException) {
                interactionState.update {
                    it.withStatusMessage(error.message ?: "移除借支记录失败")
                }
            } finally {
                deleteInFlight.set(false)
            }
        }
    }

    fun restoreLoan(loan: LoanRecord) {
        if (!restoreInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                repository.restoreLoan(loan.id)
                interactionState.update {
                    it.withStatusMessage("已恢复「${loan.counterparty}」借支记录")
                }
            } catch (error: IllegalArgumentException) {
                interactionState.update {
                    it.withStatusMessage(error.message ?: "恢复借支记录失败")
                }
            } catch (error: IllegalStateException) {
                interactionState.update {
                    it.withStatusMessage(error.message ?: "恢复借支记录失败")
                }
            } finally {
                restoreInFlight.set(false)
            }
        }
    }

    fun toggleSettledSection() {
        interactionState.update { it.copy(isSettledExpanded = !it.isSettledExpanded) }
    }

    fun toggleDeletedSection() {
        interactionState.update { it.copy(isDeletedExpanded = !it.isDeletedExpanded) }
    }

    fun clearStatusMessage(expectedId: Long? = null) {
        interactionState.update { state ->
            if (expectedId == null || state.statusMessageId == expectedId) {
                state.copy(statusMessage = null)
            } else {
                state
            }
        }
    }

    private fun launchEditorSave(
        editingLoanId: Long?,
        successMessage: String,
        fallbackError: String,
        action: suspend () -> Unit,
    ) {
        if (!editorSaveInFlight.compareAndSet(false, true)) return
        interactionState.update { state ->
            state.copy(editor = state.editor?.copy(isSaving = true, submitError = null))
        }
        viewModelScope.launch {
            try {
                action()
                interactionState.update {
                    it.copy(editor = null).withStatusMessage(successMessage)
                }
            } catch (error: IllegalArgumentException) {
                val message = error.message ?: fallbackError
                val stale = editingLoanId != null && isLoanMissingOrDeleted(repository, editingLoanId)
                interactionState.update { applyEditorFailureState(it, message, closeStaleDialog = stale) }
            } catch (error: IllegalStateException) {
                val message = error.message ?: fallbackError
                val stale = editingLoanId != null && isLoanMissingOrDeleted(repository, editingLoanId)
                interactionState.update { applyEditorFailureState(it, message, closeStaleDialog = stale) }
            } finally {
                editorSaveInFlight.set(false)
            }
        }
    }

    companion object {
        fun factory(
            repository: LoanRepository,
            todayEpochDayProvider: () -> Long = { LocalDate.now().toEpochDay() },
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(LoanViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return LoanViewModel(
                        repository = repository,
                        todayEpochDayProvider = todayEpochDayProvider,
                    ) as T
                }
            }
    }
}

private suspend fun isLoanMissingOrDeleted(
    repository: LoanRepository,
    loanId: Long,
): Boolean {
    val latest = runCatching { repository.getLoanById(loanId) }.getOrNull()
    return latest == null || latest.isDeleted
}

private suspend fun isLoanMissingDeletedOrSettled(
    repository: LoanRepository,
    loanId: Long,
): Boolean {
    val latest = runCatching { repository.getLoanById(loanId) }.getOrNull()
    return latest == null || latest.isDeleted || latest.settled
}

private fun applyEditorFailureState(
    state: LoanInteractionState,
    message: String,
    closeStaleDialog: Boolean,
): LoanInteractionState = if (closeStaleDialog) {
    state.copy(editor = null).withStatusMessage(message)
} else {
    state.copy(editor = state.editor?.copy(isSaving = false, submitError = message))
}

private fun applyRepaymentFailureState(
    state: LoanInteractionState,
    message: String,
    closeStaleDialog: Boolean,
): LoanInteractionState = if (closeStaleDialog) {
    state.copy(repaymentDialog = null).withStatusMessage(message)
} else {
    state.copy(repaymentDialog = state.repaymentDialog?.copy(isSaving = false, submitError = message))
}

private fun formatRepaymentSuccessMessage(
    counterparty: String,
    outcome: LoanRepaymentResult,
): String {
    val amountText = outcome.amount.formatYuan(
        currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
        withGrouping = true,
    )
    return if (outcome.settled) {
        "已核销「$counterparty」$amountText，该借支已结清"
    } else {
        val remainingText = outcome.remainingAmount.formatYuan(
            currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
            withGrouping = true,
        )
        "已核销「$counterparty」$amountText（剩余 $remainingText）"
    }
}

internal fun loanDirectionLabel(direction: LoanDirection): String = when (direction) {
    LoanDirection.LEND -> "借出"
    LoanDirection.BORROW -> "借入"
}
