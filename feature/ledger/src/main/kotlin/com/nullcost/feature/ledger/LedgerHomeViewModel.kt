package com.nullcost.feature.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Pure-Kotlin DI ViewModel driving the home daily-grouped ledger screen, month switching,
 * exact integer-cent daily & monthly summaries, and transaction inspection.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LedgerHomeViewModel(
    private val repository: LedgerRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    private val initialDate = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
    private val initialYearMonth = YearMonth.from(initialDate)

    private val selectedYearMonthFlow = MutableStateFlow(initialYearMonth)
    private val localState = MutableStateFlow(LocalLedgerHomeState())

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

    val uiState: StateFlow<LedgerHomeUiState> = combine(
        monthSnapshotFlow,
        catalogFlow,
        localState,
    ) { (selectedYearMonth, transactions), catalog, local ->
        val today = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
        buildLedgerHomeUiState(
            transactions = transactions,
            catalog = catalog,
            selectedYearMonth = selectedYearMonth,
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
        dismissTransactionDetail()
    }

    fun nextMonth() {
        selectedYearMonthFlow.update { current ->
            val candidate = current.plusMonths(1L)
            if (candidate.year <= MAX_PICKER_YEAR) candidate else current
        }
        dismissTransactionDetail()
    }

    fun selectYearMonth(year: Int, month: Int) {
        val clampedYear = year.coerceIn(MIN_PICKER_YEAR, MAX_PICKER_YEAR)
        val clampedMonth = month.coerceIn(1, 12)
        selectedYearMonthFlow.value = YearMonth.of(clampedYear, clampedMonth)
        dismissTransactionDetail()
    }

    fun jumpToCurrentMonth() {
        val today = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
        selectedYearMonthFlow.value = YearMonth.from(today)
        dismissTransactionDetail()
    }

    fun openTransactionDetail(transactionId: Long) {
        localState.update { it.copy(inspectedTransactionId = transactionId) }
    }

    fun dismissTransactionDetail() {
        localState.update { it.copy(inspectedTransactionId = null) }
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
