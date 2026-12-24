package com.nullcost.feature.assets

import com.nullcost.core.model.Account
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.SavingsPlan
import com.nullcost.core.model.SavingsPlanProgress

/**
 * UI projection pairing a [SavingsPlan] with its exact integer-math [SavingsPlanProgress]
 * and resolved linked accounts.
 */
data class SavingsPlanItemUiModel(
    val plan: SavingsPlan,
    val progress: SavingsPlanProgress,
    val linkedAccounts: List<Account>,
    val archivedLinkedAccountCount: Int,
    val overdueDays: Long,
) {
    val isDueToday: Boolean
        get() = !progress.isCompleted &&
            !progress.isOverdue &&
            plan.targetDateEpochDay != null &&
            progress.monthsRemaining == 0
}

/**
 * Dialog state for creating or editing a dedicated savings plan.
 */
data class SavingsPlanEditorState(
    val editingPlanId: Long? = null,
    val existingTargetAmount: Money? = null,
    val name: String = "",
    val targetAmountText: String = "",
    val targetDateEpochDay: Long? = null,
    val initialLinkedAccountIds: Set<Long> = emptySet(),
    val selectedAccountIds: Set<Long> = emptySet(),
    val archivedLinkedAccounts: List<Account> = emptyList(),
    val note: String = "",
    val errors: SavingsPlanFieldErrors = SavingsPlanFieldErrors(),
    val submitError: String? = null,
    val isSaving: Boolean = false,
) {
    val isEditing: Boolean
        get() = editingPlanId != null

    fun toFormInput(preserveMaskedTargetAmount: Boolean = false): SavingsPlanFormInput {
        val effectiveTargetText = if (preserveMaskedTargetAmount && isEditing && existingTargetAmount != null) {
            existingTargetAmount.formatYuan(withGrouping = false)
        } else {
            targetAmountText
        }
        return SavingsPlanFormInput(
            name = name,
            targetAmountText = effectiveTargetText,
            targetDateEpochDay = targetDateEpochDay,
            linkedAccountIds = selectedAccountIds,
            note = note,
        )
    }
}

/**
 * Immutable UI state for the multi-plan savings tracker inside the Assets module.
 */
data class SavingsPlanUiState(
    val isLoading: Boolean = true,
    val activePlans: List<SavingsPlanItemUiModel> = emptyList(),
    val archivedPlans: List<SavingsPlanItemUiModel> = emptyList(),
    val availableAccounts: List<Account> = emptyList(),
    val completedPlanCount: Int = 0,
    val overduePlanCount: Int = 0,
    val isArchivedExpanded: Boolean = false,
    val editor: SavingsPlanEditorState? = null,
    val pendingArchivePlan: SavingsPlan? = null,
    val statusMessage: String? = null,
    val statusMessageId: Long = 0L,
) {
    val hasActivePlans: Boolean
        get() = activePlans.isNotEmpty()
}

internal data class SavingsPlanInteractionState(
    val isArchivedExpanded: Boolean = false,
    val editor: SavingsPlanEditorState? = null,
    val pendingArchivePlan: SavingsPlan? = null,
    val statusMessage: String? = null,
    val statusMessageId: Long = 0L,
)

internal fun SavingsPlanInteractionState.withStatusMessage(message: String): SavingsPlanInteractionState = copy(
    statusMessage = message,
    statusMessageId = statusMessageId + 1L,
)

internal sealed interface SavingsPlanEditorSubmitValidation {
    data class Create(val draft: SavingsPlanCreateDraft) : SavingsPlanEditorSubmitValidation
    data class Update(val draft: SavingsPlanUpdateDraft) : SavingsPlanEditorSubmitValidation
    data class InvalidFields(val errors: SavingsPlanFieldErrors) : SavingsPlanEditorSubmitValidation
    data class Failed(val message: String) : SavingsPlanEditorSubmitValidation
}

/**
 * Formats integer basis points (0..10_000) into a crisp percentage label using pure integer math.
 */
internal fun formatProgressPercentage(progressBasisPoints: Int): String {
    val clamped = progressBasisPoints.coerceIn(0, SavingsPlanProgress.MAX_BASIS_POINTS)
    val whole = clamped / SavingsPlanProgress.BASIS_POINTS_PER_PERCENT
    val tenth = (clamped % SavingsPlanProgress.BASIS_POINTS_PER_PERCENT) / 10
    return when {
        clamped >= SavingsPlanProgress.MAX_BASIS_POINTS -> "100%"
        clamped == 0 -> "0%"
        whole == 0 && tenth == 0 -> "<0.1%"
        tenth == 0 -> "$whole%"
        else -> "$whole.$tenth%"
    }
}

internal fun validateSavingsPlanSubmission(
    editor: SavingsPlanEditorState,
    preserveMaskedTargetAmount: Boolean,
): SavingsPlanEditorSubmitValidation {
    val formInput = editor.toFormInput(preserveMaskedTargetAmount = preserveMaskedTargetAmount)
    val editingId = editor.editingPlanId
    return if (editingId == null) {
        runCatching { SavingsPlanFormValidator.validateForCreate(formInput) }.fold(
            onSuccess = { result ->
                when (result) {
                    is SavingsPlanCreateValidationResult.Valid ->
                        SavingsPlanEditorSubmitValidation.Create(result.draft)
                    is SavingsPlanCreateValidationResult.Invalid ->
                        SavingsPlanEditorSubmitValidation.InvalidFields(result.errors)
                }
            },
            onFailure = { error ->
                SavingsPlanEditorSubmitValidation.Failed(error.message ?: "新建存款计划失败")
            },
        )
    } else {
        runCatching { SavingsPlanFormValidator.validateForUpdate(editingId, formInput) }.fold(
            onSuccess = { result ->
                when (result) {
                    is SavingsPlanUpdateValidationResult.Valid ->
                        SavingsPlanEditorSubmitValidation.Update(result.draft)
                    is SavingsPlanUpdateValidationResult.Invalid ->
                        SavingsPlanEditorSubmitValidation.InvalidFields(result.errors)
                }
            },
            onFailure = { error ->
                SavingsPlanEditorSubmitValidation.Failed(error.message ?: "更新存款计划失败")
            },
        )
    }
}

internal fun SavingsPlanFieldErrors.clearChanged(
    nameChanged: Boolean = false,
    targetAmountChanged: Boolean = false,
    targetDateChanged: Boolean = false,
    noteChanged: Boolean = false,
): SavingsPlanFieldErrors = copy(
    nameError = if (nameChanged) null else nameError,
    targetAmountError = if (targetAmountChanged) null else targetAmountError,
    targetDateError = if (targetDateChanged) null else targetDateError,
    noteError = if (noteChanged) null else noteError,
)

internal fun buildSavingsPlanUiState(
    allPlans: List<SavingsPlan>,
    allAccounts: List<Account>,
    local: SavingsPlanInteractionState,
    todayEpochDay: Long,
): SavingsPlanUiState {
    val accountsById = allAccounts.associateBy { it.id }
    val availableAccounts = allAccounts.filterNot { it.archived }

    val items = allPlans.map { plan ->
        val progress = LedgerCalculator.calculateSavingsProgress(
            plan = plan,
            accounts = allAccounts,
            todayEpochDay = todayEpochDay,
        )
        val linkedAccounts = plan.linkedAccountIds
            .mapNotNull { accountsById[it] }
            .filterNot { it.archived }
        val archivedLinkedCount = plan.linkedAccountIds
            .mapNotNull { accountsById[it] }
            .count { it.archived }
        val overdueDays = if (progress.isOverdue && plan.targetDateEpochDay != null) {
            (todayEpochDay - plan.targetDateEpochDay!!).coerceAtLeast(1L)
        } else {
            0L
        }
        SavingsPlanItemUiModel(
            plan = plan,
            progress = progress,
            linkedAccounts = linkedAccounts,
            archivedLinkedAccountCount = archivedLinkedCount,
            overdueDays = overdueDays,
        )
    }

    val activePlans = items.filterNot { it.plan.archived }
    val archivedPlans = items.filter { it.plan.archived }
    val liveEditor = local.editor?.let { editor ->
        val archivedLinked = (editor.initialLinkedAccountIds + editor.selectedAccountIds)
            .mapNotNull { accountsById[it] }
            .filter { it.archived }
            .sortedBy { it.id }
        editor.copy(archivedLinkedAccounts = archivedLinked)
    }

    return SavingsPlanUiState(
        isLoading = false,
        activePlans = activePlans,
        archivedPlans = archivedPlans,
        availableAccounts = availableAccounts,
        completedPlanCount = activePlans.count { it.progress.isCompleted },
        overduePlanCount = activePlans.count { it.progress.isOverdue },
        isArchivedExpanded = local.isArchivedExpanded,
        editor = liveEditor,
        pendingArchivePlan = local.pendingArchivePlan,
        statusMessage = local.statusMessage,
        statusMessageId = local.statusMessageId,
    )
}
