package com.nullcost.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Pure-Kotlin DI ViewModel driving multi-period (WEEK / MONTH / YEAR) statistics and arbitrary
 * historical browsing with cohesive anchor-date preservation across granularity switches.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val repository: StatsRepository,
    private val todayProvider: () -> LocalDate = LocalDate::now,
    initialGranularity: StatsGranularity = StatsGranularity.MONTH,
) : ViewModel() {
    private val initialToday: LocalDate = todayProvider()
    private val initialPeriod: StatsPeriod = StatsPeriodEngine.periodFor(
        granularity = initialGranularity,
        date = initialToday,
    )
    private val selectedPeriodFlow = MutableStateFlow(initialPeriod)

    private val periodSnapshotFlow = selectedPeriodFlow.flatMapLatest { period ->
        repository.observePeriodSnapshot(period)
    }

    val uiState: StateFlow<StatsUiState> = combine(
        periodSnapshotFlow,
        repository.observeActiveDateBounds(),
    ) { snapshot, bounds ->
        val today = todayProvider()
        val period = snapshot.period
        StatsUiState(
            isLoading = false,
            granularity = period.granularity,
            selectedPeriod = period,
            today = today,
            summary = snapshot.summary,
            buckets = snapshot.buckets,
            activeDateBounds = bounds,
            selectableYears = StatsPeriodEngine.selectableYears(
                bounds = bounds,
                today = today,
                selectedYear = period.anchorDate.year,
            ),
            canStepPrevious = period.canStepPrevious,
            canStepNext = period.canStepNext,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = StatsUiState(
            isLoading = true,
            granularity = initialGranularity,
            selectedPeriod = initialPeriod,
            today = initialToday,
            selectableYears = listOf(initialToday.year),
            canStepPrevious = initialPeriod.canStepPrevious,
            canStepNext = initialPeriod.canStepNext,
        ),
    )

    fun selectGranularity(granularity: StatsGranularity) {
        selectedPeriodFlow.update { current ->
            StatsPeriodEngine.switchGranularity(current = current, target = granularity)
        }
    }

    fun previousPeriod() {
        selectedPeriodFlow.update(StatsPeriodEngine::previousPeriod)
    }

    fun nextPeriod() {
        selectedPeriodFlow.update(StatsPeriodEngine::nextPeriod)
    }

    fun selectYear(year: Int) {
        selectedPeriodFlow.update { current ->
            StatsPeriodEngine.yearOf(
                year = year,
                preferredMonth = current.anchorDate.monthValue,
                preferredDayOfMonth = current.anchorDate.dayOfMonth,
            )
        }
    }

    fun selectYearMonth(year: Int, month: Int) {
        selectedPeriodFlow.update { current ->
            StatsPeriodEngine.monthOf(
                year = year,
                month = month,
                preferredDayOfMonth = current.anchorDate.dayOfMonth,
            )
        }
    }

    fun selectWeekContaining(date: LocalDate) {
        selectedPeriodFlow.value = StatsPeriodEngine.weekOf(date)
    }

    fun selectIsoWeek(isoWeekYear: Int, weekNumber: Int) {
        selectedPeriodFlow.value = StatsPeriodEngine.isoWeekOf(
            isoWeekYear = isoWeekYear,
            weekNumber = weekNumber,
        )
    }

    fun selectPeriod(period: StatsPeriod) {
        selectedPeriodFlow.value = period
    }

    fun jumpToCurrentPeriod() {
        val today = todayProvider()
        selectedPeriodFlow.update { current ->
            StatsPeriodEngine.periodFor(granularity = current.granularity, date = today)
        }
    }

    companion object {
        fun factory(
            repository: StatsRepository,
            todayProvider: () -> LocalDate = LocalDate::now,
            initialGranularity: StatsGranularity = StatsGranularity.MONTH,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(StatsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return StatsViewModel(
                    repository = repository,
                    todayProvider = todayProvider,
                    initialGranularity = initialGranularity,
                ) as T
            }
        }
    }
}
