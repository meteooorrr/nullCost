package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDateTime

/**
 * Raw 收/支 direction declared by an official Alipay bill row.
 */
enum class AlipayBillDirection {
    /** Declared as `支出`. */
    EXPENSE,

    /** Declared as `收入`. */
    INCOME,

    /** Declared as `不计收支`, `其他`, `/`, or blank (internal transfer, repayment, or modern Alipay refund). */
    NEUTRAL,
}

/**
 * Schema dialect detected from an Alipay official bill header row.
 */
enum class AlipayBillSchema {
    /** Modern Alipay mobile/app export (`交易时间`, `交易分类`, `交易对方`, `商品说明`, `收/支`, `金额`, ...). */
    MODERN,

    /** Classic/legacy Alipay web export (`交易号`, `交易创建时间`, `商品名称`, `金额（元）`, `成功退款（元）`, `资金状态`, ...). */
    LEGACY,
}

/**
 * Reason why a non-settled Alipay bill row was skipped instead of emitted as an active ledger entry.
 */
enum class AlipaySkipReason {
    /** Order closed without completing payment (e.g. `交易关闭`). */
    TRADE_CLOSED,

    /** Order awaiting payment or unpaid (e.g. `等待付款`, `等待买家付款`, `未支付`). */
    UNPAID,

    /** Payment, transfer, repayment, top-up, or withdrawal failed (e.g. `支付失败`, `还款失败`). */
    FAILED,

    /** Order cancelled or funds revoked (e.g. `已取消`, `资金撤回`). */
    CANCELLED,
}

/**
 * Summary metadata extracted from the preamble and/or trailing footer lines of an official Alipay bill.
 */
data class AlipayBillMetadata(
    val accountName: String? = null,
    val accountId: String? = null,
    val startTimeText: String? = null,
    val endTimeText: String? = null,
    val exportType: String? = null,
    val exportTimeText: String? = null,
    val declaredRecordCount: Int? = null,
    val declaredIncomeCount: Int? = null,
    val declaredIncomeAmount: Money? = null,
    val declaredExpenseCount: Int? = null,
    val declaredExpenseAmount: Money? = null,
    val declaredNeutralCount: Int? = null,
    val declaredNeutralAmount: Money? = null,
    val detectedCharset: String? = null,
    val rawHeaderLines: List<String> = emptyList(),
    val rawFooterLines: List<String> = emptyList(),
)

/**
 * Structured record for a closed, unpaid, failed, or cancelled Alipay row intentionally excluded
 * from active ledger [AlipayBillParseResult.entries].
 */
data class AlipaySkippedRow(
    val rowNumber: Int,
    val reason: AlipaySkipReason,
    val status: String,
    val occurredAt: LocalDateTime? = null,
    val amount: Money? = null,
    val counterparty: String = "",
    val product: String = "",
    val transactionNo: String = "",
    val rawDirection: String = "",
    val fundStatus: String = "",
) {
    init {
        require(rowNumber >= 1) { "Row number must be >= 1, got $rowNumber" }
    }
}

/**
 * Structured transaction entry parsed from a single active data row of an official Alipay CSV or XLSX bill.
 *
 * Accounting invariants:
 * - [amount] is always exact strictly-positive integer `Long` cents ([Money]).
 * - Neutral internal flows ([isNeutral] == true) such as Yu'e Bao transfers, withdrawals, top-ups,
 *   and Huabei/credit-card repayments always set [excludeFromStats] = true.
 * - Explicit refund rows (both `收入` refunds and modern Alipay `不计收支` + `退款成功` rows) map to
 *   [TransactionType.REFUND] with [isRefund] = true and [excludeFromStats] = false so net expense
 *   accurately offsets the original [TransactionType.EXPENSE] row.
 * - Legacy partial-refund original expense rows retain their original [amount] and expose the exact
 *   partial refund value in [refundAmount] without mutating [amount].
 */
data class AlipayBillEntry(
    val rowNumber: Int,
    val occurredAt: LocalDateTime,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val transactionType: TransactionType,
    val direction: AlipayBillDirection,
    val rawDirection: String,
    val amount: Money,
    val categoryName: String = "",
    val counterparty: String = "",
    val counterpartyAccount: String = "",
    val product: String = "",
    val paymentMethod: String = "",
    val accountTypeHint: AccountType? = null,
    val status: String = "",
    val transactionNo: String = "",
    val merchantOrderNo: String = "",
    val remark: String = "",
    val fundStatus: String = "",
    val serviceFee: Money? = null,
    val refundAmount: Money? = null,
    val isNeutral: Boolean = false,
    val isRefund: Boolean = false,
    val excludeFromStats: Boolean = false,
) {
    init {
        require(rowNumber >= 1) { "Row number must be >= 1, got $rowNumber" }
        require(amount.cents > 0L) { "Parsed Alipay bill amount must be strictly positive, got ${amount.cents}" }
        serviceFee?.let {
            require(it.cents > 0L) { "Parsed Alipay serviceFee must be positive when present, got ${it.cents}" }
        }
        refundAmount?.let {
            require(it.cents > 0L) { "Parsed Alipay refundAmount must be positive when present, got ${it.cents}" }
        }
    }
}

/**
 * Complete result of parsing an official Alipay CSV or XLSX bill.
 *
 * Container/header errors populate [failureReason] and [failureMessage] with [isSuccess] == false.
 * Closed/unpaid/failed rows are collected in [skippedRows]; malformed individual data rows are
 * collected in [errors] while all valid active rows remain in [entries].
 */
data class AlipayBillParseResult(
    val format: BillImportFormat,
    val entries: List<AlipayBillEntry>,
    val skippedRows: List<AlipaySkippedRow> = emptyList(),
    val errors: List<BillRowError> = emptyList(),
    val metadata: AlipayBillMetadata = AlipayBillMetadata(),
    val schema: AlipayBillSchema? = null,
    val headerRowNumber: Int? = null,
    val failureReason: BillFailureReason? = null,
    val failureMessage: String? = null,
) {
    val isSuccess: Boolean
        get() = failureReason == null

    val hasEntries: Boolean
        get() = entries.isNotEmpty()
}
