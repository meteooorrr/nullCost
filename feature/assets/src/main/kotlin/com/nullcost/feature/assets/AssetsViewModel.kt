package com.nullcost.feature.assets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.ui.MoneyMaskFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for managing deposit/liability accounts, real-time net worth overview,
 * and manual balance calibration with pure-Kotlin DI.
 */
class AssetsViewModel(
    private val repository: AssetsRepository,
) : ViewModel() {
    private val interactionState = MutableStateFlow(AssetsInteractionState())

    init {
        viewModelScope.launch {
            repository.observeAllAccounts().collect { allAccounts ->
                interactionState.update { state ->
                    reconcileCalibrationWithAccounts(state = state, allAccounts = allAccounts)
                }
            }
        }
    }

    val uiState: StateFlow<AssetsUiState> = combine(
        repository.observeAllAccounts(),
        repository.observeActiveLoans(),
        interactionState,
    ) { allAccounts, activeLoans, local ->
        buildAssetsUiState(
            allAccounts = allAccounts,
            activeLoans = activeLoans,
            local = local,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AssetsUiState(),
    )

    fun openCreateDialog(initialType: AccountType = AccountType.BANK_CARD) {
        val spec = AccountTypeCatalog.specFor(initialType)
        interactionState.update {
            it.copy(
                calibration = null,
                editor = AccountEditorState(
                    type = initialType,
                    colorArgb = spec.defaultColorArgb,
                ),
            )
        }
    }

    fun openEditDialog(account: Account) {
        interactionState.update {
            it.copy(
                calibration = null,
                editor = AccountEditorState(
                    editingAccountId = account.id,
                    lockedPolarityIsLiability = account.isLiability,
                    existingBalance = account.balance,
                    name = account.name,
                    type = account.type,
                    creditLimitText = account.creditLimit?.formatYuan(withGrouping = false) ?: "",
                    billingDayText = account.billingDay?.toString() ?: "",
                    dueDayText = account.dueDay?.toString() ?: "",
                    includeInNetWorth = account.includeInNetWorth,
                    colorArgb = account.colorArgb,
                    hasCustomColor = true,
                    note = account.note,
                ),
            )
        }
    }

    fun dismissEditor() {
        interactionState.update { state ->
            if (state.editor?.isSaving == true) state else state.copy(editor = null)
        }
    }

    fun selectEditorType(type: AccountType) {
        interactionState.update { state ->
            val current = state.editor ?: return@update state
            val locked = current.lockedPolarityIsLiability
            if (locked != null && type.defaultIsLiability != locked) {
                return@update state
            }
            val polarityChanged = type.defaultIsLiability != current.type.defaultIsLiability
            val nextColor = if (current.hasCustomColor) {
                current.colorArgb
            } else {
                AccountTypeCatalog.specFor(type).defaultColorArgb
            }
            state.copy(
                editor = current.copy(
                    type = type,
                    colorArgb = nextColor,
                    isInitialBalanceNegative = if (polarityChanged) false else current.isInitialBalanceNegative,
                    errors = current.errors.copy(
                        creditLimitError = null,
                        billingDayError = null,
                        dueDayError = null,
                    ),
                    submitError = null,
                ),
            )
        }
    }

    fun setInitialBalanceNegative(isNegative: Boolean) {
        interactionState.update { state ->
            val current = state.editor ?: return@update state
            state.copy(
                editor = current.copy(
                    isInitialBalanceNegative = isNegative,
                    errors = current.errors.copy(balanceError = null),
                    submitError = null,
                ),
            )
        }
    }

    fun updateEditor(
        name: String? = null,
        initialBalanceText: String? = null,
        creditLimitText: String? = null,
        billingDayText: String? = null,
        dueDayText: String? = null,
        includeInNetWorth: Boolean? = null,
        colorArgb: Long? = null,
        note: String? = null,
    ) {
        interactionState.update { state ->
            val current = state.editor ?: return@update state
            val clearedErrors = current.errors.clearChanged(
                nameChanged = name != null,
                balanceChanged = initialBalanceText != null,
                creditLimitChanged = creditLimitText != null,
                billingDayChanged = billingDayText != null,
                dueDayChanged = dueDayText != null,
            )
            state.copy(
                editor = current.copy(
                    name = name ?: current.name,
                    initialBalanceText = initialBalanceText ?: current.initialBalanceText,
                    creditLimitText = creditLimitText ?: current.creditLimitText,
                    billingDayText = billingDayText ?: current.billingDayText,
                    dueDayText = dueDayText ?: current.dueDayText,
                    includeInNetWorth = includeInNetWorth ?: current.includeInNetWorth,
                    colorArgb = colorArgb ?: current.colorArgb,
                    hasCustomColor = current.hasCustomColor || colorArgb != null,
                    note = note ?: current.note,
                    errors = clearedErrors,
                    submitError = null,
                ),
            )
        }
    }

    fun saveEditor() {
        val current = interactionState.value.editor ?: return
        if (current.isSaving) return
        when (val validation = validateEditorSubmission(current)) {
            is AccountEditorSubmitValidation.InvalidFields -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(errors = validation.errors, submitError = null))
                }
            }

            is AccountEditorSubmitValidation.Failed -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(isSaving = false, submitError = validation.message))
                }
            }

            is AccountEditorSubmitValidation.Create -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(isSaving = true, submitError = null))
                }
                viewModelScope.launch {
                    runCatching { repository.createAccount(validation.draft) }.fold(
                        onSuccess = {
                            interactionState.update {
                                it.copy(
                                    editor = null,
                                    statusMessage = "已新增账户「${validation.draft.name}」",
                                )
                            }
                        },
                        onFailure = { error ->
                            interactionState.update { state ->
                                state.copy(
                                    editor = state.editor?.copy(
                                        isSaving = false,
                                        submitError = error.message ?: "保存账户失败",
                                    ),
                                )
                            }
                        },
                    )
                }
            }

            is AccountEditorSubmitValidation.Update -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(isSaving = true, submitError = null))
                }
                viewModelScope.launch {
                    runCatching { repository.updateAccount(validation.draft) }.fold(
                        onSuccess = {
                            interactionState.update {
                                it.copy(
                                    editor = null,
                                    statusMessage = "已更新账户「${validation.draft.name}」",
                                )
                            }
                        },
                        onFailure = { error ->
                            interactionState.update { state ->
                                state.copy(
                                    editor = state.editor?.copy(
                                        isSaving = false,
                                        submitError = error.message ?: "更新账户失败",
                                    ),
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    fun openCalibrationDialog(account: Account) {
        if (account.archived) return
        interactionState.update {
            it.copy(
                editor = null,
                calibration = BalanceCalibrationState(
                    accountId = account.id,
                    accountName = account.name,
                    accountType = account.type,
                    isLiability = account.isLiability,
                    currentBalance = account.balance,
                ),
            )
        }
    }

    fun openCalibrationFromEditor() {
        val currentEditor = interactionState.value.editor ?: return
        if (currentEditor.isSaving) return
        val editingId = currentEditor.editingAccountId ?: return
        val stateSnapshot = uiState.value
        val activeAccount = (stateSnapshot.assetAccounts + stateSnapshot.liabilityAccounts)
            .firstOrNull { it.id == editingId }
        if (activeAccount != null) {
            openCalibrationDialog(activeAccount)
        } else {
            val isArchived = stateSnapshot.archivedAccounts.any { it.id == editingId }
            interactionState.update {
                it.copy(
                    editor = null,
                    statusMessage = if (isArchived) {
                        "已归档账户请先恢复后再校准余额"
                    } else {
                        "未找到指定账户，无法校准余额"
                    },
                )
            }
        }
    }

    fun dismissCalibration() {
        interactionState.update { state ->
            if (state.calibration?.isSaving == true) state else state.copy(calibration = null)
        }
    }

    fun updateCalibration(
        targetBalanceText: String? = null,
        isTargetBalanceNegative: Boolean? = null,
        note: String? = null,
    ) {
        interactionState.update { state ->
            val current = state.calibration ?: return@update state
            val targetChanged = targetBalanceText != null || isTargetBalanceNegative != null
            val (resolvedText, resolvedNegative) = normalizeCalibrationInput(
                current = current,
                targetBalanceText = targetBalanceText,
                isTargetBalanceNegative = isTargetBalanceNegative,
            )
            state.copy(
                calibration = current.copy(
                    targetBalanceText = resolvedText,
                    isTargetBalanceNegative = resolvedNegative,
                    note = note ?: current.note,
                    errors = current.errors.copy(
                        targetBalanceError = if (targetChanged) null else current.errors.targetBalanceError,
                        noteError = if (note != null) null else current.errors.noteError,
                    ),
                    submitError = null,
                ),
            )
        }
    }

    fun saveCalibration() {
        val local = interactionState.value.calibration ?: return
        if (local.isSaving) return
        val live = uiState.value.calibration?.takeIf { it.accountId == local.accountId }
        val effective = local.copy(
            accountName = live?.accountName ?: local.accountName,
            accountType = live?.accountType ?: local.accountType,
            isLiability = live?.isLiability ?: local.isLiability,
            currentBalance = live?.currentBalance ?: local.currentBalance,
        )
        when (val validation = BalanceCalibrationFormValidator.validate(effective.toFormInput())) {
            is BalanceCalibrationValidationResult.Invalid -> {
                interactionState.update { state ->
                    state.copy(
                        calibration = state.calibration?.copy(
                            errors = validation.errors,
                            submitError = null,
                        ),
                    )
                }
            }

            is BalanceCalibrationValidationResult.Valid -> {
                var acquired = false
                interactionState.update { state ->
                    val current = state.calibration
                    if (current == null || current.isSaving || current.accountId != effective.accountId) {
                        state
                    } else {
                        acquired = true
                        state.copy(calibration = current.copy(isSaving = true, submitError = null))
                    }
                }
                if (!acquired) return
                viewModelScope.launch {
                    runCatching { repository.calibrateAccountBalance(validation.draft) }.fold(
                        onSuccess = { outcome ->
                            val formattedDelta = outcome.delta.formatYuan(
                                showSign = true,
                                currencySymbol = MoneyMaskFormatter.DEFAULT_CURRENCY_SYMBOL,
                                withGrouping = true,
                            )
                            interactionState.update {
                                it.copy(
                                    calibration = null,
                                    statusMessage = "已校准「${effective.accountName}」余额（差额 $formattedDelta）",
                                )
                            }
                        },
                        onFailure = { error ->
                            interactionState.update { state ->
                                state.copy(
                                    calibration = state.calibration?.copy(
                                        isSaving = false,
                                        submitError = error.message ?: "余额校准失败",
                                    ),
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    fun requestArchive(account: Account?) {
        interactionState.update { it.copy(pendingArchiveAccount = account) }
    }

    fun confirmArchive() {
        val target = interactionState.value.pendingArchiveAccount ?: return
        interactionState.update { it.copy(pendingArchiveAccount = null) }
        viewModelScope.launch {
            runCatching { repository.archiveAccount(target.id) }.fold(
                onSuccess = {
                    interactionState.update {
                        it.copy(statusMessage = "已归档账户「${target.name}」")
                    }
                },
                onFailure = { error ->
                    interactionState.update {
                        it.copy(statusMessage = error.message ?: "归档账户失败")
                    }
                },
            )
        }
    }

    fun restoreAccount(account: Account) {
        viewModelScope.launch {
            runCatching { repository.restoreAccount(account.id) }.fold(
                onSuccess = {
                    interactionState.update {
                        it.copy(statusMessage = "已恢复账户「${account.name}」")
                    }
                },
                onFailure = { error ->
                    interactionState.update {
                        it.copy(statusMessage = error.message ?: "恢复账户失败")
                    }
                },
            )
        }
    }

    fun toggleArchivedSection() {
        interactionState.update { it.copy(isArchivedExpanded = !it.isArchivedExpanded) }
    }

    fun clearStatusMessage() {
        interactionState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun factory(repository: AssetsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AssetsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return AssetsViewModel(repository = repository) as T
                }
            }
    }
}
