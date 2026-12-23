package com.nullcost.core.model

import kotlinx.serialization.Serializable

/**
 * Classification of a ledger transaction.
 * Internal flows ([TRANSFER], [DEBT_REPAYMENT], [BALANCE_ADJUSTMENT]) are excluded from
 * daily income/expense statistics by default.
 */
@Serializable
enum class TransactionType {
    /** Daily expense (支出). */
    EXPENSE,

    /** Daily income (收入). */
    INCOME,

    /** Refund offsetting an expense (退款冲抵). */
    REFUND,

    /** Transfer between two accounts (转账). */
    TRANSFER,

    /** Repayment toward a credit card or Huabei liability account (还款). */
    DEBT_REPAYMENT,

    /** Manual balance reconciliation delta (余额校准). */
    BALANCE_ADJUSTMENT,
    ;

    val isInternalTransfer: Boolean
        get() = this == TRANSFER || this == DEBT_REPAYMENT || this == BALANCE_ADJUSTMENT

    val affectsDailyStatsByDefault: Boolean
        get() = this == EXPENSE || this == INCOME || this == REFUND

    val requiresTargetAccount: Boolean
        get() = this == TRANSFER || this == DEBT_REPAYMENT
}

/**
 * Core immutable ledger transaction model.
 *
 * - Monetary [amount] is stored in exact integer cents via [Money].
 * - For all types except [TransactionType.BALANCE_ADJUSTMENT], [amount] is non-negative.
 * - For [TransactionType.BALANCE_ADJUSTMENT], [amount] is a signed delta applied directly to the account balance.
 * - [deletedAtEpochMillis] implements recycle-bin soft deletion (never auto-purged).
 */
@Serializable
data class Transaction(
    val id: Long = 0L,
    val type: TransactionType,
    val amount: Money,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val targetAccountId: Long? = null,
    val note: String = "",
    val merchant: String = "",
    val tagIds: List<Long> = emptyList(),
    val excludeFromStats: Boolean = false,
    val refundOfId: Long? = null,
    val importBatchId: Long? = null,
    val receiptRelativePath: String? = null,
    val createdAtEpochMillis: Long = occurredAtEpochMillis,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val deletedAtEpochMillis: Long? = null,
) {
    init {
        if (type != TransactionType.BALANCE_ADJUSTMENT) {
            require(amount.cents >= 0L) {
                "Transaction amount must be non-negative for $type, got ${amount.cents}"
            }
        }
        if (refundOfId != null && id != 0L) {
            require(refundOfId != id) { "Transaction cannot reference itself as refundOfId" }
        }
        if (accountId != null && targetAccountId != null && type.requiresTargetAccount) {
            require(accountId != targetAccountId) { "Source and target accounts must differ for $type" }
        }
    }

    val isDeleted: Boolean
        get() = deletedAtEpochMillis != null

    val isRefund: Boolean
        get() = type == TransactionType.REFUND || refundOfId != null

    val countsInDailyStats: Boolean
        get() = !isDeleted && !excludeFromStats && type.affectsDailyStatsByDefault
}
