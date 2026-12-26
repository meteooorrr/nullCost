package com.nullcost.feature.assets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import java.time.LocalDate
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SavingsPlanViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: NullCostDatabase
    private lateinit var assetsRepository: AssetsRepository
    private lateinit var repository: SavingsPlanRepository
    private var fixedToday: LocalDate = LocalDate.of(2026, 6, 15)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        assetsRepository = AssetsRepository(
            database = database,
            clock = { 1_781_481_600_000L },
            zoneId = { ZoneId.of("Asia/Shanghai") },
        )
        repository = SavingsPlanRepository(
            database = database,
            clock = { 1_781_481_600_000L },
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): SavingsPlanViewModel = SavingsPlanViewModel(
        repository = repository,
        todayEpochDayProvider = { fixedToday.toEpochDay() },
    )

    private suspend fun awaitState(
        vm: SavingsPlanViewModel,
        predicate: (SavingsPlanUiState) -> Boolean,
    ): SavingsPlanUiState = withTimeout(5_000L) {
        vm.uiState.first(predicate)
    }

    @Test
    fun aggregatesMultiplePlansWithSharedAccountsArchivedExclusionAndLiveBalanceUpdates() = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "招商储蓄卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(10_000L)),
        )
        val alipayId = assetsRepository.createAccount(
            AccountCreateDraft(name = "支付宝", type = AccountType.ALIPAY, initialBalance = Money.ofYuan(5_000L)),
        )
        val cashId = assetsRepository.createAccount(
            AccountCreateDraft(name = "现金", type = AccountType.CASH, initialBalance = Money.ofYuan(2_000L)),
        )

        val sharedPlanId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "应急储备",
                targetAmount = Money.ofYuan(30_000L),
                targetDateEpochDay = fixedToday.plusMonths(5).toEpochDay(),
                linkedAccountIds = listOf(bankId, alipayId),
            ),
        )
        val travelPlanId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "旅行基金",
                targetAmount = Money.ofYuan(10_000L),
                targetDateEpochDay = fixedToday.plusMonths(2).toEpochDay(),
                linkedAccountIds = listOf(alipayId, cashId),
            ),
        )

        val vm = createViewModel()
        val initial = awaitState(vm) { !it.isLoading && it.activePlans.size == 2 }
        val sharedItem = initial.activePlans.single { it.plan.id == sharedPlanId }
        val travelItem = initial.activePlans.single { it.plan.id == travelPlanId }

        assertEquals(Money.ofYuan(15_000L), sharedItem.progress.currentSaved)
        assertEquals(5_000, sharedItem.progress.progressBasisPoints)
        assertEquals(Money.ofYuan(3_000L), sharedItem.progress.requiredMonthlySavings)
        assertEquals(Money.ofYuan(7_000L), travelItem.progress.currentSaved)
        assertEquals(7_000, travelItem.progress.progressBasisPoints)
        assertEquals(Money.ofYuan(1_500L), travelItem.progress.requiredMonthlySavings)

        // Calibrate shared alipay account up by +2000 yuan -> both plans update reactively
        assetsRepository.calibrateAccountBalance(
            BalanceCalibrationDraft(accountId = alipayId, targetBalance = Money.ofYuan(7_000L)),
        )
        val afterCalibration = awaitState(vm) { state ->
            state.activePlans.single { it.plan.id == travelPlanId }.progress.currentSaved == Money.ofYuan(9_000L)
        }
        assertEquals(
            Money.ofYuan(17_000L),
            afterCalibration.activePlans.single { it.plan.id == sharedPlanId }.progress.currentSaved,
        )

        // Archive alipay -> excluded from both plans' currentSaved and counted as archivedLinkedAccountCount
        assetsRepository.archiveAccount(alipayId)
        val afterArchive = awaitState(vm) { state ->
            state.activePlans.single { it.plan.id == sharedPlanId }.archivedLinkedAccountCount == 1
        }
        val sharedAfterArchive = afterArchive.activePlans.single { it.plan.id == sharedPlanId }
        assertEquals(Money.ofYuan(10_000L), sharedAfterArchive.progress.currentSaved)
        assertEquals(listOf(bankId), sharedAfterArchive.linkedAccounts.map { it.id })
        assertEquals(1, sharedAfterArchive.archivedLinkedAccountCount)
    }

    @Test
    fun handlesCompletedAndOverdueDateBoundaries() = runBlocking {
        fixedToday = LocalDate.of(2026, 1, 15)
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "储蓄卡", type = AccountType.BANK_CARD, initialBalance = Money.ofCents(100_000L)),
        )

        // Exact completion on past date -> completed = true, overdue = false, requiredMonthly = null
        val exactCompletedId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "刚好达成",
                targetAmount = Money.ofCents(100_000L),
                targetDateEpochDay = fixedToday.minusDays(10).toEpochDay(),
                linkedAccountIds = listOf(bankId),
            ),
        )
        // Exceeded completion -> capped at 100%, remaining = 0
        val exceededId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "超额完成",
                targetAmount = Money.ofCents(50_000L),
                targetDateEpochDay = fixedToday.minusDays(30).toEpochDay(),
                linkedAccountIds = listOf(bankId),
            ),
        )
        // Overdue by 5 days -> isOverdue = true, overdueDays = 5, requiredMonthly = remaining
        val overdueId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "已逾期计划",
                targetAmount = Money.ofCents(250_000L),
                targetDateEpochDay = fixedToday.minusDays(5).toEpochDay(),
                linkedAccountIds = listOf(bankId),
            ),
        )

        val vm = createViewModel()
        val state = awaitState(vm) { !it.isLoading && it.activePlans.size == 3 }
        assertEquals(2, state.completedPlanCount)
        assertEquals(1, state.overduePlanCount)

        val exact = state.activePlans.single { it.plan.id == exactCompletedId }
        assertTrue(exact.progress.isCompleted)
        assertFalse(exact.progress.isOverdue)
        assertEquals(0L, exact.overdueDays)
        assertEquals(10_000, exact.progress.progressBasisPoints)
        assertEquals(Money.ZERO, exact.progress.remainingAmount)
        assertNull(exact.progress.requiredMonthlySavings)

        val exceeded = state.activePlans.single { it.plan.id == exceededId }
        assertTrue(exceeded.progress.isCompleted)
        assertFalse(exceeded.progress.isOverdue)
        assertEquals(10_000, exceeded.progress.progressBasisPoints)
        assertEquals(Money.ZERO, exceeded.progress.remainingAmount)

        val overdue = state.activePlans.single { it.plan.id == overdueId }
        assertTrue(overdue.progress.isOverdue)
        assertFalse(overdue.isDueToday)
        assertEquals(5L, overdue.overdueDays)
        assertEquals(0, overdue.progress.monthsRemaining)
        assertEquals(Money.ofCents(150_000L), overdue.progress.requiredMonthlySavings)
    }

    @Test
    fun handlesDueTodayPartialMonthCeilingAndUndatedBoundaries() = runBlocking {
        fixedToday = LocalDate.of(2026, 1, 15)
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "储蓄卡", type = AccountType.BANK_CARD, initialBalance = Money.ofCents(100_000L)),
        )

        // Due today, not completed -> isDueToday = true, isOverdue = false, requiredMonthly = remaining
        val dueTodayId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "今日截止",
                targetAmount = Money.ofCents(150_000L),
                targetDateEpochDay = fixedToday.toEpochDay(),
                linkedAccountIds = listOf(bankId),
            ),
        )
        // Partial month ceiling: 2026-01-15 -> 2026-02-16 (1 month + 1 day => 2 months)
        // remaining = 10_001 cents -> ceilDiv(10_001, 2) = 5_001 cents
        val partialMonthId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "不足整月向上取整",
                targetAmount = Money.ofCents(110_001L),
                targetDateEpochDay = LocalDate.of(2026, 2, 16).toEpochDay(),
                linkedAccountIds = listOf(bankId),
            ),
        )
        // No target date -> monthsRemaining = null, requiredMonthlySavings = null
        val undatedId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "长期自由储蓄",
                targetAmount = Money.ofCents(200_000L),
                targetDateEpochDay = null,
                linkedAccountIds = listOf(bankId),
            ),
        )

        val vm = createViewModel()
        val state = awaitState(vm) { !it.isLoading && it.activePlans.size == 3 }

        val dueToday = state.activePlans.single { it.plan.id == dueTodayId }
        assertTrue(dueToday.isDueToday)
        assertFalse(dueToday.progress.isOverdue)
        assertEquals(0L, dueToday.overdueDays)
        assertEquals(0, dueToday.progress.monthsRemaining)
        assertEquals(Money.ofCents(50_000L), dueToday.progress.requiredMonthlySavings)

        val partialMonth = state.activePlans.single { it.plan.id == partialMonthId }
        assertEquals(2, partialMonth.progress.monthsRemaining)
        assertEquals(Money.ofCents(5_001L), partialMonth.progress.requiredMonthlySavings)

        val undated = state.activePlans.single { it.plan.id == undatedId }
        assertFalse(undated.progress.isOverdue)
        assertFalse(undated.isDueToday)
        assertNull(undated.progress.monthsRemaining)
        assertNull(undated.progress.requiredMonthlySavings)
    }

    @Test
    fun handlesLeapYearExactMonthAndNegativeSavedFromLiabilityOrOverdraft() = runBlocking {
        fixedToday = LocalDate.of(2028, 1, 31)
        val creditId = assetsRepository.createAccount(
            AccountCreateDraft(
                name = "信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofYuan(1_000L),
            ),
        )
        val planId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "闰年还清并储蓄",
                targetAmount = Money.ofYuan(2_000L),
                targetDateEpochDay = LocalDate.of(2028, 2, 29).toEpochDay(),
                linkedAccountIds = listOf(creditId),
            ),
        )

        val vm = createViewModel()
        val state = awaitState(vm) { !it.isLoading && it.activePlans.size == 1 }
        val item = state.activePlans.single { it.plan.id == planId }
        // Liability balance +1000 contributes -1000 to currentSaved -> progress = 0%, remaining = 3000, 1 exact month
        assertEquals(Money.ofYuan(-1_000L), item.progress.currentSaved)
        assertEquals(0, item.progress.progressBasisPoints)
        assertEquals(Money.ofYuan(3_000L), item.progress.remainingAmount)
        assertEquals(1, item.progress.monthsRemaining)
        assertEquals(Money.ofYuan(3_000L), item.progress.requiredMonthlySavings)
    }

    @Test
    fun editorSupportsCreateMaskedEditPresetDatesDoubleTapGuardAndArchiveRestore() = runBlocking {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "招行卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(4_000L)),
        )
        val vm = createViewModel()
        awaitState(vm) { !it.isLoading && it.availableAccounts.size == 1 }

        // Validation errors on blank submit
        vm.openCreateDialog()
        vm.saveEditor()
        val invalidState = awaitState(vm) { it.editor?.errors?.hasErrors == true }
        assertNotNull(invalidState.editor?.errors?.nameError)
        assertNotNull(invalidState.editor?.errors?.targetAmountError)

        // Create plan with preset date (+3 months) and linked account; double-tap save creates only 1 plan
        vm.updateEditor(name = "数码升级", targetAmountText = "12000.00", note = "换电脑")
        vm.applyEditorTargetDatePreset(3L)
        vm.toggleEditorAccount(bankId)
        assertEquals(fixedToday.plusMonths(3).toEpochDay(), vm.uiState.value.editor?.targetDateEpochDay)

        vm.saveEditor()
        vm.saveEditor()
        val createdState = awaitState(vm) { it.editor == null && it.activePlans.size == 1 }
        val createdPlan = createdState.activePlans.single().plan
        assertEquals("数码升级", createdPlan.name)
        assertEquals(Money.ofYuan(12_000L), createdPlan.targetAmount)
        assertEquals(listOf(bankId), createdPlan.linkedAccountIds)

        // Edit under privacy mode preserves original targetAmount even if targetAmountText was invalid
        vm.openEditDialog(createdPlan)
        vm.updateEditor(name = "笔记本电脑基金", targetAmountText = "invalid")
        vm.saveEditor(preserveMaskedTargetAmount = true)
        val editedState = awaitState(vm) {
            it.editor == null && it.activePlans.singleOrNull()?.plan?.name == "笔记本电脑基金"
        }
        assertEquals(Money.ofYuan(12_000L), editedState.activePlans.single().plan.targetAmount)

        // Archive & restore
        vm.requestArchive(editedState.activePlans.single().plan)
        assertNotNull(vm.uiState.value.pendingArchivePlan)
        vm.confirmArchive()
        val archivedState = awaitState(vm) { it.activePlans.isEmpty() && it.archivedPlans.size == 1 }
        vm.toggleArchivedSection()
        assertTrue(vm.uiState.value.isArchivedExpanded)

        vm.restorePlan(archivedState.archivedPlans.single().plan)
        val restoredState = awaitState(vm) { it.activePlans.size == 1 && it.archivedPlans.isEmpty() }
        assertEquals("笔记本电脑基金", restoredState.activePlans.single().plan.name)
    }

    @Test
    fun editingPlanWithArchivedLinkedAccountKeepsRowVisibleOnUncheckAndSupportsRecheck() = runBlocking {
        val archivedAccId = assetsRepository.createAccount(
            AccountCreateDraft(name = "旧储蓄卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(3_000L)),
        )
        val planId = repository.createPlan(
            SavingsPlanCreateDraft(
                name = "储备计划",
                targetAmount = Money.ofYuan(10_000L),
                linkedAccountIds = listOf(archivedAccId),
            ),
        )
        assetsRepository.archiveAccount(archivedAccId)

        val vm = createViewModel()
        val loaded = awaitState(vm) {
            !it.isLoading && it.activePlans.singleOrNull()?.archivedLinkedAccountCount == 1
        }
        vm.openEditDialog(loaded.activePlans.single().plan)
        val opened = awaitState(vm) { it.editor?.archivedLinkedAccounts?.size == 1 }
        assertTrue(archivedAccId in opened.editor!!.selectedAccountIds)

        // Uncheck archived account -> remains visible in archivedLinkedAccounts so user can undo
        vm.toggleEditorAccount(archivedAccId)
        val unchecked = awaitState(vm) {
            it.editor != null && archivedAccId !in it.editor!!.selectedAccountIds
        }
        assertEquals(listOf(archivedAccId), unchecked.editor!!.archivedLinkedAccounts.map { it.id })

        // Re-check and save -> archived link preserved
        vm.toggleEditorAccount(archivedAccId)
        vm.saveEditor()
        awaitState(vm) { it.editor == null }
        assertEquals(listOf(archivedAccId), repository.getPlanById(planId)!!.linkedAccountIds)

        // Uncheck and save -> archived link removed
        vm.openEditDialog(repository.getPlanById(planId)!!)
        vm.toggleEditorAccount(archivedAccId)
        vm.saveEditor()
        awaitState(vm) { it.editor == null && it.activePlans.single().archivedLinkedAccountCount == 0 }
        assertTrue(repository.getPlanById(planId)!!.linkedAccountIds.isEmpty())
    }

    @Test
    fun selectiveStatusClearOnlyClearsMatchingMessageId() = runBlocking {
        val planId = repository.createPlan(
            SavingsPlanCreateDraft(name = "计划A", targetAmount = Money.ofYuan(5_000L)),
        )
        val vm = createViewModel()
        val initial = awaitState(vm) { !it.isLoading && it.activePlans.size == 1 }

        vm.requestArchive(initial.activePlans.single().plan)
        vm.confirmArchive()
        val firstStatus = awaitState(vm) { it.statusMessage != null && it.archivedPlans.size == 1 }
        val firstId = firstStatus.statusMessageId

        vm.restorePlan(firstStatus.archivedPlans.single { it.plan.id == planId }.plan)
        val secondStatus = awaitState(vm) {
            it.statusMessageId > firstId && it.statusMessage != null && it.activePlans.size == 1
        }
        val secondId = secondStatus.statusMessageId
        val secondMessage = secondStatus.statusMessage

        // Clearing stale firstId must not wipe secondStatus
        vm.clearStatusMessage(expectedId = firstId)
        assertEquals(secondMessage, vm.uiState.value.statusMessage)

        // Clearing matching secondId clears it cleanly
        vm.clearStatusMessage(expectedId = secondId)
        val cleared = awaitState(vm) { it.statusMessage == null }
        assertNull(cleared.statusMessage)
    }
}
