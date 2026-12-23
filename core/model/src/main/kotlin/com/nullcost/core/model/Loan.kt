package com.nullcost.core.model

import kotlinx.serialization.Serializable

/**
 * Direction of a personal loan record.
 */
@Serializable
enum class LoanDirection {
    /** Money lent to someone else (借出 / 别人欠我, counted in assets). */
    LEND,

    /** Money borrowed from someone else (借入 / 我欠别人, counted in liabilities). */
    BORROW,
}

/**
 * Personal lending/borrowing ledger record supporting incremental repayments.
 */
@Serializable
data class LoanRecord(
    val id: Long = 0L,
    val direction: LoanDirection,
    val counterparty: String,
    val principal: Money,
    val repaidAmount: Money = Money.ZERO,
    val occurredDateEpochDay: Long,
    val dueDateEpochDay: Long? = null,
    val accountId: Long? = null,
    val note: String = "",
    val settled: Boolean = repaidAmount >= principal,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val deletedAtEpochMillis: Long? = null,
) {
    init {
        require(counterparty.isNotBlank()) { "Loan counterparty must not be blank" }
        require(principal.cents > 0L) { "Loan principal must be positive" }
        require(repaidAmount.cents >= 0L) { "Loan repaid amount must not be negative" }
    }

    val remainingAmount: Money
        get() = if (settled || repaidAmount >= principal) Money.ZERO else principal - repaidAmount

    val isDeleted: Boolean
        get() = deletedAtEpochMillis != null
}

/**
 * Single partial or final repayment against a [LoanRecord].
 */
@Serializable
data class LoanRepayment(
    val id: Long = 0L,
    val loanId: Long,
    val amount: Money,
    val repaidDateEpochDay: Long,
    val accountId: Long? = null,
    val linkedTransactionId: Long? = null,
    val note: String = "",
    val createdAtEpochMillis: Long = 0L,
) {
    init {
        require(amount.cents > 0L) { "Repayment amount must be positive" }
    }
}
