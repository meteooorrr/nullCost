package com.nullcost.feature.assets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
class AssetsRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var repository: AssetsRepository
    private var currentTimeMillis: Long = 1_700_000_000_000L
    private val testZoneId: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        repository = AssetsRepository(
            database = database,
            clock = { currentTimeMillis },
            zoneId = { testZoneId },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun createsAllNineAccountTypesWithExpectedPolaritySortOrderAndBalances() = runBlocking {
        val ids = AccountType.entries.mapIndexed { index, type ->
            currentTimeMillis += 1_000L
            repository.createAccount(
                AccountCreateDraft(
                    name = "账户-${type.name}",
                    type = type,
                    initialBalance = Money.ofCents((index + 1) * 10_000L),
                    creditLimit = if (type.defaultIsLiability) Money.ofCents(500_000L) else Money.ofCents(999L),
                    billingDay = if (type.defaultIsLiability) 5 else 9,
                    dueDay = if (type.defaultIsLiability) 25 else 18,
                    note = "备注-$index",
                ),
            )
        }

        assertEquals(9, ids.size)
        val active = repository.observeActiveAccounts().first()
        assertEquals(9, active.size)

        val assets = active.filterNot { it.isLiability }
        val liabilities = active.filter { it.isLiability }
        assertEquals(6, assets.size)
        assertEquals(3, liabilities.size)

        assertEquals(listOf(0, 1, 2, 3, 4, 5), assets.map { it.sortOrder })
        assets.forEach { asset ->
            assertNull(asset.creditLimit)
            assertNull(asset.billingDay)
            assertNull(asset.dueDay)
        }

        assertEquals(listOf(0, 1, 2), liabilities.map { it.sortOrder })
        liabilities.forEach { liability ->
            assertEquals(Money.ofCents(500_000L), liability.creditLimit)
            assertEquals(5, liability.billingDay)
            assertEquals(25, liability.dueDay)
            assertEquals(Money.ofCents(500_000L) - liability.balance, liability.availableCredit)
        }
    }

    @Test
    fun updateAccountPreservesBalanceArchivedAndCreatedAtWhileAllowingSamePolaritySwitch() = runBlocking {
        val createdAt = currentTimeMillis
        val cardId = repository.createAccount(
            AccountCreateDraft(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofCents(125_000L),
                creditLimit = Money.ofCents(2_000_000L),
                billingDay = 5,
                dueDay = 25,
                includeInNetWorth = true,
                note = "旧备注",
            ),
        )

        currentTimeMillis += 60_000L
        repository.updateAccount(
            AccountUpdateDraft(
                id = cardId,
                name = "蚂蚁花呗",
                type = AccountType.HUABEI,
                creditLimit = Money.ofCents(1_500_000L),
                billingDay = 1,
                dueDay = 9,
                includeInNetWorth = false,
                colorArgb = 0xFF7B1FA2L,
                note = "新备注",
            ),
        )

        val updated = repository.getAccountById(cardId)
        assertNotNull(updated)
        assertEquals("蚂蚁花呗", updated!!.name)
        assertEquals(AccountType.HUABEI, updated.type)
        assertTrue(updated.isLiability)
        assertEquals(Money.ofCents(125_000L), updated.balance)
        assertEquals(Money.ofCents(1_500_000L), updated.creditLimit)
        assertEquals(Money.ofCents(1_375_000L), updated.availableCredit)
        assertEquals(1, updated.billingDay)
        assertEquals(9, updated.dueDay)
        assertFalse(updated.includeInNetWorth)
        assertEquals("新备注", updated.note)
        assertEquals(createdAt, updated.createdAtEpochMillis)
        assertEquals(currentTimeMillis, updated.updatedAtEpochMillis)
    }

    @Test
    fun updateAccountRejectsPolarityFlipBetweenAssetAndLiability() = runBlocking {
        val bankId = repository.createAccount(
            AccountCreateDraft(
                name = "工商银行",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(500_000L),
            ),
        )

        val failure = runCatching {
            repository.updateAccount(
                AccountUpdateDraft(
                    id = bankId,
                    name = "工商信用卡",
                    type = AccountType.CREDIT_CARD,
                ),
            )
        }.exceptionOrNull()
        assertTrue(
            "Expected polarity switch to throw IllegalArgumentException",
            failure is IllegalArgumentException,
        )

        val unchanged = repository.getAccountById(bankId)!!
        assertEquals(AccountType.BANK_CARD, unchanged.type)
        assertFalse(unchanged.isLiability)
        assertEquals(Money.ofCents(500_000L), unchanged.balance)
    }

    @Test
    fun archiveAndRestoreToggleActiveVisibilityWithoutLosingBalanceOrCollidingSortOrder() = runBlocking {
        val wechatId = repository.createAccount(
            AccountCreateDraft(
                name = "微信零钱",
                type = AccountType.WECHAT,
                initialBalance = Money.ofCents(88_850L),
            ),
        )

        currentTimeMillis += 10_000L
        repository.archiveAccount(wechatId)
        assertTrue(repository.observeActiveAccounts().first().isEmpty())

        // Creating a new asset while an archived asset exists must not reuse sortOrder = 0
        val alipayId = repository.createAccount(
            AccountCreateDraft(
                name = "支付宝",
                type = AccountType.ALIPAY,
                initialBalance = Money.ofCents(20_000L),
            ),
        )
        assertEquals(0, repository.getAccountById(wechatId)!!.sortOrder)
        assertEquals(1, repository.getAccountById(alipayId)!!.sortOrder)

        currentTimeMillis += 10_000L
        repository.restoreAccount(wechatId)
        val restored = repository.observeActiveAccounts().first()
        assertEquals(2, restored.size)
        assertEquals(listOf(wechatId, alipayId), restored.map { it.id })
        assertEquals(Money.ofCents(88_850L), restored.first().balance)
        assertEquals(currentTimeMillis, restored.first().updatedAtEpochMillis)
    }

    @Test
    fun createAndUpdateRejectInvalidInputsOverCeilingValuesAndLongName() = runBlocking {
        val overCeiling = Money.ofCents(AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS + 1L)
        val overLongName = "名".repeat(AccountFormValidator.MAX_NAME_LENGTH + 1)

        assertThrowsIllegalArgument {
            repository.createAccount(AccountCreateDraft(name = "  ", type = AccountType.CASH))
        }
        assertThrowsIllegalArgument {
            repository.createAccount(AccountCreateDraft(name = overLongName, type = AccountType.CASH))
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(name = "超限正额", type = AccountType.BANK_CARD, initialBalance = overCeiling),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "Long最小值",
                    type = AccountType.BANK_CARD,
                    initialBalance = Money.ofCents(Long.MIN_VALUE),
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "Long最大值",
                    type = AccountType.CREDIT_CARD,
                    creditLimit = Money.ofCents(Long.MAX_VALUE),
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "非法额度卡",
                    type = AccountType.CREDIT_CARD,
                    creditLimit = Money.ofCents(-1L),
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.createAccount(
                AccountCreateDraft(
                    name = "非法账单日",
                    type = AccountType.CREDIT_CARD,
                    billingDay = 32,
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.archiveAccount(999_999L)
        }

        val cardId = repository.createAccount(
            AccountCreateDraft(name = "正常信用卡", type = AccountType.CREDIT_CARD),
        )
        assertThrowsIllegalArgument {
            repository.updateAccount(
                AccountUpdateDraft(id = cardId, name = overLongName, type = AccountType.CREDIT_CARD),
            )
        }
        assertThrowsIllegalArgument {
            repository.updateAccount(
                AccountUpdateDraft(
                    id = cardId,
                    name = "正常信用卡",
                    type = AccountType.CREDIT_CARD,
                    creditLimit = overCeiling,
                ),
            )
        }
    }

    private suspend fun assertThrowsIllegalArgument(block: suspend () -> Unit) {
        val failure = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected IllegalArgumentException", failure is IllegalArgumentException)
    }

    @Test
    fun calibrateAccountBalanceCreatesStandaloneAdjustmentWithoutMutatingHistoryOrStats() = runBlocking {
        val bankId = repository.createAccount(
            AccountCreateDraft(
                name = "招商储蓄卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(100_000L),
            ),
        )
        val expectedEpochDay = Instant.ofEpochMilli(currentTimeMillis)
            .atZone(testZoneId)
            .toLocalDate()
            .toEpochDay()
        val (expenseId, incomeId) = seedHistoricalLedgerRows(bankId = bankId, epochDay = expectedEpochDay)
        val beforeExpense = database.transactionDao().getById(expenseId)!!
        val beforeIncome = database.transactionDao().getById(incomeId)!!
        val beforePeriodSql = database.transactionSummaryDao().getPeriodSummary(expectedEpochDay, expectedEpochDay)

        currentTimeMillis += 1_000L
        val upward = repository.calibrateAccountBalance(
            BalanceCalibrationDraft(
                accountId = bankId,
                targetBalance = Money.ofCents(125_500L),
                note = "  月末对账  ",
            ),
        )
        assertEquals(bankId, upward.accountId)
        assertEquals(Money.ofCents(100_000L), upward.previousBalance)
        assertEquals(Money.ofCents(125_500L), upward.targetBalance)
        assertEquals(Money.ofCents(25_500L), upward.delta)
        assertEquals(expectedEpochDay, upward.localDateEpochDay)
        assertEquals(Money.ofCents(125_500L), repository.getAccountById(bankId)!!.balance)

        val upwardTx = database.transactionDao().getById(upward.transactionId)!!
        assertAdjustmentTransactionFields(
            tx = upwardTx,
            expectedAccountId = bankId,
            expectedDeltaCents = 25_500L,
            expectedNote = "月末对账",
        )

        currentTimeMillis += 1_000L
        val negative = repository.calibrateAccountBalance(
            BalanceCalibrationDraft(
                accountId = bankId,
                targetBalance = Money.ofCents(-5_000L),
                note = "",
            ),
        )
        assertEquals(Money.ofCents(-130_500L), negative.delta)
        assertEquals(Money.ofCents(-5_000L), repository.getAccountById(bankId)!!.balance)
        assertEquals(-130_500L, database.transactionDao().getById(negative.transactionId)!!.amountCents)

        // Historical transactions are 100% untouched
        assertEquals(beforeExpense, database.transactionDao().getById(expenseId))
        assertEquals(beforeIncome, database.transactionDao().getById(incomeId))

        // SQL period/daily summaries and domain LedgerCalculator remain completely unaffected
        val afterPeriodSql = database.transactionSummaryDao().getPeriodSummary(expectedEpochDay, expectedEpochDay)
        assertEquals(beforePeriodSql, afterPeriodSql)
        assertEquals(50_000L, afterPeriodSql.totalIncomeCents)
        assertEquals(15_000L, afterPeriodSql.totalExpenseCents)
        assertEquals(2, afterPeriodSql.transactionCount)

        val allDomainTxs = database.transactionDao().getAllForBackup().map { it.toDomain() }
        val domainSummary = LedgerCalculator.summarizePeriod(allDomainTxs)
        assertEquals(Money.ofCents(50_000L), domainSummary.totalIncome)
        assertEquals(Money.ofCents(15_000L), domainSummary.totalExpense)
        assertEquals(2, domainSummary.transactionCount)
    }

    private suspend fun seedHistoricalLedgerRows(bankId: Long, epochDay: Long): Pair<Long, Long> {
        val expenseId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 15_000L,
                occurredAtEpochMillis = currentTimeMillis - 3_600_000L,
                localDateEpochDay = epochDay,
                accountId = bankId,
                note = "午餐",
                createdAtEpochMillis = currentTimeMillis - 3_600_000L,
                updatedAtEpochMillis = currentTimeMillis - 3_600_000L,
            ),
        )
        val incomeId = database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                amountCents = 50_000L,
                occurredAtEpochMillis = currentTimeMillis - 7_200_000L,
                localDateEpochDay = epochDay,
                accountId = bankId,
                note = "兼职收入",
                createdAtEpochMillis = currentTimeMillis - 7_200_000L,
                updatedAtEpochMillis = currentTimeMillis - 7_200_000L,
            ),
        )
        return expenseId to incomeId
    }

    private fun assertAdjustmentTransactionFields(
        tx: TransactionEntity,
        expectedAccountId: Long,
        expectedDeltaCents: Long,
        expectedNote: String,
    ) {
        assertEquals(TransactionType.BALANCE_ADJUSTMENT, tx.type)
        assertEquals(expectedDeltaCents, tx.amountCents)
        assertNull(tx.categoryId)
        assertEquals(expectedAccountId, tx.accountId)
        assertNull(tx.targetAccountId)
        assertEquals(expectedNote, tx.note)
        assertEquals("", tx.merchant)
        assertTrue(tx.excludeFromStats)
        assertNull(tx.refundOfId)
        assertNull(tx.importBatchId)
        assertNull(tx.receiptRelativePath)
        assertNull(tx.deletedAtEpochMillis)
    }

    @Test
    fun calibrateLiabilityAccountRecordsExactSignedDeltaForIncreaseDecreaseAndOverpayment() = runBlocking {
        val cardId = repository.createAccount(
            AccountCreateDraft(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofCents(50_000L),
                creditLimit = Money.ofCents(2_000_000L),
            ),
        )

        val increaseDebt = repository.calibrateAccountBalance(
            BalanceCalibrationDraft(
                accountId = cardId,
                targetBalance = Money.ofCents(80_000L),
                note = "账单补齐",
            ),
        )
        assertEquals(Money.ofCents(30_000L), increaseDebt.delta)
        assertEquals(Money.ofCents(80_000L), repository.getAccountById(cardId)!!.balance)

        val decreaseDebt = repository.calibrateAccountBalance(
            BalanceCalibrationDraft(
                accountId = cardId,
                targetBalance = Money.ofCents(20_000L),
            ),
        )
        assertEquals(Money.ofCents(-60_000L), decreaseDebt.delta)
        assertEquals(Money.ofCents(20_000L), repository.getAccountById(cardId)!!.balance)

        val overpayment = repository.calibrateAccountBalance(
            BalanceCalibrationDraft(
                accountId = cardId,
                targetBalance = Money.ofCents(-15_000L),
                note = "溢缴校准",
            ),
        )
        assertEquals(Money.ofCents(-35_000L), overpayment.delta)
        val finalAccount = repository.getAccountById(cardId)!!
        assertEquals(Money.ofCents(-15_000L), finalAccount.balance)
        assertEquals(Money.ofCents(2_015_000L), finalAccount.availableCredit)

        // Verify signed delta matches LedgerCalculator.balanceDeltaForAccount for rollback/reapply
        val overpaymentTx = database.transactionDao().getById(overpayment.transactionId)!!.toDomain()
        assertEquals(
            Money.ofCents(-35_000L),
            LedgerCalculator.balanceDeltaForAccount(finalAccount, overpaymentTx),
        )
        assertEquals(
            Money.ofCents(20_000L),
            LedgerCalculator.revertTransactionFromAccount(finalAccount, overpaymentTx),
        )
    }

    @Test
    fun calibrateAccountBalanceRejectsZeroDeltaArchivedMissingAndOutOfCeiling() = runBlocking {
        val cashId = repository.createAccount(
            AccountCreateDraft(
                name = "现金",
                type = AccountType.CASH,
                initialBalance = Money.ofCents(30_000L),
            ),
        )

        assertThrowsIllegalArgument {
            repository.calibrateAccountBalance(
                BalanceCalibrationDraft(accountId = cashId, targetBalance = Money.ofCents(30_000L)),
            )
        }
        assertThrowsIllegalArgument {
            repository.calibrateAccountBalance(
                BalanceCalibrationDraft(accountId = 999_999L, targetBalance = Money.ofCents(10_000L)),
            )
        }
        assertThrowsIllegalArgument {
            repository.calibrateAccountBalance(
                BalanceCalibrationDraft(
                    accountId = cashId,
                    targetBalance = Money.ofCents(AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS + 1L),
                ),
            )
        }
        assertThrowsIllegalArgument {
            repository.calibrateAccountBalance(
                BalanceCalibrationDraft(
                    accountId = cashId,
                    targetBalance = Money.ofCents(40_000L),
                    note = "x".repeat(BalanceCalibrationFormValidator.MAX_NOTE_LENGTH + 1),
                ),
            )
        }

        repository.archiveAccount(cashId)
        val archivedFailure = runCatching {
            repository.calibrateAccountBalance(
                BalanceCalibrationDraft(accountId = cashId, targetBalance = Money.ofCents(40_000L)),
            )
        }.exceptionOrNull()
        assertTrue(archivedFailure is IllegalArgumentException)
        assertEquals("已归档账户请先恢复后再校准余额", archivedFailure?.message)
        assertTrue(database.transactionDao().getAllForBackup().isEmpty())

        // Corrupted/extreme DB balance causing delta Long overflow throws IllegalArgumentException
        repository.restoreAccount(cashId)
        database.accountDao().updateBalance(cashId, Long.MIN_VALUE, currentTimeMillis)
        val overflowFailure = runCatching {
            repository.calibrateAccountBalance(
                BalanceCalibrationDraft(accountId = cashId, targetBalance = Money.ofCents(1_000L)),
            )
        }.exceptionOrNull()
        assertTrue(overflowFailure is IllegalArgumentException)
        assertEquals("校准差额超出支持范围", overflowFailure?.message)
    }

    @Test
    fun observeActiveLoansExcludesSoftDeletedLoansForNetWorthComputation() = runBlocking {
        val activeLoanId = database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.LEND,
                counterparty = "小明",
                principalCents = 100_000L,
                repaidCents = 20_000L,
                occurredDateEpochDay = 19_675L,
                settled = false,
            ),
        )
        val deletedLoanId = database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.BORROW,
                counterparty = "小红",
                principalCents = 50_000L,
                repaidCents = 0L,
                occurredDateEpochDay = 19_675L,
                settled = false,
                deletedAtEpochMillis = currentTimeMillis,
            ),
        )

        val activeLoans = repository.observeActiveLoans().first()
        assertEquals(listOf(activeLoanId), activeLoans.map { it.id })
        assertFalse(activeLoans.any { it.id == deletedLoanId })
    }

    @Test
    fun deleteArchivedAccountPermanentlySucceedsWhenUnreferencedAndRejectsActiveAccount() = runBlocking {
        val accId = repository.createAccount(
            AccountCreateDraft(
                name = "临时测试卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofCents(10_000L),
            ),
        )

        // Active account cannot be permanently deleted.
        val activeError = runCatching {
            repository.deleteArchivedAccountPermanently(accId)
        }.exceptionOrNull()
        assertTrue(activeError is IllegalArgumentException)
        assertNotNull(repository.getAccountById(accId))

        // Archived account with zero references can be permanently deleted.
        repository.archiveAccount(accId)
        assertFalse(repository.getAccountReferenceSummary(accId).hasAnyReference)
        repository.deleteArchivedAccountPermanently(accId)
        assertNull(repository.getAccountById(accId))
    }

    @Test
    fun deleteArchivedAccountPermanentlyBlocksWhenReferencedByTransactionsPlansOrLoans() = runBlocking {
        val accId = repository.createAccount(
            AccountCreateDraft(name = "历史账户", type = AccountType.BANK_CARD),
        )
        repository.archiveAccount(accId)

        // Soft-deleted (recycle bin) transaction still blocks permanent account deletion.
        database.transactionDao().insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountCents = 2_500L,
                occurredAtEpochMillis = currentTimeMillis,
                localDateEpochDay = 19_675L,
                accountId = accId,
                deletedAtEpochMillis = currentTimeMillis,
            ),
        )
        val planId = database.savingsPlanDao().insert(
            SavingsPlanEntity(name = "旅行基金", targetCents = 500_000L, archived = true),
        )
        database.savingsPlanDao().replacePlanAccounts(planId, listOf(accId))
        val loanId = database.loanDao().insertLoan(
            LoanEntity(
                direction = LoanDirection.BORROW,
                counterparty = "小李",
                principalCents = 50_000L,
                occurredDateEpochDay = 19_675L,
                accountId = accId,
                deletedAtEpochMillis = currentTimeMillis,
            ),
        )
        database.loanDao().insertRepayment(
            LoanRepaymentEntity(
                loanId = loanId,
                amountCents = 10_000L,
                repaidDateEpochDay = 19_676L,
                accountId = accId,
            ),
        )

        val summary = repository.getAccountReferenceSummary(accId)
        assertEquals(1, summary.transactionCount)
        assertEquals(1, summary.savingsPlanCount)
        assertEquals(1, summary.loanCount)
        assertEquals(1, summary.loanRepaymentCount)
        assertTrue(summary.hasAnyReference)

        val error = runCatching {
            repository.deleteArchivedAccountPermanently(accId)
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals(
            "无法永久删除：该账户已被 1 笔流水（含回收站）、1 个存款计划、2 条借支/还款记录关联，请保留归档以维护历史账单与备份完整性",
            error!!.message,
        )
        assertNotNull(repository.getAccountById(accId))
    }
}
