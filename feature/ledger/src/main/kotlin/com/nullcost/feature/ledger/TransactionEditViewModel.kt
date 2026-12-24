package com.nullcost.feature.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Pure-Kotlin DI ViewModel driving the edit screen for an existing ledger transaction.
 */
class TransactionEditViewModel(
    private val repository: LedgerRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val transactionLoader: suspend (Long) -> Transaction? = repository::getTransactionById,
) : ViewModel() {
    private val draftState = MutableStateFlow(LocalEditDraftState())
    private var loadJob: Job? = null

    private val catalogFlow = combine(
        repository.observeAllCategories(),
        repository.observeAllTags(),
        repository.observeAllAccounts(),
    ) { categories, tags, accounts ->
        LedgerCatalogSnapshot(
            allCategories = categories,
            allTags = tags,
            allAccounts = accounts,
        )
    }

    val uiState: StateFlow<TransactionEditUiState> = combine(
        catalogFlow,
        draftState,
    ) { catalog, draft ->
        val todayEpochDay = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate().toEpochDay()
        buildTransactionEditUiState(
            catalog = catalog,
            draft = draft,
            todayEpochDay = todayEpochDay,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = TransactionEditUiState(isLoading = true),
    )

    fun loadTransaction(transactionId: Long) {
        loadJob?.cancel()
        draftState.value = LocalEditDraftState(transactionId = transactionId, isLoading = true)
        loadJob = viewModelScope.launch {
            val existing = transactionLoader(transactionId)
            if (draftState.value.transactionId != transactionId) return@launch
            if (existing == null || existing.isDeleted) {
                draftState.value = LocalEditDraftState(
                    transactionId = transactionId,
                    isLoading = false,
                    errorMessage = "流水记录不存在或已被移入回收站",
                )
            } else {
                draftState.value = existing.toLocalEditDraftState(zoneId = zoneId)
            }
        }
    }

    fun selectType(type: QuickEntryType) {
        draftState.update { state ->
            if (state.lockedSpecialType != null || state.selectedManualType == type) {
                state
            } else {
                val restoredCategory = if (state.originalTransaction?.type == type.transactionType) {
                    state.originalTransaction.categoryId
                } else {
                    null
                }
                state.copy(
                    selectedManualType = type,
                    selectedCategoryId = restoredCategory,
                    selectedAccountId = if (type.usesCategoryGrid) {
                        state.selectedAccountId ?: state.sourceAccountId
                    } else {
                        state.selectedAccountId
                    },
                    sourceAccountId = if (type.requiresDualAccounts) {
                        state.sourceAccountId ?: state.selectedAccountId
                    } else {
                        state.sourceAccountId
                    },
                    excludeFromStats = if (type.usesCategoryGrid) state.excludeFromStats else false,
                    errorMessage = null,
                )
            }
        }
    }

    fun onAmountInputChange(raw: String) {
        draftState.update { state ->
            if (state.lockedSpecialType == TransactionType.BALANCE_ADJUSTMENT) {
                state
            } else {
                state.copy(
                    amountInput = AmountInputFormatter.sanitizeDirectInput(raw),
                    errorMessage = null,
                )
            }
        }
    }

    fun onCategorySelected(categoryId: Long?) {
        draftState.update { it.copy(selectedCategoryId = categoryId, errorMessage = null) }
    }

    fun onNoteChange(note: String) {
        draftState.update { it.copy(note = note, errorMessage = null) }
    }

    fun onToggleExcludeFromStats(exclude: Boolean) {
        draftState.update { it.copy(excludeFromStats = exclude, errorMessage = null) }
    }

    fun onToggleTag(tagId: Long) {
        draftState.update { state ->
            val updated = if (tagId in state.selectedTagIds) {
                state.selectedTagIds - tagId
            } else {
                state.selectedTagIds + tagId
            }
            state.copy(selectedTagIds = updated, errorMessage = null)
        }
    }

    fun onSelectAccount(accountId: Long?) {
        draftState.update { it.copy(selectedAccountId = accountId, errorMessage = null) }
    }

    fun onSelectSourceAccount(accountId: Long) {
        draftState.update { it.copy(sourceAccountId = accountId, errorMessage = null) }
    }

    fun onSelectTargetAccount(accountId: Long) {
        draftState.update { it.copy(targetAccountId = accountId, errorMessage = null) }
    }

    fun onSwapTransferAccounts() {
        draftState.update { state ->
            state.copy(
                sourceAccountId = state.targetAccountId,
                targetAccountId = state.sourceAccountId,
                errorMessage = null,
            )
        }
    }

    fun onDateSelected(epochDay: Long) {
        draftState.update { it.copy(selectedDateEpochDay = epochDay, errorMessage = null) }
    }

    fun onTimeSelected(hour: Int, minute: Int) {
        draftState.update {
            it.copy(
                selectedHour = hour.coerceIn(0, 23),
                selectedMinute = minute.coerceIn(0, 59),
                errorMessage = null,
            )
        }
    }

    fun saveChanges() {
        val state = uiState.value
        val draft = draftState.value
        if (draft.isSaving || draft.isLoading) return

        val validationResult = validateAndBuildEditDraft(
            state = state,
            draft = draft,
            zoneId = zoneId,
        )
        if (validationResult.errorMessage != null || validationResult.txDraft == null) {
            draftState.update { it.copy(errorMessage = validationResult.errorMessage) }
            return
        }

        val txId = draft.transactionId
        val txDraft = validationResult.txDraft
        val successMessage = validationResult.successMessage ?: "已更新流水"
        draftState.update { it.copy(isSaving = true, errorMessage = null) }

        viewModelScope.launch {
            runCatching { repository.updateTransaction(transactionId = txId, draft = txDraft) }.fold(
                onSuccess = {
                    draftState.update { current ->
                        if (current.transactionId != txId) {
                            current
                        } else {
                            current.copy(
                                isSaving = false,
                                errorMessage = null,
                                saveCompletedMessage = successMessage,
                            )
                        }
                    }
                },
                onFailure = { error ->
                    draftState.update { current ->
                        if (current.transactionId != txId) {
                            current
                        } else {
                            current.copy(
                                isSaving = false,
                                errorMessage = error.message ?: "保存修改失败，请检查输入",
                            )
                        }
                    }
                },
            )
        }
    }

    fun clearSaveCompletedMessage() {
        draftState.update { it.copy(saveCompletedMessage = null) }
    }

    companion object {
        fun factory(
            repository: LedgerRepository,
            clock: () -> Long = System::currentTimeMillis,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(TransactionEditViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return TransactionEditViewModel(
                    repository = repository,
                    clock = clock,
                    zoneId = zoneId,
                ) as T
            }
        }
    }
}
