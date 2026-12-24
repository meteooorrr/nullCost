package com.nullcost.feature.ledger

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import java.time.ZoneId

const val LEDGER_ROUTE: String = "ledger"

private val STATUS_AMOUNT_REGEX: Regex = Regex("[+-]?¥[0-9,]+(?:\\.[0-9]{1,2})?")

private enum class LedgerRouteMode {
    HOME,
    QUICK_ENTRY,
    EDIT_TRANSACTION,
}

@Composable
fun LedgerRoute(
    repository: LedgerRepository? = null,
    modifier: Modifier = Modifier,
    clock: () -> Long = System::currentTimeMillis,
    zoneId: ZoneId = ZoneId.systemDefault(),
) {
    if (repository == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = "nullCost · 记账")
        }
        return
    }

    val homeViewModel: LedgerHomeViewModel = viewModel(
        factory = LedgerHomeViewModel.factory(repository = repository, clock = clock, zoneId = zoneId),
    )
    val quickEntryViewModel: QuickEntryViewModel = viewModel(
        factory = QuickEntryViewModel.factory(repository = repository, clock = clock, zoneId = zoneId),
    )
    val editViewModel: TransactionEditViewModel = viewModel(
        factory = TransactionEditViewModel.factory(repository = repository, clock = clock, zoneId = zoneId),
    )

    var routeMode by rememberSaveable { mutableStateOf(LedgerRouteMode.HOME) }
    var editingTransactionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editSessionKey by rememberSaveable { mutableIntStateOf(0) }

    val homeState by homeViewModel.uiState.collectAsState()
    val quickEntryState by quickEntryViewModel.uiState.collectAsState()
    val editState by editViewModel.uiState.collectAsState()
    val homeSnackbarHostState = remember { SnackbarHostState() }
    val quickEntrySnackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = routeMode != LedgerRouteMode.HOME) {
        editingTransactionId = null
        routeMode = LedgerRouteMode.HOME
    }

    LedgerRouteEffects(
        homeMessage = homeState.statusMessage,
        quickEntryMessage = quickEntryState.statusMessage,
        editCompletedMessage = editState.saveCompletedMessage,
        hideAmounts = LocalHideAmounts.current,
        homeSnackbarHostState = homeSnackbarHostState,
        quickEntrySnackbarHostState = quickEntrySnackbarHostState,
        onClearHomeMessage = homeViewModel::clearStatusMessage,
        onClearQuickEntryMessage = quickEntryViewModel::clearStatusMessage,
        onEditCompleted = { message ->
            editViewModel.clearSaveCompletedMessage()
            editingTransactionId = null
            routeMode = LedgerRouteMode.HOME
            homeViewModel.showStatusMessage(message)
        },
    )

    LedgerRouteBody(
        routeMode = routeMode,
        editingTransactionId = editingTransactionId,
        editSessionKey = editSessionKey,
        homeState = homeState,
        quickEntryState = quickEntryState,
        editState = editState,
        homeSnackbarHostState = homeSnackbarHostState,
        quickEntrySnackbarHostState = quickEntrySnackbarHostState,
        homeViewModel = homeViewModel,
        quickEntryViewModel = quickEntryViewModel,
        editViewModel = editViewModel,
        onOpenQuickEntry = {
            quickEntryViewModel.refreshDefaultDateTimeIfAuto()
            routeMode = LedgerRouteMode.QUICK_ENTRY
        },
        onOpenEdit = { transactionId ->
            editingTransactionId = transactionId
            editSessionKey++
            routeMode = LedgerRouteMode.EDIT_TRANSACTION
        },
        onReturnHome = {
            editingTransactionId = null
            routeMode = LedgerRouteMode.HOME
        },
        modifier = modifier,
    )
}

@Composable
private fun LedgerRouteBody(
    routeMode: LedgerRouteMode,
    editingTransactionId: Long?,
    editSessionKey: Int,
    homeState: LedgerHomeUiState,
    quickEntryState: QuickEntryUiState,
    editState: TransactionEditUiState,
    homeSnackbarHostState: SnackbarHostState,
    quickEntrySnackbarHostState: SnackbarHostState,
    homeViewModel: LedgerHomeViewModel,
    quickEntryViewModel: QuickEntryViewModel,
    editViewModel: TransactionEditViewModel,
    onOpenQuickEntry: () -> Unit,
    onOpenEdit: (Long) -> Unit,
    onReturnHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (routeMode) {
        LedgerRouteMode.HOME -> LedgerHomeScreen(
            uiState = homeState,
            snackbarHostState = homeSnackbarHostState,
            onPreviousMonth = homeViewModel::previousMonth,
            onNextMonth = homeViewModel::nextMonth,
            onSelectYearMonth = homeViewModel::selectYearMonth,
            onJumpToCurrentMonth = homeViewModel::jumpToCurrentMonth,
            onTransactionClick = homeViewModel::openTransactionDetail,
            onDismissDetail = homeViewModel::dismissTransactionDetail,
            onEditTransaction = onOpenEdit,
            onOpenRefundDialog = homeViewModel::openRefundDialog,
            onDismissRefundDialog = homeViewModel::dismissRefundDialog,
            onRefundAmountChange = homeViewModel::onRefundAmountChange,
            onSelectFullRefund = homeViewModel::onSelectFullRefund,
            onRefundAccountSelected = homeViewModel::onRefundAccountSelected,
            onRefundDateSelected = homeViewModel::onRefundDateSelected,
            onRefundTimeSelected = homeViewModel::onRefundTimeSelected,
            onRefundExcludeFromStatsChanged = homeViewModel::onRefundExcludeFromStatsChanged,
            onRefundNoteChange = homeViewModel::onRefundNoteChange,
            onSubmitRefund = homeViewModel::submitRefund,
            onAddClick = onOpenQuickEntry,
            modifier = modifier,
        )

        LedgerRouteMode.QUICK_ENTRY -> QuickEntryRouteContent(
            uiState = quickEntryState,
            snackbarHostState = quickEntrySnackbarHostState,
            viewModel = quickEntryViewModel,
            onNavigateBack = onReturnHome,
            modifier = modifier,
        )

        LedgerRouteMode.EDIT_TRANSACTION -> EditTransactionRouteContent(
            editingTransactionId = editingTransactionId,
            editSessionKey = editSessionKey,
            uiState = editState,
            viewModel = editViewModel,
            onNavigateBack = onReturnHome,
            modifier = modifier,
        )
    }
}

internal fun maskStatusMessageIfHidden(
    message: String,
    hideAmounts: Boolean,
): String = if (hideAmounts) {
    STATUS_AMOUNT_REGEX.replace(message, MoneyMaskFormatter.MASKED_PLACEHOLDER)
} else {
    message
}

@Composable
private fun LedgerRouteEffects(
    homeMessage: String?,
    quickEntryMessage: String?,
    editCompletedMessage: String?,
    hideAmounts: Boolean,
    homeSnackbarHostState: SnackbarHostState,
    quickEntrySnackbarHostState: SnackbarHostState,
    onClearHomeMessage: () -> Unit,
    onClearQuickEntryMessage: () -> Unit,
    onEditCompleted: (String) -> Unit,
) {
    LaunchedEffect(homeMessage) {
        if (homeMessage != null) {
            homeSnackbarHostState.showSnackbar(
                message = maskStatusMessageIfHidden(homeMessage, hideAmounts),
            )
            onClearHomeMessage()
        }
    }
    LaunchedEffect(quickEntryMessage) {
        if (quickEntryMessage != null) {
            quickEntrySnackbarHostState.showSnackbar(
                message = maskStatusMessageIfHidden(quickEntryMessage, hideAmounts),
            )
            onClearQuickEntryMessage()
        }
    }
    LaunchedEffect(editCompletedMessage) {
        if (editCompletedMessage != null) {
            onEditCompleted(editCompletedMessage)
        }
    }
}

@Composable
private fun QuickEntryRouteContent(
    uiState: QuickEntryUiState,
    snackbarHostState: SnackbarHostState,
    viewModel: QuickEntryViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
        onToggleExcludeFromStats = viewModel::onToggleExcludeFromStats,
        onSubmit = viewModel::submitTransaction,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
    )
}

@Composable
private fun EditTransactionRouteContent(
    editingTransactionId: Long?,
    editSessionKey: Int,
    uiState: TransactionEditUiState,
    viewModel: TransactionEditViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(editingTransactionId, editSessionKey) {
        if (editingTransactionId != null) {
            viewModel.loadTransaction(editingTransactionId)
        }
    }
    TransactionEditScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onSelectType = viewModel::selectType,
        onAmountInputChange = viewModel::onAmountInputChange,
        onCategorySelected = viewModel::onCategorySelected,
        onNoteChange = viewModel::onNoteChange,
        onToggleTag = viewModel::onToggleTag,
        onSelectAccount = viewModel::onSelectAccount,
        onSelectSourceAccount = viewModel::onSelectSourceAccount,
        onSelectTargetAccount = viewModel::onSelectTargetAccount,
        onSwapTransferAccounts = viewModel::onSwapTransferAccounts,
        onDateSelected = viewModel::onDateSelected,
        onTimeSelected = viewModel::onTimeSelected,
        onToggleExcludeFromStats = viewModel::onToggleExcludeFromStats,
        onSave = viewModel::saveChanges,
        modifier = modifier,
    )
}
