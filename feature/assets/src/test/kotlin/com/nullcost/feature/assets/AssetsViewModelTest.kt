package com.nullcost.feature.assets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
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
        repository = AssetsRepository(database = database, clock = { 1_700_000_000_000L })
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
}
