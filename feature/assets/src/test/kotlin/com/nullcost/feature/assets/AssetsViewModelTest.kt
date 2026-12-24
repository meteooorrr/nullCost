package com.nullcost.feature.assets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AssetsViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: NullCostDatabase
    private lateinit var repository: AssetsRepository
    private lateinit var viewModel: AssetsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = AssetsRepository(
            database = database,
            clock = { 1_700_000_000_000L },
            zoneId = { ZoneId.of("Asia/Shanghai") },
        )
        viewModel = AssetsViewModel(repository = repository)
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun awaitState(
        predicate: (AssetsUiState) -> Boolean,
    ): AssetsUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    @Test
    fun groupsActiveAssetAndLiabilityAccountsWithExactSubtotalsAndArchivedSeparation() = runBlocking {
        repository.createAccount(
            AccountCreateDraft(
                name = "招商银行",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(1_250_050L),
            ),
        )
        repository.createAccount(
            AccountCreateDraft(
                name = "支付宝",
                type = AccountType.ALIPAY,
                initialBalance = Money.ofCents(349_950L),
            ),
        )
        repository.createAccount(
            AccountCreateDraft(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofCents(210_000L),
                creditLimit = Money.ofCents(2_000_000L),
                billingDay = 5,
                dueDay = 25,
            ),
        )
        val archivedId = repository.createAccount(
            AccountCreateDraft(
                name = "旧现金包",
                type = AccountType.CASH,
                initialBalance = Money.ofCents(50_000L),
            ),
        )
        repository.archiveAccount(archivedId)

        val state = awaitState {
            !it.isLoading &&
                it.assetAccounts.size == 2 &&
                it.liabilityAccounts.size == 1 &&
                it.archivedAccounts.size == 1
        }
        assertEquals(Money.ofCents(1_600_000L), state.assetGroupTotal)
        assertEquals(Money.ofCents(210_000L), state.liabilityGroupTotal)
    }

    @Test
    fun createFlowValidatesFieldsAndPersistsLiabilityAccount() = runBlocking {
        awaitState { !it.isLoading }

        viewModel.openCreateDialog()
        viewModel.selectEditorType(AccountType.CREDIT_CARD)
        viewModel.updateEditor(
            name = "   ",
            initialBalanceText = "bad",
            creditLimitText = "-50",
            billingDayText = "35",
            dueDayText = "0",
        )
        viewModel.saveEditor()

        val errorState = awaitState { it.editor?.errors?.hasErrors == true }
        val errorEditor = errorState.editor!!
        assertNotNull(errorEditor.errors.nameError)
        assertNotNull(errorEditor.errors.balanceError)
        assertNotNull(errorEditor.errors.creditLimitError)
        assertNotNull(errorEditor.errors.billingDayError)
        assertNotNull(errorEditor.errors.dueDayError)
        assertTrue(errorState.liabilityAccounts.isEmpty())

        viewModel.updateEditor(
            name = "中信信用卡",
            initialBalanceText = "1280.40",
            creditLimitText = "30000",
            billingDayText = "8",
            dueDayText = "27",
            note = "日常消费",
        )
        viewModel.saveEditor()

        val state = awaitState { it.editor == null && it.liabilityAccounts.size == 1 }
        assertEquals("已新增账户「中信信用卡」", state.statusMessage)
        val saved = state.liabilityAccounts.single()
        assertEquals(Money.ofCents(128_040L), saved.balance)
        assertEquals(Money.ofCents(3_000_000L), saved.creditLimit)
        assertEquals(Money.ofCents(2_871_960L), saved.availableCredit)
        assertEquals(8, saved.billingDay)
        assertEquals(27, saved.dueDay)
    }

    @Test
    fun createFlowSupportsSignedLiabilityOverpaymentViaNegativeSignToggle() = runBlocking {
        awaitState { !it.isLoading }

        viewModel.openCreateDialog(initialType = AccountType.CREDIT_CARD)
        viewModel.setInitialBalanceNegative(true)
        viewModel.updateEditor(
            name = "溢缴招行卡",
            initialBalanceText = "320.50",
            creditLimitText = "20000",
        )
        viewModel.saveEditor()

        val state = awaitState { it.editor == null && it.liabilityAccounts.size == 1 }
        val saved = state.liabilityAccounts.single()
        assertEquals(Money.ofCents(-32_050L), saved.balance)
        assertEquals(Money.ofCents(2_032_050L), saved.availableCredit)
    }

    @Test
    fun editFlowLocksPolarityReflectsLiveBalanceAndPreservesAmount() = runBlocking {
        val bankId = repository.createAccount(
            AccountCreateDraft(
                name = "建行卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(800_000L),
            ),
        )
        val existing = repository.getAccountById(bankId)!!
        awaitState { it.assetAccounts.size == 1 }

        viewModel.openEditDialog(existing)
        // Live balance updates inside open edit dialog when underlying DB balance changes
        database.accountDao().adjustBalance(
            id = bankId,
            deltaCents = -15_000L,
            updatedAtEpochMillis = 1_700_000_010_000L,
        )
        val liveEditorState = awaitState { it.editor?.existingBalance == Money.ofCents(785_000L) }
        assertEquals(Money.ofCents(785_000L), liveEditorState.editor!!.existingBalance)

        // Attempt to flip asset -> liability must be ignored
        viewModel.selectEditorType(AccountType.CREDIT_CARD)
        assertEquals(AccountType.BANK_CARD, awaitState { it.editor != null }.editor!!.type)

        // Switching within asset polarity is allowed
        viewModel.selectEditorType(AccountType.ALIPAY)
        assertEquals(AccountType.ALIPAY, awaitState { it.editor?.type == AccountType.ALIPAY }.editor!!.type)

        viewModel.updateEditor(name = "支付宝主账户", includeInNetWorth = false, note = "零钱")
        viewModel.saveEditor()

        val updatedState = awaitState {
            it.editor == null && it.assetAccounts.singleOrNull()?.name == "支付宝主账户"
        }
        val updated = updatedState.assetAccounts.single()
        assertEquals(AccountType.ALIPAY, updated.type)
        assertEquals(Money.ofCents(785_000L), updated.balance)
        assertFalse(updated.includeInNetWorth)
        assertEquals("零钱", updated.note)
    }

    @Test
    fun archiveConfirmationAndRestoreUpdateGroupsAndArchivedToggle() = runBlocking {
        val cashId = repository.createAccount(
            AccountCreateDraft(
                name = "随身现金",
                type = AccountType.CASH,
                initialBalance = Money.ofCents(25_000L),
            ),
        )
        val cash = repository.getAccountById(cashId)!!
        awaitState { it.assetAccounts.size == 1 }

        viewModel.requestArchive(cash)
        assertEquals(cashId, awaitState { it.pendingArchiveAccount?.id == cashId }.pendingArchiveAccount?.id)

        viewModel.confirmArchive()
        val archivedState = awaitState {
            it.pendingArchiveAccount == null && it.assetAccounts.isEmpty() && it.archivedAccounts.size == 1
        }
        assertEquals(Money.ZERO, archivedState.assetGroupTotal)
        assertFalse(archivedState.isArchivedExpanded)

        viewModel.toggleArchivedSection()
        assertTrue(awaitState { it.isArchivedExpanded }.isArchivedExpanded)

        viewModel.restoreAccount(archivedState.archivedAccounts.single())
        val restoredState = awaitState {
            it.assetAccounts.size == 1 && it.archivedAccounts.isEmpty()
        }
        assertEquals(Money.ofCents(25_000L), restoredState.assetGroupTotal)
    }

    @Test
    fun netWorthFormulaIncludesActiveLoansAndOverpaidLiabilitiesWhileExcludingNonIncludedAndArchived() = runBlocking {
        seedNetWorthAccounts()
        seedNetWorthLoans()

        val state = awaitState {
            !it.isLoading &&
                it.assetAccounts.size == 2 &&
                it.liabilityAccounts.size == 2 &&
                it.activeUnsettledLoanCount == 2
        }
        // Group totals include all active accounts regardless of includeInNetWorth
        assertEquals(Money.ofCents(1_500_000L), state.assetGroupTotal)
        assertEquals(Money.ofCents(250_000L), state.liabilityGroupTotal)
        // Net worth summary excludes non-included and archived, includes unsettled loans
        assertEquals(1, state.excludedFromNetWorthCount)
        assertEquals(Money.ofCents(1_080_000L), state.netWorthSummary.totalAssets)
        assertEquals(Money.ofCents(290_000L), state.netWorthSummary.totalLiabilities)
        assertEquals(Money.ofCents(790_000L), state.netWorthSummary.netWorth)
    }

    private suspend fun seedNetWorthAccounts() {
        repository.createAccount(
            AccountCreateDraft(
                name = "工资卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(1_000_000L),
                includeInNetWorth = true,
            ),
        )
        repository.createAccount(
            AccountCreateDraft(
                name = "代管公款",
                type = AccountType.OTHER_ASSET,
                initialBalance = Money.ofCents(500_000L),
                includeInNetWorth = false,
            ),
        )
        repository.createAccount(
            AccountCreateDraft(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofCents(300_000L),
                includeInNetWorth = true,
            ),
        )
        repository.createAccount(
            AccountCreateDraft(
                name = "溢缴花呗",
                type = AccountType.HUABEI,
                initialBalance = Money.ofCents(-50_000L),
                includeInNetWorth = true,
            ),
        )
        val archivedAssetId = repository.createAccount(
            AccountCreateDraft(
                name = "归档储蓄卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(200_000L),
                includeInNetWorth = true,
            ),
        )
        repository.archiveAccount(archivedAssetId)
    }

    private suspend fun seedNetWorthLoans() {
        database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.LEND,
                counterparty = "同事甲",
                principalCents = 100_000L,
                repaidCents = 20_000L,
                occurredDateEpochDay = 19_675L,
                settled = false,
            ),
        )
        database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.BORROW,
                counterparty = "同事乙",
                principalCents = 60_000L,
                repaidCents = 20_000L,
                occurredDateEpochDay = 19_675L,
                settled = false,
            ),
        )
        database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.LEND,
                counterparty = "已结清",
                principalCents = 50_000L,
                repaidCents = 50_000L,
                occurredDateEpochDay = 19_675L,
                settled = true,
            ),
        )
        database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.BORROW,
                counterparty = "已删除",
                principalCents = 90_000L,
                repaidCents = 0L,
                occurredDateEpochDay = 19_675L,
                settled = false,
                deletedAtEpochMillis = 1_700_000_000_000L,
            ),
        )
    }

    @Test
    fun calibrationFlowValidatesUpdatesLiveBalanceAndPersistsAdjustmentRecord() = runBlocking {
        val bankId = repository.createAccount(
            AccountCreateDraft(
                name = "招商银行",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(100_000L),
            ),
        )
        val bank = repository.getAccountById(bankId)!!
        awaitState { it.assetAccounts.size == 1 }

        // Open via editor shortcut
        viewModel.openEditDialog(bank)
        assertNotNull(awaitState { it.editor != null }.editor)
        viewModel.openCalibrationFromEditor()
        val openedState = awaitState { it.editor == null && it.calibration != null }
        assertEquals("", openedState.calibration!!.targetBalanceText)
        assertFalse(openedState.calibration!!.isTargetBalanceNegative)

        // Reject zero delta
        viewModel.updateCalibration(targetBalanceText = "1000.00")
        assertEquals(Money.ZERO, awaitState { it.calibration?.previewDelta == Money.ZERO }.calibration!!.previewDelta)
        viewModel.saveCalibration()
        val zeroDeltaState = awaitState { it.calibration?.errors?.targetBalanceError != null }
        assertEquals("目标余额与当前余额一致，无需校准", zeroDeltaState.calibration!!.errors.targetBalanceError)

        // Live balance updates while dialog is open
        database.accountDao().adjustBalance(
            id = bankId,
            deltaCents = 5_000L,
            updatedAtEpochMillis = 1_700_000_005_000L,
        )
        val liveState = awaitState { it.calibration?.currentBalance == Money.ofCents(105_000L) }
        assertEquals(Money.ofCents(-5_000L), liveState.calibration!!.previewDelta)

        // Submit valid calibration
        viewModel.updateCalibration(targetBalanceText = "1250.50", note = "对账盘点")
        val previewState = awaitState { it.calibration?.previewDelta == Money.ofCents(20_050L) }
        assertEquals(Money.ofCents(20_050L), previewState.calibration!!.previewDelta)

        viewModel.saveCalibration()
        val doneState = awaitState {
            it.calibration == null && it.netWorthSummary.netWorth == Money.ofCents(125_050L)
        }
        assertEquals(Money.ofCents(125_050L), doneState.assetAccounts.single().balance)
        assertEquals("已校准「招商银行」余额（差额 +¥200.50）", doneState.statusMessage)

        val adjustmentTx = database.transactionDao().getAllForBackup().single()
        assertEquals(TransactionType.BALANCE_ADJUSTMENT, adjustmentTx.type)
        assertEquals(20_050L, adjustmentTx.amountCents)
        assertEquals("对账盘点", adjustmentTx.note)
        assertTrue(adjustmentTx.excludeFromStats)
    }

    @Test
    fun calibrationSignSyncLiveErrorClearAndArchivedDismissalBehaveSafely() = runBlocking {
        val bankId = repository.createAccount(
            AccountCreateDraft(
                name = "测试储蓄卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(10_000L),
            ),
        )
        val bank = repository.getAccountById(bankId)!!
        awaitState { it.assetAccounts.size == 1 }

        viewModel.openCalibrationDialog(bank)
        // Typing "-50.25" strips '-' and flips sign chip to negative
        viewModel.updateCalibration(targetBalanceText = "-50.25")
        val negSynced = awaitState { it.calibration?.isTargetBalanceNegative == true }
        assertEquals("50.25", negSynced.calibration!!.targetBalanceText)
        assertEquals(Money.ofCents(-5_025L), negSynced.calibration!!.previewTargetBalance)

        // Tapping positive chip keeps magnitude and switches to +50.25
        viewModel.updateCalibration(isTargetBalanceNegative = false)
        val posSynced = awaitState { it.calibration?.isTargetBalanceNegative == false }
        assertEquals("50.25", posSynced.calibration!!.targetBalanceText)
        assertEquals(Money.ofCents(5_025L), posSynced.calibration!!.previewTargetBalance)

        // Typing "+80.00" while negative chip is active flips chip back to positive
        viewModel.updateCalibration(isTargetBalanceNegative = true)
        viewModel.updateCalibration(targetBalanceText = "+80.00")
        val plusSynced = awaitState {
            it.calibration?.targetBalanceText == "80.00" && it.calibration?.isTargetBalanceNegative == false
        }
        assertEquals(Money.ofCents(8_000L), plusSynced.calibration!!.previewTargetBalance)

        // Zero-delta error clears automatically when underlying DB balance changes
        viewModel.updateCalibration(targetBalanceText = "100.00")
        viewModel.saveCalibration()
        assertNotNull(awaitState { it.calibration?.errors?.targetBalanceError != null }.calibration)
        database.accountDao().adjustBalance(bankId, 2_000L, 1_700_000_020_000L)
        val clearedErrorState = awaitState {
            it.calibration?.currentBalance == Money.ofCents(12_000L) &&
                it.calibration?.errors?.targetBalanceError == null
        }
        assertEquals(Money.ofCents(-2_000L), clearedErrorState.calibration!!.previewDelta)

        // Archiving the account while dialog is open dismisses dialog with clear message
        repository.archiveAccount(bankId)
        val archivedDismissed = awaitState { it.calibration == null && it.statusMessage != null }
        assertEquals("该账户已归档，无法校准余额", archivedDismissed.statusMessage)

        // Calling openCalibrationFromEditor on an archived account emits clear message
        val archivedBank = repository.getAccountById(bankId)!!
        viewModel.openEditDialog(archivedBank)
        awaitState { it.editor != null }
        viewModel.openCalibrationFromEditor()
        val fromEditorArchived = awaitState {
            it.editor == null && it.statusMessage == "已归档账户请先恢复后再校准余额"
        }
        assertEquals(null, fromEditorArchived.calibration)
    }
}
