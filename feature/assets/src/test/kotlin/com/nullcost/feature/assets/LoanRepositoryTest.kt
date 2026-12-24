package com.nullcost.feature.assets

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.NullCostDatabaseFactory
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
class LoanRepositoryTest {
    private lateinit var database: NullCostDatabase
    private lateinit var assetsRepository: AssetsRepository
    private lateinit var loanRepository: LoanRepository
    private var nowMillis: Long = 1_781_481_600_000L
    private val today: Long = LocalDate.of(2026, 6, 15).toEpochDay()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = NullCostDatabaseFactory.createInMemory(context, allowMainThreadQueries = true)
        assetsRepository = AssetsRepository(database = database, clock = { nowMillis })
        loanRepository = LoanRepository(database = database, clock = { nowMillis })
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun assertCurrentNetWorth(
        expectedAssets: Money,
        expectedNetWorth: Money,
    ) {
        val nw = LedgerCalculator.calculateNetWorth(
            accounts = assetsRepository.observeAllAccounts().first(),
            loans = loanRepository.observeActiveLoans().first(),
        )
        assertEquals(expectedAssets, nw.totalAssets)
        assertEquals(expectedNetWorth, nw.netWorth)
    }

    @Test
    fun partialMultiInstallmentAndFinalSettlementUpdatesRemainingAndConservesNetWorth() = runTest {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft("招商储蓄卡", AccountType.BANK_CARD, Money.ofYuan(10_000L)),
        )
        val alipayId = assetsRepository.createAccount(
            AccountCreateDraft("支付宝", AccountType.ALIPAY, Money.ofYuan(2_000L)),
        )
        assertCurrentNetWorth(expectedAssets = Money.ofYuan(12_000L), expectedNetWorth = Money.ofYuan(12_000L))

        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "张三",
                principal = Money.ofYuan(1_500L),
                occurredDateEpochDay = today,
                dueDateEpochDay = today + 30L,
                accountId = bankId,
                note = "垫付房租",
            ),
        )
        assertEquals(Money.ofYuan(8_500L), assetsRepository.getAccountById(bankId)!!.balance)
        assertCurrentNetWorth(expectedAssets = Money.ofYuan(12_000L), expectedNetWorth = Money.ofYuan(12_000L))

        val rep1 = loanRepository.recordRepayment(
            LoanRepaymentDraft(loanId, Money.ofYuan(500L), false, today + 5L, bankId, "第一期"),
        )
        assertFalse(rep1.settled)
        assertEquals(Money.ofYuan(500L), rep1.newRepaidAmount)
        assertEquals(Money.ofYuan(1_000L), rep1.remainingAmount)
        assertEquals(Money.ofYuan(9_000L), assetsRepository.getAccountById(bankId)!!.balance)

        val rep2 = loanRepository.recordRepayment(
            LoanRepaymentDraft(loanId, Money.ofYuan(600L), false, today + 10L, alipayId, "第二期"),
        )
        assertFalse(rep2.settled)
        assertEquals(Money.ofYuan(1_100L), rep2.newRepaidAmount)
        assertEquals(Money.ofYuan(400L), rep2.remainingAmount)
        assertEquals(Money.ofYuan(2_600L), assetsRepository.getAccountById(alipayId)!!.balance)

        val rep3 = loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                settleInFull = true,
                repaidDateEpochDay = today + 15L,
                accountId = bankId,
            ),
        )
        assertTrue(rep3.settled)
        assertEquals(Money.ofYuan(400L), rep3.amount)
        assertEquals(Money.ofYuan(1_500L), rep3.newRepaidAmount)
        assertEquals(Money.ZERO, rep3.remainingAmount)
        assertEquals(Money.ofYuan(9_400L), assetsRepository.getAccountById(bankId)!!.balance)

        val settledLoan = loanRepository.getLoanById(loanId)!!
        assertTrue(settledLoan.settled)
        assertEquals(Money.ZERO, settledLoan.remainingAmount)
        assertEquals(3, loanRepository.getRepaymentsForLoan(loanId).size)
        assertCurrentNetWorth(expectedAssets = Money.ofYuan(12_000L), expectedNetWorth = Money.ofYuan(12_000L))
    }

    @Test
    fun borrowAndLendWithLiabilityAccountLinkageConservesNetWorth() = runTest {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(
                name = "储蓄卡",
                type = AccountType.BANK_CARD,
                initialBalance = Money.ofYuan(5_000L),
            ),
        )
        val creditId = assetsRepository.createAccount(
            AccountCreateDraft(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalance = Money.ofYuan(1_000L),
            ),
        )
        // Initial: Assets = 5000, Liabilities = 1000, Net Worth = 4000
        val baseNw = LedgerCalculator.calculateNetWorth(
            accounts = assetsRepository.observeAllAccounts().first(),
            loans = emptyList(),
        )
        assertEquals(Money.ofYuan(4_000L), baseNw.netWorth)

        // LEND 800 paid via credit card (liability +800 -> 1800, lend asset +800 -> totalAssets 5800, totalLiab 1800)
        val lendOnCredit = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "同事小王",
                principal = Money.ofYuan(800L),
                occurredDateEpochDay = today,
                accountId = creditId,
            ),
        )
        assertEquals(Money.ofYuan(1_800L), assetsRepository.getAccountById(creditId)!!.balance)
        val afterLendCredit = LedgerCalculator.calculateNetWorth(
            accounts = assetsRepository.observeAllAccounts().first(),
            loans = loanRepository.observeActiveLoans().first(),
        )
        assertEquals(Money.ofYuan(5_800L), afterLendCredit.totalAssets)
        assertEquals(Money.ofYuan(1_800L), afterLendCredit.totalLiabilities)
        assertEquals(Money.ofYuan(4_000L), afterLendCredit.netWorth)

        // BORROW 1200 into bankId (bank +1200 -> 6200, borrow liab +1200 -> totalLiab 3000)
        val borrowId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.BORROW,
                counterparty = "老李",
                principal = Money.ofYuan(1_200L),
                occurredDateEpochDay = today,
                accountId = bankId,
            ),
        )
        assertEquals(Money.ofYuan(6_200L), assetsRepository.getAccountById(bankId)!!.balance)
        val afterBorrow = LedgerCalculator.calculateNetWorth(
            accounts = assetsRepository.observeAllAccounts().first(),
            loans = loanRepository.observeActiveLoans().first(),
        )
        assertEquals(Money.ofYuan(7_000L), afterBorrow.totalAssets)
        assertEquals(Money.ofYuan(3_000L), afterBorrow.totalLiabilities)
        assertEquals(Money.ofYuan(4_000L), afterBorrow.netWorth)

        // Repay BORROW 700 from bankId -> bank 5500, borrow remaining 500
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = borrowId,
                amount = Money.ofYuan(700L),
                repaidDateEpochDay = today + 2L,
                accountId = bankId,
            ),
        )
        assertEquals(Money.ofYuan(5_500L), assetsRepository.getAccountById(bankId)!!.balance)

        // Receive LEND repayment 800 directly toward creditId -> credit drops to 1000, lend settled
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = lendOnCredit,
                settleInFull = true,
                repaidDateEpochDay = today + 3L,
                accountId = creditId,
            ),
        )
        assertEquals(Money.ofYuan(1_000L), assetsRepository.getAccountById(creditId)!!.balance)
        val finalNw = LedgerCalculator.calculateNetWorth(
            accounts = assetsRepository.observeAllAccounts().first(),
            loans = loanRepository.observeActiveLoans().first(),
        )
        assertEquals(Money.ofYuan(4_000L), finalNw.netWorth)
    }

    @Test
    fun rejectsOverRepaymentPostSettlementAndArchivedAccountLinkage() = runTest {
        val archivedId = assetsRepository.createAccount(
            AccountCreateDraft(name = "旧卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(1_000L)),
        )
        assetsRepository.archiveAccount(archivedId)

        val archivedCreateErr = runCatching {
            loanRepository.createLoan(
                LoanCreateDraft(
                    direction = LoanDirection.LEND,
                    counterparty = "朋友",
                    principal = Money.ofYuan(100L),
                    occurredDateEpochDay = today,
                    accountId = archivedId,
                ),
            )
        }.exceptionOrNull()
        assertNotNull(archivedCreateErr)

        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.BORROW,
                counterparty = "朋友",
                principal = Money.ofYuan(500L),
                occurredDateEpochDay = today,
                accountId = null,
            ),
        )

        // Over-repayment rejected
        val overErr = runCatching {
            loanRepository.recordRepayment(
                LoanRepaymentDraft(
                    loanId = loanId,
                    amount = Money.ofYuan(501L),
                    repaidDateEpochDay = today,
                ),
            )
        }.exceptionOrNull()
        assertNotNull(overErr)
        assertEquals(Money.ZERO, loanRepository.getLoanById(loanId)!!.repaidAmount)

        // Repay with archived account rejected
        val archivedRepayErr = runCatching {
            loanRepository.recordRepayment(
                LoanRepaymentDraft(
                    loanId = loanId,
                    amount = Money.ofYuan(100L),
                    repaidDateEpochDay = today,
                    accountId = archivedId,
                ),
            )
        }.exceptionOrNull()
        assertNotNull(archivedRepayErr)

        // Settle completely, then reject any further repayment
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                amount = Money.ofYuan(500L),
                repaidDateEpochDay = today,
            ),
        )
        val postSettleErr = runCatching {
            loanRepository.recordRepayment(
                LoanRepaymentDraft(
                    loanId = loanId,
                    amount = Money.ofYuan(1L),
                    repaidDateEpochDay = today + 1L,
                ),
            )
        }.exceptionOrNull()
        assertNotNull(postSettleErr)
    }

    @Test
    fun editMetadataSoftDeleteAndRestoreRollBackAndReapplyMultiAccountCashflows() = runTest {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft(name = "工资卡", type = AccountType.BANK_CARD, initialBalance = Money.ofYuan(10_000L)),
        )
        val alipayId = assetsRepository.createAccount(
            AccountCreateDraft(name = "支付宝", type = AccountType.ALIPAY, initialBalance = Money.ofYuan(3_000L)),
        )

        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "张三",
                principal = Money.ofYuan(2_000L),
                occurredDateEpochDay = today,
                dueDateEpochDay = today + 10L,
                accountId = bankId,
                note = "初始备注",
            ),
        )
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                amount = Money.ofYuan(500L),
                repaidDateEpochDay = today + 2L,
                accountId = bankId,
            ),
        )
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                amount = Money.ofYuan(700L),
                repaidDateEpochDay = today + 4L,
                accountId = alipayId,
            ),
        )
        // bank = 10000 - 2000 + 500 = 8500; alipay = 3000 + 700 = 3700
        assertEquals(Money.ofYuan(8_500L), assetsRepository.getAccountById(bankId)!!.balance)
        assertEquals(Money.ofYuan(3_700L), assetsRepository.getAccountById(alipayId)!!.balance)

        // Update mutable metadata only -> direction, principal, repaid, accountId stay untouched
        loanRepository.updateLoan(
            LoanUpdateDraft(
                id = loanId,
                counterparty = "张三（已改名）",
                occurredDateEpochDay = today - 1L,
                dueDateEpochDay = today + 20L,
                note = "更新备注",
            ),
        )
        val updated = loanRepository.getLoanById(loanId)!!
        assertEquals("张三（已改名）", updated.counterparty)
        assertEquals(today - 1L, updated.occurredDateEpochDay)
        assertEquals(today + 20L, updated.dueDateEpochDay)
        assertEquals("更新备注", updated.note)
        assertEquals(Money.ofYuan(2_000L), updated.principal)
        assertEquals(Money.ofYuan(1_200L), updated.repaidAmount)
        assertEquals(bankId, updated.accountId)

        // Soft delete rolls back BOTH accounts to exact pre-loan balances
        nowMillis += 1_000L
        loanRepository.softDeleteLoan(loanId)
        assertEquals(Money.ofYuan(10_000L), assetsRepository.getAccountById(bankId)!!.balance)
        assertEquals(Money.ofYuan(3_000L), assetsRepository.getAccountById(alipayId)!!.balance)
        assertTrue(loanRepository.observeActiveLoans().first().isEmpty())
        assertEquals(listOf(loanId), loanRepository.observeDeletedLoans().first().map { it.id })
        assertNotNull(loanRepository.getLoanById(loanId)!!.deletedAtEpochMillis)

        // Editing a soft-deleted loan is rejected
        assertNotNull(
            runCatching {
                loanRepository.updateLoan(
                    LoanUpdateDraft(id = loanId, counterparty = "失败", occurredDateEpochDay = today),
                )
            }.exceptionOrNull(),
        )

        // Restore re-applies exact forward cashflows across both accounts
        nowMillis += 1_000L
        loanRepository.restoreLoan(loanId)
        assertEquals(Money.ofYuan(8_500L), assetsRepository.getAccountById(bankId)!!.balance)
        assertEquals(Money.ofYuan(3_700L), assetsRepository.getAccountById(alipayId)!!.balance)
        assertEquals(listOf(loanId), loanRepository.observeActiveLoans().first().map { it.id })
        assertTrue(loanRepository.observeDeletedLoans().first().isEmpty())
        assertNull(loanRepository.getLoanById(loanId)!!.deletedAtEpochMillis)
    }

    @Test
    fun softDeleteAndRestoreSucceedAfterLinkedAccountIsArchived() = runTest {
        val bankId = assetsRepository.createAccount(
            AccountCreateDraft("即将归档卡", AccountType.BANK_CARD, Money.ofYuan(5_000L)),
        )
        val loanId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "老赵",
                principal = Money.ofYuan(1_200L),
                occurredDateEpochDay = today,
                accountId = bankId,
            ),
        )
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = loanId,
                amount = Money.ofYuan(400L),
                repaidDateEpochDay = today + 1L,
                accountId = bankId,
            ),
        )
        // bank = 5000 - 1200 + 400 = 4200
        assertEquals(Money.ofYuan(4_200L), assetsRepository.getAccountById(bankId)!!.balance)

        // Archive linked account -> soft-delete & restore MUST still cleanly roll back and re-apply
        assetsRepository.archiveAccount(bankId)
        assertTrue(assetsRepository.getAccountById(bankId)!!.archived)

        loanRepository.softDeleteLoan(loanId)
        assertEquals(Money.ofYuan(5_000L), assetsRepository.getAccountById(bankId)!!.balance)

        loanRepository.restoreLoan(loanId)
        assertEquals(Money.ofYuan(4_200L), assetsRepository.getAccountById(bankId)!!.balance)
    }

    @Test
    fun borrowCreationAndRepaymentLinkedToLiabilityAccountConservesNetWorth() = runTest {
        val creditId = assetsRepository.createAccount(
            AccountCreateDraft("招行信用卡", AccountType.CREDIT_CARD, Money.ofYuan(3_000L)),
        )
        // Initial: Assets = 0, Liabilities = 3,000, Net Worth = -3,000
        assertCurrentNetWorth(expectedAssets = Money.ZERO, expectedNetWorth = Money.ofYuan(-3_000L))

        // BORROW 1,000 paid directly into liability account -> credit drops to 2,000, borrow liab = 1,000 -> total liab = 3,000
        val borrowId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.BORROW,
                counterparty = "朋友代还",
                principal = Money.ofYuan(1_000L),
                occurredDateEpochDay = today,
                accountId = creditId,
            ),
        )
        assertEquals(Money.ofYuan(2_000L), assetsRepository.getAccountById(creditId)!!.balance)
        assertCurrentNetWorth(expectedAssets = Money.ZERO, expectedNetWorth = Money.ofYuan(-3_000L))

        // Partial repayment 400 charged to credit card -> credit 2,400, borrow remaining 600 -> total liab 3,000
        loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = borrowId,
                amount = Money.ofYuan(400L),
                repaidDateEpochDay = today + 3L,
                accountId = creditId,
            ),
        )
        assertEquals(Money.ofYuan(2_400L), assetsRepository.getAccountById(creditId)!!.balance)
        assertCurrentNetWorth(expectedAssets = Money.ZERO, expectedNetWorth = Money.ofYuan(-3_000L))

        // Final full settlement 600 charged to credit card -> credit 3,000, borrow settled -> total liab 3,000
        val finalOutcome = loanRepository.recordRepayment(
            LoanRepaymentDraft(
                loanId = borrowId,
                settleInFull = true,
                repaidDateEpochDay = today + 6L,
                accountId = creditId,
            ),
        )
        assertTrue(finalOutcome.settled)
        assertEquals(Money.ofYuan(3_000L), assetsRepository.getAccountById(creditId)!!.balance)
        assertCurrentNetWorth(expectedAssets = Money.ZERO, expectedNetWorth = Money.ofYuan(-3_000L))
    }

    @Test
    fun rejectsBalanceCeilingOverflowOnCreateRepaymentAndRollbackRestore() = runTest {
        val ceiling = Money.ofCents(AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS)
        val nearCeiling = Money.ofCents(AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS - 500L)
        val nearFloor = Money.ofCents(-AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS + 500L)

        val highBankId = assetsRepository.createAccount(
            AccountCreateDraft("高余额卡", AccountType.BANK_CARD, nearCeiling),
        )
        // 1. Creation overflow: BORROW +10.00 into near-ceiling asset exceeds MAX_ABS_ACCOUNT_MONEY_CENTS
        val createErr = runCatching {
            loanRepository.createLoan(
                LoanCreateDraft(
                    direction = LoanDirection.BORROW,
                    counterparty = "超限借入",
                    principal = Money.ofCents(1_000L),
                    occurredDateEpochDay = today,
                    accountId = highBankId,
                ),
            )
        }.exceptionOrNull()
        assertTrue(createErr is IllegalArgumentException)
        assertEquals(nearCeiling, assetsRepository.getAccountById(highBankId)!!.balance)

        // 2. Repayment overflow: LEND 1,000 from highBank (drops to ceiling-1500), calibrate back to ceiling, then repay 1,000
        val lendId = loanRepository.createLoan(
            LoanCreateDraft(
                direction = LoanDirection.LEND,
                counterparty = "还款超限",
                principal = Money.ofCents(1_000L),
                occurredDateEpochDay = today,
                accountId = highBankId,
            ),
        )
        database.accountDao().updateBalance(highBankId, ceiling.cents, nowMillis)
        val repayErr = runCatching {
            loanRepository.recordRepayment(
                LoanRepaymentDraft(
                    loanId = lendId,
                    amount = Money.ofCents(1_000L),
                    repaidDateEpochDay = today + 1L,
                    accountId = highBankId,
                ),
            )
        }.exceptionOrNull()
        assertTrue(repayErr is IllegalArgumentException)
        assertEquals(Money.ZERO, loanRepository.getLoanById(lendId)!!.repaidAmount)

        // 3. Soft-delete rollback overflow: reversing LEND 1,000 adds +1,000 to ceiling -> rejected
        val rollbackErr = runCatching { loanRepository.softDeleteLoan(lendId) }.exceptionOrNull()
        assertTrue(rollbackErr is IllegalArgumentException)
        assertNull(loanRepository.getLoanById(lendId)!!.deletedAtEpochMillis)

        // 4. Restore overflow: soft-delete succeeds once balance lowered, then drop balance to nearFloor -> restore LEND (-1,000) overflows floor
        database.accountDao().updateBalance(highBankId, nearCeiling.cents - 1_000L, nowMillis)
        loanRepository.softDeleteLoan(lendId)
        assertNotNull(loanRepository.getLoanById(lendId)!!.deletedAtEpochMillis)
        database.accountDao().updateBalance(highBankId, nearFloor.cents, nowMillis)
        val restoreErr = runCatching { loanRepository.restoreLoan(lendId) }.exceptionOrNull()
        assertTrue(restoreErr is IllegalArgumentException)
        assertNotNull(loanRepository.getLoanById(lendId)!!.deletedAtEpochMillis)
    }
}
