package com.nullcost.feature.ledger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TransactionEditViewModelTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val fixedNowMillis: Long = LocalDate.of(2026, 12, 24)
        .atTime(14, 0)
        .atZone(fixedZone)
        .toInstant()
        .toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private lateinit var viewModel: TransactionEditViewModel

    private var foodCategoryId: Long = 0L
    private var transportCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var tagWorkId: Long = 0L
    private var tagTripId: Long = 0L
    private var bankId: Long = 0L
    private var creditCardId: Long = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = LedgerRepository(database = database, clock = { fixedNowMillis })

        foodCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE57373L),
        )
        transportCategoryId = database.categoryDao().insert(
            CategoryEntity(
                name = "交通",
                type = CategoryType.EXPENSE,
                iconKey = "transport",
                colorArgb = 0xFF42A5F5L,
                sortOrder = 1,
            ),
        )
        salaryCategoryId = database.categoryDao().insert(
            CategoryEntity(name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF2E7D32L),
        )
        tagWorkId = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        tagTripId = database.tagDao().insert(TagEntity(name = "出差", sortOrder = 1))
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 80_000L),
        )
        creditCardId = database.accountDao().insert(
            AccountEntity(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                balanceCents = 10_000L,
                isLiability = true,
            ),
        )

        viewModel = TransactionEditViewModel(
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
        predicate: (TransactionEditUiState) -> Boolean,
    ): TransactionEditUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    @Test
    fun loadsManualTransactionAndSavesEditsWithAtomicBalanceUpdate() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24).toEpochDay()
        val dec23 = LocalDate.of(2026, 12, 23).toEpochDay()
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(3_000L),
                occurredAtEpochMillis = fixedNowMillis,
                localDateEpochDay = dec24,
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "午饭",
                tagIds = listOf(tagWorkId),
            ),
        )
        assertEquals(77_000L, database.accountDao().getById(bankId)!!.balanceCents)

        viewModel.loadTransaction(txId)
        val loaded = awaitState { !it.isLoading && it.transactionId == txId }
        assertEquals("30.00", loaded.amountInput)
        assertEquals(foodCategoryId, loaded.selectedCategoryId)
        assertEquals(bankId, loaded.selectedAccountId)

        // Update amount, category, account (bank -> credit card), date, time, tags, note
        viewModel.onAmountInputChange("55.25")
        viewModel.onCategorySelected(transportCategoryId)
        viewModel.onSelectAccount(creditCardId)
        viewModel.onDateSelected(dec23)
        viewModel.onTimeSelected(8, 20)
        viewModel.onToggleTag(tagWorkId)
        viewModel.onToggleTag(tagTripId)
        viewModel.onNoteChange("高铁票")
        viewModel.saveChanges()

        val saved = awaitState { it.saveCompletedMessage != null }
        assertTrue(saved.saveCompletedMessage!!.contains("交通"))

        // Bank restored to 800.00, credit card liability increased by 55.25 -> 155.25
        assertEquals(80_000L, database.accountDao().getById(bankId)!!.balanceCents)
        assertEquals(15_525L, database.accountDao().getById(creditCardId)!!.balanceCents)

        val stored = repository.getTransactionById(txId)!!
        assertEquals(Money.ofCents(5_525L), stored.amount)
        assertEquals(transportCategoryId, stored.categoryId)
        assertEquals(creditCardId, stored.accountId)
        assertEquals(dec23, stored.localDateEpochDay)
        assertEquals("高铁票", stored.note)
        assertEquals(listOf(tagTripId), stored.tagIds)
    }

    @Test
    fun keepsAssignedArchivedCategoryAccountAndTagSelectableWhileHidingOtherArchivedOnes() = runBlocking {
        val otherArchivedCat = database.categoryDao().insert(
            CategoryEntity(
                name = "其他停用分类",
                type = CategoryType.EXPENSE,
                iconKey = "other",
                colorArgb = 0xFF607D8BL,
                archived = true,
            ),
        )
        val otherArchivedAcc = database.accountDao().insert(
            AccountEntity(
                name = "其他归档账户",
                type = AccountType.CASH,
                balanceCents = 0L,
                archived = true,
            ),
        )
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(2_000L),
                occurredAtEpochMillis = fixedNowMillis,
                localDateEpochDay = LocalDate.of(2026, 12, 24).toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                tagIds = listOf(tagWorkId),
            ),
        )
        database.categoryDao().setArchived(foodCategoryId, true)
        database.accountDao().setArchived(bankId, true, fixedNowMillis)
        database.tagDao().setArchived(tagWorkId, true)

        viewModel.loadTransaction(txId)
        val loaded = awaitState { !it.isLoading && it.transactionId == txId }

        assertTrue(loaded.selectableExpenseCategories.any { it.id == foodCategoryId })
        assertFalse(loaded.selectableExpenseCategories.any { it.id == otherArchivedCat })
        assertTrue(loaded.selectableAccounts.any { it.id == bankId })
        assertFalse(loaded.selectableAccounts.any { it.id == otherArchivedAcc })
        assertTrue(loaded.selectableTags.any { it.id == tagWorkId })

        viewModel.onNoteChange("保留已归档分类与账户")
        viewModel.saveChanges()
        val done = awaitState { it.saveCompletedMessage != null }
        assertNotNull(done.saveCompletedMessage)
        assertEquals("保留已归档分类与账户", repository.getTransactionById(txId)!!.note)
    }

    @Test
    fun safelyEditsRefundAndBalanceAdjustmentWithoutCorruptingTypeOrCalibrationAmount() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24).toEpochDay()
        val adjustmentId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amountCents = -1_500L,
                occurredAtEpochMillis = fixedNowMillis,
                localDateEpochDay = dec24,
                accountId = bankId,
                note = "初始校准",
                createdAtEpochMillis = fixedNowMillis,
                updatedAtEpochMillis = fixedNowMillis,
            ),
        )

        viewModel.loadTransaction(adjustmentId)
        val loaded = awaitState { !it.isLoading && it.transactionId == adjustmentId }
        assertTrue(loaded.isSpecialTypeLocked)
        assertTrue(loaded.isAmountLocked)
        assertEquals("-15.00", loaded.amountInput)

        // Attempting to change type or amount is ignored for BALANCE_ADJUSTMENT
        viewModel.selectType(QuickEntryType.INCOME)
        viewModel.onAmountInputChange("999")
        viewModel.onNoteChange("核对银行流水校准")
        viewModel.saveChanges()

        awaitState { it.saveCompletedMessage != null }
        val stored = repository.getTransactionById(adjustmentId)!!
        assertEquals(TransactionType.BALANCE_ADJUSTMENT, stored.type)
        assertEquals(Money.ofCents(-1_500L), stored.amount)
        assertEquals(bankId, stored.accountId)
        assertEquals("核对银行流水校准", stored.note)
    }

    @Test
    fun rapidLoadTransactionCancelsStaleLoadAndKeepsLatestTransaction() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24).toEpochDay()
        val txA = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_100L),
                occurredAtEpochMillis = fixedNowMillis,
                localDateEpochDay = dec24,
                categoryId = foodCategoryId,
                note = "第一笔",
            ),
        )
        val txB = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(8_800L),
                occurredAtEpochMillis = fixedNowMillis + 1_000L,
                localDateEpochDay = dec24,
                categoryId = transportCategoryId,
                note = "第二笔",
            ),
        )
        val storedA = repository.getTransactionById(txA)!!
        val storedB = repository.getTransactionById(txB)!!

        val deferredA = CompletableDeferred<Transaction?>()
        val deferredB = CompletableDeferred<Transaction?>()
        var cancelledA = false

        val raceViewModel = TransactionEditViewModel(
            repository = repository,
            clock = { fixedNowMillis },
            zoneId = fixedZone,
            transactionLoader = { id ->
                when (id) {
                    txA -> try {
                        deferredA.await()
                    } finally {
                        if (!deferredA.isCompleted) cancelledA = true
                    }
                    txB -> deferredB.await()
                    else -> null
                }
            },
        )

        // Wait for Room catalog flow initial emission before racing loadTransaction calls.
        withTimeout(5_000L) {
            raceViewModel.uiState.first { it.selectableExpenseCategories.isNotEmpty() }
        }

        // Start loading txA (in-flight), then rapidly supersede with loadTransaction(txB).
        raceViewModel.loadTransaction(txA)
        raceViewModel.loadTransaction(txB)
        assertTrue(cancelledA)

        // Even if stale deferredA resolves first, state remains loading for txB and never flashes txA.
        deferredA.complete(storedA)
        assertEquals(txB, raceViewModel.uiState.value.transactionId)
        assertTrue(raceViewModel.uiState.value.isLoading)

        // When deferredB completes, txB loads cleanly and stays authoritative.
        deferredB.complete(storedB)
        val finalState = withTimeout(5_000L) {
            raceViewModel.uiState.first { !it.isLoading && it.transactionId == txB }
        }
        assertEquals(txB, finalState.transactionId)
        assertEquals("88.00", finalState.amountInput)
        assertEquals(transportCategoryId, finalState.selectedCategoryId)
        assertEquals("第二笔", finalState.note)
    }

    @Test
    fun togglingExcludeFromStatsInEditImmediatelyUpdatesDailyAndMonthlySummaries() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24).toEpochDay()
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(8_000L),
                occurredAtEpochMillis = fixedNowMillis,
                localDateEpochDay = dec24,
                categoryId = foodCategoryId,
                accountId = bankId,
                excludeFromStats = false,
            ),
        )
        assertEquals(8_000L, database.transactionSummaryDao().getPeriodSummary(dec24, dec24).totalExpenseCents)

        // Toggle excludeFromStats -> true
        viewModel.loadTransaction(txId)
        val loaded = awaitState { !it.isLoading && it.transactionId == txId }
        assertFalse(loaded.excludeFromStats)

        viewModel.onToggleExcludeFromStats(true)
        viewModel.saveChanges()
        awaitState { it.saveCompletedMessage != null }
        assertTrue(repository.getTransactionById(txId)!!.excludeFromStats)
        assertEquals(0L, database.transactionSummaryDao().getPeriodSummary(dec24, dec24).totalExpenseCents)

        // Reload and toggle back to false -> included in stats again
        viewModel.clearSaveCompletedMessage()
        viewModel.loadTransaction(txId)
        val reloaded = awaitState { !it.isLoading && it.transactionId == txId && it.excludeFromStats }
        assertTrue(reloaded.excludeFromStats)
        viewModel.onToggleExcludeFromStats(false)
        viewModel.saveChanges()
        awaitState { it.saveCompletedMessage != null }
        assertFalse(repository.getTransactionById(txId)!!.excludeFromStats)
        assertEquals(8_000L, database.transactionSummaryDao().getPeriodSummary(dec24, dec24).totalExpenseCents)
    }
}
