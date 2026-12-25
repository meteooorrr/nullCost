package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.TransactionType

internal data class AlipayRowClassification(
    val direction: AlipayBillDirection,
    val transactionType: TransactionType,
    val isNeutral: Boolean,
    val isRefund: Boolean,
    val excludeFromStats: Boolean,
)

/**
 * Deterministic classifier for official Alipay bill rows (`收/支`, `交易分类`/`类型`, `商品说明`/`商品名称`,
 * `交易状态`, `资金状态`, and `收/付款方式`).
 */
internal object AlipayBillClassifier {
    private val TRADE_CLOSED_KEYWORDS = listOf(
        "交易关闭",
    )

    private val UNPAID_KEYWORDS = listOf(
        "等待付款",
        "等待买家付款",
        "未支付",
        "未付款",
        "超时未支付",
    )

    private val FAILED_KEYWORDS = listOf(
        "支付失败",
        "付款失败",
        "扣款失败",
        "还款失败",
        "充值失败",
        "转账失败",
        "提现失败",
        "退款失败",
        "交易失败",
    )

    private val CANCELLED_KEYWORDS = listOf(
        "已取消",
        "订单取消",
        "已撤销",
        "退款关闭",
        "已关闭",
    )

    private val SETTLED_STATUS_KEYWORDS = listOf(
        "交易成功",
        "退款成功",
        "支付成功",
        "已收款",
        "已到账",
    )

    private val REFUND_STATUS_KEYWORDS = listOf(
        "退款成功",
        "已退款",
        "已全额退款",
        "已部分退款",
        "全额退款",
        "部分退款",
    )

    private val REFUND_TEXT_KEYWORDS = listOf(
        "退款",
        "退货退款",
        "售后退款",
    )

    private val DEBT_REPAYMENT_KEYWORDS = listOf(
        "信用卡还款",
        "还信用卡",
        "花呗还款",
        "花呗主动还款",
        "花呗自动还款",
        "还花呗",
        "借呗还款",
        "还借呗",
        "网商贷还款",
        "信用购还款",
        "备用金归还",
        "归还备用金",
    )

    private val DEBT_REPAYMENT_CONTEXT_KEYWORDS = listOf(
        "花呗",
        "信用卡",
        "借呗",
        "网商贷",
        "信用购",
        "备用金",
    )

    private val INTERNAL_TRANSFER_KEYWORDS = listOf(
        "余额宝",
        "提现",
        "充值",
        "转账到银行卡",
        "账户互转",
        "小荷包",
    )

    private val PAYMENT_METHOD_SPLIT_REGEX = Regex("""[&+、/]""")

    private val ACCOUNT_TYPE_RULES: List<Pair<List<String>, AccountType>> = listOf(
        listOf("花呗") to AccountType.HUABEI,
        listOf("信用卡", "贷记卡") to AccountType.CREDIT_CARD,
        listOf("借呗", "备用金", "信用购", "先享后付") to AccountType.OTHER_LIABILITY,
        listOf("储蓄卡", "借记卡", "银行") to AccountType.BANK_CARD,
        listOf("余额宝", "账户余额", "支付宝", "亲情卡", "小荷包", "余额") to AccountType.ALIPAY,
        listOf("微信", "零钱") to AccountType.WECHAT,
        listOf("现金") to AccountType.CASH,
    )

    fun detectSkipReason(status: String, fundStatus: String): AlipaySkipReason? = when {
        TRADE_CLOSED_KEYWORDS.any { status.contains(it) } -> AlipaySkipReason.TRADE_CLOSED
        UNPAID_KEYWORDS.any { status.contains(it) } -> AlipaySkipReason.UNPAID
        FAILED_KEYWORDS.any { status.contains(it) } -> AlipaySkipReason.FAILED
        CANCELLED_KEYWORDS.any { status.contains(it) } -> AlipaySkipReason.CANCELLED
        fundStatus.contains("资金撤回") && !isSettledStatus(status) -> AlipaySkipReason.CANCELLED
        else -> null
    }

    fun parseDirection(rawDirection: String): AlipayBillDirection? = when (rawDirection) {
        "支出" -> AlipayBillDirection.EXPENSE
        "收入" -> AlipayBillDirection.INCOME
        "不计收支", "其他", "中性交易", "/", "--", "" -> AlipayBillDirection.NEUTRAL
        else -> null
    }

    fun classify(
        direction: AlipayBillDirection,
        categoryName: String,
        counterparty: String,
        product: String,
        status: String,
    ): AlipayRowClassification = when (direction) {
        AlipayBillDirection.EXPENSE -> AlipayRowClassification(
            direction = AlipayBillDirection.EXPENSE,
            transactionType = TransactionType.EXPENSE,
            isNeutral = false,
            isRefund = false,
            excludeFromStats = false,
        )
        AlipayBillDirection.INCOME -> classifyIncome(categoryName, product, status)
        AlipayBillDirection.NEUTRAL -> classifyNeutral(categoryName, counterparty, product, status)
    }

    fun inferAccountType(paymentMethod: String): AccountType? {
        val cleaned = BillValueParsers.cleanCellText(paymentMethod)
        if (cleaned.isEmpty() || cleaned == "/" || cleaned == "--") return null
        val primary = cleaned.split(PAYMENT_METHOD_SPLIT_REGEX, limit = 2).first().trim()
        return matchAccountType(primary) ?: matchAccountType(cleaned)
    }

    private fun classifyIncome(
        categoryName: String,
        product: String,
        status: String,
    ): AlipayRowClassification {
        val isRefund = isRefundStatus(status) || hasRefundText(categoryName, product)
        return if (isRefund) {
            AlipayRowClassification(
                direction = AlipayBillDirection.INCOME,
                transactionType = TransactionType.REFUND,
                isNeutral = false,
                isRefund = true,
                excludeFromStats = false,
            )
        } else {
            AlipayRowClassification(
                direction = AlipayBillDirection.INCOME,
                transactionType = TransactionType.INCOME,
                isNeutral = false,
                isRefund = false,
                excludeFromStats = false,
            )
        }
    }

    /**
     * Classifies `不计收支` / `其他` / `/` / blank rows:
     * - Modern Alipay exports merchant purchase refunds as `收/支 = 不计收支` + `交易状态 = 退款成功`.
     *   These map to [TransactionType.REFUND] (`isRefund = true`, `excludeFromStats = false`) so
     *   net expense accurately offsets the original expense.
     * - Other neutral internal fund flows map to [TransactionType.DEBT_REPAYMENT] (credit card /
     *   Huabei / Jiebei repayments) or [TransactionType.TRANSFER] (Yu'e Bao, withdrawal, top-up,
     *   internal transfers) with `isNeutral = true` and `excludeFromStats = true`.
     */
    private fun classifyNeutral(
        categoryName: String,
        counterparty: String,
        product: String,
        status: String,
    ): AlipayRowClassification {
        val explicitTextRefund = hasExplicitRefundText(categoryName, product) &&
            !isInternalFlow(categoryName, counterparty, product)
        if (isRefundStatus(status) || explicitTextRefund) {
            return AlipayRowClassification(
                direction = AlipayBillDirection.NEUTRAL,
                transactionType = TransactionType.REFUND,
                isNeutral = false,
                isRefund = true,
                excludeFromStats = false,
            )
        }
        val type = if (isDebtRepayment(categoryName, counterparty, product)) {
            TransactionType.DEBT_REPAYMENT
        } else {
            TransactionType.TRANSFER
        }
        return AlipayRowClassification(
            direction = AlipayBillDirection.NEUTRAL,
            transactionType = type,
            isNeutral = true,
            isRefund = false,
            excludeFromStats = true,
        )
    }

    private fun isSettledStatus(status: String): Boolean =
        SETTLED_STATUS_KEYWORDS.any { status.contains(it) }

    private fun isRefundStatus(status: String): Boolean =
        REFUND_STATUS_KEYWORDS.any { status.contains(it) }

    private fun hasRefundText(categoryName: String, product: String): Boolean =
        REFUND_TEXT_KEYWORDS.any { categoryName.contains(it) || product.contains(it) }

    private fun hasExplicitRefundText(categoryName: String, product: String): Boolean =
        categoryName == "退款" ||
            product.startsWith("退款-") ||
            product.startsWith("退款－") ||
            product.startsWith("退款:") ||
            product.startsWith("退款：")

    private fun isDebtRepayment(
        categoryName: String,
        counterparty: String,
        product: String,
    ): Boolean {
        val combined = "$categoryName $counterparty $product"
        if (DEBT_REPAYMENT_KEYWORDS.any { combined.contains(it) }) return true
        val mentionsRepayment = combined.contains("还款") || combined.contains("归还")
        return mentionsRepayment && DEBT_REPAYMENT_CONTEXT_KEYWORDS.any { combined.contains(it) }
    }

    private fun isInternalFlow(
        categoryName: String,
        counterparty: String,
        product: String,
    ): Boolean {
        val combined = "$categoryName $counterparty $product"
        return isDebtRepayment(categoryName, counterparty, product) ||
            INTERNAL_TRANSFER_KEYWORDS.any { combined.contains(it) }
    }

    private fun matchAccountType(segment: String): AccountType? =
        ACCOUNT_TYPE_RULES.firstOrNull { (keywords, _) ->
            keywords.any { segment.contains(it) }
        }?.second
}
