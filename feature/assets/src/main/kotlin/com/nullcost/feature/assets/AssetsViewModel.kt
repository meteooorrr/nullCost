package com.nullcost.feature.assets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.sumOfMoney
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Dialog state for creating or editing a deposit or liability account.
 */
data class AccountEditorState(
    val editingAccountId: Long? = null,
    val lockedPolarityIsLiability: Boolean? = null,
    val existingBalance: Money = Money.ZERO,
    val name: String = "",
    val type: AccountType = AccountType.BANK_CARD,
    val initialBalanceText: String = "",
    val isInitialBalanceNegative: Boolean = false,
    val creditLimitText: String = "",
    val billingDayText: String = "",
    val dueDayText: String = "",
    val includeInNetWorth: Boolean = true,
    val colorArgb: Long = AccountTypeCatalog.specFor(AccountType.BANK_CARD).defaultColorArgb,
    val hasCustomColor: Boolean = false,
    val note: String = "",
    val errors: AccountFieldErrors = AccountFieldErrors(),
    val submitError: String? = null,
    val isSaving: Boolean = false,
) {
    val isEditing: Boolean
        get() = editingAccountId != null

    val isLiability: Boolean
        get() = lockedPolarityIsLiability ?: type.defaultIsLiability

    fun toFormInput(): AccountFormInput = AccountFormInput(
        name = name,
        type = type,
        initialBalanceText = initialBalanceText,
        creditLimitText = creditLimitText,
        billingDayText = billingDayText,
        dueDayText = dueDayText,
        includeInNetWorth = includeInNetWorth,
        colorArgb = colorArgb,
        note = note,
        initialBalanceNegative = isInitialBalanceNegative,
    )
}

/**
 * Immutable UI state for the Deposit & Liability Accounts management screen.
 */
data class AssetsUiState(
    val isLoading: Boolean = true,
    val assetAccounts: List<Account> = emptyList(),
    val liabilityAccounts: List<Account> = emptyList(),
    val archivedAccounts: List<Account> = emptyList(),
    val assetGroupTotal: Money = Money.ZERO,
    val liabilityGroupTotal: Money = Money.ZERO,
    val isArchivedExpanded: Boolean = false,
    val editor: AccountEditorState? = null,
    val pendingArchiveAccount: Account? = null,
    val statusMessage: String? = null,
) {
    val hasActiveAccounts: Boolean
        get() = assetAccounts.isNotEmpty() || liabilityAccounts.isNotEmpty()
}

private data class AssetsInteractionState(
    val isArchivedExpanded: Boolean = false,
    val editor: AccountEditorState? = null,
    val pendingArchiveAccount: Account? = null,
    val statusMessage: String? = null,
)

/**
 * ViewModel for managing deposit and liability accounts with pure-Kotlin DI.
 */
class AssetsViewModel(
    private val repository: AssetsRepository,
) : ViewModel() {
    private val interactionState = MutableStateFlow(AssetsInteractionState())

    val uiState: StateFlow<AssetsUiState> = combine(
        repository.observeAllAccounts(),
        interactionState,
    ) { allAccounts, local ->
        val activeAccounts = allAccounts.filterNot { it.archived }
        val assetAccounts = activeAccounts.filterNot { it.isLiability }
        val liabilityAccounts = activeAccounts.filter { it.isLiability }
        val archivedAccounts = allAccounts.filter { it.archived }
        val liveEditor = local.editor?.let { editor ->
            val editingId = editor.editingAccountId
            val liveBalance = editingId?.let { id -> allAccounts.firstOrNull { it.id == id }?.balance }
            if (liveBalance != null) editor.copy(existingBalance = liveBalance) else editor
        }
        AssetsUiState(
            isLoading = false,
            assetAccounts = assetAccounts,
            liabilityAccounts = liabilityAccounts,
            archivedAccounts = archivedAccounts,
            assetGroupTotal = assetAccounts.sumOfMoney { it.balance },
            liabilityGroupTotal = liabilityAccounts.sumOfMoney { it.balance },
            isArchivedExpanded = local.isArchivedExpanded,
            editor = liveEditor,
            pendingArchiveAccount = local.pendingArchiveAccount,
            statusMessage = local.statusMessage,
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
            val clearedErrors = clearEditedErrors(
                errors = current.errors,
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

    private fun clearEditedErrors(
        errors: AccountFieldErrors,
        nameChanged: Boolean,
        balanceChanged: Boolean,
        creditLimitChanged: Boolean,
        billingDayChanged: Boolean,
        dueDayChanged: Boolean,
    ): AccountFieldErrors = errors.copy(
        nameError = if (nameChanged) null else errors.nameError,
        balanceError = if (balanceChanged) null else errors.balanceError,
        creditLimitError = if (creditLimitChanged) null else errors.creditLimitError,
        billingDayError = if (billingDayChanged) null else errors.billingDayError,
        dueDayError = if (dueDayChanged) null else errors.dueDayError,
    )

    fun saveEditor() {
        val current = interactionState.value.editor ?: return
        if (current.isSaving) return
        val editingId = current.editingAccountId
        if (editingId == null) {
            saveNewAccount(current)
        } else {
            saveEditedAccount(editingId, current)
        }
    }

    private fun saveNewAccount(editor: AccountEditorState) {
        val validation = runCatching {
            AccountFormValidator.validateForCreate(editor.toFormInput())
        }.getOrElse { error ->
            reportSubmitError(error.message ?: "保存账户失败")
            return
        }
        when (validation) {
            is AccountCreateValidationResult.Invalid -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(errors = validation.errors, submitError = null))
                }
            }

            is AccountCreateValidationResult.Valid -> {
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
                        onFailure = { error -> reportSubmitError(error.message ?: "保存账户失败") },
                    )
                }
            }
        }
    }

    private fun saveEditedAccount(editingId: Long, editor: AccountEditorState) {
        val expectedLiability = editor.lockedPolarityIsLiability ?: editor.type.defaultIsLiability
        val validation = runCatching {
            AccountFormValidator.validateForUpdate(
                accountId = editingId,
                expectedIsLiability = expectedLiability,
                input = editor.toFormInput(),
            )
        }.getOrElse { error ->
            reportSubmitError(error.message ?: "更新账户失败")
            return
        }
        when (validation) {
            is AccountUpdateValidationResult.Invalid -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(errors = validation.errors, submitError = null))
                }
            }

            is AccountUpdateValidationResult.Valid -> {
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
                        onFailure = { error -> reportSubmitError(error.message ?: "更新账户失败") },
                    )
                }
            }
        }
    }

    private fun reportSubmitError(message: String) {
        interactionState.update { state ->
            state.copy(
                editor = state.editor?.copy(
                    isSaving = false,
                    submitError = message,
                ),
            )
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
