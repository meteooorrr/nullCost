package com.nullcost.feature.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Pure-Kotlin DI ViewModel driving the home daily-grouped ledger screen, month switching,
 * exact integer-cent daily & monthly summaries, transaction inspection, soft-delete to recycle
 * bin, and refund registration.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LedgerHomeViewModel(
    private val repository: LedgerRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val transactionLoader: suspend (Long) -> Transaction? = repository::getTransactionById,
    private val refundRecorder: suspend (RefundDraft) -> Long = repository::recordRefund,
    private val transactionSoftDeleter: suspend (Long) -> Transaction = repository::softDeleteTransaction,
) : ViewModel() {
    private val initialDate = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
    private val initialYearMonth = YearMonth.from(initialDate)

    private val selectedYearMonthFlow = MutableStateFlow(initialYearMonth)
    private val localState = MutableStateFlow(LocalLedgerHomeState())
    private var inspectJob: Job? = null
    private var refundOpenJob: Job? = null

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

    private val monthSnapshotFlow = selectedYearMonthFlow.flatMapLatest { yearMonth ->
        val startEpochDay = yearMonth.atDay(1).toEpochDay()
        val endEpochDay = yearMonth.atEndOfMonth().toEpochDay()
        repository.observeTransactionsByDateRange(
            startEpochDay = startEpochDay,
            endEpochDay = endEpochDay,
        ).map { transactions -> yearMonth to transactions }
    }

    private val deletedCountFlow = repository.observeDeletedTransactionCount()

    val uiState: StateFlow<LedgerHomeUiState> = combine(
        monthSnapshotFlow,
        deletedCountFlow,
        catalogFlow,
        localState,
    ) { (selectedYearMonth, transactions), deletedCount, catalog, local ->
        val today = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
        buildLedgerHomeUiState(
            data = LedgerHomeDataSnapshot(
                selectedYearMonth = selectedYearMonth,
                transactions = transactions,
                deletedTransactionCount = deletedCount,
            ),
            catalog = catalog,
            currentYearMonth = YearMonth.from(today),
            todayEpochDay = today.toEpochDay(),
            localState = local,
            zoneId = zoneId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = LedgerHomeUiState(
            selectedYearMonth = initialYearMonth,
            currentYearMonth = initialYearMonth,
            todayEpochDay = initialDate.toEpochDay(),
        ),
    )

    fun previousMonth() {
        selectedYearMonthFlow.update { current ->
            val candidate = current.minusMonths(1L)
            if (candidate.year >= MIN_PICKER_YEAR) candidate else current
        }
        inspectJob?.cancel()
        refundOpenJob?.cancel()
        localState.update { it.withoutActiveDialogs() }
    }

    fun nextMonth() {
        selectedYearMonthFlow.update { current ->
            val candidate = current.plusMonths(1L)
            if (candidate.year <= MAX_PICKER_YEAR) candidate else current
        }
        inspectJob?.cancel()
        refundOpenJob?.cancel()
        localState.update { it.withoutActiveDialogs() }
    }

    fun selectYearMonth(year: Int, month: Int) {
        val clampedYear = year.coerceIn(MIN_PICKER_YEAR, MAX_PICKER_YEAR)
        val clampedMonth = month.coerceIn(1, 12)
        selectedYearMonthFlow.value = YearMonth.of(clampedYear, clampedMonth)
        inspectJob?.cancel()
        refundOpenJob?.cancel()
        localState.update { it.withoutActiveDialogs() }
    }

    fun jumpToCurrentMonth() {
        val today = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
        selectedYearMonthFlow.value = YearMonth.from(today)
        inspectJob?.cancel()
        refundOpenJob?.cancel()
        localState.update { it.withoutActiveDialogs() }
    }

    fun openTransactionDetail(transactionId: Long) {
        inspectJob?.cancel()
        refundOpenJob?.cancel()
        localState.update {
            it.copy(
                inspectedTransactionId = transactionId,
                inspectedRefundState = null,
            )
        }
        inspectJob = viewModelScope.launch {
            val transaction = transactionLoader(transactionId) ?: return@launch
            if (transaction.isDeleted) return@launch
            val refundState = loadInspectedRefundState(
                repository = repository,
                transaction = transaction,
            )
            localState.update { current ->
                if (current.inspectedTransactionId != transactionId) {
                    current
                } else {
                    current.copy(inspectedRefundState = refundState)
                }
            }
        }
    }

    fun dismissTransactionDetail() {
        if (localState.value.isDeletingTransaction) return
        inspectJob?.cancel()
        refundOpenJob?.cancel()
        localState.update {
            it.copy(
                inspectedTransactionId = null,
                inspectedRefundState = null,
            )
        }
    }

    fun softDeleteTransaction(transactionId: Long) {
        if (localState.value.isDeletingTransaction) return
        inspectJob?.cancel()
        refundOpenJob?.cancel()
        localState.update { it.copy(isDeletingTransaction = true) }
        viewModelScope.launch {
            runCatching { transactionSoftDeleter(transactionId) }.fold(
                onSuccess = {
                    inspectJob?.cancel()
                    refundOpenJob?.cancel()
                    localState.update { current ->
                        current.copy(
                            inspectedTransactionId = null,
                            inspectedRefundState = null,
                            isDeletingTransaction = false,
                            refundDialog = null,
                            statusMessage = "已移入回收站，可在回收站随时恢复",
                        )
                    }
                },
                onFailure = { error ->
                    inspectJob?.cancel()
                    refundOpenJob?.cancel()
                    localState.update { current ->
                        current.copy(
                            inspectedTransactionId = null,
                            inspectedRefundState = null,
                            isDeletingTransaction = false,
                            refundDialog = null,
                            statusMessage = error.message ?: "移入回收站失败，请稍后重试",
                        )
                    }
                },
            )
        }
    }

    fun openRefundDialog(expenseId: Long) {
        if (localState.value.isDeletingTransaction ||
            localState.value.refundDialog?.isSubmitting == true
        ) {
            return
        }
        refundOpenJob?.cancel()
        refundOpenJob = viewModelScope.launch {
            val original = transactionLoader(expenseId)
            if (original == null || original.isDeleted || original.type != TransactionType.EXPENSE) {
                localState.update { current ->
                    if (current.isDeletingTransaction || current.inspectedTransactionId != expenseId) {
                        current
                    } else {
                        current.copy(statusMessage = "仅支持对有效支出记录登记退款")
                    }
                }
                return@launch
            }
            val refunds = repository.getRefundsForTransaction(expenseId)
            val alreadyRefundedCents = refunds.fold(0L) { acc, tx -> Math.addExact(acc, tx.amount.cents) }
            val remainingCents = (original.amount.cents - alreadyRefundedCents).coerceAtLeast(0L)
            if (remainingCents <= 0L) {
                localState.update { current ->
                    if (current.isDeletingTransaction || current.inspectedTransactionId != expenseId) {
                        current
                    } else {
                        current.copy(statusMessage = "该笔支出已全额退款")
                    }
                }
                return@launch
            }
            val remainingMoney = Money.ofCents(remainingCents)
            val nowZoned = Instant.ofEpochMilli(clock()).atZone(zoneId)
            localState.update { current ->
                if (current.isDeletingTransaction ||
                    current.inspectedTransactionId != expenseId ||
                    current.refundDialog?.isSubmitting == true
                ) {
                    current
                } else {
                    current.copy(
                        refundDialog = LocalRefundDialogState(
                            originalExpense = original,
                            alreadyRefundedAmount = Money.ofCents(alreadyRefundedCents),
                            remainingRefundableAmount = remainingMoney,
                            amountInput = remainingMoney.formatYuan(
                                showSign = false,
                                currencySymbol = "",
                                withGrouping = false,
                            ),
                            selectedAccountId = original.accountId,
                            selectedDateEpochDay = nowZoned.toLocalDate().toEpochDay(),
                            selectedHour = nowZoned.hour,
                            selectedMinute = nowZoned.minute,
                            hasCustomDateTime = false,
                            excludeFromStats = original.excludeFromStats,
                            note = "",
                            isSubmitting = false,
                            errorMessage = null,
                        ),
                    )
                }
            }
        }
    }

    fun dismissRefundDialog() {
        if (localState.value.refundDialog?.isSubmitting == true) return
        refundOpenJob?.cancel()
        localState.update { it.copy(refundDialog = null) }
    }

    fun onRefundAmountChange(raw: String) {
        val sanitized = AmountInputFormatter.sanitizeDirectInput(raw)
        localState.update { current ->
            val dialog = current.refundDialog ?: return@update current
            current.copy(refundDialog = dialog.copy(amountInput = sanitized, errorMessage = null))
        }
    }

    fun onSelectFullRefund() {
        localState.update { current ->
            val dialog = current.refundDialog ?: return@update current
            val fullInput = dialog.remainingRefundableAmount.formatYuan(
                showSign = false,
                currencySymbol = "",
                withGrouping = false,
            )
            current.copy(refundDialog = dialog.copy(amountInput = fullInput, errorMessage = null))
        }
    }

    fun onRefundAccountSelected(accountId: Long?) {
        localState.update { current ->
            val dialog = current.refundDialog ?: return@update current
            current.copy(refundDialog = dialog.copy(selectedAccountId = accountId, errorMessage = null))
        }
    }

    fun onRefundDateSelected(epochDay: Long) {
        localState.update { current ->
            val dialog = current.refundDialog ?: return@update current
            current.copy(
                refundDialog = dialog.copy(
                    selectedDateEpochDay = epochDay,
                    hasCustomDateTime = true,
                    errorMessage = null,
                ),
            )
        }
    }

    fun onRefundTimeSelected(hour: Int, minute: Int) {
        localState.update { current ->
            val dialog = current.refundDialog ?: return@update current
            current.copy(
                refundDialog = dialog.copy(
                    selectedHour = hour.coerceIn(0, 23),
                    selectedMinute = minute.coerceIn(0, 59),
                    hasCustomDateTime = true,
                    errorMessage = null,
                ),
            )
        }
    }

    fun onRefundExcludeFromStatsChanged(exclude: Boolean) {
        localState.update { current ->
            val dialog = current.refundDialog ?: return@update current
            current.copy(refundDialog = dialog.copy(excludeFromStats = exclude, errorMessage = null))
        }
    }

    fun onRefundNoteChange(note: String) {
        localState.update { current ->
            val dialog = current.refundDialog ?: return@update current
            current.copy(refundDialog = dialog.copy(note = note, errorMessage = null))
        }
    }

    fun submitRefund() {
        val dialog = localState.value.refundDialog ?: return
        if (dialog.isSubmitting) return

        val originalTitle = uiState.value.refundDialog?.originalTitle ?: "支出"
        val validation = validateAndBuildRefundDraft(
            dialog = dialog,
            originalTitle = originalTitle,
            nowMillis = clock(),
            zoneId = zoneId,
        )
        if (validation.errorMessage != null || validation.refundDraft == null) {
            localState.update { current ->
                current.copy(
                    refundDialog = current.refundDialog?.copy(errorMessage = validation.errorMessage),
                )
            }
            return
        }

        val refundDraft = validation.refundDraft
        val successMessage = validation.successMessage
        localState.update { current ->
            current.copy(
                refundDialog = current.refundDialog?.copy(isSubmitting = true, errorMessage = null),
            )
        }

        viewModelScope.launch {
            runCatching { refundRecorder(refundDraft) }.fold(
                onSuccess = {
                    inspectJob?.cancel()
                    localState.update { current ->
                        current.copy(
                            inspectedTransactionId = null,
                            inspectedRefundState = null,
                            refundDialog = null,
                            statusMessage = successMessage,
                        )
                    }
                },
                onFailure = { error ->
                    localState.update { current ->
                        val activeDialog = current.refundDialog
                        if (activeDialog?.originalExpense?.id != refundDraft.originalTransactionId) {
                            current
                        } else {
                            current.copy(
                                refundDialog = activeDialog.copy(
                                    isSubmitting = false,
                                    errorMessage = error.message ?: "退款保存失败，请检查输入",
                                ),
                            )
                        }
                    }
                },
            )
        }
    }

    fun showStatusMessage(message: String) {
        localState.update { it.copy(statusMessage = message) }
    }

    fun clearStatusMessage() {
        localState.update { it.copy(statusMessage = null) }
    }

    companion object {
        const val MIN_PICKER_YEAR: Int = 2000
        const val MAX_PICKER_YEAR: Int = 2100

        fun factory(
            repository: LedgerRepository,
            clock: () -> Long = System::currentTimeMillis,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(LedgerHomeViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return LedgerHomeViewModel(
                    repository = repository,
                    clock = clock,
                    zoneId = zoneId,
                ) as T
            }
        }
    }
}

private fun LocalLedgerHomeState.withoutActiveDialogs(): LocalLedgerHomeState = copy(
    inspectedTransactionId = null,
    inspectedRefundState = null,
    refundDialog = refundDialog?.takeIf { it.isSubmitting },
)
