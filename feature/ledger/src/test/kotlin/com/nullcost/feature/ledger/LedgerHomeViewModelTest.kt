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
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import java.time.YearMonth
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
class LedgerHomeViewModelTest {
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
    private var workTagId: Long = 0L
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
        workTagId = database.tagDao().insert(TagEntity(name = "工作日", sortOrder = 0))
        bankId = database.accountDao().insert(
            AccountEntity(name = "招商银行", type = AccountType.BANK_CARD, balanceCents = 100_000L),
        )
        wechatId = database.accountDao().insert(
            AccountEntity(name = "微信零钱", type = AccountType.WECHAT, balanceCents = 20_000L),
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
        predicate: (LedgerHomeUiState) -> Boolean,
    ): LedgerHomeUiState = withTimeout(5_000L) {
        viewModel.uiState.first(predicate)
    }

    private fun epochMillisOf(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(fixedZone).toInstant().toEpochMilli()

    @Test
    fun groupsByDescendingDateAndMatchesExactDailyAndMonthlySummariesWithSqlDao() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        val dec22 = LocalDate.of(2026, 12, 22)
        val dec20 = LocalDate.of(2026, 12, 20)
        val (txDec24Morning, txDec24Noon) = seedMultiDayLedgerFixtures(dec24, dec22, dec20)

        val state = awaitState { it.dayGroups.size == 3 && it.totalTransactionCount == 7 }

        // Descending date order: Dec 24, Dec 22, Dec 20
        assertEquals(
            listOf(dec24.toEpochDay(), dec22.toEpochDay(), dec20.toEpochDay()),
            state.dayGroups.map { it.summary.localDateEpochDay },
        )

        // Dec 24: income 100.00, net expense 25.00 (35.50 - 10.50), net +75.00
        val dec24Group = state.dayGroups[0]
        assertEquals(Money.ofCents(10_000L), dec24Group.summary.totalIncome)
        assertEquals(Money.ofCents(2_500L), dec24Group.summary.totalExpense)
        assertEquals(Money.ofCents(7_500L), dec24Group.summary.netBalance)
        assertEquals(4, dec24Group.items.size)
        assertEquals(txDec24Noon, dec24Group.items[2].transaction.id)
        assertEquals(txDec24Morning, dec24Group.items[3].transaction.id)

        // Dec 22 transfer-only day: 2 rows shown, 0/0/0 summary
        val dec22Group = state.dayGroups[1]
        assertEquals(Money.ZERO, dec22Group.summary.totalIncome)
        assertEquals(Money.ZERO, dec22Group.summary.totalExpense)
        assertEquals(Money.ZERO, dec22Group.summary.netBalance)
        assertEquals(2, dec22Group.items.size)

        // Dec 20: income 0, expense 42.00, net -42.00
        val dec20Group = state.dayGroups[2]
        assertEquals(Money.ZERO, dec20Group.summary.totalIncome)
        assertEquals(Money.ofCents(4_200L), dec20Group.summary.totalExpense)
        assertEquals(Money.ofCents(-4_200L), dec20Group.summary.netBalance)

        // Monthly summary: income 100.00, expense 67.00, net +33.00
        assertEquals(Money.ofCents(10_000L), state.monthlySummary.totalIncome)
        assertEquals(Money.ofCents(6_700L), state.monthlySummary.totalExpense)
        assertEquals(Money.ofCents(3_300L), state.monthlySummary.netBalance)

        assertMatchesSqlSummaries(state, YearMonth.of(2026, 12))
    }

    private suspend fun seedMultiDayLedgerFixtures(
        dec24: LocalDate,
        dec22: LocalDate,
        dec20: LocalDate,
    ): Pair<Long, Long> {
        val dec24Pair = seedDec24Transactions(dec24)
        seedDec22And20Transactions(dec22, dec20)
        return dec24Pair
    }

    private suspend fun seedDec24Transactions(dec24: LocalDate): Pair<Long, Long> {
        val txDec24Morning = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(3_550L),
                occurredAtEpochMillis = epochMillisOf(dec24, 9, 15),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "早餐",
                tagIds = listOf(workTagId),
            ),
        )
        val txDec24Noon = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(10_000L),
                occurredAtEpochMillis = epochMillisOf(dec24, 12, 30),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = salaryCategoryId,
                accountId = bankId,
                note = "奖金",
            ),
        )
        database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.REFUND,
                amountCents = 1_050L,
                occurredAtEpochMillis = epochMillisOf(dec24, 15, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                refundOfId = txDec24Morning,
                note = "商家退款",
                createdAtEpochMillis = fixedNowMillis,
                updatedAtEpochMillis = fixedNowMillis,
            ),
        )
        database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 9_900L,
                occurredAtEpochMillis = epochMillisOf(dec24, 16, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                excludeFromStats = true,
                note = "公司垫付报销",
                createdAtEpochMillis = fixedNowMillis,
                updatedAtEpochMillis = fixedNowMillis,
            ),
        )
        database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 8_800L,
                occurredAtEpochMillis = epochMillisOf(dec24, 17, 0),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                note = "已删除",
                createdAtEpochMillis = fixedNowMillis,
                updatedAtEpochMillis = fixedNowMillis,
                deletedAtEpochMillis = fixedNowMillis,
            ),
        )
        return txDec24Morning to txDec24Noon
    }

    private suspend fun seedDec22And20Transactions(
        dec22: LocalDate,
        dec20: LocalDate,
    ) {
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.TRANSFER,
                amount = Money.ofCents(5_000L),
                occurredAtEpochMillis = epochMillisOf(dec22, 10, 0),
                localDateEpochDay = dec22.toEpochDay(),
                accountId = bankId,
                targetAccountId = wechatId,
            ),
        )
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.DEBT_REPAYMENT,
                amount = Money.ofCents(4_000L),
                occurredAtEpochMillis = epochMillisOf(dec22, 18, 0),
                localDateEpochDay = dec22.toEpochDay(),
                accountId = bankId,
                targetAccountId = huabeiId,
            ),
        )
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_200L),
                occurredAtEpochMillis = epochMillisOf(dec20, 20, 0),
                localDateEpochDay = dec20.toEpochDay(),
                categoryId = foodCategoryId,
            ),
        )
    }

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
    fun switchesMonthsAcrossYearRolloverAndLeapYearFebruaryBoundaries() = runBlocking {
        val jan2027 = LocalDate.of(2027, 1, 1)
        val nov2026 = LocalDate.of(2026, 11, 30)
        val feb29Leap = LocalDate.of(2024, 2, 29)
        val mar1Leap = LocalDate.of(2024, 3, 1)

        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(1_111L),
                occurredAtEpochMillis = epochMillisOf(jan2027, 8, 0),
                localDateEpochDay = jan2027.toEpochDay(),
                categoryId = foodCategoryId,
            ),
        )
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.INCOME,
                amount = Money.ofCents(2_222L),
                occurredAtEpochMillis = epochMillisOf(nov2026, 23, 59),
                localDateEpochDay = nov2026.toEpochDay(),
                categoryId = salaryCategoryId,
            ),
        )
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(2_900L),
                occurredAtEpochMillis = epochMillisOf(feb29Leap, 12, 0),
                localDateEpochDay = feb29Leap.toEpochDay(),
                categoryId = foodCategoryId,
                note = "闰年二月二十九",
            ),
        )
        repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(3_100L),
                occurredAtEpochMillis = epochMillisOf(mar1Leap, 12, 0),
                localDateEpochDay = mar1Leap.toEpochDay(),
                categoryId = foodCategoryId,
            ),
        )

        // Default is 2026-12 (empty)
        val decState = awaitState { it.selectedYearMonth == YearMonth.of(2026, 12) }
        assertTrue(decState.isCurrentMonth)
        assertTrue(decState.dayGroups.isEmpty())

        // Next month: Dec 2026 -> Jan 2027 rollover
        viewModel.nextMonth()
        val janState = awaitState {
            it.selectedYearMonth == YearMonth.of(2027, 1) && it.dayGroups.size == 1
        }
        assertFalse(janState.isCurrentMonth)
        assertTrue(janState.includeYearInDayHeaders)
        assertEquals(Money.ofCents(1_111L), janState.monthlySummary.totalExpense)

        // Previous month twice: Jan 2027 -> Dec 2026 -> Nov 2026
        viewModel.previousMonth()
        viewModel.previousMonth()
        val novState = awaitState {
            it.selectedYearMonth == YearMonth.of(2026, 11) && it.dayGroups.size == 1
        }
        assertEquals(Money.ofCents(2_222L), novState.monthlySummary.totalIncome)

        // Direct jump to leap-year Feb 2024: includes Feb 29 and excludes Mar 1
        viewModel.selectYearMonth(2024, 2)
        val feb2024State = awaitState {
            it.selectedYearMonth == YearMonth.of(2024, 2) && it.dayGroups.size == 1
        }
        assertEquals(feb29Leap.toEpochDay(), feb2024State.dayGroups.single().summary.localDateEpochDay)
        assertEquals(Money.ofCents(2_900L), feb2024State.monthlySummary.totalExpense)

        // Jump back to current month (2026-12)
        viewModel.jumpToCurrentMonth()
        val returned = awaitState { it.selectedYearMonth == YearMonth.of(2026, 12) }
        assertTrue(returned.isCurrentMonth)
        assertEquals("2026年12月", returned.selectedMonthLabel)
    }

    @Test
    fun inspectsAndDismissesTransactionDetailWithLiveUpdate() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        val txId = repository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(4_500L),
                occurredAtEpochMillis = epochMillisOf(dec24, 10, 30),
                localDateEpochDay = dec24.toEpochDay(),
                categoryId = foodCategoryId,
                accountId = bankId,
                note = "早午餐",
                tagIds = listOf(workTagId),
            ),
        )

        awaitState { it.dayGroups.size == 1 }
        viewModel.openTransactionDetail(txId)
        val inspectedState = awaitState { it.inspectedTransaction?.transaction?.id == txId }
        val detail = inspectedState.inspectedTransaction
        assertNotNull(detail)
        assertEquals("餐饮", detail!!.title)
        assertEquals("招商银行", detail.accountSummary)
        assertEquals(listOf("工作日"), detail.tagNames)
        assertEquals("计入收支统计", detail.statsStatusLabel)

        viewModel.dismissTransactionDetail()
        val dismissed = awaitState { it.inspectedTransaction == null }
        assertNull(dismissed.inspectedTransaction)
    }

    @Test
    fun balanceAdjustmentWithExcludeFromStatsStillShowsCalibrationBadgeAndStatusLabel() = runBlocking {
        val dec24 = LocalDate.of(2026, 12, 24)
        val adjustmentId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amountCents = 25_000L,
                occurredAtEpochMillis = epochMillisOf(dec24, 15, 0),
                localDateEpochDay = dec24.toEpochDay(),
                accountId = bankId,
                note = "月末对账",
                excludeFromStats = true,
                createdAtEpochMillis = fixedNowMillis,
                updatedAtEpochMillis = fixedNowMillis,
            ),
        )

        val state = awaitState { state ->
            state.dayGroups.any { group -> group.items.any { it.transaction.id == adjustmentId } }
        }
        val item = state.dayGroups.single().items.single { it.transaction.id == adjustmentId }
        assertTrue(item.isExcludedBadgeVisible)
        assertEquals("余额校准", item.excludedBadgeText)
        assertEquals("余额校准（不计入日常收支）", item.statsStatusLabel)
        assertEquals(Money.ZERO, state.monthlySummary.totalIncome)
        assertEquals(Money.ZERO, state.monthlySummary.totalExpense)
    }
}
