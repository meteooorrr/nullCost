package com.nullcost.feature.assets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.components.ConfirmActionDialog

const val ASSETS_ROUTE: String = "assets"

private val ASSETS_STATUS_AMOUNT_REGEX: Regex = Regex("[+-]?[¥￥]\\s*[+-]?[0-9,]+(?:\\.[0-9]{1,2})?")

@Composable
fun AssetsRoute(
    repository: AssetsRepository? = null,
    modifier: Modifier = Modifier,
) {
    if (repository == null) {
        AssetsFallbackScreen(modifier = modifier)
        return
    }

    val viewModel: AssetsViewModel = viewModel(
        factory = AssetsViewModel.factory(repository),
    )
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val hideAmounts = LocalHideAmounts.current

    LaunchedEffect(hideAmounts) {
        if (hideAmounts) {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        try {
            snackbarHostState.showSnackbar(
                message = maskAssetsStatusMessageIfHidden(message = message, hideAmounts = hideAmounts),
            )
        } finally {
            viewModel.clearStatusMessage()
        }
    }

    AssetsScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onAddAccount = { viewModel.openCreateDialog() },
        onCalibrateAccount = viewModel::openCalibrationDialog,
        onEditAccount = viewModel::openEditDialog,
        onRequestArchiveAccount = viewModel::requestArchive,
        onRestoreAccount = viewModel::restoreAccount,
        onToggleArchivedSection = viewModel::toggleArchivedSection,
        modifier = modifier,
    )

    AssetsDialogs(
        uiState = uiState,
        viewModel = viewModel,
    )
}

internal fun maskAssetsStatusMessageIfHidden(
    message: String,
    hideAmounts: Boolean,
): String = if (hideAmounts) {
    ASSETS_STATUS_AMOUNT_REGEX.replace(message, MoneyMaskFormatter.MASKED_PLACEHOLDER)
} else {
    message
}

@Composable
private fun AssetsDialogs(
    uiState: AssetsUiState,
    viewModel: AssetsViewModel,
) {
    uiState.editor?.let { editor ->
        AccountEditorDialog(
            editor = editor,
            onSelectType = viewModel::selectEditorType,
            onNameChange = { viewModel.updateEditor(name = it) },
            onInitialBalanceChange = { viewModel.updateEditor(initialBalanceText = it) },
            onInitialBalanceNegativeChange = viewModel::setInitialBalanceNegative,
            onCreditLimitChange = { viewModel.updateEditor(creditLimitText = it) },
            onBillingDayChange = { viewModel.updateEditor(billingDayText = it) },
            onDueDayChange = { viewModel.updateEditor(dueDayText = it) },
            onIncludeInNetWorthChange = { viewModel.updateEditor(includeInNetWorth = it) },
            onColorSelect = { viewModel.updateEditor(colorArgb = it) },
            onNoteChange = { viewModel.updateEditor(note = it) },
            onCalibrateBalance = if (editor.isEditing) viewModel::openCalibrationFromEditor else null,
            onSave = viewModel::saveEditor,
            onDismiss = viewModel::dismissEditor,
        )
    }

    uiState.calibration?.let { calibration ->
        BalanceCalibrationDialog(
            state = calibration,
            onTargetBalanceChange = { viewModel.updateCalibration(targetBalanceText = it) },
            onTargetBalanceNegativeChange = { viewModel.updateCalibration(isTargetBalanceNegative = it) },
            onNoteChange = { viewModel.updateCalibration(note = it) },
            onConfirm = viewModel::saveCalibration,
            onDismiss = viewModel::dismissCalibration,
        )
    }

    uiState.pendingArchiveAccount?.let { account ->
        ConfirmActionDialog(
            title = "归档账户「${account.name}」？",
            message = "归档后将从活跃账户列表中隐藏，历史流水记录与当前余额均会完整保留，随时可在已归档列表中恢复。",
            confirmLabel = "确认归档",
            onConfirm = viewModel::confirmArchive,
            onDismiss = { viewModel.requestArchive(null) },
        )
    }
}

@Composable
private fun AssetsFallbackScreen(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(ASSETS_SCREEN_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "nullCost · 资产")
    }
}
