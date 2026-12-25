package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.TransactionType
import java.time.LocalDateTime

internal data class OcrDirectionClassification(
    val transactionType: TransactionType,
    val excludeFromStats: Boolean,
    val excludeFromStatsReason: String?,
)

/**
 * Pure-JVM deterministic classifier for WeChat Pay / Alipay OCR receipts:
 * platform detection, page-type detection, status extraction, payment-method account hints,
 * direction classification, and internal-transfer flagging.
 */
internal object OcrReceiptClassifier {
    private val STRONG_WECHAT_MARKERS: Set<String> = setOf("微信支付", "财付通", "零钱通", "微信零钱")
    private val WECHAT_MARKERS = listOf(
        "微信支付",
        "财付通",
        "零钱通",
        "微信零钱",
        "当前状态",
        "商户全称",
        "收单机构",
        "交易单号",
        "商户单号",
        "分付",
        "对订单有疑惑",
        "定位到聊天位置",
        "查看往来记录",
        "已存入零钱",
    )
    private val WECHAT_FIELD_KEYS: Set<String> = setOf("当前状态", "支付方式", "商户全称")

    private val STRONG_ALIPAY_MARKERS: Set<String> = setOf("支付宝", "花呗", "余额宝", "蚂蚁")
    private val ALIPAY_MARKERS = listOf(
        "支付宝",
        "花呗",
        "余额宝",
        "蚂蚁",
        "借呗",
        "网商",
        "付款方式",
        "商品说明",
        "账单分类",
        "交易对象",
        "交易对方",
        "商家订单号",
        "对方账户",
        "对此订单有疑问",
        "标签和备注",
        "小荷包",
    )
    private val ALIPAY_FIELD_KEYS: Set<String> = setOf("付款方式", "商品说明", "账单分类")

    private val BILL_DETAIL_MARKERS = listOf(
        "账单详情",
        "交易详情",
        "当前状态",
        "交易单号",
        "商户单号",
        "商家订单号",
        "订单号",
        "创建时间",
        "支付时间",
        "付款时间",
        "商户全称",
        "收单机构",
        "商品说明",
    )
    private val BILL_DETAIL_FIELD_KEYS: Set<String> = setOf(
        "当前状态",
        "支付时间",
        "付款时间",
        "创建时间",
        "交易单号",
        "订单号",
        "商户全称",
        "商品说明",
    )

    private val PAYMENT_SUCCESS_MARKERS = listOf(
        "支付成功",
        "付款成功",
        "收款成功",
        "转账成功",
        "支付完成",
        "付款完成",
        "向商家付款",
    )

    private val REFUND_KEYWORDS = listOf(
        "退款成功",
        "已全额退款",
        "已部分退款",
        "已退款",
        "退款到账",
        "退款入账",
        "已退回",
        "退货退款",
        "售后退款",
        "全额退款",
        "部分退款",
        "退款金额",
    )

    private val INCOME_KEYWORDS = listOf(
        "收款成功",
        "已收款",
        "已存入零钱",
        "已入账",
        "收到转账",
        "收款到账",
        "转入成功",
        "收款金额",
        "红包收入",
        "收钱码收款",
        "余额宝收益",
        "零钱通收益",
        "理财收益",
        "基金收益",
    )

    private val EXPENSE_STATUS_KEYWORDS = listOf(
        "支付成功",
        "付款成功",
        "扣款成功",
        "已支付",
        "已付款",
        "支付完成",
        "付款完成",
        "向商家付款",
    )

    private val INTERNAL_TRANSFER_KEYWORDS = listOf(
        "信用卡还款",
        "还信用卡",
        "花呗还款",
        "还花呗",
        "借呗还款",
        "还借呗",
        "零钱提现",
        "提现到银行卡",
        "零钱充值",
        "充值到零钱",
        "余额宝转入",
        "转入余额宝",
        "余额宝转出",
        "账户互转",
    )

    private val ACCOUNT_TYPE_RULES: List<Pair<List<String>, AccountType>> = listOf(
        listOf("信用卡", "贷记卡") to AccountType.CREDIT_CARD,
        listOf("花呗") to AccountType.HUABEI,
        listOf("分付", "借呗", "备用金", "信用购", "先享后付") to AccountType.OTHER_LIABILITY,
        listOf("储蓄卡", "借记卡", "银行卡", "银行") to AccountType.BANK_CARD,
        listOf("零钱通", "微信零钱", "零钱", "亲属卡", "微信") to AccountType.WECHAT,
        listOf("余额宝", "账户余额", "支付宝余额", "支付宝", "小荷包", "亲情卡", "余额") to AccountType.ALIPAY,
        listOf("现金") to AccountType.CASH,
    )

    fun detectPlatform(lines: List<String>, fields: Map<String, String>): OcrReceiptPlatform {
        val joined = lines.joinToString("\n")
        val wechatScore = scorePlatformMarkers(joined, WECHAT_MARKERS, STRONG_WECHAT_MARKERS) +
            if (fields.keys.any { it in WECHAT_FIELD_KEYS }) 2 else 0
        val alipayScore = scorePlatformMarkers(joined, ALIPAY_MARKERS, STRONG_ALIPAY_MARKERS) +
            if (fields.keys.any { it in ALIPAY_FIELD_KEYS }) 2 else 0

        return when {
            wechatScore > alipayScore && wechatScore > 0 -> OcrReceiptPlatform.WECHAT_PAY
            alipayScore > wechatScore && alipayScore > 0 -> OcrReceiptPlatform.ALIPAY
            else -> OcrReceiptPlatform.UNKNOWN
        }
    }

    fun detectPageType(lines: List<String>, fields: Map<String, String>): OcrReceiptPageType {
        val joined = lines.joinToString("\n")
        val billHits = BILL_DETAIL_MARKERS.count { joined.contains(it) }
        val hasBillFields = fields.keys.any { it in BILL_DETAIL_FIELD_KEYS }
        return when {
            billHits >= 2 || hasBillFields -> OcrReceiptPageType.BILL_DETAIL
            PAYMENT_SUCCESS_MARKERS.any { joined.contains(it) } -> OcrReceiptPageType.PAYMENT_SUCCESS
            else -> OcrReceiptPageType.UNKNOWN
        }
    }

    fun extractStatusText(lines: List<String>, fields: Map<String, String>): String? {
        val explicit = OcrReceiptFieldExtractor.firstFieldValue(fields, "当前状态", "交易状态", "支付状态", "付款状态")
        if (explicit != null) return explicit

        val statusCandidates = REFUND_KEYWORDS + INCOME_KEYWORDS + PAYMENT_SUCCESS_MARKERS + listOf("交易成功")
        return lines.firstOrNull { line ->
            line.length <= 16 && statusCandidates.any { line.contains(it) }
        }
    }

    fun inferAccountType(paymentMethod: String?): AccountType? {
        val method = paymentMethod?.trim().orEmpty()
        if (method.isEmpty()) return null
        return ACCOUNT_TYPE_RULES.firstOrNull { (keywords, _) ->
            keywords.any { method.contains(it, ignoreCase = true) }
        }?.second
    }

    fun classifyDirection(
        lines: List<String>,
        fields: Map<String, String>,
        statusText: String?,
        merchant: String?,
        productDescription: String?,
        explicitSign: Int,
    ): OcrDirectionClassification {
        val nonLabelText = buildClassificationText(lines, fields, statusText, merchant, productDescription)
        val hasRefund = REFUND_KEYWORDS.any { nonLabelText.contains(it) }
        val hasExpenseStatus = statusText != null && EXPENSE_STATUS_KEYWORDS.any { statusText.contains(it) }
        val hasIncome = INCOME_KEYWORDS.any { nonLabelText.contains(it) } ||
            hasLeadingFromIncomeHeader(lines, statusText, merchant, hasExpenseStatus)
        val transactionType = when {
            hasRefund -> TransactionType.REFUND
            explicitSign > 0 -> TransactionType.INCOME
            explicitSign < 0 -> TransactionType.EXPENSE
            hasExpenseStatus -> TransactionType.EXPENSE
            hasIncome -> TransactionType.INCOME
            else -> TransactionType.EXPENSE
        }

        val internalText = listOfNotNull(statusText, merchant, productDescription, fields["账单分类"])
            .joinToString(" ")
        val isInternal = INTERNAL_TRANSFER_KEYWORDS.any { internalText.contains(it) }
        return OcrDirectionClassification(
            transactionType = transactionType,
            excludeFromStats = isInternal,
            excludeFromStatsReason = if (isInternal) "疑似内部转账/还款，默认不计入收支" else null,
        )
    }

    private fun hasLeadingFromIncomeHeader(
        lines: List<String>,
        statusText: String?,
        merchant: String?,
        hasExpenseStatus: Boolean,
    ): Boolean {
        if (hasExpenseStatus) return false
        if (statusText?.startsWith("来自") == true) return true
        return lines.take(4).any { line ->
            line.startsWith("来自") &&
                line != merchant &&
                OcrReceiptFieldExtractor.findLeadingLabel(line) == null
        }
    }

    fun hasReceiptEvidence(
        lines: List<String>,
        fields: Map<String, String>,
        platform: OcrReceiptPlatform,
        pageType: OcrReceiptPageType,
        occurredAt: LocalDateTime?,
        paymentMethod: String?,
    ): Boolean {
        val joined = lines.joinToString("\n")
        val hasReceiptKeyword = PAYMENT_SUCCESS_MARKERS.any { joined.contains(it) } ||
            REFUND_KEYWORDS.any { joined.contains(it) } ||
            INCOME_KEYWORDS.any { joined.contains(it) } ||
            joined.contains("交易成功") ||
            joined.contains("账单详情")
        return platform != OcrReceiptPlatform.UNKNOWN ||
            pageType != OcrReceiptPageType.UNKNOWN ||
            fields.size >= 2 ||
            paymentMethod != null ||
            (hasReceiptKeyword && (occurredAt != null || lines.size >= 2))
    }

    private fun scorePlatformMarkers(
        joined: String,
        markers: List<String>,
        strongMarkers: Set<String>,
    ): Int {
        var score = 0
        for (marker in markers) {
            if (joined.contains(marker)) {
                score += if (marker in strongMarkers) 3 else 1
            }
        }
        return score
    }

    private fun buildClassificationText(
        lines: List<String>,
        fields: Map<String, String>,
        statusText: String?,
        merchant: String?,
        productDescription: String?,
    ): String {
        val headerLines = lines.take(6).filter { OcrReceiptFieldExtractor.findLeadingLabel(it) == null }
        val refundLabelHint = if ("退款金额" in fields || "退款时间" in fields || "退款去向" in fields) {
            "退款成功"
        } else {
            null
        }
        val incomeLabelHint = if ("收款金额" in fields || "收款时间" in fields) {
            "收款成功"
        } else {
            null
        }
        return listOfNotNull(
            statusText,
            merchant,
            productDescription,
            refundLabelHint,
            incomeLabelHint,
            headerLines.joinToString(" "),
        ).joinToString(" ")
    }
}
