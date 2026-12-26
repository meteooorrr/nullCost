package com.nullcost.app

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.WindowManager
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.storage.ChartExportPeriod
import com.nullcost.core.storage.SafHealthStatus
import com.nullcost.core.ui.theme.NullCostThemeMode
import com.nullcost.core.ui.theme.NullCostThemePreset
import com.nullcost.feature.assets.AccountCreateDraft
import com.nullcost.feature.assets.BalanceCalibrationDraft
import com.nullcost.feature.assets.BalanceCalibrationResult
import com.nullcost.feature.assets.LoanCreateDraft
import com.nullcost.feature.assets.LoanRepaymentDraft
import com.nullcost.feature.assets.SavingsPlanCreateDraft
import com.nullcost.feature.ledger.LedgerHomeViewModel
import com.nullcost.feature.ledger.QuickTransactionDraft
import com.nullcost.feature.ledger.RefundDraft
import com.nullcost.feature.settings.MigrationBackupInspectResult
import com.nullcost.feature.settings.PrivacyLockController
import com.nullcost.feature.stats.StatsPeriodEngine
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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
        assertTrue(context.applicationInfo.icon != 0)
        assertEquals(NullCostThemePreset.SKY_BLUE, container.themeController.preferences.value.preset)
        assertEquals(NullCostThemeMode.SYSTEM, container.themeController.preferences.value.mode)
        val initialHealth = container.safStorageManager.checkHealth()
        assertEquals(SafHealthStatus.NOT_BOUND, initialHealth.status)
        assertTrue(initialHealth.guidance.requiresReauthorization)
        val treeIntent = container.safStorageManager.buildOpenDocumentTreeIntent()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, treeIntent.action)
        val csvExportResult = container.yearlyCsvExporter.exportTransactions(emptyList())
        assertFalse(csvExportResult.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, csvExportResult.health.status)
        val chartExportResult = container.safArtifactExporter.exportChartPng(
            period = ChartExportPeriod.Monthly(year = 2026, month = 5),
            pngBytes = byteArrayOf(),
        )
        assertFalse(chartExportResult.succeeded)
        assertEquals(SafHealthStatus.NOT_BOUND, chartExportResult.health.status)
        assertTrue(container.receiptOcrRecognizer is com.nullcost.feature.ledger.MlKitChineseReceiptOcrRecognizer)
        assertFalse(runBlocking { container.receiptScreenshotArchiver.isAvailable() })

        val lockController = container.privacyLockController
        assertFalse(lockController.state.value.isLockEnabled)
        assertFalse(lockController.state.value.isLocked)
        runBlocking {
            assertTrue(lockController.enableLock("135790", "135790").succeeded)
        }
        assertTrue(lockController.setFlagSecureEnabled(true).succeeded)
        val coldRestartLock = PrivacyLockController(store = container.privacyLockStore)
        assertTrue(coldRestartLock.state.value.isLockEnabled)
        assertTrue(coldRestartLock.state.value.isLocked)
        assertTrue(coldRestartLock.state.value.flagSecureEnabled)
        runBlocking {
            assertTrue(coldRestartLock.unlockWithPin("135790").succeeded)
            assertFalse(coldRestartLock.state.value.isLocked)
            assertTrue(coldRestartLock.disableLock("135790").succeeded)
        }
    }

    @Test
    fun mainActivityLaunchesWithAppCompatThemeAndSyncsFlagSecure() {
        val app = ApplicationProvider.getApplicationContext<NullCostApplication>()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val lockController = (activity.application as NullCostApplication).container.privacyLockController
            lockController.setFlagSecureEnabled(false)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)

            lockController.setFlagSecureEnabled(true)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(
                WindowManager.LayoutParams.FLAG_SECURE,
                activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE,
            )
            lockController.setFlagSecureEnabled(false)
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
            app.container.database.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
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

    @Test
    fun savingsPlansReactToLedgerTransactionsAndBalanceCalibrationsOnSharedDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            val today = LocalDate.of(2026, 6, 1)
            val (bankId, alipayId, planId) = seedSavingsPlanIntegrationData(container, today)

            applySavingsPlanActivity(container, bankId, alipayId, today)

            val plan = container.savingsPlanRepository.observeActivePlans().first().single { it.id == planId }
            val progress = LedgerCalculator.calculateSavingsProgress(
                plan = plan,
                accounts = container.savingsPlanRepository.observeAllAccounts().first(),
                todayEpochDay = today.toEpochDay(),
            )
            // bank: 10000 + 3000 = 13000; alipay: 6000 -> total saved = 19000 / 25000 (76%), gap = 6000 / 5 = 1200/mo
            assertEquals(Money.ofYuan(19_000L), progress.currentSaved)
            assertEquals(Money.ofYuan(6_000L), progress.remainingAmount)
            assertEquals(7_600, progress.progressBasisPoints)
            assertEquals(5, progress.monthsRemaining)
            assertEquals(Money.ofYuan(1_200L), progress.requiredMonthlySavings)
            assertFalse(progress.isCompleted)
            assertFalse(progress.isOverdue)

            // Archiving a linked account excludes it from currentSaved without deleting the link
            container.assetsRepository.archiveAccount(alipayId)
            val afterArchive = LedgerCalculator.calculateSavingsProgress(
                plan = plan,
                accounts = container.savingsPlanRepository.observeAllAccounts().first(),
                todayEpochDay = today.toEpochDay(),
            )
            assertEquals(Money.ofYuan(13_000L), afterArchive.currentSaved)
            assertEquals(Money.ofYuan(12_000L), afterArchive.remainingAmount)
        } finally {
            inMemoryDb.close()
        }
    }

    @Test
    fun loanRepositoryIntegratesWithAssetsAccountsAndNetWorthOnSharedDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            val today = LocalDate.of(2026, 6, 15).toEpochDay()
            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "工资储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofYuan(10_000L),
                ),
            )

            // Lend 2,000 linked to bankId -> bank 8,000 + lend receivable 2,000 = 10,000 net worth
            val lendId = container.loanRepository.createLoan(
                LoanCreateDraft(
                    direction = LoanDirection.LEND,
                    counterparty = "同事小周",
                    principal = Money.ofYuan(2_000L),
                    occurredDateEpochDay = today,
                    accountId = bankId,
                ),
            )
            // Borrow 500 without linkage -> liability +500 -> net worth 9,500
            container.loanRepository.createLoan(
                LoanCreateDraft(
                    direction = LoanDirection.BORROW,
                    counterparty = "朋友老陈",
                    principal = Money.ofYuan(500L),
                    occurredDateEpochDay = today,
                ),
            )

            assertEquals(Money.ofYuan(8_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
            val midNetWorth = LedgerCalculator.calculateNetWorth(
                accounts = container.assetsRepository.observeAllAccounts().first(),
                loans = container.assetsRepository.observeActiveLoans().first(),
            )
            assertEquals(Money.ofYuan(10_000L), midNetWorth.totalAssets)
            assertEquals(Money.ofYuan(500L), midNetWorth.totalLiabilities)
            assertEquals(Money.ofYuan(9_500L), midNetWorth.netWorth)

            // Partial + final repayment restores bank balance to 10,000 and marks loan settled
            container.loanRepository.recordRepayment(
                LoanRepaymentDraft(
                    loanId = lendId,
                    amount = Money.ofYuan(800L),
                    repaidDateEpochDay = today + 3L,
                    accountId = bankId,
                ),
            )
            val finalOutcome = container.loanRepository.recordRepayment(
                LoanRepaymentDraft(
                    loanId = lendId,
                    settleInFull = true,
                    repaidDateEpochDay = today + 7L,
                    accountId = bankId,
                ),
            )
            assertTrue(finalOutcome.settled)
            assertEquals(Money.ofYuan(10_000L), container.assetsRepository.getAccountById(bankId)!!.balance)

            val endNetWorth = LedgerCalculator.calculateNetWorth(
                accounts = container.assetsRepository.observeAllAccounts().first(),
                loans = container.assetsRepository.observeActiveLoans().first(),
            )
            assertEquals(Money.ofYuan(10_000L), endNetWorth.totalAssets)
            assertEquals(Money.ofYuan(500L), endNetWorth.totalLiabilities)
            assertEquals(Money.ofYuan(9_500L), endNetWorth.netWorth)
        } finally {
            inMemoryDb.close()
        }
    }

    @Test
    fun statsRepositoryAggregatesLedgerTransactionsAcrossHistoricalPeriods() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()
            val expenseCategory = container.ledgerRepository
                .observeActiveCategories(CategoryType.EXPENSE)
                .first()
                .first()
            val incomeCategory = container.ledgerRepository
                .observeActiveCategories(CategoryType.INCOME)
                .first()
                .first()

            val leapDay = LocalDate.of(2024, 2, 29)
            val expenseId = container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Money.ofCents(10_000L),
                    occurredAtEpochMillis = 1_709_164_800_000L,
                    localDateEpochDay = leapDay.toEpochDay(),
                    categoryId = expenseCategory.id,
                    note = "闰日采购",
                ),
            )
            container.ledgerRepository.recordRefund(
                RefundDraft(
                    originalTransactionId = expenseId,
                    amount = Money.ofCents(2_500L),
                    occurredAtEpochMillis = 1_709_168_400_000L,
                    localDateEpochDay = leapDay.toEpochDay(),
                    note = "部分退款",
                ),
            )
            container.ledgerRepository.recordTransaction(
                QuickTransactionDraft(
                    type = TransactionType.INCOME,
                    amount = Money.ofCents(50_000L),
                    occurredAtEpochMillis = 1_709_172_000_000L,
                    localDateEpochDay = leapDay.toEpochDay(),
                    categoryId = incomeCategory.id,
                    note = "项目结算",
                ),
            )

            val feb2024 = StatsPeriodEngine.monthOf(year = 2024, month = 2)
            val snapshot = container.statsRepository.observePeriodSnapshot(feb2024).first()
            assertEquals(29, snapshot.buckets.size)
            assertEquals(Money.ofCents(50_000L), snapshot.summary.totalIncome)
            assertEquals(Money.ofCents(7_500L), snapshot.summary.totalExpense)
            assertEquals(Money.ofCents(42_500L), snapshot.summary.netBalance)
            assertEquals(3, snapshot.summary.transactionCount)

            val bounds = container.statsRepository.getActiveDateBounds()
            assertEquals(leapDay, bounds.minDate)
            assertEquals(leapDay, bounds.maxDate)

            // Verify F-027 migration backup & verified restore roundtrip via AppContainer wiring
            val prepared = container.migrationBackupRepository.prepareManualSaveBackup()
            val inspected = container.migrationBackupRepository.inspectBackup(prepared.encoded.zipBytes)
            assertTrue(inspected is MigrationBackupInspectResult.Verified)
            val verified = inspected as MigrationBackupInspectResult.Verified
            assertEquals(3, verified.preview.recordCounts.transactions)
            assertTrue(verified.preview.recordCounts.categories > 0)
        } finally {
            inMemoryDb.close()
        }
    }

    @Test
    fun billImportIntegratesWithLedgerAndStatsWithoutMutatingExistingAccountBalances() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inMemoryDb = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        try {
            val container = AppContainer(appContext = context, databaseOverride = inMemoryDb)
            container.categoryTagRepository.ensureDefaultCategoriesSeeded()

            val bankId = container.assetsRepository.createAccount(
                AccountCreateDraft(
                    name = "招商银行储蓄卡",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofYuan(10_000L),
                ),
            )

            val weChatBillCsv = """
                交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
                2026-05-10 08:30:00,商户消费,瑞幸咖啡,生椰拿铁,支出,¥18.50,招商银行储蓄卡,支付成功,wx101,m101,/
                2026-05-10 12:15:00,商户消费,美团外卖,午饭,支出,¥31.50,招商银行储蓄卡,支付成功,wx102,m102,/
                2026-05-10 18:00:00,微信红包,好友,生日红包,收入,¥100.00,零钱,已存入零钱,wx103,m103,/
            """.trimIndent()

            val preview = container.billImportRepository.prepareWeChatPreview(
                bytes = weChatBillCsv.toByteArray(Charsets.UTF_8),
                fileName = "wechat_may_2026.csv",
            ).getOrThrow()
            assertEquals(3, preview.selectedImportCount)

            val commitResult = container.billImportRepository.commitImport(preview).getOrThrow()
            assertEquals(3, commitResult.importedCount)

            // Account balance MUST stay exact ¥10,000.00 after historical import
            assertEquals(Money.ofYuan(10_000L), container.assetsRepository.getAccountById(bankId)!!.balance)

            // Imported transactions appear in LedgerRepository & StatsRepository
            val day = LocalDate.of(2026, 5, 10).toEpochDay()
            val ledgerRows = container.ledgerRepository.observeTransactionsByDateRange(day, day).first()
            assertEquals(3, ledgerRows.size)
            assertTrue(ledgerRows.all { it.accountId == null && it.targetAccountId == null })

            val maySnapshot = container.statsRepository
                .observePeriodSnapshot(StatsPeriodEngine.monthOf(year = 2026, month = 5))
                .first()
            assertEquals(Money.ofCents(5_000L), maySnapshot.summary.totalExpense)
            assertEquals(Money.ofCents(10_000L), maySnapshot.summary.totalIncome)

            // Re-importing the exact same bill flags all 3 rows as duplicates with defaultSkip = true
            val reimportPreview = container.billImportRepository.prepareWeChatPreview(
                bytes = weChatBillCsv.toByteArray(Charsets.UTF_8),
                fileName = "wechat_may_2026.csv",
            ).getOrThrow()
            assertEquals(0, reimportPreview.selectedImportCount)
            assertEquals(3, reimportPreview.skippedDuplicateCount)
            assertTrue(reimportPreview.rows.all { it.duplicateAssessment.defaultSkip && it.skipImport })

            // Batch revert soft-deletes all imported rows to recycle bin while bank balance STILL stays ¥10,000.00
            val revertResult = container.billImportRepository.revertImportBatch(commitResult.batchId).getOrThrow()
            assertEquals(3, revertResult.softDeletedCount)
            assertTrue(container.ledgerRepository.observeTransactionsByDateRange(day, day).first().isEmpty())
            val recycleBinRows = container.ledgerRepository.observeDeletedTransactions().first()
            assertEquals(3, recycleBinRows.size)
            assertEquals(Money.ofYuan(10_000L), container.assetsRepository.getAccountById(bankId)!!.balance)
        } finally {
            inMemoryDb.close()
        }
    }
}

private suspend fun seedSavingsPlanIntegrationData(
    container: AppContainer,
    today: LocalDate,
): Triple<Long, Long, Long> {
    container.categoryTagRepository.ensureDefaultCategoriesSeeded()
    val bankId = container.assetsRepository.createAccount(
        AccountCreateDraft(
            name = "工资储蓄卡",
            type = AccountType.BANK_CARD,
            initialBalance = Money.ofYuan(10_000L),
        ),
    )
    val alipayId = container.assetsRepository.createAccount(
        AccountCreateDraft(
            name = "支付宝余额宝",
            type = AccountType.ALIPAY,
            initialBalance = Money.ofYuan(5_000L),
        ),
    )
    val planId = container.savingsPlanRepository.createPlan(
        SavingsPlanCreateDraft(
            name = "年度旅行基金",
            targetAmount = Money.ofYuan(25_000L),
            targetDateEpochDay = today.plusMonths(5).toEpochDay(),
            linkedAccountIds = listOf(bankId, alipayId),
        ),
    )
    return Triple(bankId, alipayId, planId)
}

private suspend fun applySavingsPlanActivity(
    container: AppContainer,
    bankId: Long,
    alipayId: Long,
    today: LocalDate,
) {
    val expenseCategory = container.ledgerRepository
        .observeActiveCategories(CategoryType.EXPENSE)
        .first()
        .first()
    val incomeCategory = container.ledgerRepository
        .observeActiveCategories(CategoryType.INCOME)
        .first()
        .first()
    container.ledgerRepository.recordTransaction(
        QuickTransactionDraft(
            type = TransactionType.INCOME,
            amount = Money.ofYuan(3_000L),
            occurredAtEpochMillis = 1_780_272_000_000L,
            localDateEpochDay = today.toEpochDay(),
            categoryId = incomeCategory.id,
            accountId = bankId,
            note = "项目奖金",
        ),
    )
    container.ledgerRepository.recordTransaction(
        QuickTransactionDraft(
            type = TransactionType.EXPENSE,
            amount = Money.ofYuan(1_000L),
            occurredAtEpochMillis = 1_780_275_600_000L,
            localDateEpochDay = today.toEpochDay(),
            categoryId = expenseCategory.id,
            accountId = alipayId,
            note = "机票定金",
        ),
    )
    container.assetsRepository.calibrateAccountBalance(
        BalanceCalibrationDraft(
            accountId = alipayId,
            targetBalance = Money.ofYuan(6_000L),
            note = "收益对账",
        ),
    )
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

    val viewModelStore = ViewModelStore()
    try {
        val ledgerHomeVm = ViewModelProvider(
            viewModelStore,
            LedgerHomeViewModel.factory(
                repository = container.ledgerRepository,
                clock = { bankCalibration.occurredAtEpochMillis },
                zoneId = ZoneId.systemDefault(),
            ),
        )[LedgerHomeViewModel::class.java]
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
    } finally {
        viewModelStore.clear()
        shadowOf(Looper.getMainLooper()).idle()
    }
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
