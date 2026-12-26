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
import com.nullcost.core.model.TransactionType
import java.time.Instant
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class QuickEntryViewModelTest {
    private val mainDispatcher = UnconfinedTestDispatcher()
    private val fixedZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val fixedNowMillis: Long = LocalDate.of(2026, 12, 24)
        .atTime(11, 30)
        .atZone(fixedZone)
        .toInstant()
        .toEpochMilli()

    private lateinit var database: NullCostDatabase
    private lateinit var repository: LedgerRepository
    private lateinit var viewModel: QuickEntryViewModel

    private var foodCategoryId: Long = 0L
    private var salaryCategoryId: Long = 0L
    private var tagWorkId: Long = 0L
    private var tagFamilyId: Long = 0L
    private var bankId: Long = 0L
    private var wechatId: Long = 0L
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
        tagWorkId = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        tagFamilyId = database.tagDao().insert(TagEntity(name = "家庭", sortOrder = 1))
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 50_000L),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 10_000L),
        )
        huabeiId = database.accountDao().insert(
            AccountEntity(name = "花呗", type = AccountType.HUABEI, balanceCents = 30_000L, isLiability = true),
        )

        viewModel = QuickEntryViewModel(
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
        predicate: (QuickEntryUiState) -> Boolean,
    ): QuickEntryUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    @Test
    fun amountInputEditingEnforcesTwoDecimalsAndExactIntegerCents() = runBlocking {
        awaitState { it.expenseCategories.isNotEmpty() }

        viewModel.onAmountDigit('1')
        viewModel.onAmountDigit('2')
        viewModel.onAmountDecimalPoint()
        viewModel.onAmountDecimalPoint() // duplicate ignored
        viewModel.onAmountDigit('3')
        viewModel.onAmountDigit('4')
        viewModel.onAmountDigit('5') // 3rd decimal ignored

        val entered = awaitState { it.amountInput == "12.34" }
        assertEquals(Money.ofCents(1_234L), entered.parsedAmount)

        viewModel.onAmountBackspace()
        val afterBackspace = awaitState { it.amountInput == "12.3" }
        assertEquals(Money.ofCents(1_230L), afterBackspace.parsedAmount)

        viewModel.onAmountClear()
        val cleared = awaitState { it.amountInput.isEmpty() }
        assertNull(cleared.parsedAmount)

        viewModel.onAmountInputChange("¥999,999.99abc")
        val sanitized = awaitState { it.amountInput == "999999.99" }
        assertEquals(Money.ofCents(99_999_999L), sanitized.parsedAmount)
    }

    @Test
    fun tapCategoryToSaveLogsImmediatelyWhenAmountPositiveAndResetsDraft() = runBlocking {
        awaitState { it.expenseCategories.isNotEmpty() }

        viewModel.onAmountInputChange("35.5")
        viewModel.onCategoryTapped(foodCategoryId)

        val savedState = awaitState { it.recentTransactions.size == 1 && it.amountInput.isEmpty() }
        assertTrue(savedState.statusMessage?.contains("餐饮") == true)
        assertNull(savedState.selectedCategoryId)
        assertEquals(Money.ofCents(3_550L), savedState.recentTransactions.single().amount)
        assertEquals("不关联账户", savedState.recentTransactions.single().accountSummary)
        // Unlinked entry must not touch accounts.
        assertEquals(50_000L, database.accountDao().getById(bankId)!!.balanceCents)
    }

    @Test
    fun pickCategoryFirstThenAddMetadataAndSubmitLinksAccountAndPersistsAllFields() = runBlocking {
        awaitState { it.expenseCategories.isNotEmpty() && it.activeAccounts.size == 3 }

        // Tapping category when amount is empty only selects it (no error, no save).
        viewModel.onCategoryTapped(foodCategoryId)
        val picked = awaitState { it.selectedCategoryId == foodCategoryId }
        assertNull(picked.errorMessage)
        assertTrue(picked.recentTransactions.isEmpty())

        val yesterday = LocalDate.of(2026, 12, 23).toEpochDay()
        viewModel.onAmountInputChange("68.40")
        viewModel.onNoteChange("团队聚餐")
        viewModel.onToggleTag(tagWorkId)
        viewModel.onToggleTag(tagFamilyId)
        viewModel.onDateSelected(yesterday)
        viewModel.onTimeSelected(19, 45)
        viewModel.onSelectAccount(bankId)
        viewModel.submitTransaction()

        val afterSubmit = awaitState { it.recentTransactions.size == 1 && it.amountInput.isEmpty() }
        assertEquals("", afterSubmit.note)
        assertTrue(afterSubmit.selectedTagIds.isEmpty())
        assertEquals(43_160L, database.accountDao().getById(bankId)!!.balanceCents)

        val stored = repository.observeRecentTransactions().first().single()
        assertEquals(TransactionType.EXPENSE, stored.type)
        assertEquals(Money.ofCents(6_840L), stored.amount)
        assertEquals(yesterday, stored.localDateEpochDay)
        val storedTime = Instant.ofEpochMilli(stored.occurredAtEpochMillis).atZone(fixedZone)
        assertEquals(19, storedTime.hour)
        assertEquals(45, storedTime.minute)
        assertEquals("团队聚餐", stored.note)
        assertEquals(listOf(tagWorkId, tagFamilyId), stored.tagIds)
        assertEquals(bankId, stored.accountId)
    }

    @Test
    fun disablingTapCategoryToSaveDefersSubmissionUntilSubmitPressed() = runBlocking {
        awaitState { it.expenseCategories.isNotEmpty() }

        viewModel.setTapCategoryToSave(false)
        viewModel.onAmountInputChange("20")
        viewModel.onCategoryTapped(foodCategoryId)

        val selected = awaitState { !it.tapCategoryToSave && it.selectedCategoryId == foodCategoryId }
        assertTrue(selected.recentTransactions.isEmpty())

        viewModel.onNoteChange("早餐")
        viewModel.submitTransaction()

        val saved = awaitState { it.recentTransactions.size == 1 }
        assertEquals("早餐", saved.recentTransactions.single().note)
    }

    @Test
    fun transferAndDebtRepaymentSupportValidationSwapAndDualBalanceLinkage() = runBlocking {
        awaitState { it.activeAccounts.size == 3 }

        // Validation: zero/empty amount
        viewModel.submitTransaction()
        assertEquals("请输入大于 0 的金额", awaitState { it.errorMessage != null }.errorMessage)

        // Validation: missing category
        viewModel.onAmountInputChange("15")
        viewModel.submitTransaction()
        assertEquals("请选择分类", awaitState { it.errorMessage == "请选择分类" }.errorMessage)

        // Switch to TRANSFER and validate missing/identical accounts
        viewModel.selectType(QuickEntryType.TRANSFER)
        viewModel.submitTransaction()
        assertEquals("请选择转出账户", awaitState { it.errorMessage == "请选择转出账户" }.errorMessage)

        viewModel.onSelectSourceAccount(bankId)
        viewModel.onSelectTargetAccount(bankId)
        viewModel.submitTransaction()
        assertEquals(
            "转出账户与转入账户不能相同",
            awaitState { it.errorMessage == "转出账户与转入账户不能相同" }.errorMessage,
        )

        // Pick distinct accounts, swap them (wechat -> bank), and transfer 50.00
        viewModel.onSelectTargetAccount(wechatId)
        viewModel.onSwapTransferAccounts()
        val swapped = awaitState { it.sourceAccountId == wechatId && it.targetAccountId == bankId }
        assertEquals(wechatId, swapped.sourceAccountId)

        viewModel.onAmountInputChange("50")
        viewModel.submitTransaction()
        awaitState { it.recentTransactions.size == 1 && it.amountInput.isEmpty() }

        assertEquals(5_000L, database.accountDao().getById(wechatId)!!.balanceCents)
        assertEquals(55_000L, database.accountDao().getById(bankId)!!.balanceCents)

        // Switch to DEBT_REPAYMENT: bank -> huabei 120.00
        viewModel.selectType(QuickEntryType.DEBT_REPAYMENT)
        viewModel.onSelectSourceAccount(bankId)
        viewModel.onSelectTargetAccount(huabeiId)
        viewModel.onAmountInputChange("120")
        viewModel.submitTransaction()
        awaitState { it.recentTransactions.size == 2 && it.amountInput.isEmpty() }

        assertEquals(43_000L, database.accountDao().getById(bankId)!!.balanceCents)
        assertEquals(18_000L, database.accountDao().getById(huabeiId)!!.balanceCents)

        // Verify income/expense stats remain strictly 0 after transfer + debt repayment.
        val today = LocalDate.of(2026, 12, 24).toEpochDay()
        val summary = database.transactionSummaryDao().getPeriodSummary(today, today)
        assertEquals(0L, summary.totalIncomeCents)
        assertEquals(0L, summary.totalExpenseCents)
        assertEquals(0, summary.transactionCount)

        // Switch to INCOME and confirm income category list loads cleanly.
        viewModel.selectType(QuickEntryType.INCOME)
        val incomeState = awaitState { it.selectedType == QuickEntryType.INCOME }
        assertEquals(listOf(salaryCategoryId), incomeState.currentCategories.map { it.id })
        assertFalse(incomeState.selectedType.requiresDualAccounts)
    }

    @Test
    fun defaultDateTimeTracksSystemClockAcrossEntriesAndResetsAfterCustomEntry() = runBlocking {
        var currentClockMillis = LocalDate.of(2026, 12, 24)
            .atTime(13, 30)
            .atZone(fixedZone)
            .toInstant()
            .toEpochMilli()
        val liveRepo = LedgerRepository(database = database, clock = { currentClockMillis })
        val liveVm = QuickEntryViewModel(
            repository = liveRepo,
            clock = { currentClockMillis },
            zoneId = fixedZone,
        )
        withTimeout(5_000L) { liveVm.uiState.first { it.expenseCategories.isNotEmpty() } }

        // Advance clock 5 minutes later and simulate re-entering quick entry from home.
        currentClockMillis = LocalDate.of(2026, 12, 24)
            .atTime(13, 35)
            .atZone(fixedZone)
            .toInstant()
            .toEpochMilli()
        liveVm.refreshDefaultDateTimeIfAuto()
        val refreshed = withTimeout(5_000L) {
            liveVm.uiState.first { it.selectedHour == 13 && it.selectedMinute == 35 }
        }
        assertEquals("13:35", refreshed.timeDisplayLabel)

        // Advance clock 2 more minutes while user types; auto mode uses live submit time (13:37).
        currentClockMillis = LocalDate.of(2026, 12, 24)
            .atTime(13, 37)
            .atZone(fixedZone)
            .toInstant()
            .toEpochMilli()
        liveVm.onAmountInputChange("10")
        liveVm.onCategoryTapped(foodCategoryId)
        val afterFirst = withTimeout(5_000L) {
            liveVm.uiState.first { it.recentTransactions.size == 1 && it.amountInput.isEmpty() }
        }
        assertEquals("13:37", afterFirst.timeDisplayLabel)
        assertEquals(currentClockMillis, liveRepo.observeRecentTransactions().first().first().occurredAtEpochMillis)

        // User picks a custom yesterday time; refreshDefaultDateTimeIfAuto must NOT overwrite it.
        val yesterday = LocalDate.of(2026, 12, 23).toEpochDay()
        liveVm.onDateSelected(yesterday)
        liveVm.onTimeSelected(9, 15)
        currentClockMillis = LocalDate.of(2026, 12, 24)
            .atTime(14, 5)
            .atZone(fixedZone)
            .toInstant()
            .toEpochMilli()
        liveVm.refreshDefaultDateTimeIfAuto()
        val preserved = withTimeout(5_000L) {
            liveVm.uiState.first {
                it.selectedDateEpochDay == yesterday && it.selectedHour == 9 && it.selectedMinute == 15
            }
        }
        assertEquals("09:15", preserved.timeDisplayLabel)

        // Submit custom entry -> persisted at yesterday 09:15, then draft resets back to live 14:05.
        liveVm.onAmountInputChange("25")
        liveVm.onCategoryTapped(foodCategoryId)
        val afterCustom = withTimeout(5_000L) {
            liveVm.uiState.first { it.recentTransactions.size == 2 && it.selectedHour == 14 && it.selectedMinute == 5 }
        }
        assertEquals(LocalDate.of(2026, 12, 24).toEpochDay(), afterCustom.selectedDateEpochDay)

        val stored = liveRepo.observeRecentTransactions().first()
        val customEntry = stored.first { it.amount == Money.ofCents(2_500L) }
        val customZoned = Instant.ofEpochMilli(customEntry.occurredAtEpochMillis).atZone(fixedZone)
        assertEquals(yesterday, customEntry.localDateEpochDay)
        assertEquals(9, customZoned.hour)
        assertEquals(15, customZoned.minute)
    }

    @Test
    fun excludeFromStatsTogglePersistsResetsAfterSubmitAndClearsOnTransferSwitch() = runBlocking {
        awaitState { it.expenseCategories.isNotEmpty() }

        viewModel.onToggleExcludeFromStats(true)
        awaitState { it.excludeFromStats }

        viewModel.onAmountInputChange("188.00")
        viewModel.onCategoryTapped(foodCategoryId)

        val savedState = awaitState { it.recentTransactions.size == 1 && !it.excludeFromStats }
        assertTrue(savedState.statusMessage?.contains("不计入收支") == true)
        assertTrue(savedState.recentTransactions.single().excludeFromStats)

        val stored = repository.observeRecentTransactions().first().single()
        assertTrue(stored.excludeFromStats)
        val today = LocalDate.of(2026, 12, 24).toEpochDay()
        val sqlSummary = database.transactionSummaryDao().getPeriodSummary(today, today)
        assertEquals(0L, sqlSummary.totalExpenseCents)
        assertEquals(0, sqlSummary.transactionCount)

        // Switching to TRANSFER clears excludeFromStats
        viewModel.onToggleExcludeFromStats(true)
        awaitState { it.excludeFromStats }
        viewModel.selectType(QuickEntryType.TRANSFER)
        val transferState = awaitState { it.selectedType == QuickEntryType.TRANSFER }
        assertFalse(transferState.excludeFromStats)
    }

    @Test
    fun switchingToDebtRepaymentClearsNonLiabilityTargetButKeepsLiabilityTarget() = runBlocking {
        awaitState { it.activeAccounts.size == 3 }

        viewModel.selectType(QuickEntryType.TRANSFER)
        viewModel.onSelectSourceAccount(bankId)
        viewModel.onSelectTargetAccount(wechatId)
        awaitState { it.targetAccountId == wechatId }

        viewModel.selectType(QuickEntryType.DEBT_REPAYMENT)
        val cleared = awaitState { it.selectedType == QuickEntryType.DEBT_REPAYMENT }
        assertEquals(bankId, cleared.sourceAccountId)
        assertNull(cleared.targetAccountId)

        viewModel.onSelectTargetAccount(huabeiId)
        viewModel.selectType(QuickEntryType.TRANSFER)
        viewModel.selectType(QuickEntryType.DEBT_REPAYMENT)
        val retained = awaitState { it.selectedType == QuickEntryType.DEBT_REPAYMENT }
        assertEquals(huabeiId, retained.targetAccountId)
    }
}
