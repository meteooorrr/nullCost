package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.TransactionType

internal data class AccountHintMatch(
    val hint: String,
    val type: AccountType,
    val range: IntRange,
    val stripRange: IntRange,
)

internal object ChatClassifier {
    private data class AccountRule(
        val keyword: String,
        val type: AccountType,
        val asciiWordBounded: Boolean = false,
    )

    internal data class CategoryRule(
        val keyword: String,
        val categoryHint: String,
        val forIncome: Boolean = false,
    )

    private val ACCOUNT_PREP_PREFIXES = listOf("通过", "刷", "用", "走", "从", "转到", "发到", "打到")

    private val ACCOUNT_RULES: List<AccountRule> = listOf(
        AccountRule("中国银行信用卡", AccountType.CREDIT_CARD),
        AccountRule("招商银行信用卡", AccountType.CREDIT_CARD),
        AccountRule("工商银行信用卡", AccountType.CREDIT_CARD),
        AccountRule("建设银行信用卡", AccountType.CREDIT_CARD),
        AccountRule("农业银行信用卡", AccountType.CREDIT_CARD),
        AccountRule("交通银行信用卡", AccountType.CREDIT_CARD),
        AccountRule("广发银行信用卡", AccountType.CREDIT_CARD),
        AccountRule("招行信用卡", AccountType.CREDIT_CARD),
        AccountRule("招商信用卡", AccountType.CREDIT_CARD),
        AccountRule("工行信用卡", AccountType.CREDIT_CARD),
        AccountRule("建行信用卡", AccountType.CREDIT_CARD),
        AccountRule("农行信用卡", AccountType.CREDIT_CARD),
        AccountRule("中行信用卡", AccountType.CREDIT_CARD),
        AccountRule("交行信用卡", AccountType.CREDIT_CARD),
        AccountRule("广发信用卡", AccountType.CREDIT_CARD),
        AccountRule("中信信用卡", AccountType.CREDIT_CARD),
        AccountRule("浦发信用卡", AccountType.CREDIT_CARD),
        AccountRule("平安信用卡", AccountType.CREDIT_CARD),
        AccountRule("民生信用卡", AccountType.CREDIT_CARD),
        AccountRule("光大信用卡", AccountType.CREDIT_CARD),
        AccountRule("兴业信用卡", AccountType.CREDIT_CARD),
        AccountRule("邮储信用卡", AccountType.CREDIT_CARD),
        AccountRule("信用卡", AccountType.CREDIT_CARD),
        AccountRule("蚂蚁花呗", AccountType.HUABEI),
        AccountRule("花呗", AccountType.HUABEI),
        AccountRule("京东白条", AccountType.OTHER_LIABILITY),
        AccountRule("白条", AccountType.OTHER_LIABILITY),
        AccountRule("微信零钱通", AccountType.WECHAT),
        AccountRule("微信零钱", AccountType.WECHAT),
        AccountRule("微信支付", AccountType.WECHAT),
        AccountRule("微信", AccountType.WECHAT),
        AccountRule("wx", AccountType.WECHAT, asciiWordBounded = true),
        AccountRule("支付宝余额", AccountType.ALIPAY),
        AccountRule("支付宝", AccountType.ALIPAY),
        AccountRule("zfb", AccountType.ALIPAY, asciiWordBounded = true),
        AccountRule("招商银行", AccountType.BANK_CARD),
        AccountRule("工商银行", AccountType.BANK_CARD),
        AccountRule("建设银行", AccountType.BANK_CARD),
        AccountRule("农业银行", AccountType.BANK_CARD),
        AccountRule("中国银行", AccountType.BANK_CARD),
        AccountRule("交通银行", AccountType.BANK_CARD),
        AccountRule("邮政储蓄", AccountType.BANK_CARD),
        AccountRule("邮储银行", AccountType.BANK_CARD),
        AccountRule("平安银行", AccountType.BANK_CARD),
        AccountRule("中信银行", AccountType.BANK_CARD),
        AccountRule("浦发银行", AccountType.BANK_CARD),
        AccountRule("民生银行", AccountType.BANK_CARD),
        AccountRule("光大银行", AccountType.BANK_CARD),
        AccountRule("兴业银行", AccountType.BANK_CARD),
        AccountRule("广发银行", AccountType.BANK_CARD),
        AccountRule("华夏银行", AccountType.BANK_CARD),
        AccountRule("储蓄卡", AccountType.BANK_CARD),
        AccountRule("借记卡", AccountType.BANK_CARD),
        AccountRule("工资卡", AccountType.BANK_CARD),
        AccountRule("银行卡", AccountType.BANK_CARD),
        AccountRule("招商", AccountType.BANK_CARD),
        AccountRule("招行", AccountType.BANK_CARD),
        AccountRule("工行", AccountType.BANK_CARD),
        AccountRule("建行", AccountType.BANK_CARD),
        AccountRule("农行", AccountType.BANK_CARD),
        AccountRule("中行", AccountType.BANK_CARD),
        AccountRule("交行", AccountType.BANK_CARD),
        AccountRule("平安", AccountType.BANK_CARD),
        AccountRule("中信", AccountType.BANK_CARD),
        AccountRule("浦发", AccountType.BANK_CARD),
        AccountRule("民生", AccountType.BANK_CARD),
        AccountRule("邮储", AccountType.BANK_CARD),
        AccountRule("光大", AccountType.BANK_CARD),
        AccountRule("兴业", AccountType.BANK_CARD),
        AccountRule("广发", AccountType.BANK_CARD),
        AccountRule("现金", AccountType.CASH),
    )

    private val REFUND_KEYWORDS = listOf(
        "退货退款", "原路退回", "退差价", "退押金", "退款", "退货", "退回", "退费", "退票", "退单",
    )

    private val EXPLICIT_INCOME_REIMBURSEMENT = listOf(
        "报销到账", "收到报销", "报销入账", "公司报销", "单位报销", "财务报销", "报销款", "报销回款", "报销返款",
    )

    private val EXPENSE_REIMBURSEMENT_ITEMS = listOf(
        "餐费", "饭费", "午饭", "晚饭", "早饭", "打车", "车费", "交通", "机票", "高铁",
        "火车", "酒店", "住宿", "办公", "快递", "油费", "停车", "采购", "垫付", "可报销",
        "待报销", "聚餐", "买",
    )

    private val STRONG_INCOME_KEYWORDS = listOf(
        "发工资", "工资", "发薪", "薪水", "薪资", "月薪", "底薪",
        "年终奖", "绩效奖", "发奖金", "奖金", "绩效", "提成", "补贴", "津贴", "过节费",
        "兼职报酬", "兼职", "副业", "外快", "稿费", "私活", "劳务费", "咨询费",
        "理财收益", "基金收益", "股票收益", "余额宝收益", "分红", "股息", "利息", "收益",
        "红包收入", "收到红包", "收红包", "抢红包", "房租收入", "收房租", "收租",
        "闲鱼卖出", "二手卖出", "卖出", "收款", "收到", "入账", "进账", "赚了", "收入", "返现", "中奖",
    )

    internal val CANONICAL_EXPENSE_CATEGORIES: Set<String>
        get() = DefaultCategoryDictionary.CANONICAL_EXPENSE_CATEGORIES

    internal val CANONICAL_INCOME_CATEGORIES: Set<String>
        get() = DefaultCategoryDictionary.CANONICAL_INCOME_CATEGORIES

    internal val EXPENSE_CATEGORY_RULES: List<CategoryRule> =
        DefaultCategoryDictionary.EXPENSE_ENTRIES.map {
            CategoryRule(keyword = it.keyword, categoryHint = it.categoryName, forIncome = false)
        }

    internal val INCOME_CATEGORY_RULES: List<CategoryRule> =
        DefaultCategoryDictionary.INCOME_ENTRIES.map {
            CategoryRule(keyword = it.keyword, categoryHint = it.categoryName, forIncome = true)
        }

    private val KNOWN_MERCHANTS: List<String> = listOf(
        "蜜雪冰城", "霸王茶姬", "叮咚买菜", "美团外卖", "中国移动", "中国联通", "中国电信",
        "国家电网", "腾讯视频", "999感冒灵",
        "星巴克", "麦当劳", "肯德基", "海底捞", "必胜客", "饿了么", "拼多多", "优衣库",
        "网易云", "爱奇艺", "沃尔玛", "中石油", "中石化", "12306", "7-11",
        "瑞幸", "喜茶", "奈雪", "库迪", "美团", "盒马", "山姆", "朴朴", "滴滴", "高德",
        "哈啰", "青桔", "淘宝", "天猫", "京东", "抖音", "闲鱼", "永辉", "全家", "罗森",
        "711", "小米", "苹果", "携程", "去哪儿",
    )

    private val LEADING_NOTE_FILLERS = listOf(
        "花了", "消费了", "消费", "支出", "买了", "吃了", "喝了", "去了", "付了", "给了",
        "收到", "入账", "赚了", "发了", "在", "去", "给", "买", "花",
    )

    private val LEADING_QUANTITY_REGEX = Regex(
        """^\d+(?:\.\d+)?\s*(?:个人|杯|斤|两|箱|份|个|瓶|碗|袋|件|盒|张|套|支|根|条|双|台|本|包|串|只|颗|粒|片|罐|桶|听|把)\s*""",
    )

    fun detectAccount(text: String): AccountHintMatch? {
        for (rule in ACCOUNT_RULES) {
            val idx = findKeywordIndex(text, rule.keyword, rule.asciiWordBounded)
            if (idx >= 0) {
                val range = idx until (idx + rule.keyword.length)
                val matchedHint = text.substring(range)
                val stripStart = findPrepositionStart(text, idx)
                return AccountHintMatch(
                    hint = matchedHint,
                    type = rule.type,
                    range = range,
                    stripRange = stripStart..range.last,
                )
            }
        }
        return null
    }

    fun isPureAccountToken(token: String): Boolean {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) return false
        val match = detectAccount(cleaned) ?: return false
        return match.stripRange.first == 0 && match.stripRange.last == cleaned.lastIndex
    }

    fun classifyType(text: String): TransactionType {
        if (REFUND_KEYWORDS.any { text.contains(it) }) {
            return TransactionType.REFUND
        }
        if (text.contains("报销")) {
            return classifyReimbursementType(text)
        }
        return if (STRONG_INCOME_KEYWORDS.any { text.contains(it) }) {
            TransactionType.INCOME
        } else {
            TransactionType.EXPENSE
        }
    }

    fun classifyCategory(text: String, type: TransactionType): String? {
        val normalized = CorrectionPatternNormalizer.normalize(text)
        val matched = DefaultCategoryDictionary.match(listOfNotNull(normalized.ifEmpty { null }), type)
        if (matched != null) {
            return matched.categoryName
        }
        return if (type == TransactionType.INCOME && STRONG_INCOME_KEYWORDS.any { text.contains(it) }) {
            "其他收入"
        } else {
            null
        }
    }

    fun extractMerchantHint(cleanNote: String, originalSegment: String): String? {
        for (merchant in KNOWN_MERCHANTS) {
            if (originalSegment.contains(merchant, ignoreCase = true)) {
                return merchant.lowercase()
            }
        }
        if (cleanNote.isBlank()) return null
        var normalized = LEADING_QUANTITY_REGEX.replaceFirst(cleanNote.trim(), "").trim()
        for (filler in LEADING_NOTE_FILLERS) {
            if (normalized.startsWith(filler) && normalized.length > filler.length) {
                val remainder = normalized.substring(filler.length).trim()
                if (remainder.length >= 2) {
                    normalized = remainder
                    break
                }
            }
        }
        val compact = normalized.replace(Regex("""\s+"""), " ").trim()
        return compact.takeIf { it.isNotEmpty() && it.length <= 24 }
    }

    private fun classifyReimbursementType(text: String): TransactionType {
        if (EXPLICIT_INCOME_REIMBURSEMENT.any { text.contains(it) }) {
            return TransactionType.INCOME
        }
        val looksLikeExpenseToReimburse = EXPENSE_REIMBURSEMENT_ITEMS.any { text.contains(it) }
        return if (looksLikeExpenseToReimburse) TransactionType.EXPENSE else TransactionType.INCOME
    }

    private fun findKeywordIndex(text: String, keyword: String, asciiWordBounded: Boolean): Int {
        var searchFrom = 0
        while (searchFrom <= text.length - keyword.length) {
            val idx = text.indexOf(keyword, startIndex = searchFrom, ignoreCase = asciiWordBounded)
            if (idx < 0) return -1
            if (!asciiWordBounded || isAsciiWordBounded(text, idx, idx + keyword.length)) {
                return idx
            }
            searchFrom = idx + 1
        }
        return -1
    }

    private fun isAsciiWordBounded(text: String, start: Int, endExclusive: Int): Boolean {
        val beforeOk = start == 0 || !text[start - 1].isAsciiLetterOrDigit()
        val afterOk = endExclusive == text.length || !text[endExclusive].isAsciiLetterOrDigit()
        return beforeOk && afterOk
    }

    private fun Char.isAsciiLetterOrDigit(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    private fun findPrepositionStart(text: String, keywordStart: Int): Int {
        val prefixSlice = text.substring(0, keywordStart)
        val trimmedPrefix = prefixSlice.trimEnd()
        for (prep in ACCOUNT_PREP_PREFIXES) {
            if (trimmedPrefix.endsWith(prep)) {
                val prepStart = trimmedPrefix.length - prep.length
                val atStartOrSpace = prepStart == 0 || trimmedPrefix[prepStart - 1].isWhitespace()
                if (atStartOrSpace) {
                    return prepStart
                }
            }
        }
        return keywordStart
    }
}
