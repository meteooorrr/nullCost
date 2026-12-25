package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.TransactionType
import java.util.Locale

internal data class ResolvedCustomDirection(
    val direction: CustomBillDirection,
    val transactionType: TransactionType,
    val isNeutral: Boolean,
    val isRefund: Boolean,
    val excludeFromStats: Boolean,
)

/**
 * Deterministic direction, account-type, tag, and decorative/summary-row classifier
 * for custom CSV/XLSX bill tables.
 */
internal object CustomBillDirectionClassifier {
    private val SEPARATOR_REGEX = Regex("""^[-=_*~—–\s]{3,}$""")
    private val TAG_SPLIT_REGEX = Regex("""[,，;；|/#\s]+""")

    private val SUMMARY_PREFIXES: List<String> = listOf(
        "合计",
        "总计",
        "小计",
        "汇总",
        "统计",
        "总金额",
        "共",
        "total",
        "subtotal",
        "summary",
        "grand total",
        "导出时间",
        "注：",
        "注:",
        "说明：",
        "说明:",
    )

    private val EXPENSE_KEYWORDS: Set<String> = setOf(
        "支出", "付款", "消费", "出账", "扣款", "付款支出", "支出金额", "借方", "流出",
        "expense", "expenses", "debit", "out", "outflow", "payment", "pay", "spend", "spent", "dr", "-",
    )

    private val INCOME_KEYWORDS: Set<String> = setOf(
        "收入", "收款", "入账", "进账", "收益", "收入金额", "贷方", "流入",
        "income", "credit", "in", "inflow", "deposit", "receive", "received", "earning", "cr", "+",
    )

    private val REFUND_KEYWORDS: Set<String> = setOf(
        "退款", "退货", "退回", "退还", "退款收入", "退款成功", "部分退款", "全额退款",
        "refund", "refunded", "chargeback", "return",
    )

    private val DEBT_REPAYMENT_KEYWORDS: Set<String> = setOf(
        "还款", "信用卡还款", "还信用卡", "花呗还款", "还花呗", "白条还款", "借呗还款", "分付还款",
        "repayment", "repay", "debt repayment", "card payment",
    )

    private val NEUTRAL_TRANSFER_KEYWORDS: Set<String> = setOf(
        "转账", "内部转账", "不计收支", "不计入收支", "中性交易", "互转", "转入", "转出", "提现", "充值",
        "零钱提现", "零钱充值", "余额宝转入", "余额宝转出", "其他", "/",
        "transfer", "internal transfer", "neutral", "ignore", "excluded", "self transfer",
    )

    fun parseDirectionKeyword(raw: String): ResolvedCustomDirection? {
        val normalized = CustomBillValueParsers.toHalfWidth(BillValueParsers.cleanCellText(raw))
            .lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return null
        return when {
            normalized in REFUND_KEYWORDS -> resolveFromDirection(CustomBillDirection.REFUND, normalized)
            normalized in DEBT_REPAYMENT_KEYWORDS -> debtRepaymentDirection()
            normalized in NEUTRAL_TRANSFER_KEYWORDS -> resolveFromDirection(CustomBillDirection.NEUTRAL, normalized)
            normalized in EXPENSE_KEYWORDS -> resolveFromDirection(CustomBillDirection.EXPENSE, normalized)
            normalized in INCOME_KEYWORDS -> resolveFromDirection(CustomBillDirection.INCOME, normalized)
            else -> matchSubstringDirection(normalized)
        }
    }

    fun resolveFromDirection(
        direction: CustomBillDirection,
        rawKeyword: String = "",
    ): ResolvedCustomDirection = when (direction) {
        CustomBillDirection.EXPENSE -> ResolvedCustomDirection(
            direction = CustomBillDirection.EXPENSE,
            transactionType = TransactionType.EXPENSE,
            isNeutral = false,
            isRefund = false,
            excludeFromStats = false,
        )
        CustomBillDirection.INCOME -> ResolvedCustomDirection(
            direction = CustomBillDirection.INCOME,
            transactionType = TransactionType.INCOME,
            isNeutral = false,
            isRefund = false,
            excludeFromStats = false,
        )
        CustomBillDirection.REFUND -> ResolvedCustomDirection(
            direction = CustomBillDirection.REFUND,
            transactionType = TransactionType.REFUND,
            isNeutral = false,
            isRefund = true,
            excludeFromStats = false,
        )
        CustomBillDirection.NEUTRAL -> {
            val lower = rawKeyword.lowercase(Locale.ROOT)
            val isRepayment = lower.contains("还款") || lower.contains("repay")
            ResolvedCustomDirection(
                direction = CustomBillDirection.NEUTRAL,
                transactionType = if (isRepayment) TransactionType.DEBT_REPAYMENT else TransactionType.TRANSFER,
                isNeutral = true,
                isRefund = false,
                excludeFromStats = true,
            )
        }
    }

    private val ACCOUNT_KEYWORD_RULES: List<Pair<List<String>, AccountType>> = listOf(
        listOf("支付宝", "余额宝", "alipay") to AccountType.ALIPAY,
        listOf("wechat", "wx") to AccountType.WECHAT,
        listOf("现金", "cash") to AccountType.CASH,
        listOf("credit", "visa", "mastercard") to AccountType.CREDIT_CARD,
        listOf("bank", "debit", "储蓄") to AccountType.BANK_CARD,
    )

    private val SUBSTRING_REFUND_KEYS: List<String> = listOf("退款", "退货", "refund")
    private val SUBSTRING_REPAY_KEYS: List<String> = listOf("还款", "repay")
    private val SUBSTRING_NEUTRAL_KEYS: List<String> = listOf("不计收支", "转账", "transfer", "neutral")
    private val SUBSTRING_EXPENSE_KEYS: List<String> = listOf("支出", "expense", "debit")
    private val SUBSTRING_INCOME_KEYS: List<String> = listOf("收入", "income", "credit")

    fun inferAccountType(accountName: String): AccountType? {
        val cleaned = BillValueParsers.cleanCellText(accountName)
        if (cleaned.isEmpty()) return null
        WeChatBillClassifier.inferAccountType(cleaned)?.let { return it }
        val lower = cleaned.lowercase(Locale.ROOT)
        return ACCOUNT_KEYWORD_RULES.firstOrNull { (keywords, _) ->
            keywords.any { lower.contains(it) }
        }?.second
    }

    fun parseTags(raw: String): List<String> {
        val cleaned = BillValueParsers.cleanCellText(raw)
        if (cleaned.isEmpty() || cleaned == "/") return emptyList()
        return cleaned.split(TAG_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun isBlankOrDecorativeRow(cells: List<String>): Boolean {
        val nonEmpty = cells.map(BillValueParsers::cleanCellText).filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return true
        return nonEmpty.all { SEPARATOR_REGEX.matches(it) }
    }

    fun isSummaryFooterRow(cells: List<String>): Boolean {
        val firstNonEmpty = cells.map(BillValueParsers::cleanCellText).firstOrNull { it.isNotEmpty() } ?: return false
        val lower = CustomBillValueParsers.toHalfWidth(firstNonEmpty).lowercase(Locale.ROOT)
        return SUMMARY_PREFIXES.any { prefix ->
            lower == prefix || lower.startsWith("$prefix ") || lower.startsWith("$prefix:") ||
                lower.startsWith("$prefix：") ||
                (prefix.length >= 2 && prefix.first().code > 127 && lower.startsWith(prefix))
        }
    }

    private fun debtRepaymentDirection(): ResolvedCustomDirection = ResolvedCustomDirection(
        direction = CustomBillDirection.NEUTRAL,
        transactionType = TransactionType.DEBT_REPAYMENT,
        isNeutral = true,
        isRefund = false,
        excludeFromStats = true,
    )

    private fun matchSubstringDirection(normalized: String): ResolvedCustomDirection? = when {
        SUBSTRING_REFUND_KEYS.any(normalized::contains) ->
            resolveFromDirection(CustomBillDirection.REFUND, normalized)
        SUBSTRING_REPAY_KEYS.any(normalized::contains) -> debtRepaymentDirection()
        SUBSTRING_NEUTRAL_KEYS.any(normalized::contains) ->
            resolveFromDirection(CustomBillDirection.NEUTRAL, normalized)
        SUBSTRING_EXPENSE_KEYS.any(normalized::contains) ->
            resolveFromDirection(CustomBillDirection.EXPENSE, normalized)
        SUBSTRING_INCOME_KEYS.any(normalized::contains) ->
            resolveFromDirection(CustomBillDirection.INCOME, normalized)
        else -> null
    }
}
