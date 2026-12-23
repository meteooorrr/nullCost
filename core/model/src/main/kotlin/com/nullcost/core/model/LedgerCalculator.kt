package com.nullcost.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

/**
 * Aggregated income, net expense, and balance over a time period.
 */
@Serializable
data class PeriodSummary(
    val totalIncome: Money,
    val totalExpense: Money,
    val netBalance: Money,
    val transactionCount: Int,
)

/**
 * Aggregated income, net expense, and balance for a single calendar day.
 */
@Serializable
data class DailySummary(
    val localDateEpochDay: Long,
    val totalIncome: Money,
    val totalExpense: Money,
    val netBalance: Money,
    val transactionCount: Int,
)

/**
 * Aggregated asset, liability, and net worth snapshot.
 */
@Serializable
data class NetWorthSummary(
    val totalAssets: Money,
    val totalLiabilities: Money,
    val netWorth: Money,
)

/**
 * Pure-JVM financial calculation primitives shared across ledger, assets, and stats features.
 */
object LedgerCalculator {
    /**
     * Computes net period summary following nullCost accounting rules:
     * - Excludes soft-deleted records, `excludeFromStats` records, and internal transfers.
     * - Offsets [TransactionType.REFUND] against [TransactionType.EXPENSE] to compute net expense.
     */
    fun summarizePeriod(transactions: Iterable<Transaction>): PeriodSummary {
        var income = Money.ZERO
        var expense = Money.ZERO
        var count = 0
        for (tx in transactions) {
            if (!tx.countsInDailyStats) continue
            when (tx.type) {
                TransactionType.INCOME -> {
                    income += tx.amount
                    count++
                }
                TransactionType.EXPENSE -> {
                    expense += tx.amount
                    count++
                }
                TransactionType.REFUND -> {
                    expense -= tx.amount
                    count++
                }
                TransactionType.TRANSFER,
                TransactionType.DEBT_REPAYMENT,
                TransactionType.BALANCE_ADJUSTMENT,
                -> Unit
            }
        }
        return PeriodSummary(
            totalIncome = income,
            totalExpense = expense,
            netBalance = income - expense,
            transactionCount = count,
        )
    }

    /**
     * Groups transactions by [Transaction.localDateEpochDay] descending and computes per-day summaries.
     * Days containing only deleted transactions are omitted; days with only excluded/internal records
     * still report zero income/expense if active records exist on that day.
     */
    fun summarizeByDay(transactions: Iterable<Transaction>): List<DailySummary> =
        transactions
            .asSequence()
            .filter { !it.isDeleted }
            .groupBy { it.localDateEpochDay }
            .entries
            .sortedByDescending { it.key }
            .map { (epochDay, dayItems) ->
                val period = summarizePeriod(dayItems)
                DailySummary(
                    localDateEpochDay = epochDay,
                    totalIncome = period.totalIncome,
                    totalExpense = period.totalExpense,
                    netBalance = period.netBalance,
                    transactionCount = period.transactionCount,
                )
            }

    /**
     * Computes net worth across active included accounts and unsettled personal loans.
     */
    fun calculateNetWorth(
        accounts: Iterable<Account>,
        loans: Iterable<LoanRecord> = emptyList(),
    ): NetWorthSummary {
        var assets = Money.ZERO
        var liabilities = Money.ZERO

        for (account in accounts) {
            if (account.archived || !account.includeInNetWorth) continue
            if (account.isLiability) {
                liabilities += account.balance
            } else {
                assets += account.balance
            }
        }

        for (loan in loans) {
            if (loan.isDeleted || loan.settled) continue
            when (loan.direction) {
                LoanDirection.LEND -> assets += loan.remainingAmount
                LoanDirection.BORROW -> liabilities += loan.remainingAmount
            }
        }

        return NetWorthSummary(
            totalAssets = assets,
            totalLiabilities = liabilities,
            netWorth = assets - liabilities,
        )
    }

    /**
     * Computes the intrinsic signed balance delta that [transaction] produces on [account].
     * Returns [Money.ZERO] if [transaction] does not reference [account].
     */
    fun balanceDeltaForAccount(account: Account, transaction: Transaction): Money {
        val isSource = transaction.accountId == account.id
        val isTarget = transaction.targetAccountId == account.id
        if (!isSource && !isTarget) return Money.ZERO

        return when (transaction.type) {
            TransactionType.EXPENSE -> if (isSource) outflowDelta(account, transaction.amount) else Money.ZERO
            TransactionType.INCOME,
            TransactionType.REFUND,
            -> if (isSource) inflowDelta(account, transaction.amount) else Money.ZERO
            TransactionType.TRANSFER,
            TransactionType.DEBT_REPAYMENT,
            -> when {
                isSource -> outflowDelta(account, transaction.amount)
                isTarget -> inflowDelta(account, transaction.amount)
                else -> Money.ZERO
            }
            TransactionType.BALANCE_ADJUSTMENT -> if (isSource) transaction.amount else Money.ZERO
        }
    }

    /** Returns the updated balance of [account] after applying an active [transaction]. */
    fun applyTransactionToAccount(account: Account, transaction: Transaction): Money =
        if (transaction.isDeleted) account.balance else account.balance + balanceDeltaForAccount(account, transaction)

    /**
     * Returns the restored balance of [account] after reverting [transaction] (e.g., on soft delete).
     * Works identically whether [transaction] already carries [Transaction.deletedAtEpochMillis] or not.
     */
    fun revertTransactionFromAccount(account: Account, transaction: Transaction): Money =
        account.balance - balanceDeltaForAccount(account, transaction)

    /**
     * Calculates exact integer-math progress for a [SavingsPlan] on [todayEpochDay].
     */
    fun calculateSavingsProgress(
        plan: SavingsPlan,
        accounts: Iterable<Account>,
        todayEpochDay: Long,
    ): SavingsPlanProgress {
        val linkedIds = plan.linkedAccountIds.toSet()
        val currentSaved = accounts
            .asSequence()
            .filter { !it.archived && it.id in linkedIds }
            .fold(Money.ZERO) { acc, account -> acc + account.netWorthContribution }

        val remaining = if (currentSaved >= plan.targetAmount) Money.ZERO else plan.targetAmount - currentSaved
        val isCompleted = remaining.isZero
        val progressBps = computeProgressBasisPoints(currentSaved.cents, plan.targetAmount.cents)

        val targetDay = plan.targetDateEpochDay
        val isOverdue = targetDay != null && !isCompleted && todayEpochDay > targetDay
        val monthsRemaining = targetDay?.let { computeMonthsRemaining(todayEpochDay, it) }
        val requiredMonthly = if (isCompleted || monthsRemaining == null) {
            null
        } else if (monthsRemaining <= 0) {
            remaining
        } else {
            Money(ceilDiv(remaining.cents, monthsRemaining.toLong()))
        }

        return SavingsPlanProgress(
            planId = plan.id,
            currentSaved = currentSaved,
            targetAmount = plan.targetAmount,
            remainingAmount = remaining,
            progressBasisPoints = progressBps,
            isCompleted = isCompleted,
            isOverdue = isOverdue,
            monthsRemaining = monthsRemaining,
            requiredMonthlySavings = requiredMonthly,
        )
    }

    private fun outflowDelta(account: Account, amount: Money): Money =
        if (account.isLiability) amount else -amount

    private fun inflowDelta(account: Account, amount: Money): Money =
        if (account.isLiability) -amount else amount

    private fun computeProgressBasisPoints(savedCents: Long, targetCents: Long): Int {
        if (savedCents <= 0L) return 0
        if (savedCents >= targetCents) return SavingsPlanProgress.MAX_BASIS_POINTS
        val maxBps = SavingsPlanProgress.MAX_BASIS_POINTS.toLong()
        val scaled = if (savedCents <= Long.MAX_VALUE / maxBps) {
            (savedCents * maxBps) / targetCents
        } else {
            ((savedCents / targetCents) * maxBps) +
                (((savedCents % targetCents) * maxBps) / targetCents)
        }
        return scaled.coerceIn(0L, maxBps).toInt()
    }

    private fun computeMonthsRemaining(todayEpochDay: Long, targetEpochDay: Long): Int {
        if (todayEpochDay >= targetEpochDay) return 0
        val start = LocalDate.ofEpochDay(todayEpochDay)
        val end = LocalDate.ofEpochDay(targetEpochDay)
        val wholeMonths = ChronoUnit.MONTHS.between(start, end)
        val remainderDays = ChronoUnit.DAYS.between(start.plusMonths(wholeMonths), end)
        val ceilingMonths = if (remainderDays > 0L) wholeMonths + 1L else wholeMonths
        return ceilingMonths.coerceAtLeast(1L).toInt()
    }

    private fun ceilDiv(numerator: Long, denominator: Long): Long {
        val quotient = numerator / denominator
        val remainder = numerator % denominator
        return if (remainder == 0L) quotient else quotient + 1L
    }
}
