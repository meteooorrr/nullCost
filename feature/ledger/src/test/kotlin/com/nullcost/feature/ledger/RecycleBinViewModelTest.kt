package com.nullcost.feature.ledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RecycleBinViewModelTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val dec24: LocalDate = LocalDate.of(2026, 12, 24)
    private var currentNowMillis: Long = dec24.atTime(14, 30).atZone(fixedZone).toInstant().toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private lateinit var homeViewModel: LedgerHomeViewModel
    private lateinit var recycleBinViewModel: RecycleBinViewModel

    private var foodCategoryId: Long = 0L
    private var workTagId: Long = 0L
    private var bankId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { currentNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        workTagId = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 100_000L),
        )

        homeViewModel = LedgerHomeViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
        )
        recycleBinViewModel = RecycleBinViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun awaitHome(
        vm: LedgerHomeViewModel = homeViewModel,
        predicate: (LedgerHomeUiState) -> Boolean,
    ): LedgerHomeUiState = withTimeout(5_000L) {
        vm.uiState.first(predicate)
    }

    private suspend fun awaitBin(
        vm: RecycleBinViewModel = recycleBinViewModel,
        predicate: (RecycleBinUiState) -> Boolean,
    ): RecycleBinUiState = withTimeout(5_000L) {
        vm.uiState.first(predicate)
    }

    private fun epochMillisOf(hour: Int, minute: Int): Long =
        dec24.atTime(hour, minute).atZone(fixedZone).toInstant().toEpochMilli()

    @Test
    fun homeSoftDeleteUpdatesTotalsDeletedCountAndSurfacesRefundGuardrailError() = runBlocking {
        val exp1Id = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_500L),
                occurredAtEpochMillis = epochMillisOf(9, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "早饭",
                tagIds = listOf(workTagId),
            ),
        )
        val exp2Id = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = epochMillisOf(11, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "网购外套",
            ),
        )
        repository.recordRefund(
            RefundDraft(
                originalTransactionId = exp2Id,
                amount = Money.ofCents(3_000L),
                occurredAtEpochMillis = epochMillisOf(12, 0),
                localDateEpochDay = dec24.toEpochDay(),
                accountId = bankId,
            ),
        )

        // Initially: active 3 rows, monthly net expense = 45 + 100 - 30 = 115.00, deletedCount = 0
        val initial = awaitHome { it.totalTransactionCount == 3 }
        assertEquals(0, initial.deletedTransactionCount)
        assertEquals(Money.ofCents(11_500L), initial.monthlySummary.totalExpense)
        assertEquals(88_500L, database.accountDao().getById(bankId)!!.balanceCents)

        // Soft-delete exp1 -> active 2 rows, monthly net expense drops to 70.00, deletedCount = 1, bank +45.00
        homeViewModel.openTransactionDetail(exp1Id)
        awaitHome { it.inspectedTransaction?.transaction?.id == exp1Id }
        homeViewModel.softDeleteTransaction(exp1Id)

        val afterDelete = awaitHome {
            it.totalTransactionCount == 2 && it.deletedTransactionCount == 1 && it.statusMessage != null
        }
        assertNull(afterDelete.inspectedTransaction)
        assertEquals(Money.ofCents(7_000L), afterDelete.monthlySummary.totalExpense)
        assertEquals("已移入回收站，可在回收站随时恢复", afterDelete.statusMessage)
        assertEquals(93_000L, database.accountDao().getById(bankId)!!.balanceCents)

        // Attempting to soft-delete exp2 (which has active refund) fails cleanly and surfaces clear error
        homeViewModel.clearStatusMessage()
        awaitHome { it.statusMessage == null }
        homeViewModel.openTransactionDetail(exp2Id)
        awaitHome { it.inspectedTransaction?.transaction?.id == exp2Id }
        homeViewModel.softDeleteTransaction(exp2Id)

        val afterBlocked = awaitHome { it.statusMessage != null }
        assertEquals(
            "该笔支出存在关联退款记录，请先删除关联退款后再删除原支出",
            afterBlocked.statusMessage,
        )
        assertEquals(2, afterBlocked.totalTransactionCount)
        assertEquals(1, afterBlocked.deletedTransactionCount)
        assertEquals(93_000L, database.accountDao().getById(bankId)!!.balanceCents)
    }

    @Test
    fun recycleBinOrdersByDeletedAtDescRestoresOneTapAndRequiresTwoStepConfirmForPurge() = runBlocking {
        val tx1Id = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(2_500L),
                occurredAtEpochMillis = epochMillisOf(8, 30),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "咖啡",
                tagIds = listOf(workTagId),
            ),
        )
        val tx2Id = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(6_000L),
                occurredAtEpochMillis = epochMillisOf(12, 15),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "聚餐",
            ),
        )

        // Soft-delete tx1 at 14:30, then tx2 at 14:35
        repository.softDeleteTransaction(tx1Id)
        currentNowMillis += 5L * 60_000L
        repository.softDeleteTransaction(tx2Id)
        assertEquals(100_000L, database.accountDao().getById(bankId)!!.balanceCents)

        val binState = awaitBin { it.items.size == 2 }
        assertEquals(listOf(tx2Id, tx1Id), binState.items.map { it.transaction.id })
        assertEquals("删除于 2026-12-24 14:35", binState.items[0].deletedAtLabel)
        assertEquals("删除于 2026-12-24 14:30", binState.items[1].deletedAtLabel)
        assertEquals(listOf("工作日"), binState.items[1].ledgerItem.tagNames)

        // One-tap restore tx1 -> disappears from bin, returns to home, bank drops to 975.00
        recycleBinViewModel.restoreTransaction(tx1Id)
        val afterRestore = awaitBin { it.items.size == 1 && it.statusMessage == "已恢复流水" }
        assertEquals(listOf(tx2Id), afterRestore.items.map { it.transaction.id })
        assertEquals(97_500L, database.accountDao().getById(bankId)!!.balanceCents)
        val homeAfterRestore = awaitHome { it.totalTransactionCount == 1 && it.deletedTransactionCount == 1 }
        assertEquals(Money.ofCents(2_500L), homeAfterRestore.monthlySummary.totalExpense)

        // Step 1: requestPurge opens confirmation dialog WITHOUT deleting from DB
        recycleBinViewModel.clearStatusMessage()
        awaitBin { it.statusMessage == null }
        recycleBinViewModel.requestPurge(tx2Id)
        val pendingState = awaitBin { it.pendingPurgeItem?.transaction?.id == tx2Id }
        assertNotNull(pendingState.pendingPurgeItem)
        assertNotNull(repository.getTransactionById(tx2Id))

        // Cancelling dialog preserves item safely
        recycleBinViewModel.dismissPurgeDialog()
        val cancelledState = awaitBin { it.pendingPurgeItem == null }
        assertEquals(1, cancelledState.items.size)
        assertNotNull(repository.getTransactionById(tx2Id))

        // Step 2: requestPurge + confirmPurge physically deletes row without altering bank balance
        recycleBinViewModel.requestPurge(tx2Id)
        awaitBin { it.pendingPurgeItem?.transaction?.id == tx2Id }
        recycleBinViewModel.confirmPurge()

        val afterPurge = awaitBin { it.items.isEmpty() && it.statusMessage == "已彻底删除该笔流水" }
        assertNull(afterPurge.pendingPurgeItem)
        assertNull(repository.getTransactionById(tx2Id))
        assertEquals(97_500L, database.accountDao().getById(bankId)!!.balanceCents)
    }

    @Test
    fun guardsAgainstConcurrentSoftDeleteAndPurgeActions() = runBlocking {
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_800L),
                occurredAtEpochMillis = epochMillisOf(9, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )

        // 1. Guard double soft-delete on LedgerHomeViewModel
        val softDeleteGate = CompletableDeferred<Transaction>()
        var softDeleteCalls = 0
        val guardedHomeVm = LedgerHomeViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
            transactionSoftDeleter = { id ->
                softDeleteCalls++
                softDeleteGate.await()
            },
        )
        awaitHome(guardedHomeVm) { it.totalTransactionCount == 1 }
        guardedHomeVm.openTransactionDetail(txId)
        awaitHome(guardedHomeVm) { it.inspectedTransaction?.transaction?.id == txId }

        guardedHomeVm.softDeleteTransaction(txId)
        awaitHome(guardedHomeVm) { it.isDeletingTransaction }
        guardedHomeVm.softDeleteTransaction(txId)
        guardedHomeVm.dismissTransactionDetail()
        assertEquals(1, softDeleteCalls)
        assertNotNull(guardedHomeVm.uiState.value.inspectedTransaction)

        val deletedTx = repository.softDeleteTransaction(txId)
        softDeleteGate.complete(deletedTx)
        val doneHome = awaitHome(guardedHomeVm) {
            !it.isDeletingTransaction &&
                it.inspectedTransaction == null &&
                it.deletedTransactionCount == 1
        }
        assertEquals(1, doneHome.deletedTransactionCount)

        // 2. Guard dismissPurgeDialog & double confirmPurge while purge is in flight
        val purgeGate = CompletableDeferred<Unit>()
        var purgeCalls = 0
        val guardedBinVm = RecycleBinViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
            transactionPurger = {
                purgeCalls++
                purgeGate.await()
            },
        )
        awaitBin(guardedBinVm) { it.items.size == 1 }
        guardedBinVm.requestPurge(txId)
        awaitBin(guardedBinVm) { it.pendingPurgeItem?.transaction?.id == txId }

        guardedBinVm.confirmPurge()
        awaitBin(guardedBinVm) { it.isActionInFlight }
        guardedBinVm.dismissPurgeDialog()
        guardedBinVm.confirmPurge()
        assertEquals(1, purgeCalls)
        assertNotNull(guardedBinVm.uiState.value.pendingPurgeItem)

        repository.purgeDeletedTransaction(txId)
        purgeGate.complete(Unit)
        val doneBin = awaitBin(guardedBinVm) { !it.isActionInFlight && it.items.isEmpty() }
        assertFalse(doneBin.isActionInFlight)
        assertNull(doneBin.pendingPurgeItem)
        assertEquals("已彻底删除该笔流水", doneBin.statusMessage)
    }

    @Test
    fun guardsAgainstConcurrentRestoreAndRequestPurgeWhileRestoreIsInFlight() = runBlocking {
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(3_200L),
                occurredAtEpochMillis = epochMillisOf(10, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        repository.softDeleteTransaction(txId)

        val restoreGate = CompletableDeferred<Transaction>()
        var restoreCalls = 0
        val guardedBinVm = RecycleBinViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
            transactionRestorer = {
                restoreCalls++
                restoreGate.await()
            },
        )
        awaitBin(guardedBinVm) { it.items.size == 1 }

        // Start restore -> in-flight guard blocks duplicate restore and opening purge dialog
        guardedBinVm.restoreTransaction(txId)
        awaitBin(guardedBinVm) { it.isActionInFlight }
        guardedBinVm.restoreTransaction(txId)
        guardedBinVm.requestPurge(txId)
        assertEquals(1, restoreCalls)
        assertNull(guardedBinVm.uiState.value.pendingPurgeItem)

        val restoredTx = repository.restoreTransaction(txId)
        restoreGate.complete(restoredTx)
        val doneBin = awaitBin(guardedBinVm) { !it.isActionInFlight && it.items.isEmpty() }
        assertEquals("已恢复流水", doneBin.statusMessage)
        assertEquals(96_800L, database.accountDao().getById(bankId)!!.balanceCents)
    }

    @Test
    fun cancelsInFlightRefundOpenWhenSoftDeleteStartsAndBlocksReopenDuringDelete() = runBlocking {
        val expenseId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(8_000L),
                occurredAtEpochMillis = epochMillisOf(11, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
            ),
        )
        val storedExpense = repository.getTransactionById(expenseId)!!

        var gateRefundLoad = false
        val refundLoadGate = CompletableDeferred<Transaction?>()
        var refundLoadCancelled = 0
        val softDeleteGate = CompletableDeferred<Transaction>()

        val guardedHomeVm = LedgerHomeViewModel(
            repository = repository,
            clock = { currentNowMillis },
            zoneId = fixedZone,
            transactionLoader = { id ->
                if (!gateRefundLoad) {
                    repository.getTransactionById(id)
                } else {
                    try {
                        refundLoadGate.await()
                    } finally {
                        if (!refundLoadGate.isCompleted) refundLoadCancelled++
                    }
                }
            },
            transactionSoftDeleter = { softDeleteGate.await() },
        )
        awaitHome(guardedHomeVm) { it.totalTransactionCount == 1 }

        guardedHomeVm.openTransactionDetail(expenseId)
        awaitHome(guardedHomeVm) { it.inspectedRefundContext?.transactionId == expenseId }

        // Start slow openRefundDialog, then immediately tap softDeleteTransaction
        gateRefundLoad = true
        guardedHomeVm.openRefundDialog(expenseId)
        guardedHomeVm.softDeleteTransaction(expenseId)
        awaitHome(guardedHomeVm) { it.isDeletingTransaction }

        // Prior refund-open coroutine was cancelled immediately; new openRefundDialog is ignored mid-delete
        assertEquals(1, refundLoadCancelled)
        guardedHomeVm.openRefundDialog(expenseId)
        refundLoadGate.complete(storedExpense)
        assertNull(guardedHomeVm.uiState.value.refundDialog)

        val deletedTx = repository.softDeleteTransaction(expenseId)
        softDeleteGate.complete(deletedTx)
        val done = awaitHome(guardedHomeVm) {
            !it.isDeletingTransaction && it.deletedTransactionCount == 1
        }
        assertNull(done.refundDialog)
        assertNull(done.inspectedTransaction)
    }
}
