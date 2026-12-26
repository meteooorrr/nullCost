package com.nullcost.feature.assets

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import java.time.LocalDate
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LoanViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var viewModelStore: ViewModelStore
    private lateinit var database: NullCostDatabase
    private lateinit var assetsRepository: AssetsRepository
    private lateinit var loanRepository: LoanRepository
    private var fixedToday: LocalDate = LocalDate.of(2026, 6, 15)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        viewModelStore = ViewModelStore()
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        assetsRepository = AssetsRepository(database = database, clock = { 1_781_481_600_000L })
        loanRepository = LoanRepository(database = database, clock = { 1_781_481_600_000L })
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        database.close()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): LoanViewModel = ViewModelProvider(
        viewModelStore,
        LoanViewModel.factory(
            repository = loanRepository,
            todayEpochDayProvider = { fixedToday.toEpochDay() },
        ),
    )[LoanViewModel::class.java]

    private suspend fun awaitState(
        vm: LoanViewModel,
        predicate: (LoanUiState) -> Boolean,
    ): LoanUiState = withTimeout(5_000L) {
        vm.uiState.first(predicate)
    }

    @Test
    fun groupsByDirectionFiltersAndDetectsOverdueAndDueToday() = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "招行卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(5_000L)),
        )
        val overdueLendId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "张三",
                principal = Money.ofYuan(1_000L),
                occurredDateEpochDay = fixedToday.minusDays(20).toEpochDay(),
                dueDateEpochDay = fixedToday.minusDays(5).toEpochDay(),
                accountId = bankId,
            ),
        )
        val dueTodayBorrowId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.BORROW,
                counterparty = "李四",
                principal = Money.ofYuan(600L),
                occurredDateEpochDay = fixedToday.minusDays(10).toEpochDay(),
                dueDateEpochDay = fixedToday.toEpochDay(),
            ),
        )

        val vm = createViewModel()
        val state = awaitState(vm) { !it.isLoading && it.activeUnsettledCount == 2 }

        assertEquals(Money.ofYuan(1_000L), state.unsettledLendTotal)
        assertEquals(Money.ofYuan(600L), state.unsettledBorrowTotal)
        val lendItem = state.unsettledLendLoans.single { it.loan.id == overdueLendId }
        val borrowItem = state.unsettledBorrowLoans.single { it.loan.id == dueTodayBorrowId }

        assertTrue(lendItem.isOverdue)
        assertEquals(5L, lendItem.overdueDays)
        assertEquals("招行卡", lendItem.linkedAccountName)
        assertTrue(borrowItem.isDueToday)
        assertFalse(borrowItem.isOverdue)

        vm.selectFilter(LoanDirectionFilter.LEND)
        val lendOnly = awaitState(vm) { it.filter == LoanDirectionFilter.LEND }
        assertEquals(1, lendOnly.visibleUnsettledLendLoans.size)
        assertTrue(lendOnly.visibleUnsettledBorrowLoans.isEmpty())

        vm.selectFilter(LoanDirectionFilter.BORROW)
        val borrowOnly = awaitState(vm) { it.filter == LoanDirectionFilter.BORROW }
        assertTrue(borrowOnly.visibleUnsettledLendLoans.isEmpty())
        assertEquals(1, borrowOnly.visibleUnsettledBorrowLoans.size)
    }

    @Test
    fun partialMultipleAndPrivacySafeFullSettlementTransitionsLoanToSettledSection() = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "储蓄卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(5_000L)),
        )
        val vm = createViewModel()
        awaitState(vm) { !it.isLoading }

        // Create loan via editor
        vm.openCreateDialog(LoanDirection.LEND)
        vm.updateEditor(
            counterparty = "王五",
            principalText = "1000",
            accountId = bankId,
            note = "周转",
        )
        vm.saveEditor()

        val createdState = awaitState(vm) { it.unsettledLendLoans.size == 1 && it.editor == null }
        val loan = createdState.unsettledLendLoans.single().loan
        assertEquals(Money.ofYuan(4_000L), assetsRepository.getAccountById(bankId)!!.balance)

        // First partial repayment: 300
        vm.openRepaymentDialog(loan)
        vm.updateRepaymentDialog(amountText = "300", note = "第一期")
        vm.saveRepayment()

        val afterFirst = awaitState(vm) { state ->
            state.repaymentDialog == null &&
                state.unsettledLendLoans.singleOrNull()?.loan?.repaidAmount == Money.ofYuan(300L)
        }
        assertEquals(3_000, afterFirst.unsettledLendLoans.single().progressBasisPoints)
        assertEquals(Money.ofYuan(700L), afterFirst.unsettledLendTotal)
        assertEquals(Money.ofYuan(4_300L), assetsRepository.getAccountById(bankId)!!.balance)

        // Second partial repayment: 200
        vm.openRepaymentDialog(afterFirst.unsettledLendLoans.single().loan)
        vm.updateRepaymentDialog(amountText = "200", note = "第二期")
        vm.saveRepayment()

        val afterSecond = awaitState(vm) { state ->
            val item = state.unsettledLendLoans.singleOrNull()
            state.repaymentDialog == null &&
                item?.loan?.repaidAmount == Money.ofYuan(500L) &&
                item.installmentCount == 2
        }
        assertEquals(5_000, afterSecond.unsettledLendLoans.single().progressBasisPoints)
        assertEquals(2, afterSecond.unsettledLendLoans.single().installmentCount)

        // Privacy-safe full settlement (settleInFull = true, blank amountText)
        vm.openRepaymentDialog(afterSecond.unsettledLendLoans.single().loan)
        vm.updateRepaymentDialog(settleInFull = true, note = "全额结清")
        vm.saveRepayment()

        val afterSettled = awaitState(vm) { state ->
            state.repaymentDialog == null &&
                state.unsettledLendLoans.isEmpty() &&
                state.settledLoans.singleOrNull()?.installmentCount == 3
        }
        val settledItem = afterSettled.settledLoans.single()
        assertTrue(settledItem.loan.settled)
        assertEquals(Money.ZERO, settledItem.remainingAmount)
        assertEquals(10_000, settledItem.progressBasisPoints)
        assertEquals(3, settledItem.installmentCount)
        assertEquals(Money.ofYuan(5_000L), assetsRepository.getAccountById(bankId)!!.balance)
        assertTrue(afterSettled.statusMessage!!.contains("已结清"))
    }

    @Test
    fun softDeleteAndRestoreReconcilesOpenDialogsAndBalances() = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "储蓄卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(2_000L)),
        )
        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "赵六",
                principal = Money.ofYuan(500L),
                occurredDateEpochDay = fixedToday.toEpochDay(),
                accountId = bankId,
            ),
        )
        val vm = createViewModel()
        val initial = awaitState(vm) { it.unsettledLendLoans.size == 1 }
        val loan = initial.unsettledLendLoans.single().loan

        // Open repayment dialog, then settle externally -> dialog closes automatically
        vm.openRepaymentDialog(loan)
        awaitState(vm) { it.repaymentDialog != null }
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                settleInFull = true,
                repaidDateEpochDay = fixedToday.toEpochDay(),
                accountId = bankId,
            ),
        )
        val reconciled = awaitState(vm) {
            it.repaymentDialog == null && it.settledLoans.size == 1 && it.statusMessage != null
        }
        assertEquals("该借支已结清，已关闭核销窗口", reconciled.statusMessage)

        // Soft-delete via confirmSoftDelete
        val beforeDeleteStatusId = reconciled.statusMessageId
        vm.requestSoftDelete(reconciled.settledLoans.single().loan)
        vm.confirmSoftDelete()
        val afterDelete = awaitState(vm) {
            it.settledLoans.isEmpty() &&
                it.deletedLoans.size == 1 &&
                it.statusMessageId > beforeDeleteStatusId &&
                it.statusMessage != null
        }
        assertEquals(Money.ofYuan(2_000L), assetsRepository.getAccountById(bankId)!!.balance)
        assertNotNull(afterDelete.statusMessage)

        // Restore brings it back into settledLoans
        val beforeRestoreStatusId = afterDelete.statusMessageId
        vm.restoreLoan(afterDelete.deletedLoans.single().loan)
        val afterRestore = awaitState(vm) {
            it.deletedLoans.isEmpty() &&
                it.settledLoans.size == 1 &&
                it.statusMessageId > beforeRestoreStatusId &&
                it.statusMessage != null
        }
        assertEquals(Money.ofYuan(2_000L), assetsRepository.getAccountById(bankId)!!.balance)

        // Selective status message clearing preserves newer ids
        val latestId = afterRestore.statusMessageId
        vm.clearStatusMessage(expectedId = latestId - 1L)
        assertNotNull(vm.uiState.value.statusMessage)
        vm.clearStatusMessage(expectedId = latestId)
        val afterClear = awaitState(vm) { it.statusMessage == null }
        assertNull(afterClear.statusMessage)
    }

    @Test
    fun doubleTapSaveEditorOnlyCreatesSingleLoanRecord() = runBlocking {
        val vm = createViewModel()
        awaitState(vm) { !it.isLoading }

        vm.openCreateDialog(LoanDirection.BORROW)
        vm.updateEditor(counterparty = "防连点", principalText = "250")
        vm.saveEditor()
        vm.saveEditor()

        val afterSave = awaitState(vm) { it.editor == null && it.unsettledBorrowLoans.size == 1 }
        assertEquals(1, afterSave.unsettledBorrowLoans.size)
        assertEquals(1, loanRepository.observeActiveLoans().first().size)
    }

    @Test
    fun reconcilesPendingDeleteAndArchivedLinkedAccountsInOpenDialogs() = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft("活动卡", AccountType.BANK_CARD, Money.ofYuan(4_000L)),
        )
        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "小陈",
                principal = Money.ofYuan(500L),
                occurredDateEpochDay = fixedToday.toEpochDay(),
                accountId = bankId,
            ),
        )
        val vm = createViewModel()
        val initial = awaitState(vm) { it.unsettledLendLoans.size == 1 && it.availableAccounts.size == 1 }
        val loan = initial.unsettledLendLoans.single().loan

        // Open create dialog with bankId selected, then archive bankId externally -> selectedAccountId resets to null
        vm.openCreateDialog(LoanDirection.LEND)
        vm.updateEditor(accountId = bankId)
        awaitState(vm) { it.editor?.selectedAccountId == bankId }

        assetsRepository.archiveAccount(bankId)
        val afterArchive = awaitState(vm) { it.editor?.selectedAccountId == null && it.availableAccounts.isEmpty() }
        assertNotNull(afterArchive.editor?.submitError)
        vm.dismissEditor()

        // Request soft-delete confirmation, then soft-delete externally -> pendingDeleteLoan clears cleanly
        vm.requestSoftDelete(loan)
        awaitState(vm) { it.pendingDeleteLoan?.id == loanId }
        loanRepository.softDeleteLoan(loanId)
        val afterExternalDelete = awaitState(vm) { it.pendingDeleteLoan == null && it.deletedLoans.size == 1 }
        assertEquals("该借支记录已移除", afterExternalDelete.statusMessage)
    }

    @Test
    fun clearsStaleRepaymentAndEditDialogsOnConcurrentFailureWithoutOrphanedState() = runBlocking {
        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "并发测试",
                principal = Money.ofYuan(300L),
                occurredDateEpochDay = fixedToday.toEpochDay(),
            ),
        )
        val vm = createViewModel()
        val initial = awaitState(vm) { it.unsettledLendLoans.size == 1 }
        val loan = initial.unsettledLendLoans.single().loan

        // Open repayment dialog, settle externally directly via DAO to simulate concurrent race before saveRepayment
        vm.openRepaymentDialog(loan)
        vm.updateRepaymentDialog(amountText = "100")
        database.loanDao().updateLoanRepaymentTotals(
            id = loanId,
            repaidCents = 30_000L,
            settled = true,
            updatedAtEpochMillis = 1_781_481_700_000L,
        )
        vm.saveRepayment()
        val afterRace = awaitState(vm) { it.repaymentDialog == null && it.statusMessage != null }
        assertNull(afterRace.repaymentDialog)
        assertTrue(afterRace.statusMessage!!.contains("已结清"))
    }
}
