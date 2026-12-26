package com.nullcost.feature.assets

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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nullcost.core.ui.LocalHideAmounts
import com.nullcost.core.ui.MoneyMaskFormatter
import com.nullcost.core.ui.components.ConfirmActionDialog
import java.time.LocalDate
import kotlinx.coroutines.channels.Channel

const val ASSETS_ROUTE: String = "assets"

private val ASSETS_STATUS_AMOUNT_REGEX: Regex = Regex("[+-]?[¥￥]\\s*[+-]?[0-9,]+(?:\\.[0-9]{1,2})?")

@Composable
fun AssetsRoute(
    repository: AssetsRepository? = null,
    savingsPlanRepository: SavingsPlanRepository? = null,
    loanRepository: LoanRepository? = null,
    todayEpochDayProvider: () -> Long = { LocalDate.now().toEpochDay() },
    modifier: Modifier = Modifier,
) {
    if (repository == null) {
        AssetsFallbackScreen(modifier = modifier)
        return
    }

    val resolvedSavingsPlanRepository = remember(repository, savingsPlanRepository) {
        savingsPlanRepository ?: repository.createSavingsPlanRepository()
    }
    val resolvedLoanRepository = remember(repository, loanRepository) {
        loanRepository ?: repository.createLoanRepository()
    }
    val viewModel: AssetsViewModel = viewModel(
        factory = AssetsViewModel.factory(repository),
    )
    val savingsPlanViewModel: SavingsPlanViewModel = viewModel(
        factory = SavingsPlanViewModel.factory(
            repository = resolvedSavingsPlanRepository,
            todayEpochDayProvider = todayEpochDayProvider,
        ),
    )
    val loanViewModel: LoanViewModel = viewModel(
        factory = LoanViewModel.factory(
            repository = resolvedLoanRepository,
            todayEpochDayProvider = todayEpochDayProvider,
        ),
    )
    val uiState by viewModel.uiState.collectAsState()
    val savingsPlanUiState by savingsPlanViewModel.uiState.collectAsState()
    val loanUiState by loanViewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(AssetsTab.ACCOUNTS) }
    val snackbarHostState = remember { SnackbarHostState() }
    AssetsSnackbarEffects(
        snackbarHostState = snackbarHostState,
        accountStatusMessage = uiState.statusMessage,
        accountStatusMessageId = uiState.statusMessageId,
        onClearAccountStatus = { id -> viewModel.clearStatusMessage(id) },
        savingsPlanStatusMessage = savingsPlanUiState.statusMessage,
        savingsPlanStatusMessageId = savingsPlanUiState.statusMessageId,
        onClearSavingsPlanStatus = { id -> savingsPlanViewModel.clearStatusMessage(id) },
        loanStatusMessage = loanUiState.statusMessage,
        loanStatusMessageId = loanUiState.statusMessageId,
        onClearLoanStatus = { id -> loanViewModel.clearStatusMessage(id) },
    )

    AssetsRouteScaffold(
        uiState = uiState,
        savingsPlanUiState = savingsPlanUiState,
        loanUiState = loanUiState,
        selectedTab = selectedTab,
        onSelectTab = { selectedTab = it },
        snackbarHostState = snackbarHostState,
        todayEpochDayProvider = todayEpochDayProvider,
        viewModel = viewModel,
        savingsPlanViewModel = savingsPlanViewModel,
        loanViewModel = loanViewModel,
        modifier = modifier,
    )
}

@Composable
private fun AssetsRouteScaffold(
    uiState: AssetsUiState,
    savingsPlanUiState: SavingsPlanUiState,
    loanUiState: LoanUiState,
    selectedTab: AssetsTab,
    onSelectTab: (AssetsTab) -> Unit,
    snackbarHostState: SnackbarHostState,
    todayEpochDayProvider: () -> Long,
    viewModel: AssetsViewModel,
    savingsPlanViewModel: SavingsPlanViewModel,
    loanViewModel: LoanViewModel,
    modifier: Modifier = Modifier,
) {
    AssetsScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onAddAccount = { viewModel.openCreateDialog() },
        onCalibrateAccount = viewModel::openCalibrationDialog,
        onEditAccount = viewModel::openEditDialog,
        onRequestArchiveAccount = viewModel::requestArchive,
        onRestoreAccount = viewModel::restoreAccount,
        onRequestPermanentDeleteAccount = viewModel::requestPermanentDelete,
        onToggleArchivedSection = viewModel::toggleArchivedSection,
        selectedTab = selectedTab,
        onSelectTab = onSelectTab,
        savingsPlanUiState = savingsPlanUiState,
        onAddSavingsPlan = savingsPlanViewModel::openCreateDialog,
        onEditSavingsPlan = savingsPlanViewModel::openEditDialog,
        onRequestArchiveSavingsPlan = savingsPlanViewModel::requestArchive,
        onRestoreSavingsPlan = savingsPlanViewModel::restorePlan,
        onToggleArchivedSavingsPlans = savingsPlanViewModel::toggleArchivedSection,
        loanUiState = loanUiState,
        onSelectLoanFilter = loanViewModel::selectFilter,
        onAddLoan = { loanViewModel.openCreateDialog() },
        onRepayLoan = loanViewModel::openRepaymentDialog,
        onOpenLoanDetail = loanViewModel::openDetail,
        onEditLoan = loanViewModel::openEditDialog,
        onRequestDeleteLoan = loanViewModel::requestSoftDelete,
        onRestoreLoan = loanViewModel::restoreLoan,
        onToggleSettledLoans = loanViewModel::toggleSettledSection,
        onToggleDeletedLoans = loanViewModel::toggleDeletedSection,
        modifier = modifier,
    )

    AssetsDialogs(uiState = uiState, viewModel = viewModel)
    SavingsPlanDialogs(
        uiState = savingsPlanUiState,
        todayEpochDayProvider = todayEpochDayProvider,
        viewModel = savingsPlanViewModel,
    )
    LoanDialogsHost(
        uiState = loanUiState,
        todayEpochDayProvider = todayEpochDayProvider,
        viewModel = loanViewModel,
    )
}

@Composable
internal fun AssetsSnackbarEffects(
    snackbarHostState: SnackbarHostState,
    accountStatusMessage: String?,
    accountStatusMessageId: Long,
    onClearAccountStatus: (Long) -> Unit,
    savingsPlanStatusMessage: String?,
    savingsPlanStatusMessageId: Long,
    onClearSavingsPlanStatus: (Long) -> Unit,
    loanStatusMessage: String? = null,
    loanStatusMessageId: Long = 0L,
    onClearLoanStatus: (Long) -> Unit = {},
) {
    val hideAmounts = LocalHideAmounts.current
    val latestHideAmounts by rememberUpdatedState(hideAmounts)
    val latestClearAccountStatus by rememberUpdatedState(onClearAccountStatus)
    val latestClearSavingsPlanStatus by rememberUpdatedState(onClearSavingsPlanStatus)
    val latestClearLoanStatus by rememberUpdatedState(onClearLoanStatus)
    val queue = remember { Channel<PendingAssetsSnackbar>(Channel.UNLIMITED) }

    LaunchedEffect(hideAmounts) {
        if (hideAmounts) {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    LaunchedEffect(accountStatusMessageId, accountStatusMessage) {
        val message = accountStatusMessage ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        queue.trySend(
            PendingAssetsSnackbar(
                source = AssetsSnackbarSource.ACCOUNT,
                id = accountStatusMessageId,
                message = message,
            ),
        )
    }

    LaunchedEffect(savingsPlanStatusMessageId, savingsPlanStatusMessage) {
        val message = savingsPlanStatusMessage ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        queue.trySend(
            PendingAssetsSnackbar(
                source = AssetsSnackbarSource.SAVINGS_PLAN,
                id = savingsPlanStatusMessageId,
                message = message,
            ),
        )
    }

    LaunchedEffect(loanStatusMessageId, loanStatusMessage) {
        val message = loanStatusMessage ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        queue.trySend(
            PendingAssetsSnackbar(
                source = AssetsSnackbarSource.LOAN,
                id = loanStatusMessageId,
                message = message,
            ),
        )
    }

    LaunchedEffect(snackbarHostState) {
        for (pending in queue) {
            try {
                snackbarHostState.currentSnackbarData?.dismiss()
                val formatted = maskAssetsStatusMessageIfHidden(
                    message = pending.message,
                    hideAmounts = latestHideAmounts,
                )
                snackbarHostState.showSnackbar(message = formatted)
            } finally {
                when (pending.source) {
                    AssetsSnackbarSource.ACCOUNT -> latestClearAccountStatus(pending.id)
                    AssetsSnackbarSource.SAVINGS_PLAN -> latestClearSavingsPlanStatus(pending.id)
                    AssetsSnackbarSource.LOAN -> latestClearLoanStatus(pending.id)
                }
            }
        }
    }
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

    uiState.pendingPermanentDeleteAccount?.let { account ->
        ConfirmActionDialog(
            title = "永久删除账户「${account.name}」？",
            message = "该账户未关联任何历史流水、存款计划或借支记录。永久删除后将彻底移除且无法恢复，请确认是否继续。",
            confirmLabel = "永久删除",
            isDestructive = true,
            onConfirm = viewModel::confirmPermanentDelete,
            onDismiss = { viewModel.requestPermanentDelete(null) },
        )
    }
}

@Composable
private fun SavingsPlanDialogs(
    uiState: SavingsPlanUiState,
    todayEpochDayProvider: () -> Long,
    viewModel: SavingsPlanViewModel,
) {
    uiState.editor?.let { editor ->
        SavingsPlanEditorDialog(
            editor = editor,
            availableAccounts = uiState.availableAccounts,
            todayEpochDay = todayEpochDayProvider(),
            onNameChange = { viewModel.updateEditor(name = it) },
            onTargetAmountChange = { viewModel.updateEditor(targetAmountText = it) },
            onTargetDateChange = viewModel::setEditorTargetDate,
            onApplyDatePreset = viewModel::applyEditorTargetDatePreset,
            onToggleAccount = viewModel::toggleEditorAccount,
            onNoteChange = { viewModel.updateEditor(note = it) },
            onSave = viewModel::saveEditor,
            onDismiss = viewModel::dismissEditor,
        )
    }

    uiState.pendingArchivePlan?.let { plan ->
        ConfirmActionDialog(
            title = "归档计划「${plan.name}」？",
            message = "归档后将从进行中的存款计划隐藏，已关联的账户与资金数据不受影响，随时可在已归档计划中恢复。",
            confirmLabel = "确认归档",
            onConfirm = viewModel::confirmArchive,
            onDismiss = { viewModel.requestArchive(null) },
        )
    }
}

@Composable
private fun LoanDialogsHost(
    uiState: LoanUiState,
    todayEpochDayProvider: () -> Long,
    viewModel: LoanViewModel,
) {
    uiState.editor?.let { editor ->
        LoanEditorDialog(
            editor = editor,
            availableAccounts = uiState.availableAccounts,
            todayEpochDay = todayEpochDayProvider(),
            onDirectionChange = { viewModel.updateEditor(direction = it) },
            onCounterpartyChange = { viewModel.updateEditor(counterparty = it) },
            onPrincipalChange = { viewModel.updateEditor(principalText = it) },
            onOccurredDateChange = { viewModel.updateEditor(occurredDateEpochDay = it) },
            onDueDateChange = { due ->
                if (due == null) {
                    viewModel.updateEditor(clearDueDate = true)
                } else {
                    viewModel.updateEditor(dueDateEpochDay = due)
                }
            },
            onAccountSelect = { accId ->
                if (accId == null) {
                    viewModel.updateEditor(clearAccount = true)
                } else {
                    viewModel.updateEditor(accountId = accId)
                }
            },
            onNoteChange = { viewModel.updateEditor(note = it) },
            onSave = viewModel::saveEditor,
            onDismiss = viewModel::dismissEditor,
        )
    }

    uiState.repaymentDialog?.let { repaymentState ->
        LoanRepaymentDialog(
            state = repaymentState,
            availableAccounts = uiState.availableAccounts,
            onAmountChange = { viewModel.updateRepaymentDialog(amountText = it) },
            onSettleInFullChange = { viewModel.updateRepaymentDialog(settleInFull = it) },
            onRepaidDateChange = { viewModel.updateRepaymentDialog(repaidDateEpochDay = it) },
            onAccountSelect = { accId ->
                if (accId == null) {
                    viewModel.updateRepaymentDialog(clearAccount = true)
                } else {
                    viewModel.updateRepaymentDialog(accountId = accId)
                }
            },
            onNoteChange = { viewModel.updateRepaymentDialog(note = it) },
            onConfirm = viewModel::saveRepayment,
            onDismiss = viewModel::dismissRepaymentDialog,
        )
    }

    uiState.detailLoan?.let { detailItem ->
        LoanDetailDialog(
            item = detailItem,
            onRepay = { viewModel.openRepaymentDialog(detailItem.loan) },
            onDismiss = viewModel::dismissDetail,
        )
    }

    uiState.pendingDeleteLoan?.let { loan ->
        ConfirmActionDialog(
            title = "移除「${loan.counterparty}」借支记录？",
            message = "移除后将移入已移除列表（软删除），若已关联账户资金流，相关本金与核销余额变动将自动回滚，随时可在已移除借支中恢复。",
            confirmLabel = "确认移除",
            onConfirm = viewModel::confirmSoftDelete,
            onDismiss = { viewModel.requestSoftDelete(null) },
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
