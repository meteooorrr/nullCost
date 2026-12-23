package com.nullcost.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerCalculatorTest {
    @Test
    fun summarizePeriodAndByDayApplyRefundOffsetAndExclusions() {
        val day1 = LocalDate.of(2026, 5, 1).toEpochDay()
        val day2 = LocalDate.of(2026, 5, 2).toEpochDay()

        val transactions = listOf(
            tx(id = 1, type = TransactionType.EXPENSE, cents = 10_000L, day = day1),
            tx(id = 2, type = TransactionType.REFUND, cents = 3_550L, day = day1, refundOfId = 1L),
            tx(id = 3, type = TransactionType.INCOME, cents = 50_000L, day = day1),
            tx(id = 4, type = TransactionType.EXPENSE, cents = 8_000L, day = day1, excludeFromStats = true),
            tx(id = 5, type = TransactionType.TRANSFER, cents = 20_000L, day = day1, accountId = 1L, targetId = 2L),
            tx(
                id = 6,
                type = TransactionType.DEBT_REPAYMENT,
                cents = 15_000L,
                day = day1,
                accountId = 1L,
                targetId = 3L,
            ),
            tx(id = 7, type = TransactionType.BALANCE_ADJUSTMENT, cents = -200L, day = day1, accountId = 1L),
            tx(id = 8, type = TransactionType.EXPENSE, cents = 9_999L, day = day1, deletedAt = 100L),
            tx(id = 9, type = TransactionType.EXPENSE, cents = 2_800L, day = day2),
        )

        val period = LedgerCalculator.summarizePeriod(transactions)
        assertEquals(Money(50_000L), period.totalIncome)
        assertEquals(Money(9_250L), period.totalExpense) // 100.00 - 35.50 + 28.00 = 92.50
        assertEquals(Money(40_750L), period.netBalance)
        assertEquals(4, period.transactionCount)

        val byDay = LedgerCalculator.summarizeByDay(transactions)
        assertEquals(2, byDay.size)
        assertEquals(day2, byDay[0].localDateEpochDay)
        assertEquals(Money.ZERO, byDay[0].totalIncome)
        assertEquals(Money(2_800L), byDay[0].totalExpense)
        assertEquals(Money(-2_800L), byDay[0].netBalance)

        assertEquals(day1, byDay[1].localDateEpochDay)
        assertEquals(Money(50_000L), byDay[1].totalIncome)
        assertEquals(Money(6_450L), byDay[1].totalExpense)
        assertEquals(Money(43_550L), byDay[1].netBalance)
    }

    @Test
    fun calculateNetWorthCombinesAccountsAndUnsettledLoans() {
        val day = LocalDate.of(2026, 5, 1).toEpochDay()
        val accounts = listOf(
            Account(id = 1, name = "银行卡", type = AccountType.BANK_CARD, balance = Money.ofYuan(10_000)),
            Account(id = 2, name = "微信", type = AccountType.WECHAT, balance = Money.ofYuan(500)),
            Account(id = 3, name = "花呗", type = AccountType.HUABEI, balance = Money.ofYuan(1_200)),
            Account(id = 4, name = "已归档", type = AccountType.CASH, balance = Money.ofYuan(9_999), archived = true),
            Account(
                id = 5,
                name = "不计入净资产",
                type = AccountType.OTHER_ASSET,
                balance = Money.ofYuan(8_888),
                includeInNetWorth = false,
            ),
        )
        val loans = listOf(
            LoanRecord(
                id = 1,
                direction = LoanDirection.LEND,
                counterparty = "小明",
                principal = Money.ofYuan(800),
                repaidAmount = Money.ofYuan(300),
                occurredDateEpochDay = day,
            ),
            LoanRecord(
                id = 2,
                direction = LoanDirection.BORROW,
                counterparty = "小红",
                principal = Money.ofYuan(600),
                repaidAmount = Money.ofYuan(100),
                occurredDateEpochDay = day,
            ),
            LoanRecord(
                id = 3,
                direction = LoanDirection.LEND,
                counterparty = "已结清",
                principal = Money.ofYuan(1000),
                repaidAmount = Money.ofYuan(1000),
                occurredDateEpochDay = day,
                settled = true,
            ),
            LoanRecord(
                id = 4,
                direction = LoanDirection.BORROW,
                counterparty = "已删",
                principal = Money.ofYuan(500),
                occurredDateEpochDay = day,
                deletedAtEpochMillis = 99L,
            ),
        )

        val summary = LedgerCalculator.calculateNetWorth(accounts, loans)
        assertEquals(Money.ofYuan(11_000), summary.totalAssets) // 10000 + 500 + 500(lend)
        assertEquals(Money.ofYuan(1_700), summary.totalLiabilities) // 1200 + 500(borrow)
        assertEquals(Money.ofYuan(9_300), summary.netWorth)
    }

    @Test
    fun accountBalanceDeltaConservesNetWorthAndRevertsCleanly() {
        val day = LocalDate.of(2026, 5, 1).toEpochDay()
        val bank = Account(id = 1, name = "银行卡", type = AccountType.BANK_CARD, balance = Money.ofYuan(1000))
        val credit = Account(id = 2, name = "信用卡", type = AccountType.CREDIT_CARD, balance = Money.ofYuan(300))

        val ccExpense = tx(id = 1, type = TransactionType.EXPENSE, cents = 5_000L, day = day, accountId = credit.id)
        val creditAfterExpense = credit.copy(balance = LedgerCalculator.applyTransactionToAccount(credit, ccExpense))
        assertEquals(Money.ofYuan(350), creditAfterExpense.balance)

        val repay = tx(
            id = 2,
            type = TransactionType.DEBT_REPAYMENT,
            cents = 20_000L,
            day = day,
            accountId = bank.id,
            targetId = credit.id,
        )
        val bankAfterRepay = bank.copy(balance = LedgerCalculator.applyTransactionToAccount(bank, repay))
        val creditAfterRepay = creditAfterExpense.copy(
            balance = LedgerCalculator.applyTransactionToAccount(creditAfterExpense, repay),
        )
        assertEquals(Money.ofYuan(800), bankAfterRepay.balance)
        assertEquals(Money.ofYuan(150), creditAfterRepay.balance)
        assertEquals(
            LedgerCalculator.calculateNetWorth(listOf(bank, creditAfterExpense)).netWorth,
            LedgerCalculator.calculateNetWorth(listOf(bankAfterRepay, creditAfterRepay)).netWorth,
        )

        val deletedRepay = repay.copy(deletedAtEpochMillis = 100L)
        assertEquals(bank.balance, LedgerCalculator.revertTransactionFromAccount(bankAfterRepay, deletedRepay))
        assertEquals(
            creditAfterExpense.balance,
            LedgerCalculator.revertTransactionFromAccount(creditAfterRepay, deletedRepay),
        )

        val adjust = tx(
            id = 3,
            type = TransactionType.BALANCE_ADJUSTMENT,
            cents = -250L,
            day = day,
            accountId = bank.id,
        )
        assertEquals(Money(99_750L), LedgerCalculator.applyTransactionToAccount(bank, adjust))
    }

    @Test
    fun calculateSavingsProgressHandlesInProgressCompletedAndOverdue() {
        val today = LocalDate.of(2026, 5, 1).toEpochDay()
        val accounts = listOf(
            Account(id = 1, name = "储蓄卡A", type = AccountType.BANK_CARD, balance = Money.ofYuan(3000)),
            Account(id = 2, name = "储蓄卡B", type = AccountType.BANK_CARD, balance = Money.ofYuan(2000)),
            Account(id = 3, name = "归档卡", type = AccountType.BANK_CARD, balance = Money.ofYuan(5000), archived = true),
        )

        val inProgressPlan = SavingsPlan(
            id = 1,
            name = "应急金",
            targetAmount = Money.ofYuan(10_000),
            targetDateEpochDay = LocalDate.of(2026, 8, 1).toEpochDay(),
            linkedAccountIds = listOf(1L, 2L, 3L),
        )
        val progress = LedgerCalculator.calculateSavingsProgress(inProgressPlan, accounts, today)
        assertEquals(Money.ofYuan(5000), progress.currentSaved)
        assertEquals(Money.ofYuan(5000), progress.remainingAmount)
        assertEquals(5000, progress.progressBasisPoints)
        assertEquals(50, progress.progressPercent)
        assertFalse(progress.isCompleted)
        assertFalse(progress.isOverdue)
        assertEquals(3, progress.monthsRemaining)
        assertEquals(Money(166_667L), progress.requiredMonthlySavings)

        val completedPlan = inProgressPlan.copy(id = 2, targetAmount = Money.ofYuan(4000))
        val completed = LedgerCalculator.calculateSavingsProgress(completedPlan, accounts, today)
        assertTrue(completed.isCompleted)
        assertFalse(completed.isOverdue)
        assertEquals(Money.ZERO, completed.remainingAmount)
        assertEquals(10_000, completed.progressBasisPoints)
        assertNull(completed.requiredMonthlySavings)

        val overduePlan = inProgressPlan.copy(id = 3, targetDateEpochDay = LocalDate.of(2026, 4, 15).toEpochDay())
        val overdue = LedgerCalculator.calculateSavingsProgress(overduePlan, accounts, today)
        assertTrue(overdue.isOverdue)
        assertEquals(0, overdue.monthsRemaining)
        assertEquals(Money.ofYuan(5000), overdue.requiredMonthlySavings)
    }

    private fun tx(
        id: Long,
        type: TransactionType,
        cents: Long,
        day: Long,
        accountId: Long? = null,
        targetId: Long? = null,
        excludeFromStats: Boolean = false,
        refundOfId: Long? = null,
        deletedAt: Long? = null,
    ): Transaction = Transaction(
        id = id,
        type = type,
        amount = Money(cents),
        occurredAtEpochMillis = id,
        localDateEpochDay = day,
        accountId = accountId,
        targetAccountId = targetId,
        excludeFromStats = excludeFromStats,
        refundOfId = refundOfId,
        deletedAtEpochMillis = deletedAt,
    )
}
