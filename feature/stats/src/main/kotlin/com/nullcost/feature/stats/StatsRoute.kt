package com.nullcost.feature.stats

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate

const val STATS_ROUTE: String = "stats"

@Composable
fun StatsRoute(
    repository: StatsRepository? = null,
    todayProvider: () -> LocalDate = LocalDate::now,
    modifier: Modifier = Modifier,
) {
    if (repository == null) {
        StatsFallbackScreen(modifier = modifier)
        return
    }

    val viewModel: StatsViewModel = viewModel(
        factory = StatsViewModel.factory(
            repository = repository,
            todayProvider = todayProvider,
        ),
    )
    val uiState by viewModel.uiState.collectAsState()
    var showPeriodPicker by rememberSaveable { mutableStateOf(false) }

    StatsScreen(
        uiState = uiState,
        onSelectGranularity = viewModel::selectGranularity,
        onPreviousPeriod = viewModel::previousPeriod,
        onNextPeriod = viewModel::nextPeriod,
        onOpenPeriodPicker = { showPeriodPicker = true },
        onJumpToCurrentPeriod = viewModel::jumpToCurrentPeriod,
        onSelectChartType = viewModel::selectChartType,
        onSelectSeriesMode = viewModel::selectSeriesMode,
        onSelectBucketAt = viewModel::selectBucketAt,
        onStepSelectedBucket = viewModel::stepSelectedBucket,
        onClearSelectedBucket = viewModel::clearSelectedBucket,
        onCategoryAction = viewModel::onCategoryAction,
        onDailyDistributionAction = viewModel::onDailyDistributionAction,
        modifier = modifier,
    )

    if (showPeriodPicker) {
        StatsPeriodPickerDialog(
            selectedPeriod = uiState.selectedPeriod,
            today = uiState.today,
            selectableYears = uiState.selectableYears,
            activeDateBounds = uiState.activeDateBounds,
            onSelectYear = viewModel::selectYear,
            onSelectYearMonth = viewModel::selectYearMonth,
            onSelectPeriod = viewModel::selectPeriod,
            onJumpToCurrentPeriod = viewModel::jumpToCurrentPeriod,
            onDismiss = { showPeriodPicker = false },
        )
    }
}

@Composable
private fun StatsFallbackScreen(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(STATS_SCREEN_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "nullCost · 统计")
    }
}
