package com.nullcost.feature.ledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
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
class LedgerHomeRefundAndExcludeViewModelTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val fixedNowMillis: Long = LocalDate.of(2026, 12, 24)
        .atTime(12, 0)
        .atZone(fixedZone)
        .toInstant()
        .toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private lateinit var viewModel: LedgerHomeViewModel

    private var foodCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var bankId: Long = 0L
    private var huabeiId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { fixedNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF2E7D32L),
        )
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 100_000L),
        )
        huabeiId = database.accountDao().insert(
            AccountEntity(name = "花呗", type = AccountType.HUABEI, balanceCents = 50_000L, isLiability = true),
        )

        viewModel = LedgerHomeViewModel(
            repository = repository,
            clock = { fixedNowMillis },
            zoneId = fixedZone,
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun awaitState(
        vm: LedgerHomeViewModel = viewModel,
        predicate: (LedgerHomeUiState) -> Boolean,
    ): LedgerHomeUiState = withTimeout(5_000L) {
        vm.uiState.first(predicate)
    }

    private fun epochMillisOf(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(fixedZone).toInstant().toEpochMilli()

    private suspend fun assertMatchesSqlSummaries(
        state: LedgerHomeUiState,
        month: YearMonth,
    ) {
        val start = month.atDay(1).toEpochDay()
        val end = month.atEndOfMonth().toEpochDay()
        val sqlPeriod = database.transactionSummaryDao().getPeriodSummary(start, end)
        val sqlDaily = database.transactionSummaryDao().getDailySummaries(start, end)

        assertEquals(sqlPeriod.totalIncomeCents, state.monthlySummary.totalIncome.cents)
        assertEquals(sqlPeriod.totalExpenseCents, state.monthlySummary.totalExpense.cents)
        assertEquals(sqlPeriod.transactionCount, state.monthlySummary.transactionCount)
        assertEquals(sqlDaily.size, state.dayGroups.size)
        sqlDaily.forEachIndexed { idx, row ->
            val vmSummary = state.dayGroups[idx].summary
            assertEquals(row.localDateEpochDay, vmSummary.localDateEpochDay)
            assertEquals(row.totalIncomeCents, vmSummary.totalIncome.cents)
            assertEquals(row.totalExpenseCents, vmSummary.totalExpense.cents)
            assertEquals(row.totalIncomeCents - row.totalExpenseCents, vmSummary.netBalance.cents)
        }
    }

    @Test
    fun partialAndFullRefundsOffsetDailyAndMonthlySummariesMatchingSqlDao() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        val dec22 = LocalDate.of(2026, 12, 22)
        val dec20 = LocalDate.of(2026, 12, 20)
        val dec18 = LocalDate.of(2026, 12, 18)

        // Dec 24: same-day partial refund (100.00 - 35.50 = 64.50)
        val dec24ExpId = recordExpense(10_000L, dec24, 10, bankId)
        recordRefund(dec24ExpId, 3_550L, dec24, 14, bankId)

        // Dec 20 expense 80.00 + cross-day Dec 22 partial refund 25.00 -> net monthly 55.00
        val dec20ExpId = recordExpense(8_000L, dec20, 11, bankId)
        recordRefund(dec20ExpId, 2_500L, dec22, 16, bankId)

        // Dec 18 full refund (50.00 - 50.00 = 0.00)
        val dec18ExpId = recordExpense(5_000L, dec18, 9, huabeiId)
        recordRefund(dec18ExpId, 5_000L, dec18, 18, huabeiId)

        val state = awaitState { it.dayGroups.size == 4 && it.totalTransactionCount == 6 }

        assertEquals(Money.ofCents(6_450L), state.dayGroups[0].summary.totalExpense)
        assertEquals(Money.ofCents(-6_450L), state.dayGroups[0].summary.netBalance)
        assertEquals(Money.ofCents(-2_500L), state.dayGroups[1].summary.totalExpense)
        assertEquals(Money.ofCents(2_500L), state.dayGroups[1].summary.netBalance)
        assertEquals(Money.ofCents(8_000L), state.dayGroups[2].summary.totalExpense)
        assertEquals(Money.ZERO, state.dayGroups[3].summary.totalExpense)
        assertEquals(Money.ZERO, state.dayGroups[3].summary.netBalance)

        // Monthly net expense: 64.50 + 55.00 + 0.00 = 119.50
        assertEquals(Money.ofCents(11_950L), state.monthlySummary.totalExpense)
        assertEquals(Money.ofCents(-11_950L), state.monthlySummary.netBalance)
        assertEquals(88_050L, database.accountDao().getById(bankId)!!.balanceCents)
        assertEquals(50_000L, database.accountDao().getById(huabeiId)!!.balanceCents)
        assertMatchesSqlSummaries(state, YearMonth.of(2026, 12))
    }

    @Test
    fun reimbursementAndExcludedEntriesDoNotInflatePersonalDailyOrMonthlySummaries() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        recordExpense(4_000L, dec24, 9, accountId = null, excludeFromStats = false)
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(20_000L),
                occurredAtEpochMillis = epochMillisOf(dec24, 10, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = salaryCategoryId,
                excludeFromStats = false,
            ),
        )
        val excludedExpenseId = recordExpense(35_000L, dec24, 11, accountId = null, excludeFromStats = true)
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(35_000L),
                occurredAtEpochMillis = epochMillisOf(dec24, 12, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = salaryCategoryId,
                note = "公司报销打款",
                excludeFromStats = true,
            ),
        )
        recordRefund(excludedExpenseId, 10_000L, dec24, 13, accountId = null)

        val state = awaitState { it.totalTransactionCount == 5 }
        val daySummary = state.dayGroups.single().summary
        assertEquals(Money.ofCents(4_000L), daySummary.totalExpense)
        assertEquals(Money.ofCents(20_000L), daySummary.totalIncome)
        assertEquals(Money.ofCents(16_000L), daySummary.netBalance)
        assertEquals(Money.ofCents(4_000L), state.monthlySummary.totalExpense)
        assertEquals(Money.ofCents(20_000L), state.monthlySummary.totalIncome)

        val excludedItem = state.dayGroups.single().items.first { it.transaction.id == excludedExpenseId }
        assertTrue(excludedItem.isExcludedBadgeVisible)
        assertEquals("报销/不计收支", excludedItem.excludedBadgeText)
        assertEquals("报销/不计入收支（已排除）", excludedItem.statsStatusLabel)
        assertMatchesSqlSummaries(state, YearMonth.of(2026, 12))
    }

    @Test
    fun refundDialogFlowRegistersPartialAndFullRefundsAndUpdatesDetailContext() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        val expenseId = recordExpense(10_000L, dec24, 10, bankId)

        awaitState { it.totalTransactionCount == 1 }
        viewModel.openTransactionDetail(expenseId)
        val initialDetail = awaitState { it.inspectedRefundContext?.transactionId == expenseId }
        assertEquals(Money.ZERO, initialDetail.inspectedRefundContext!!.refundedAmount)
        assertEquals(Money.ofCents(10_000L), initialDetail.inspectedRefundContext!!.remainingRefundableAmount)

        // Partial refund 35.50
        viewModel.openRefundDialog(expenseId)
        val opened = awaitState { it.refundDialog != null }
        assertEquals("100.00", opened.refundDialog!!.amountInput)
        assertEquals(bankId, opened.refundDialog!!.selectedAccountId)

        viewModel.onRefundAmountChange("35.50")
        viewModel.onRefundNoteChange("商家退差价")
        viewModel.submitRefund()

        val afterPartial = awaitState { it.refundDialog == null && it.totalTransactionCount == 2 }
        assertTrue(afterPartial.statusMessage?.contains("35.50") == true)
        assertTrue(afterPartial.statusMessage?.contains("64.50") == true)
        assertEquals(93_550L, database.accountDao().getById(bankId)!!.balanceCents)

        // Second refund via onSelectFullRefund completes full refund
        viewModel.openTransactionDetail(expenseId)
        val partialDetail = awaitState {
            it.inspectedRefundContext?.transactionId == expenseId &&
                it.inspectedRefundContext!!.refundCount == 1
        }
        assertEquals(Money.ofCents(3_550L), partialDetail.inspectedRefundContext!!.refundedAmount)
        assertEquals(Money.ofCents(6_450L), partialDetail.inspectedRefundContext!!.netExpenseAmount)

        viewModel.openRefundDialog(expenseId)
        awaitState { it.refundDialog?.amountInput == "64.50" }
        viewModel.onRefundAmountChange("10")
        viewModel.onSelectFullRefund()
        awaitState { it.refundDialog?.amountInput == "64.50" }
        viewModel.submitRefund()

        val afterFull = awaitState { it.refundDialog == null && it.totalTransactionCount == 3 }
        assertTrue(afterFull.statusMessage?.contains("全额退款") == true)
        assertEquals(Money.ZERO, afterFull.monthlySummary.totalExpense)
        assertEquals(100_000L, database.accountDao().getById(bankId)!!.balanceCents)

        // Inspect refund row -> shows linked original expense reference
        val refundTxId = afterFull.dayGroups.single().items
            .first { it.transaction.type == TransactionType.REFUND }
            .transaction.id
        viewModel.openTransactionDetail(refundTxId)
        val refundDetail = awaitState { it.inspectedRefundContext?.transactionId == refundTxId }
        val originalRef = refundDetail.inspectedRefundContext!!.originalExpense
        assertNotNull(originalRef)
        assertEquals(expenseId, originalRef!!.id)
        assertEquals("餐饮", originalRef.title)
        assertEquals(Money.ofCents(10_000L), originalRef.amount)
    }

    @Test
    fun crossMonthRefundResolvesRefundSummaryOnOriginalExpenseAndOriginalRefOnRefund() = runBlocking {
        val nov28 = LocalDate.of(2026, 11, 28)
        val dec24 = LocalDate.of(2026, 12, 24)
        val novExpenseId = recordExpense(10_000L, nov28, 12, bankId)
        val decRefundId = recordRefund(novExpenseId, 3_550L, dec24, 10, bankId)

        // Default Dec 2026: inspect Dec refund -> links back to Nov 28 original expense
        awaitState { it.totalTransactionCount == 1 }
        viewModel.openTransactionDetail(decRefundId)
        val decDetail = awaitState { it.inspectedRefundContext?.transactionId == decRefundId }
        val originalRef = decDetail.inspectedRefundContext!!.originalExpense
        assertNotNull(originalRef)
        assertEquals(novExpenseId, originalRef!!.id)
        assertEquals("餐饮", originalRef.title)
        assertEquals(Money.ofCents(10_000L), originalRef.amount)
        assertEquals("2026-11-28", originalRef.dateLabel)

        // Switch to Nov 2026: inspect Nov expense -> reflects Dec's cross-month refund
        viewModel.previousMonth()
        awaitState { it.selectedYearMonth == YearMonth.of(2026, 11) && it.totalTransactionCount == 1 }
        viewModel.openTransactionDetail(novExpenseId)
        val novDetail = awaitState { it.inspectedRefundContext?.transactionId == novExpenseId }
        assertEquals(Money.ofCents(3_550L), novDetail.inspectedRefundContext!!.refundedAmount)
        assertEquals(Money.ofCents(6_450L), novDetail.inspectedRefundContext!!.remainingRefundableAmount)
        assertEquals(Money.ofCents(6_450L), novDetail.inspectedRefundContext!!.netExpenseAmount)
        assertEquals(1, novDetail.inspectedRefundContext!!.refundCount)
        assertFalse(novDetail.inspectedRefundContext!!.isFullyRefunded)
    }

    @Test
    fun cancelsStaleRefundOpenOnDetailDismissAndMonthSwitch() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        val expenseId = recordExpense(10_000L, dec24, 10, bankId)
        val storedExpense = repository.getTransactionById(expenseId)!!

        var gateRefundLoad = false
        var refundLoadDeferred = CompletableDeferred<Transaction?>()
        var cancelledCount = 0

        val guardedVm = LedgerHomeViewModel(
            repository = repository,
            clock = { fixedNowMillis },
            zoneId = fixedZone,
            transactionLoader = { id ->
                if (!gateRefundLoad) {
                    repository.getTransactionById(id)
                } else {
                    try {
                        refundLoadDeferred.await()
                    } finally {
                        if (!refundLoadDeferred.isCompleted) cancelledCount++
                    }
                }
            },
        )
        awaitState(guardedVm) { it.totalTransactionCount == 1 }

        // Cancel in-flight openRefundDialog via dismissTransactionDetail
        guardedVm.openTransactionDetail(expenseId)
        awaitState(guardedVm) { it.inspectedRefundContext?.transactionId == expenseId }
        gateRefundLoad = true
        guardedVm.openRefundDialog(expenseId)
        guardedVm.dismissTransactionDetail()
        assertEquals(1, cancelledCount)
        refundLoadDeferred.complete(storedExpense)
        assertNull(guardedVm.uiState.value.refundDialog)

        // Cancel in-flight openRefundDialog via previousMonth (dismissAllDialogs)
        refundLoadDeferred = CompletableDeferred()
        gateRefundLoad = false
        guardedVm.openTransactionDetail(expenseId)
        awaitState(guardedVm) { it.inspectedRefundContext?.transactionId == expenseId }
        gateRefundLoad = true
        guardedVm.openRefundDialog(expenseId)
        guardedVm.previousMonth()
        assertEquals(2, cancelledCount)
        refundLoadDeferred.complete(storedExpense)
        assertNull(guardedVm.uiState.value.refundDialog)
        assertNull(guardedVm.uiState.value.inspectedTransaction)
    }

    @Test
    fun blocksDismissAndReopenOfRefundDialogWhileSubmitting() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        val expenseId = recordExpense(10_000L, dec24, 10, bankId)
        val submitGate = CompletableDeferred<Long>()
        var capturedDraft: RefundDraft? = null

        val guardedVm = LedgerHomeViewModel(
            repository = repository,
            clock = { fixedNowMillis },
            zoneId = fixedZone,
            refundRecorder = { draft ->
                capturedDraft = draft
                submitGate.await()
            },
        )
        awaitState(guardedVm) { it.totalTransactionCount == 1 }

        guardedVm.openTransactionDetail(expenseId)
        awaitState(guardedVm) { it.inspectedRefundContext?.transactionId == expenseId }
        guardedVm.openRefundDialog(expenseId)
        awaitState(guardedVm) { it.refundDialog != null }

        guardedVm.submitRefund()
        val submitting = awaitState(guardedVm) { it.refundDialog?.isSubmitting == true }
        assertTrue(submitting.refundDialog!!.isSubmitting)

        // Dismiss and re-open are ignored while submitting
        guardedVm.dismissRefundDialog()
        guardedVm.openRefundDialog(expenseId)
        assertNotNull(guardedVm.uiState.value.refundDialog)
        assertTrue(guardedVm.uiState.value.refundDialog!!.isSubmitting)

        // Completing submission persists and closes dialog cleanly
        val savedId = repository.recordRefund(capturedDraft!!)
        submitGate.complete(savedId)
        val afterDone = awaitState(guardedVm) { it.refundDialog == null }
        assertTrue(afterDone.statusMessage?.contains("全额退款") == true)
    }

    private suspend fun recordExpense(
        amountCents: Long,
        date: LocalDate,
        hour: Int,
        accountId: Long?,
        excludeFromStats: Boolean = false,
    ): Long = repository.recordTransaction(
        QuickTransactionDraft(
            type = TransactionType.EXPENSE,
            amount = Money.ofCents(amountCents),
            occurredAtEpochMillis = epochMillisOf(date, hour, 0),
            localDateEpochDay = date.toEpochDay(),
            categoryId = foodCategoryId,
            accountId = accountId,
            excludeFromStats = excludeFromStats,
        ),
    )

    private suspend fun recordRefund(
        originalTransactionId: Long,
        amountCents: Long,
        date: LocalDate,
        hour: Int,
        accountId: Long?,
    ): Long = repository.recordRefund(
        RefundDraft(
            originalTransactionId = originalTransactionId,
            amount = Money.ofCents(amountCents),
            occurredAtEpochMillis = epochMillisOf(date, hour, 0),
            localDateEpochDay = date.toEpochDay(),
            accountId = accountId,
        ),
    )
}
