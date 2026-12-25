package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDateTime

/**
 * Raw收/支 direction declared by an official WeChat Pay bill row.
 */
enum class WeChatBillDirection {
    /** Declared as `支出`. */
    EXPENSE,

    /** Declared as `收入`. */
    INCOME,

    /** Declared as `/`, `不计收支`, `中性交易`, `其他`, or blank (internal transfer, withdrawal, repayment, etc.). */
    NEUTRAL,
}

/**
 * Summary header metadata extracted from the preamble lines of an official WeChat Pay bill.
 */
data class WeChatBillMetadata(
    val nickname: String? = null,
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
    val rawHeaderLines: List<String> = emptyList(),
)

/**
 * Structured transaction entry parsed from a single data row of an official WeChat Pay CSV or XLSX bill.
 *
 * Accounting invariants:
 * - [amount] is always exact non-negative integer `Long` cents ([Money]).
 * - Neutral transactions ([isNeutral] == true) such as `零钱提现`, `零钱充值`, `转入零钱通`, and `信用卡还款`
 *   always set [excludeFromStats] = true so importing never inflates personal expense/income.
 * - Refund rows (`收入` with refund trade type/status) map to [TransactionType.REFUND] with [isRefund] = true
 *   so net expense offsets the original [TransactionType.EXPENSE] row without double subtraction.
 */
data class WeChatBillEntry(
    val rowNumber: Int,
    val occurredAt: LocalDateTime,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val transactionType: TransactionType,
    val direction: WeChatBillDirection,
    val rawDirection: String,
    val amount: Money,
    val tradeType: String = "",
    val counterparty: String = "",
    val product: String = "",
    val paymentMethod: String = "",
    val accountTypeHint: AccountType? = null,
    val status: String = "",
    val transactionNo: String = "",
    val merchantOrderNo: String = "",
    val remark: String = "",
    val isNeutral: Boolean = false,
    val isRefund: Boolean = false,
    val excludeFromStats: Boolean = false,
) {
    init {
        require(rowNumber >= 1) { "Row number must be >= 1, got $rowNumber" }
        require(amount.cents > 0L) { "Parsed WeChat bill amount must be strictly positive, got ${amount.cents}" }
    }
}

/**
 * Complete result of parsing a WeChat Pay official CSV or XLSX bill.
 *
 * Container/header errors populate [failureReason] and [failureMessage] with [isSuccess] == false.
 * Malformed individual data rows are collected in [errors] while all valid rows remain in [entries].
 */
data class WeChatBillParseResult(
    val format: BillImportFormat,
    val entries: List<WeChatBillEntry>,
    val errors: List<BillRowError> = emptyList(),
    val metadata: WeChatBillMetadata = WeChatBillMetadata(),
    val headerRowNumber: Int? = null,
    val failureReason: BillFailureReason? = null,
    val failureMessage: String? = null,
) {
    val isSuccess: Boolean
        get() = failureReason == null

    val hasEntries: Boolean
        get() = entries.isNotEmpty()
}
