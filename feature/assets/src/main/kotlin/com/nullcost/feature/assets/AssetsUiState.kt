package com.nullcost.feature.assets

import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.model.Money
import com.nullcost.core.model.NetWorthSummary
import com.nullcost.core.model.sumOfMoney

enum class AssetsTab {
    ACCOUNTS,
    SAVINGS_PLANS,
    LOANS,
}

internal enum class AssetsSnackbarSource {
    ACCOUNT,
    SAVINGS_PLAN,
    LOAN,
}

internal data class PendingAssetsSnackbar(
    val source: AssetsSnackbarSource,
    val id: Long,
    val message: String,
)

internal data class AccountTabActions(
    val onAddAccount: () -> Unit,
    val onCalibrateAccount: (Account) -> Unit,
    val onEditAccount: (Account) -> Unit,
    val onRequestArchiveAccount: (Account) -> Unit,
    val onRestoreAccount: (Account) -> Unit,
    val onRequestPermanentDeleteAccount: (Account) -> Unit = {},
    val onToggleArchivedSection: () -> Unit,
    val onOpenLoansTab: () -> Unit = {},
)

internal data class LoanTabActions(
    val onSelectFilter: (LoanDirectionFilter) -> Unit = {},
    val onAddLoan: () -> Unit = {},
    val onRepayLoan: (LoanRecord) -> Unit = {},
    val onOpenLoanDetail: (Long) -> Unit = {},
    val onEditLoan: (LoanRecord) -> Unit = {},
    val onRequestDeleteLoan: (LoanRecord) -> Unit = {},
    val onRestoreLoan: (LoanRecord) -> Unit = {},
    val onToggleSettledLoans: () -> Unit = {},
    val onToggleDeletedLoans: () -> Unit = {},
)

/**
 * Dialog state for creating or editing a deposit or liability account.
 */
data class AccountEditorState(
    val editingAccountId: Long? = null,
    val lockedPolarityIsLiability: Boolean? = null,
    val existingBalance: Money = Money.ZERO,
    val name: String = "",
    val type: AccountType = AccountType.BANK_CARD,
    val initialBalanceText: String = "",
    val isInitialBalanceNegative: Boolean = false,
    val creditLimitText: String = "",
    val billingDayText: String = "",
    val dueDayText: String = "",
    val includeInNetWorth: Boolean = true,
    val colorArgb: Long = AccountTypeCatalog.specFor(AccountType.BANK_CARD).defaultColorArgb,
    val hasCustomColor: Boolean = false,
    val note: String = "",
    val errors: AccountFieldErrors = AccountFieldErrors(),
    val submitError: String? = null,
    val isSaving: Boolean = false,
) {
    val isEditing: Boolean
        get() = editingAccountId != null

    val isLiability: Boolean
        get() = lockedPolarityIsLiability ?: type.defaultIsLiability

    fun toFormInput(): AccountFormInput = AccountFormInput(
        name = name,
        type = type,
        initialBalanceText = initialBalanceText,
        creditLimitText = creditLimitText,
        billingDayText = billingDayText,
        dueDayText = dueDayText,
        includeInNetWorth = includeInNetWorth,
        colorArgb = colorArgb,
        note = note,
        initialBalanceNegative = isInitialBalanceNegative,
    )
}

/**
 * Dialog state for manually calibrating an active account's live balance.
 * Target balance input always starts blank so privacy mode never leaks hidden balances.
 */
data class BalanceCalibrationState(
    val accountId: Long,
    val accountName: String,
    val accountType: AccountType,
    val isLiability: Boolean,
    val currentBalance: Money,
    val targetBalanceText: String = "",
    val isTargetBalanceNegative: Boolean = false,
    val note: String = "",
    val errors: BalanceCalibrationFieldErrors = BalanceCalibrationFieldErrors(),
    val submitError: String? = null,
    val isSaving: Boolean = false,
) {
    val previewTargetBalance: Money?
        get() = BalanceCalibrationFormValidator.parseTargetBalancePreview(
            raw = targetBalanceText,
            applyNegativeSign = isTargetBalanceNegative,
        )

    val previewDelta: Money?
        get() = previewTargetBalance?.let { target ->
            runCatching { Money.ofCents(Math.subtractExact(target.cents, currentBalance.cents)) }.getOrNull()
        }

    fun toFormInput(): BalanceCalibrationFormInput = BalanceCalibrationFormInput(
        accountId = accountId,
        currentBalance = currentBalance,
        targetBalanceText = targetBalanceText,
        targetBalanceNegative = isTargetBalanceNegative,
        note = note,
    )
}

/**
 * Immutable UI state for the Deposit & Liability Accounts screen with live net worth overview
 * and manual balance calibration.
 */
data class AssetsUiState(
    val isLoading: Boolean = true,
    val netWorthSummary: NetWorthSummary = NetWorthSummary(
        totalAssets = Money.ZERO,
        totalLiabilities = Money.ZERO,
        netWorth = Money.ZERO,
    ),
    val excludedFromNetWorthCount: Int = 0,
    val activeUnsettledLoanCount: Int = 0,
    val assetAccounts: List<Account> = emptyList(),
    val liabilityAccounts: List<Account> = emptyList(),
    val archivedAccounts: List<Account> = emptyList(),
    val assetGroupTotal: Money = Money.ZERO,
    val liabilityGroupTotal: Money = Money.ZERO,
    val unsettledLendTotal: Money = Money.ZERO,
    val unsettledLendCount: Int = 0,
    val unsettledBorrowTotal: Money = Money.ZERO,
    val unsettledBorrowCount: Int = 0,
    val isArchivedExpanded: Boolean = false,
    val editor: AccountEditorState? = null,
    val calibration: BalanceCalibrationState? = null,
    val pendingArchiveAccount: Account? = null,
    val pendingPermanentDeleteAccount: Account? = null,
    val statusMessage: String? = null,
    val statusMessageId: Long = 0L,
) {
    val hasActiveAccounts: Boolean
        get() = assetAccounts.isNotEmpty() || liabilityAccounts.isNotEmpty()
}

internal data class AssetsInteractionState(
    val isArchivedExpanded: Boolean = false,
    val editor: AccountEditorState? = null,
    val calibration: BalanceCalibrationState? = null,
    val pendingArchiveAccount: Account? = null,
    val pendingPermanentDeleteAccount: Account? = null,
    val isDeleteInProgress: Boolean = false,
    val statusMessage: String? = null,
    val statusMessageId: Long = 0L,
)

internal fun AssetsInteractionState.withStatusMessage(message: String): AssetsInteractionState = copy(
    statusMessage = message,
    statusMessageId = statusMessageId + 1L,
)

internal sealed interface AccountEditorSubmitValidation {
    data class Create(val draft: AccountCreateDraft) : AccountEditorSubmitValidation
    data class Update(val draft: AccountUpdateDraft) : AccountEditorSubmitValidation
    data class InvalidFields(val errors: AccountFieldErrors) : AccountEditorSubmitValidation
    data class Failed(val message: String) : AccountEditorSubmitValidation
}

internal fun validateEditorSubmission(editor: AccountEditorState): AccountEditorSubmitValidation {
    val editingId = editor.editingAccountId
    return if (editingId == null) {
        runCatching { AccountFormValidator.validateForCreate(editor.toFormInput()) }.fold(
            onSuccess = { result ->
                when (result) {
                    is AccountCreateValidationResult.Valid -> AccountEditorSubmitValidation.Create(result.draft)
                    is AccountCreateValidationResult.Invalid -> {
                        AccountEditorSubmitValidation.InvalidFields(result.errors)
                    }
                }
            },
            onFailure = { error -> AccountEditorSubmitValidation.Failed(error.message ?: "保存账户失败") },
        )
    } else {
        val expectedLiability = editor.lockedPolarityIsLiability ?: editor.type.defaultIsLiability
        runCatching {
            AccountFormValidator.validateForUpdate(
                accountId = editingId,
                expectedIsLiability = expectedLiability,
                input = editor.toFormInput(),
            )
        }.fold(
            onSuccess = { result ->
                when (result) {
                    is AccountUpdateValidationResult.Valid -> AccountEditorSubmitValidation.Update(result.draft)
                    is AccountUpdateValidationResult.Invalid -> {
                        AccountEditorSubmitValidation.InvalidFields(result.errors)
                    }
                }
            },
            onFailure = { error -> AccountEditorSubmitValidation.Failed(error.message ?: "更新账户失败") },
        )
    }
}

internal fun AccountFieldErrors.clearChanged(
    nameChanged: Boolean,
    balanceChanged: Boolean,
    creditLimitChanged: Boolean,
    billingDayChanged: Boolean,
    dueDayChanged: Boolean,
): AccountFieldErrors = copy(
    nameError = if (nameChanged) null else nameError,
    balanceError = if (balanceChanged) null else balanceError,
    creditLimitError = if (creditLimitChanged) null else creditLimitError,
    billingDayError = if (billingDayChanged) null else billingDayError,
    dueDayError = if (dueDayChanged) null else dueDayError,
)

internal fun reconcileCalibrationWithAccounts(
    state: AssetsInteractionState,
    allAccounts: List<Account>,
): AssetsInteractionState {
    val open = state.calibration ?: return state
    if (open.isSaving) return state
    val live = allAccounts.firstOrNull { it.id == open.accountId }
    return when {
        live == null -> state.copy(
            calibration = null,
        ).withStatusMessage("未找到指定账户，已关闭余额校准")
        live.archived -> state.copy(
            calibration = null,
        ).withStatusMessage("该账户已归档，无法校准余额")
        live.balance != open.currentBalance ||
            live.name != open.accountName ||
            live.type != open.accountType -> state.copy(
            calibration = open.copy(
                accountName = live.name,
                accountType = live.type,
                isLiability = live.isLiability,
                currentBalance = live.balance,
                errors = if (live.balance != open.currentBalance) {
                    open.errors.copy(targetBalanceError = null)
                } else {
                    open.errors
                },
                submitError = if (live.balance != open.currentBalance) null else open.submitError,
            ),
        )
        else -> state
    }
}

internal fun normalizeCalibrationInput(
    current: BalanceCalibrationState,
    targetBalanceText: String?,
    isTargetBalanceNegative: Boolean?,
): Pair<String, Boolean> {
    if (isTargetBalanceNegative != null && targetBalanceText == null) {
        return stripSingleLeadingSign(current.targetBalanceText) to isTargetBalanceNegative
    }
    val rawText = targetBalanceText ?: current.targetBalanceText
    val trimmedStart = rawText.trimStart()
    return when {
        targetBalanceText != null && trimmedStart.startsWith('-') -> {
            trimmedStart.drop(1).trimStart() to true
        }
        targetBalanceText != null && trimmedStart.startsWith('+') -> {
            trimmedStart.drop(1).trimStart() to false
        }
        else -> {
            rawText to (isTargetBalanceNegative ?: current.isTargetBalanceNegative)
        }
    }
}

private fun stripSingleLeadingSign(text: String): String {
    val trimmedStart = text.trimStart()
    return if (trimmedStart.startsWith('-') || trimmedStart.startsWith('+')) {
        trimmedStart.drop(1).trimStart()
    } else {
        text
    }
}

internal fun buildAssetsUiState(
    allAccounts: List<Account>,
    activeLoans: List<LoanRecord>,
    local: AssetsInteractionState,
): AssetsUiState {
    val activeAccounts = allAccounts.filterNot { it.archived }
    val assetAccounts = activeAccounts.filterNot { it.isLiability }
    val liabilityAccounts = activeAccounts.filter { it.isLiability }
    val archivedAccounts = allAccounts.filter { it.archived }
    val accountsById = allAccounts.associateBy { it.id }

    val liveEditor = local.editor?.let { editor ->
        val liveBalance = editor.editingAccountId?.let { accountsById[it]?.balance }
        if (liveBalance != null) editor.copy(existingBalance = liveBalance) else editor
    }
    val liveCalibration = local.calibration?.let { calibration ->
        val liveAccount = accountsById[calibration.accountId]
        if (liveAccount != null && !liveAccount.archived) {
            calibration.copy(
                accountName = liveAccount.name,
                accountType = liveAccount.type,
                isLiability = liveAccount.isLiability,
                currentBalance = liveAccount.balance,
            )
        } else {
            null
        }
    }

    val unsettledLoans = activeLoans.filter { !it.isDeleted && !it.settled }
    val unsettledLendLoans = unsettledLoans.filter { it.direction == LoanDirection.LEND }
    val unsettledBorrowLoans = unsettledLoans.filter { it.direction == LoanDirection.BORROW }

    return AssetsUiState(
        isLoading = false,
        netWorthSummary = LedgerCalculator.calculateNetWorth(
            accounts = allAccounts,
            loans = activeLoans,
        ),
        excludedFromNetWorthCount = activeAccounts.count { !it.includeInNetWorth },
        activeUnsettledLoanCount = unsettledLoans.size,
        assetAccounts = assetAccounts,
        liabilityAccounts = liabilityAccounts,
        archivedAccounts = archivedAccounts,
        assetGroupTotal = assetAccounts.sumOfMoney { it.balance },
        liabilityGroupTotal = liabilityAccounts.sumOfMoney { it.balance },
        unsettledLendTotal = unsettledLendLoans.sumOfMoney { it.remainingAmount },
        unsettledLendCount = unsettledLendLoans.size,
        unsettledBorrowTotal = unsettledBorrowLoans.sumOfMoney { it.remainingAmount },
        unsettledBorrowCount = unsettledBorrowLoans.size,
        isArchivedExpanded = local.isArchivedExpanded,
        editor = liveEditor,
        calibration = liveCalibration,
        pendingArchiveAccount = local.pendingArchiveAccount,
        pendingPermanentDeleteAccount = local.pendingPermanentDeleteAccount?.takeIf { pending ->
            archivedAccounts.any { it.id == pending.id }
        },
        statusMessage = local.statusMessage,
        statusMessageId = local.statusMessageId,
    )
}
