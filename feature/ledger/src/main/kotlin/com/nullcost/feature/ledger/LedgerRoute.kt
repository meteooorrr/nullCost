package com.nullcost.feature.ledger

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
import androidx.lifecycle.viewmodel.compose.viewModel

const val LEDGER_ROUTE: String = "ledger"

@Composable
fun LedgerRoute(
    repository: LedgerRepository? = null,
    modifier: Modifier = Modifier,
) {
    if (repository == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = "nullCost · 记账")
        }
        return
    }

    val viewModel: QuickEntryViewModel = viewModel(
        factory = QuickEntryViewModel.factory(repository = repository),
    )
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message = message)
            viewModel.clearStatusMessage()
        }
    }

    QuickEntryScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onSelectType = viewModel::selectType,
        onAmountInputChange = viewModel::onAmountInputChange,
        onAmountDigit = viewModel::onAmountDigit,
        onAmountDecimalPoint = viewModel::onAmountDecimalPoint,
        onAmountBackspace = viewModel::onAmountBackspace,
        onAmountClear = viewModel::onAmountClear,
        onCategoryTapped = viewModel::onCategoryTapped,
        onToggleTapCategoryToSave = viewModel::setTapCategoryToSave,
        onNoteChange = viewModel::onNoteChange,
        onToggleTag = viewModel::onToggleTag,
        onSelectAccount = viewModel::onSelectAccount,
        onSelectSourceAccount = viewModel::onSelectSourceAccount,
        onSelectTargetAccount = viewModel::onSelectTargetAccount,
        onSwapTransferAccounts = viewModel::onSwapTransferAccounts,
        onDateSelected = viewModel::onDateSelected,
        onTimeSelected = viewModel::onTimeSelected,
        onSubmit = viewModel::submitTransaction,
        modifier = modifier,
    )
}
