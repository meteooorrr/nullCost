package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.TransactionType

internal data class WeChatRowClassification(
    val direction: WeChatBillDirection,
    val transactionType: TransactionType,
    val isNeutral: Boolean,
    val isRefund: Boolean,
    val excludeFromStats: Boolean,
)

/**
 * Deterministic classifier for official WeChat Pay bill rows (`收/支`, `交易类型`, `当前状态`, `支付方式`).
 */
internal object WeChatBillClassifier {
    private val DEBT_REPAYMENT_KEYWORDS = listOf(
        "信用卡还款",
        "还信用卡",
        "分付还款",
    )

    private val REFUND_TRADE_TYPE_KEYWORDS = listOf(
        "退款",
        "退还",
        "退回",
    )

    private val REFUND_STATUS_KEYWORDS = listOf(
        "已全额退款",
        "已部分退款",
        "已退款",
        "退款成功",
        "已退回",
        "已退还",
        "朋友已退还",
    )

    private val FAILED_OR_UNSETTLED_STATUS_KEYWORDS = listOf(
        "交易关闭",
        "未支付",
        "支付失败",
        "付款失败",
        "扣款失败",
        "超时未支付",
        "已取消",
        "已撤回",
        "未收款",
        "已过期",
        "已退回未收",
        "交易失败",
        "转账失败",
    )

    fun parseDirection(rawDirection: String): WeChatBillDirection? = when (rawDirection) {
        "支出" -> WeChatBillDirection.EXPENSE
        "收入" -> WeChatBillDirection.INCOME
        "/", "不计收支", "中性交易", "其他", "" -> WeChatBillDirection.NEUTRAL
        else -> null
    }

    fun classify(
        direction: WeChatBillDirection,
        tradeType: String,
        counterparty: String,
        product: String,
        status: String,
    ): WeChatRowClassification = when (direction) {
        WeChatBillDirection.NEUTRAL -> classifyNeutral(tradeType, counterparty, product, status)
        WeChatBillDirection.INCOME -> classifyIncome(tradeType, status)
        WeChatBillDirection.EXPENSE -> classifyExpense(status)
    }

    fun inferAccountType(paymentMethod: String): AccountType? {
        if (paymentMethod.isBlank()) return null
        return when {
            paymentMethod.contains("信用卡") || paymentMethod.contains("贷记卡") -> AccountType.CREDIT_CARD
            paymentMethod.contains("分付") -> AccountType.OTHER_LIABILITY
            paymentMethod.contains("花呗") -> AccountType.HUABEI
            paymentMethod.contains("零钱通") ||
                paymentMethod.contains("零钱") ||
                paymentMethod.contains("亲属卡") ||
                paymentMethod.contains("微信") -> AccountType.WECHAT
            paymentMethod.contains("储蓄卡") ||
                paymentMethod.contains("借记卡") ||
                paymentMethod.contains("银行") -> AccountType.BANK_CARD
            else -> null
        }
    }

    /**
     * Classifies neutral-direction rows (`/`, `不计收支`, `中性交易`, `其他`, or blank).
     * Neutral rows always keep `isNeutral = true` and `excludeFromStats = true` so they never distort
     * daily expense/income totals. If a neutral row's `交易类型` or `当前状态` explicitly contains `"退款"`,
     * `isRefund` is also set to `true` so downstream importers can distinguish neutral/non-counted refunds.
     */
    private fun classifyNeutral(
        tradeType: String,
        counterparty: String,
        product: String,
        status: String,
    ): WeChatRowClassification {
        val isDebtRepayment = DEBT_REPAYMENT_KEYWORDS.any { keyword ->
            tradeType.contains(keyword) || counterparty.contains(keyword) || product.contains(keyword)
        }
        val isNeutralRefund = tradeType.contains("退款") || status.contains("退款")
        val type = if (isDebtRepayment) TransactionType.DEBT_REPAYMENT else TransactionType.TRANSFER
        return WeChatRowClassification(
            direction = WeChatBillDirection.NEUTRAL,
            transactionType = type,
            isNeutral = true,
            isRefund = isNeutralRefund,
            excludeFromStats = true,
        )
    }

    private fun classifyIncome(tradeType: String, status: String): WeChatRowClassification {
        val failedOrUnsettled = isFailedOrUnsettledStatus(status)
        val isRefund = REFUND_TRADE_TYPE_KEYWORDS.any { tradeType.contains(it) } ||
            REFUND_STATUS_KEYWORDS.any { status.contains(it) }
        return if (isRefund) {
            WeChatRowClassification(
                direction = WeChatBillDirection.INCOME,
                transactionType = TransactionType.REFUND,
                isNeutral = false,
                isRefund = true,
                excludeFromStats = failedOrUnsettled,
            )
        } else {
            WeChatRowClassification(
                direction = WeChatBillDirection.INCOME,
                transactionType = TransactionType.INCOME,
                isNeutral = false,
                isRefund = false,
                excludeFromStats = failedOrUnsettled,
            )
        }
    }

    /**
     * Note on refunded expenses:
     * On an original `支出` row whose status is `"已全额退款"` or `"已退款(￥xx)"`, WeChat Pay exports a
     * separate `收入` refund row. Keeping the original `支出` row as [TransactionType.EXPENSE] with
     * `excludeFromStats = false` lets `netExpense = EXPENSE - REFUND` cancel accurately without double-offsetting.
     * Only failed/unpaid/closed-without-debit statuses are excluded from daily stats.
     */
    private fun classifyExpense(status: String): WeChatRowClassification =
        WeChatRowClassification(
            direction = WeChatBillDirection.EXPENSE,
            transactionType = TransactionType.EXPENSE,
            isNeutral = false,
            isRefund = false,
            excludeFromStats = isFailedOrUnsettledStatus(status),
        )

    private fun isFailedOrUnsettledStatus(status: String): Boolean {
        if (status.isBlank()) return false
        return FAILED_OR_UNSETTLED_STATUS_KEYWORDS.any { status.contains(it) }
    }
}
