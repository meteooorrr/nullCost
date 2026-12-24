package com.nullcost.feature.assets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.SavingsPlan
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel managing dedicated savings plans, live progress aggregation across selected accounts,
 * and monthly savings gap calculation with deterministic date injection.
 */
class SavingsPlanViewModel(
    private val repository: SavingsPlanRepository,
    private val todayEpochDayProvider: () -> Long = { LocalDate.now().toEpochDay() },
) : ViewModel() {
    private val interactionState = MutableStateFlow(SavingsPlanInteractionState())

    val uiState: StateFlow<SavingsPlanUiState> = combine(
        repository.observeAllPlans(),
        repository.observeAllAccounts(),
        interactionState,
    ) { allPlans, allAccounts, local ->
        buildSavingsPlanUiState(
            allPlans = allPlans,
            allAccounts = allAccounts,
            local = local,
            todayEpochDay = todayEpochDayProvider(),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SavingsPlanUiState(),
    )

    fun openCreateDialog() {
        interactionState.update {
            it.copy(editor = SavingsPlanEditorState())
        }
    }

    fun openEditDialog(plan: SavingsPlan) {
        val initialLinked = plan.linkedAccountIds.toSet()
        interactionState.update {
            it.copy(
                editor = SavingsPlanEditorState(
                    editingPlanId = plan.id,
                    existingTargetAmount = plan.targetAmount,
                    name = plan.name,
                    targetAmountText = plan.targetAmount.formatYuan(withGrouping = false),
                    targetDateEpochDay = plan.targetDateEpochDay,
                    initialLinkedAccountIds = initialLinked,
                    selectedAccountIds = initialLinked,
                    note = plan.note,
                ),
            )
        }
    }

    fun dismissEditor() {
        interactionState.update { state ->
            if (state.editor?.isSaving == true) state else state.copy(editor = null)
        }
    }

    fun updateEditor(
        name: String? = null,
        targetAmountText: String? = null,
        note: String? = null,
    ) {
        interactionState.update { state ->
            val current = state.editor ?: return@update state
            if (current.isSaving) return@update state
            state.copy(
                editor = current.copy(
                    name = name ?: current.name,
                    targetAmountText = targetAmountText ?: current.targetAmountText,
                    note = note ?: current.note,
                    errors = current.errors.clearChanged(
                        nameChanged = name != null,
                        targetAmountChanged = targetAmountText != null,
                        noteChanged = note != null,
                    ),
                    submitError = null,
                ),
            )
        }
    }

    fun setEditorTargetDate(epochDay: Long?) {
        interactionState.update { state ->
            val current = state.editor ?: return@update state
            if (current.isSaving) return@update state
            state.copy(
                editor = current.copy(
                    targetDateEpochDay = epochDay,
                    errors = current.errors.clearChanged(targetDateChanged = true),
                    submitError = null,
                ),
            )
        }
    }

    fun applyEditorTargetDatePreset(monthsAhead: Long) {
        val targetEpochDay = LocalDate.ofEpochDay(todayEpochDayProvider())
            .plusMonths(monthsAhead)
            .toEpochDay()
        setEditorTargetDate(targetEpochDay)
    }

    fun toggleEditorAccount(accountId: Long) {
        interactionState.update { state ->
            val current = state.editor ?: return@update state
            if (current.isSaving) return@update state
            val updatedIds = if (accountId in current.selectedAccountIds) {
                current.selectedAccountIds - accountId
            } else {
                current.selectedAccountIds + accountId
            }
            state.copy(
                editor = current.copy(
                    selectedAccountIds = updatedIds,
                    submitError = null,
                ),
            )
        }
    }

    fun saveEditor(preserveMaskedTargetAmount: Boolean = false) {
        val current = interactionState.value.editor ?: return
        if (current.isSaving) return

        when (
            val validation = validateSavingsPlanSubmission(
                editor = current,
                preserveMaskedTargetAmount = preserveMaskedTargetAmount,
            )
        ) {
            is SavingsPlanEditorSubmitValidation.InvalidFields -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(errors = validation.errors, submitError = null))
                }
            }

            is SavingsPlanEditorSubmitValidation.Failed -> {
                interactionState.update { state ->
                    state.copy(editor = state.editor?.copy(isSaving = false, submitError = validation.message))
                }
            }

            is SavingsPlanEditorSubmitValidation.Create -> {
                if (!acquireEditorSaveLock()) return
                viewModelScope.launch {
                    runCatching { repository.createPlan(validation.draft) }.fold(
                        onSuccess = {
                            interactionState.update {
                                it.copy(editor = null)
                                    .withStatusMessage("已新建存款计划「${validation.draft.name}」")
                            }
                        },
                        onFailure = { error ->
                            failEditorSave(error.message ?: "新建存款计划失败")
                        },
                    )
                }
            }

            is SavingsPlanEditorSubmitValidation.Update -> {
                if (!acquireEditorSaveLock()) return
                viewModelScope.launch {
                    runCatching { repository.updatePlan(validation.draft) }.fold(
                        onSuccess = {
                            interactionState.update {
                                it.copy(editor = null)
                                    .withStatusMessage("已更新存款计划「${validation.draft.name}」")
                            }
                        },
                        onFailure = { error ->
                            failEditorSave(error.message ?: "更新存款计划失败")
                        },
                    )
                }
            }
        }
    }

    fun requestArchive(plan: SavingsPlan?) {
        interactionState.update { it.copy(pendingArchivePlan = plan) }
    }

    fun confirmArchive() {
        val target = interactionState.value.pendingArchivePlan ?: return
        interactionState.update { it.copy(pendingArchivePlan = null) }
        viewModelScope.launch {
            runCatching { repository.archivePlan(target.id) }.fold(
                onSuccess = {
                    interactionState.update {
                        it.withStatusMessage("已归档计划「${target.name}」")
                    }
                },
                onFailure = { error ->
                    interactionState.update {
                        it.withStatusMessage(error.message ?: "归档计划失败")
                    }
                },
            )
        }
    }

    fun restorePlan(plan: SavingsPlan) {
        viewModelScope.launch {
            runCatching { repository.restorePlan(plan.id) }.fold(
                onSuccess = {
                    interactionState.update {
                        it.withStatusMessage("已恢复计划「${plan.name}」")
                    }
                },
                onFailure = { error ->
                    interactionState.update {
                        it.withStatusMessage(error.message ?: "恢复计划失败")
                    }
                },
            )
        }
    }

    fun toggleArchivedSection() {
        interactionState.update { it.copy(isArchivedExpanded = !it.isArchivedExpanded) }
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

    private fun acquireEditorSaveLock(): Boolean {
        var acquired = false
        interactionState.update { state ->
            val open = state.editor
            if (open == null || open.isSaving) {
                acquired = false
                state
            } else {
                acquired = true
                state.copy(editor = open.copy(isSaving = true, submitError = null))
            }
        }
        return acquired
    }

    private fun failEditorSave(message: String) {
        interactionState.update { state ->
            state.copy(
                editor = state.editor?.copy(
                    isSaving = false,
                    submitError = message,
                ),
            )
        }
    }

    companion object {
        fun factory(
            repository: SavingsPlanRepository,
            todayEpochDayProvider: () -> Long = { LocalDate.now().toEpochDay() },
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SavingsPlanViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SavingsPlanViewModel(
                        repository = repository,
                        todayEpochDayProvider = todayEpochDayProvider,
                    ) as T
                }
            }
    }
}
