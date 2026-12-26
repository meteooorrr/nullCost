package com.nullcost.feature.stats

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nullcost.core.storage.SafArtifactExporter
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.LocalSuppressNextPrivacyRelock
import com.nullcost.core.ui.NullCostTheme
import java.time.LocalDate
import java.time.LocalDateTime

const val STATS_ROUTE: String = "stats"

@Composable
fun StatsRoute(
    repository: StatsRepository? = null,
    todayProvider: () -> LocalDate = LocalDate::now,
    modifier: Modifier = Modifier,
    safArtifactExporter: SafArtifactExporter? = null,
    onSystemSavePng: StatsReportSystemSaveSink? = null,
    generatedAtProvider: () -> LocalDateTime = LocalDateTime::now,
) {
    if (repository == null) {
        StatsFallbackScreen(modifier = modifier)
        return
    }

    val hideAmounts = LocalHideAmounts.current
    val activeThemePreset = NullCostTheme.themePreset
    val exportCoordinator = remember(safArtifactExporter) {
        StatsReportExportCoordinator(safArtifactExporter = safArtifactExporter)
    }
    val viewModel: StatsViewModel = viewModel(
        factory = StatsViewModel.factory(
            repository = repository,
            todayProvider = todayProvider,
            exportCoordinator = exportCoordinator,
            generatedAtProvider = generatedAtProvider,
        ),
    )
    val uiState by viewModel.uiState.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPeriodPicker by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(exportState.statusMessageId, exportState.statusMessage) {
        val message = exportState.statusMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.onExportAction(StatsExportAction.ConsumeStatusMessage(exportState.statusMessageId))
        }
    }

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
        onOpenExportDialog = {
            viewModel.onExportAction(
                StatsExportAction.OpenDialog(
                    defaultMaskAmounts = hideAmounts,
                    themePreset = activeThemePreset,
                ),
            )
        },
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    )

    StatsRouteDialogs(
        viewModel = viewModel,
        uiState = uiState,
        exportState = exportState,
        showPeriodPicker = showPeriodPicker,
        onDismissPeriodPicker = { showPeriodPicker = false },
        onSystemSavePng = onSystemSavePng,
    )
}

@Composable
private fun StatsRouteDialogs(
    viewModel: StatsViewModel,
    uiState: StatsUiState,
    exportState: StatsReportExportUiState,
    showPeriodPicker: Boolean,
    onDismissPeriodPicker: () -> Unit,
    onSystemSavePng: StatsReportSystemSaveSink?,
) {
    val context = LocalContext.current
    val suppressNextPrivacyRelock = LocalSuppressNextPrivacyRelock.current
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(StatsReportExportSpec.PNG_MIME_TYPE),
    ) { uri ->
        if (uri != null) {
            val sink = StatsReportSystemSaveSink { spec, pngBytes ->
                StatsReportExportCoordinator.writePngBytesToUri(
                    context = context,
                    uri = uri,
                    spec = spec,
                    pngBytes = pngBytes,
                )
            }
            viewModel.onExportAction(StatsExportAction.CompleteSystemSavePicker(sink = sink))
        } else {
            viewModel.onExportAction(StatsExportAction.CancelSystemSavePicker())
        }
    }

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
            onDismiss = onDismissPeriodPicker,
        )
    }

    if (exportState.isDialogOpen) {
        StatsReportExportDialog(
            period = uiState.selectedPeriod,
            exportState = exportState,
            hasSafExporter = viewModel.hasSafExporter,
            onToggleMaskAmounts = { masked ->
                viewModel.onExportAction(StatsExportAction.SetMaskAmounts(masked))
            },
            onExportToSafCharts = {
                viewModel.onExportAction(StatsExportAction.ExportToSafCharts)
            },
            onExportToSystemSave = {
                if (onSystemSavePng != null) {
                    viewModel.onExportAction(StatsExportAction.ExportToSystemSave(sink = onSystemSavePng))
                } else {
                    viewModel.onExportAction(
                        StatsExportAction.BeginSystemSavePicker { spec ->
                            try {
                                suppressNextPrivacyRelock()
                                createDocumentLauncher.launch(spec.fileName)
                            } catch (_: ActivityNotFoundException) {
                                viewModel.onExportAction(
                                    StatsExportAction.CancelSystemSavePicker(
                                        errorMessage = "当前设备未找到系统文件保存应用，请改用公开目录导出。",
                                    ),
                                )
                            }
                        },
                    )
                }
            },
            onDismiss = { viewModel.onExportAction(StatsExportAction.DismissDialog) },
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
