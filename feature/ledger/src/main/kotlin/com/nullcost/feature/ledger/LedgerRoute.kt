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
    RECYCLE_BIN,
}

private class LedgerRouteViewModels(
    val home: LedgerHomeViewModel,
    val quickEntry: QuickEntryViewModel,
    val edit: TransactionEditViewModel,
    val recycleBin: RecycleBinViewModel,
)

private class LedgerRouteSnackbars(
    val home: SnackbarHostState,
    val quickEntry: SnackbarHostState,
    val recycleBin: SnackbarHostState,
)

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

    val viewModels = rememberLedgerRouteViewModels(
        repository = repository,
        clock = clock,
        zoneId = zoneId,
    )
    val snackbars = remember {
        LedgerRouteSnackbars(
            home = SnackbarHostState(),
            quickEntry = SnackbarHostState(),
            recycleBin = SnackbarHostState(),
        )
    }

    var routeMode by rememberSaveable { mutableStateOf(LedgerRouteMode.HOME) }
    var editingTransactionId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editSessionKey by rememberSaveable { mutableIntStateOf(0) }

    val homeState by viewModels.home.uiState.collectAsState()
    val quickEntryState by viewModels.quickEntry.uiState.collectAsState()
    val editState by viewModels.edit.uiState.collectAsState()
    val recycleBinState by viewModels.recycleBin.uiState.collectAsState()

    BackHandler(enabled = routeMode != LedgerRouteMode.HOME) {
        editingTransactionId = null
        routeMode = LedgerRouteMode.HOME
    }

    LedgerRouteEffects(
        routeMode = routeMode,
        homeMessage = homeState.statusMessage,
        quickEntryMessage = quickEntryState.statusMessage,
        recycleBinMessage = recycleBinState.statusMessage,
        editCompletedMessage = editState.saveCompletedMessage,
        hideAmounts = LocalHideAmounts.current,
        snackbars = snackbars,
        viewModels = viewModels,
        onEditCompleted = { message ->
            viewModels.edit.clearSaveCompletedMessage()
            editingTransactionId = null
            routeMode = LedgerRouteMode.HOME
            viewModels.home.showStatusMessage(message)
        },
    )

    LedgerRouteBody(
        routeMode = routeMode,
        editingTransactionId = editingTransactionId,
        editSessionKey = editSessionKey,
        homeState = homeState,
        quickEntryState = quickEntryState,
        editState = editState,
        recycleBinState = recycleBinState,
        snackbars = snackbars,
        viewModels = viewModels,
        onOpenQuickEntry = {
            viewModels.quickEntry.refreshDefaultDateTimeIfAuto()
            routeMode = LedgerRouteMode.QUICK_ENTRY
        },
        onOpenEdit = { transactionId ->
            editingTransactionId = transactionId
            editSessionKey++
            routeMode = LedgerRouteMode.EDIT_TRANSACTION
        },
        onOpenRecycleBin = { routeMode = LedgerRouteMode.RECYCLE_BIN },
        onReturnHome = {
            editingTransactionId = null
            routeMode = LedgerRouteMode.HOME
        },
        modifier = modifier,
    )
}

@Composable
private fun rememberLedgerRouteViewModels(
    repository: LedgerRepository,
    clock: () -> Long,
    zoneId: ZoneId,
): LedgerRouteViewModels {
    val home: LedgerHomeViewModel = viewModel(
        factory = LedgerHomeViewModel.factory(repository = repository, clock = clock, zoneId = zoneId),
    )
    val quickEntry: QuickEntryViewModel = viewModel(
        factory = QuickEntryViewModel.factory(repository = repository, clock = clock, zoneId = zoneId),
    )
    val edit: TransactionEditViewModel = viewModel(
        factory = TransactionEditViewModel.factory(repository = repository, clock = clock, zoneId = zoneId),
    )
    val recycleBin: RecycleBinViewModel = viewModel(
        factory = RecycleBinViewModel.factory(repository = repository, clock = clock, zoneId = zoneId),
    )
    return remember(home, quickEntry, edit, recycleBin) {
        LedgerRouteViewModels(
            home = home,
            quickEntry = quickEntry,
            edit = edit,
            recycleBin = recycleBin,
        )
    }
}

@Composable
private fun LedgerRouteBody(
    routeMode: LedgerRouteMode,
    editingTransactionId: Long?,
    editSessionKey: Int,
    homeState: LedgerHomeUiState,
    quickEntryState: QuickEntryUiState,
    editState: TransactionEditUiState,
    recycleBinState: RecycleBinUiState,
    snackbars: LedgerRouteSnackbars,
    viewModels: LedgerRouteViewModels,
    onOpenQuickEntry: () -> Unit,
    onOpenEdit: (Long) -> Unit,
    onOpenRecycleBin: () -> Unit,
    onReturnHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (routeMode) {
        LedgerRouteMode.HOME -> LedgerHomeScreen(
            uiState = homeState,
            snackbarHostState = snackbars.home,
            onPreviousMonth = viewModels.home::previousMonth,
            onNextMonth = viewModels.home::nextMonth,
            onSelectYearMonth = viewModels.home::selectYearMonth,
            onJumpToCurrentMonth = viewModels.home::jumpToCurrentMonth,
            onTransactionClick = viewModels.home::openTransactionDetail,
            onDismissDetail = viewModels.home::dismissTransactionDetail,
            onEditTransaction = onOpenEdit,
            onSoftDeleteTransaction = viewModels.home::softDeleteTransaction,
            onOpenRecycleBin = onOpenRecycleBin,
            onOpenRefundDialog = viewModels.home::openRefundDialog,
            onDismissRefundDialog = viewModels.home::dismissRefundDialog,
            onRefundAmountChange = viewModels.home::onRefundAmountChange,
            onSelectFullRefund = viewModels.home::onSelectFullRefund,
            onRefundAccountSelected = viewModels.home::onRefundAccountSelected,
            onRefundDateSelected = viewModels.home::onRefundDateSelected,
            onRefundTimeSelected = viewModels.home::onRefundTimeSelected,
            onRefundExcludeFromStatsChanged = viewModels.home::onRefundExcludeFromStatsChanged,
            onRefundNoteChange = viewModels.home::onRefundNoteChange,
            onSubmitRefund = viewModels.home::submitRefund,
            onAddClick = onOpenQuickEntry,
            modifier = modifier,
        )

        LedgerRouteMode.QUICK_ENTRY -> QuickEntryRouteContent(
            uiState = quickEntryState,
            snackbarHostState = snackbars.quickEntry,
            viewModel = viewModels.quickEntry,
            onNavigateBack = onReturnHome,
            modifier = modifier,
        )

        LedgerRouteMode.EDIT_TRANSACTION -> EditTransactionRouteContent(
            editingTransactionId = editingTransactionId,
            editSessionKey = editSessionKey,
            uiState = editState,
            viewModel = viewModels.edit,
            onNavigateBack = onReturnHome,
            modifier = modifier,
        )

        LedgerRouteMode.RECYCLE_BIN -> RecycleBinScreen(
            uiState = recycleBinState,
            snackbarHostState = snackbars.recycleBin,
            onNavigateBack = onReturnHome,
            onRestoreClick = viewModels.recycleBin::restoreTransaction,
            onRequestPurge = viewModels.recycleBin::requestPurge,
            onConfirmPurge = viewModels.recycleBin::confirmPurge,
            onDismissPurgeDialog = viewModels.recycleBin::dismissPurgeDialog,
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
    routeMode: LedgerRouteMode,
    homeMessage: String?,
    quickEntryMessage: String?,
    recycleBinMessage: String?,
    editCompletedMessage: String?,
    hideAmounts: Boolean,
    snackbars: LedgerRouteSnackbars,
    viewModels: LedgerRouteViewModels,
    onEditCompleted: (String) -> Unit,
) {
    LaunchedEffect(routeMode) {
        snackbars.home.currentSnackbarData?.dismiss()
        snackbars.quickEntry.currentSnackbarData?.dismiss()
        snackbars.recycleBin.currentSnackbarData?.dismiss()
    }
    LaunchedEffect(routeMode, homeMessage) {
        if (routeMode == LedgerRouteMode.HOME && homeMessage != null) {
            try {
                snackbars.home.showSnackbar(
                    message = maskStatusMessageIfHidden(homeMessage, hideAmounts),
                )
            } finally {
                viewModels.home.clearStatusMessage()
            }
        }
    }
    LaunchedEffect(routeMode, quickEntryMessage) {
        if (routeMode == LedgerRouteMode.QUICK_ENTRY && quickEntryMessage != null) {
            try {
                snackbars.quickEntry.showSnackbar(
                    message = maskStatusMessageIfHidden(quickEntryMessage, hideAmounts),
                )
            } finally {
                viewModels.quickEntry.clearStatusMessage()
            }
        }
    }
    LaunchedEffect(routeMode, recycleBinMessage) {
        if (routeMode == LedgerRouteMode.RECYCLE_BIN && recycleBinMessage != null) {
            try {
                snackbars.recycleBin.showSnackbar(
                    message = maskStatusMessageIfHidden(recycleBinMessage, hideAmounts),
                )
            } finally {
                viewModels.recycleBin.clearStatusMessage()
            }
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
    val chatCallbacks = remember(viewModel) {
        ChatQuickEntryCallbacks(
            onInputChange = viewModel::onChatInputChange,
            onClearInput = viewModel::clearChatInput,
            onParseClick = viewModel::parseChatInput,
            onDismissConfirmation = viewModel::dismissChatConfirmation,
            onItemSelectedToggle = viewModel::onChatItemSelectedToggle,
            onItemRemove = viewModel::onChatItemRemove,
            onItemTypeChange = viewModel::onChatItemTypeChange,
            onItemAmountChange = viewModel::onChatItemAmountChange,
            onItemCategoryChange = viewModel::onChatItemCategoryChange,
            onItemAccountChange = viewModel::onChatItemAccountChange,
            onItemDateChange = viewModel::onChatItemDateChange,
            onItemNoteChange = viewModel::onChatItemNoteChange,
            onItemExcludeFromStatsChange = viewModel::onChatItemExcludeFromStatsChange,
            onConfirmAll = viewModel::confirmChatItems,
        )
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
        onToggleExcludeFromStats = viewModel::onToggleExcludeFromStats,
        onSubmit = viewModel::submitTransaction,
        chatCallbacks = chatCallbacks,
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
