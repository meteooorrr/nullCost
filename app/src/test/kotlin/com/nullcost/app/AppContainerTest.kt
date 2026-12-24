package com.nullcost.app

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.feature.assets.AccountCreateDraft
import com.nullcost.feature.assets.BalanceCalibrationDraft
import com.nullcost.feature.assets.BalanceCalibrationResult
import com.nullcost.feature.ledger.LedgerHomeViewModel
import com.nullcost.feature.ledger.QuickTransactionDraft
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AppContainerTest {
    @Test
    fun appContainerWiresCoreContracts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = AppContainer(context)
        assertEquals("nullcost.db", container.databaseName)
        assertEquals(5, container.storageSubdirectories.size)
    }

    @Test
    fun appContainerWiresCategoryTagAndLedgerRepositoriesWithInMemoryDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            assertTrue(container.categoryTagRepository.ensureDefaultCategoriesSeeded())
            assertFalse(container.categoryTagRepository.ensureDefaultCategoriesSeeded())
            assertTrue(inMemoryDb.categoryDao().count() > 0)

            val expenseCategory = container.ledgerRepository
                .observeActiveCategories(CategoryType.EXPENSE)
                .first()
                .first()
            val txId = container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(2550L),
                    occurredAtEpochMillis = 1_700_000_000_000L,
                    localDateEpochDay = 19_675L,
                    categoryId = expenseCategory.id,
                    note = "咖啡",
                ),
            )
            assertTrue(txId > 0L)
            val recent = container.ledgerRepository.observeRecentTransactions().first()
            assertEquals(1, recent.size)
            assertEquals(Money.ofCents(2550L), recent.single().amount)

            val accountId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招行信用卡",
                    type = AccountType.CREDIT_CARD,
                    initialBalance = Money.ofCents(120_000L),
                    creditLimit = Money.ofCents(2_000_000L),
                    billingDay = 5,
                    dueDay = 25,
                ),
            )
            assertTrue(accountId > 0L)
            val activeAccounts = container.assetsRepository.observeActiveAccounts().first()
            assertEquals(1, activeAccounts.size)
            assertEquals("招行信用卡", activeAccounts.single().name)
            assertEquals(Money.ofCents(1_880_000L), activeAccounts.single().availableCredit)

            container.assetsRepository.archiveAccount(accountId)
            assertTrue(container.assetsRepository.observeActiveAccounts().first().isEmpty())
            assertTrue(container.assetsRepository.observeAllAccounts().first().single().archived)
        } finally {
            inMemoryDb.close()
        }
    }

    @Test
    fun assetsAndLedgerRepositoriesStaySynchronizedOnSharedDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()
            val expenseCategory = container.ledgerRepository
                .observeActiveCategories(CategoryType.EXPENSE)
                .first()
                .first()

            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招商储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(100_000L),
                ),
            )
            val ledgerActive = container.ledgerRepository.observeActiveAccounts().first()
            assertEquals(listOf(bankId), ledgerActive.map { it.id })

            container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(12_345L),
                    occurredAtEpochMillis = 1_700_000_000_000L,
                    localDateEpochDay = 19_675L,
                    categoryId = expenseCategory.id,
                    accountId = bankId,
                    note = "晚餐",
                ),
            )
            val updatedInAssets = container.assetsRepository.observeAllAccounts().first().single()
            assertEquals(Money.ofCents(87_655L), updatedInAssets.balance)

            container.assetsRepository.archiveAccount(bankId)
            assertTrue(container.ledgerRepository.observeActiveAccounts().first().isEmpty())
            val archivedInLedger = container.ledgerRepository.observeAllAccounts().first().single()
            assertTrue(archivedInLedger.archived)
            assertEquals(Money.ofCents(87_655L), archivedInLedger.balance)
        } finally {
            inMemoryDb.close()
        }
    }

    @Test
    fun balanceCalibrationIntegratesWithLedgerVisibilityStatsExclusionAndRecycleBinRollback() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            val (bankId, cardId) = seedCalibrationAccounts(container)

            val bankCalibration = container.assetsRepository.calibrateAccountBalance(
                BalanceCalibrationDraft(
                    accountId = bankId,
                    targetBalance = Money.ofCents(245_000L),
                    note = "月末储蓄盘点",
                ),
            )
            val cardCalibration = container.assetsRepository.calibrateAccountBalance(
                BalanceCalibrationDraft(
                    accountId = cardId,
                    targetBalance = Money.ofCents(-10_000L),
                    note = "信用卡溢缴校准",
                ),
            )
            val calibrationEpochDay = bankCalibration.localDateEpochDay
            recordDailyExpense(
                container = container,
                bankId = bankId,
                occurredAt = bankCalibration.occurredAtEpochMillis,
                epochDay = calibrationEpochDay,
            )

            // Both calibration records are visible in Ledger without affecting daily expense/income stats
            val dayTransactions = container.ledgerRepository
                .observeTransactionsByDateRange(calibrationEpochDay, calibrationEpochDay)
                .first()
            assertEquals(3, dayTransactions.size)
            val bankAdjustment = dayTransactions.single { it.id == bankCalibration.transactionId }
            val cardAdjustment = dayTransactions.single { it.id == cardCalibration.transactionId }
            assertEquals(TransactionType.BALANCE_ADJUSTMENT, bankAdjustment.type)
            assertEquals(Money.ofCents(45_000L), bankAdjustment.amount)
            assertEquals("月末储蓄盘点", bankAdjustment.note)
            assertTrue(bankAdjustment.excludeFromStats)
            assertEquals(TransactionType.BALANCE_ADJUSTMENT, cardAdjustment.type)
            assertEquals(Money.ofCents(-60_000L), cardAdjustment.amount)
            assertTrue(cardAdjustment.excludeFromStats)

            val periodSummary = LedgerCalculator.summarizePeriod(dayTransactions)
            assertEquals(Money.ZERO, periodSummary.totalIncome)
            assertEquals(Money.ofCents(15_000L), periodSummary.totalExpense)
            assertEquals(1, periodSummary.transactionCount)

            val sqlSummary = inMemoryDb.transactionSummaryDao()
                .getPeriodSummary(calibrationEpochDay, calibrationEpochDay)
            assertEquals(0L, sqlSummary.totalIncomeCents)
            assertEquals(15_000L, sqlSummary.totalExpenseCents)
            assertEquals(1, sqlSummary.transactionCount)

            verifyCalibrationLedgerDisplayAndEdit(
                container = container,
                bankId = bankId,
                bankCalibration = bankCalibration,
            )

            // Soft-delete & restore in Ledger accurately roll back and re-apply asset & liability balances
            container.ledgerRepository.softDeleteTransaction(bankCalibration.transactionId)
            container.ledgerRepository.softDeleteTransaction(cardCalibration.transactionId)
            assertEquals(Money.ofCents(185_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
            assertEquals(Money.ofCents(50_000L), container.assetsRepository.getAccountById(cardId)!!.balance)

            container.ledgerRepository.restoreTransaction(bankCalibration.transactionId)
            container.ledgerRepository.restoreTransaction(cardCalibration.transactionId)
            assertEquals(Money.ofCents(230_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
            assertEquals(Money.ofCents(-10_000L), container.assetsRepository.getAccountById(cardId)!!.balance)
        } finally {
            inMemoryDb.close()
        }
    }

    private suspend fun verifyCalibrationLedgerDisplayAndEdit(
        container: AppContainer,
        bankId: Long,
        bankCalibration: BalanceCalibrationResult,
    ) {
        val editedBankAdjustment = container.ledgerRepository.updateTransaction(
            transactionId = bankCalibration.transactionId,
            draft = QuickTransactionDraft(
                type = TransactionType.BALANCE_ADJUSTMENT,
                amount = bankCalibration.delta,
                occurredAtEpochMillis = bankCalibration.occurredAtEpochMillis,
                localDateEpochDay = bankCalibration.localDateEpochDay,
                accountId = bankId,
                note = "月末储蓄盘点（已核对）",
            ),
        )
        assertTrue(editedBankAdjustment.excludeFromStats)
        assertEquals("月末储蓄盘点（已核对）", editedBankAdjustment.note)

        val ledgerHomeVm = LedgerHomeViewModel(
            repository = container.ledgerRepository,
            clock = { bankCalibration.occurredAtEpochMillis },
            zoneId = ZoneId.systemDefault(),
        )
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idle()
            val found = ledgerHomeVm.uiState.value.dayGroups
                .flatMap { it.items }
                .firstOrNull { it.transaction.id == bankCalibration.transactionId }
            if (found != null) {
                assertEquals("余额校准", found.excludedBadgeText)
                assertEquals("余额校准（不计入日常收支）", found.statsStatusLabel)
                return
            }
            Thread.sleep(20L)
        }
        val rendered = ledgerHomeVm.uiState.value.dayGroups
            .flatMap { it.items }
            .single { it.transaction.id == bankCalibration.transactionId }
        assertEquals("余额校准", rendered.excludedBadgeText)
        assertEquals("余额校准（不计入日常收支）", rendered.statsStatusLabel)
    }

    private suspend fun seedCalibrationAccounts(container: AppContainer): Pair<Long, Long> {
        container.categoryTagRepository.ensureDefaultCategoriesSeeded()
        val bankId = container.assetsRepository.createAccount(
            AccountCreateDraft(
                name = "招商储蓄卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(200_000L),
            ),
        )
        val cardId = container.assetsRepository.createAccount(
            AccountCreateDraft(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofCents(50_000L),
            ),
        )
        return bankId to cardId
    }

    private suspend fun recordDailyExpense(
        container: AppContainer,
        bankId: Long,
        occurredAt: Long,
        epochDay: Long,
    ) {
        val expenseCategory = container.ledgerRepository
            .observeActiveCategories(CategoryType.EXPENSE)
            .first()
            .first()
        container.ledgerRepository.recordTransaction(
            QuickTransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Money.ofCents(15_000L),
                occurredAtEpochMillis = occurredAt,
                localDateEpochDay = epochDay,
                categoryId = expenseCategory.id,
                accountId = bankId,
                note = "晚饭",
            ),
        )
    }
}
