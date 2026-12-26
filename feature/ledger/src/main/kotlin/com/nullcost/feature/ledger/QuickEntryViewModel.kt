package com.nullcost.feature.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.parser.CategoryCorrectionEngine
import com.nullcost.core.parser.ChatExpenseParser
import com.nullcost.core.parser.OcrReceiptParser
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/**
 * Pure-Kotlin DI ViewModel driving the manual quick bookkeeping screen and hybrid account linkage.
 */
class QuickEntryViewModel(
    internal val repository: LedgerRepository,
    internal val clock: () -> Long = System::currentTimeMillis,
    internal val zoneId: ZoneId = ZoneId.systemDefault(),
    internal val batchRecorder: suspend (List<QuickTransactionDraft>, List<Long>) -> List<Long> =
        repository::recordTransactionsBatch,
    internal val receiptOcrRecognizer: ReceiptOcrRecognizer? = null,
    internal val receiptArchiver: ReceiptScreenshotArchiver? = null,
) : ViewModel() {
    private val initialZonedTime = Instant.ofEpochMilli(clock()).atZone(zoneId)
    internal val chatParser: ChatExpenseParser = ChatExpenseParser()
    internal val ocrParser: OcrReceiptParser = OcrReceiptParser()
    internal val correctionEngine: CategoryCorrectionEngine = CategoryCorrectionEngine()
    internal val correctionLearnMutex: Mutex = Mutex()
    internal val vmScope: CoroutineScope get() = viewModelScope
    private var nextChatDraftId: Long = 1L

    private val draftState = MutableStateFlow(
        LocalQuickEntryDraftState(
            selectedDateEpochDay = initialZonedTime.toLocalDate().toEpochDay(),
            selectedHour = initialZonedTime.hour,
            selectedMinute = initialZonedTime.minute,
        ),
    )

    internal val chatState = MutableStateFlow(ChatQuickEntryState())

    private val combinedLocalState = combine(draftState, chatState) { draft, chat ->
        draft to chat
    }

    val uiState: StateFlow<QuickEntryUiState> = combine(
        repository.observeAllCategories(),
        repository.observeActiveTags(),
        repository.observeAllAccounts(),
        repository.observeRecentTransactions(limit = RECENT_LIMIT),
        combinedLocalState,
    ) { allCategories, activeTags, allAccounts, recentTransactions, (draft, chat) ->
        buildQuickEntryUiState(
            allCategories = allCategories,
            activeTags = activeTags,
            allAccounts = allAccounts,
            recentTransactions = recentTransactions,
            draft = draft,
            chat = chat,
            todayEpochDay = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate().toEpochDay(),
            zoneId = zoneId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = QuickEntryUiState(
            selectedDateEpochDay = initialZonedTime.toLocalDate().toEpochDay(),
            selectedHour = initialZonedTime.hour,
            selectedMinute = initialZonedTime.minute,
            todayEpochDay = initialZonedTime.toLocalDate().toEpochDay(),
        ),
    )

    fun selectType(type: QuickEntryType) {
        val activeAccounts = uiState.value.activeAccounts
        draftState.update { state ->
            if (state.selectedType == type) {
                state
            } else {
                val clearedNonLiabilityTarget =
                    type == QuickEntryType.DEBT_REPAYMENT &&
                        state.targetAccountId != null &&
                        activeAccounts.firstOrNull { it.id == state.targetAccountId }?.isLiability == false
                state.copy(
                    selectedType = type,
                    selectedCategoryId = null,
                    targetAccountId = if (clearedNonLiabilityTarget) null else state.targetAccountId,
                    excludeFromStats = if (type.usesCategoryGrid) state.excludeFromStats else false,
                    errorMessage = null,
                )
            }
        }
    }

    internal fun updateDraft(transform: (LocalQuickEntryDraftState) -> LocalQuickEntryDraftState) {
        draftState.update(transform)
    }

    internal fun allocateChatDraftId(): Long = nextChatDraftId++

    fun onAmountInputChange(raw: String) {
        val sanitized = AmountInputFormatter.sanitizeDirectInput(raw)
        draftState.update { it.copy(amountInput = sanitized, errorMessage = null) }
    }

    /**
     * Handles tapping a category in the quick icon grid.
     * When [QuickEntryUiState.tapCategoryToSave] is enabled and a valid positive amount is already
     * entered, tapping a category immediately records the transaction ("点选分类即记").
     */
    fun onCategoryTapped(categoryId: Long) {
        val current = draftState.value
        val positiveAmount = AmountInputFormatter.parsePositiveAmount(current.amountInput)
        draftState.update { it.copy(selectedCategoryId = categoryId, errorMessage = null) }
        if (current.tapCategoryToSave && current.selectedType.usesCategoryGrid && positiveAmount != null) {
            submitTransaction(overrideCategoryId = categoryId)
        }
    }

    fun setTapCategoryToSave(enabled: Boolean) {
        draftState.update { it.copy(tapCategoryToSave = enabled) }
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

    fun refreshDefaultDateTimeIfAuto() {
        val nowZoned = Instant.ofEpochMilli(clock()).atZone(zoneId)
        draftState.update { current ->
            if (current.hasCustomDateTime) {
                current
            } else {
                current.copy(
                    selectedDateEpochDay = nowZoned.toLocalDate().toEpochDay(),
                    selectedHour = nowZoned.hour,
                    selectedMinute = nowZoned.minute,
                )
            }
        }
    }

    fun onDateSelected(epochDay: Long) {
        draftState.update {
            it.copy(
                selectedDateEpochDay = epochDay,
                hasCustomDateTime = true,
                errorMessage = null,
            )
        }
    }

    fun onTimeSelected(hour: Int, minute: Int) {
        val validHour = hour.coerceIn(0, 23)
        val validMinute = minute.coerceIn(0, 59)
        draftState.update {
            it.copy(
                selectedHour = validHour,
                selectedMinute = validMinute,
                hasCustomDateTime = true,
                errorMessage = null,
            )
        }
    }

    fun submitTransaction(overrideCategoryId: Long? = null) {
        val state = uiState.value
        val draft = draftState.value
        if (draft.isSubmitting) return

        val validationResult = validateAndBuildQuickEntryDraft(
            state = state,
            draft = draft,
            overrideCategoryId = overrideCategoryId,
            nowMillis = clock(),
            zoneId = zoneId,
        )
        if (validationResult.errorMessage != null || validationResult.txDraft == null) {
            draftState.update { it.copy(errorMessage = validationResult.errorMessage) }
            return
        }

        val txDraft = validationResult.txDraft
        val successMessage = validationResult.successMessage
        draftState.update { it.copy(isSubmitting = true, errorMessage = null) }

        viewModelScope.launch {
            runCatching { repository.recordTransaction(txDraft) }.fold(
                onSuccess = {
                    val refreshedNow = Instant.ofEpochMilli(clock()).atZone(zoneId)
                    draftState.update { current ->
                        current.copy(
                            amountInput = "",
                            selectedCategoryId = null,
                            selectedTagIds = emptySet(),
                            selectedDateEpochDay = refreshedNow.toLocalDate().toEpochDay(),
                            selectedHour = refreshedNow.hour,
                            selectedMinute = refreshedNow.minute,
                            hasCustomDateTime = false,
                            excludeFromStats = false,
                            note = "",
                            isSubmitting = false,
                            errorMessage = null,
                            statusMessage = successMessage,
                        )
                    }
                },
                onFailure = { error ->
                    draftState.update { current ->
                        current.copy(
                            isSubmitting = false,
                            errorMessage = error.message ?: "记账保存失败，请检查输入",
                        )
                    }
                },
            )
        }
    }

    fun clearStatusMessage() {
        draftState.update { it.copy(statusMessage = null) }
    }

    companion object {
        private const val RECENT_LIMIT: Int = 5

        fun factory(
            repository: LedgerRepository,
            clock: () -> Long = System::currentTimeMillis,
            zoneId: ZoneId = ZoneId.systemDefault(),
            receiptOcrRecognizer: ReceiptOcrRecognizer? = null,
            receiptArchiver: ReceiptScreenshotArchiver? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(QuickEntryViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return QuickEntryViewModel(
                    repository = repository,
                    clock = clock,
                    zoneId = zoneId,
                    receiptOcrRecognizer = receiptOcrRecognizer,
                    receiptArchiver = receiptArchiver,
                ) as T
            }
        }
    }
}
