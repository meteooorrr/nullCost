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

    internal val CANONICAL_EXPENSE_CATEGORIES: Set<String> = setOf(
        "餐饮",
        "买菜",
        "饮品",
        "交通",
        "购物",
        "住房",
        "水电通讯",
        "娱乐",
        "医疗",
        "学习",
        "人情礼物",
        "其他支出",
    )

    internal val CANONICAL_INCOME_CATEGORIES: Set<String> = setOf(
        "工资",
        "奖金",
        "兼职副业",
        "理财收益",
        "红包",
        "其他收入",
    )

    internal val EXPENSE_CATEGORY_RULES: List<CategoryRule> = listOf(
        // 买菜 (before 购物/超市 so "超市买菜" -> 买菜)
        CategoryRule("超市买菜", "买菜"),
        CategoryRule("叮咚买菜", "买菜"),
        CategoryRule("菜市场", "买菜"),
        CategoryRule("买菜", "买菜"),
        CategoryRule("蔬菜", "买菜"),
        CategoryRule("水果", "买菜"),
        CategoryRule("盒马", "买菜"),
        CategoryRule("山姆", "买菜"),
        CategoryRule("朴朴", "买菜"),
        // 饮品 (before 购物/7-11 so "7-11咖啡" and "7-11 买水" -> 饮品)
        CategoryRule("蜜雪冰城", "饮品"),
        CategoryRule("霸王茶姬", "饮品"),
        CategoryRule("星巴克", "饮品"),
        CategoryRule("矿泉水", "饮品"),
        CategoryRule("奶茶", "饮品"),
        CategoryRule("咖啡", "饮品"),
        CategoryRule("瑞幸", "饮品"),
        CategoryRule("喜茶", "饮品"),
        CategoryRule("奈雪", "饮品"),
        CategoryRule("库迪", "饮品"),
        CategoryRule("拿铁", "饮品"),
        CategoryRule("饮品", "饮品"),
        CategoryRule("饮料", "饮品"),
        CategoryRule("买水", "饮品"),
        // 餐饮
        CategoryRule("美团外卖", "餐饮"),
        CategoryRule("麦当劳", "餐饮"),
        CategoryRule("肯德基", "餐饮"),
        CategoryRule("海底捞", "餐饮"),
        CategoryRule("必胜客", "餐饮"),
        CategoryRule("饿了么", "餐饮"),
        CategoryRule("早饭", "餐饮"),
        CategoryRule("早餐", "餐饮"),
        CategoryRule("午饭", "餐饮"),
        CategoryRule("午餐", "餐饮"),
        CategoryRule("晚饭", "餐饮"),
        CategoryRule("晚餐", "餐饮"),
        CategoryRule("夜宵", "餐饮"),
        CategoryRule("外卖", "餐饮"),
        CategoryRule("食堂", "餐饮"),
        CategoryRule("零食", "餐饮"),
        CategoryRule("烧烤", "餐饮"),
        CategoryRule("火锅", "餐饮"),
        CategoryRule("聚餐", "餐饮"),
        CategoryRule("餐费", "餐饮"),
        CategoryRule("饭费", "餐饮"),
        CategoryRule("吃饭", "餐饮"),
        CategoryRule("干饭", "餐饮"),
        CategoryRule("面包", "餐饮"),
        CategoryRule("蛋糕", "餐饮"),
        CategoryRule("包子", "餐饮"),
        CategoryRule("面条", "餐饮"),
        CategoryRule("米线", "餐饮"),
        CategoryRule("米饭", "餐饮"),
        CategoryRule("米粉", "餐饮"),
        CategoryRule("餐饮", "餐饮"),
        // 交通
        CategoryRule("高德打车", "交通"),
        CategoryRule("美团单车", "交通"),
        CategoryRule("出租车", "交通"),
        CategoryRule("网约车", "交通"),
        CategoryRule("停车费", "交通"),
        CategoryRule("高速费", "交通"),
        CategoryRule("过路费", "交通"),
        CategoryRule("中石油", "交通"),
        CategoryRule("中石化", "交通"),
        CategoryRule("12306", "交通"),
        CategoryRule("打车", "交通"),
        CategoryRule("滴滴", "交通"),
        CategoryRule("地铁", "交通"),
        CategoryRule("公交", "交通"),
        CategoryRule("高铁", "交通"),
        CategoryRule("火车", "交通"),
        CategoryRule("机票", "交通"),
        CategoryRule("飞机", "交通"),
        CategoryRule("加油", "交通"),
        CategoryRule("油费", "交通"),
        CategoryRule("充电", "交通"),
        CategoryRule("停车", "交通"),
        CategoryRule("单车", "交通"),
        CategoryRule("哈啰", "交通"),
        CategoryRule("青桔", "交通"),
        CategoryRule("洗车", "交通"),
        CategoryRule("车费", "交通"),
        CategoryRule("交通", "交通"),
        // 宠物 (mapped to canonical 其他支出; before 医疗 so "宠物医院" -> 其他支出)
        CategoryRule("宠物医院", "其他支出"),
        CategoryRule("猫粮", "其他支出"),
        CategoryRule("狗粮", "其他支出"),
        CategoryRule("猫砂", "其他支出"),
        CategoryRule("宠物", "其他支出"),
        CategoryRule("猫咪", "其他支出"),
        CategoryRule("狗狗", "其他支出"),
        CategoryRule("驱虫", "其他支出"),
        // 医疗
        CategoryRule("999感冒灵", "医疗"),
        CategoryRule("保健品", "医疗"),
        CategoryRule("医院", "医疗"),
        CategoryRule("看病", "医疗"),
        CategoryRule("挂号", "医疗"),
        CategoryRule("买药", "医疗"),
        CategoryRule("药店", "医疗"),
        CategoryRule("药房", "医疗"),
        CategoryRule("体检", "医疗"),
        CategoryRule("看牙", "医疗"),
        CategoryRule("牙科", "医疗"),
        CategoryRule("门诊", "医疗"),
        CategoryRule("医疗", "医疗"),
        // 水电通讯
        CategoryRule("中国移动", "水电通讯"),
        CategoryRule("中国联通", "水电通讯"),
        CategoryRule("中国电信", "水电通讯"),
        CategoryRule("国家电网", "水电通讯"),
        CategoryRule("水电通讯", "水电通讯"),
        CategoryRule("充话费", "水电通讯"),
        CategoryRule("手机费", "水电通讯"),
        CategoryRule("水电费", "水电通讯"),
        CategoryRule("燃气费", "水电通讯"),
        CategoryRule("话费", "水电通讯"),
        CategoryRule("流量", "水电通讯"),
        CategoryRule("宽带", "水电通讯"),
        CategoryRule("网费", "水电通讯"),
        CategoryRule("水费", "水电通讯"),
        CategoryRule("电费", "水电通讯"),
        CategoryRule("燃气", "水电通讯"),
        CategoryRule("煤气", "水电通讯"),
        CategoryRule("暖气", "水电通讯"),
        CategoryRule("通讯", "水电通讯"),
        // 住房
        CategoryRule("物业费", "住房"),
        CategoryRule("房租", "住房"),
        CategoryRule("租金", "住房"),
        CategoryRule("房贷", "住房"),
        CategoryRule("物业", "住房"),
        CategoryRule("家政", "住房"),
        CategoryRule("保洁", "住房"),
        CategoryRule("住宿", "住房"),
        CategoryRule("酒店", "住房"),
        CategoryRule("民宿", "住房"),
        CategoryRule("住房", "住房"),
        CategoryRule("居住", "住房"),
        // 学习
        CategoryRule("报名费", "学习"),
        CategoryRule("买书", "学习"),
        CategoryRule("书籍", "学习"),
        CategoryRule("课程", "学习"),
        CategoryRule("网课", "学习"),
        CategoryRule("培训", "学习"),
        CategoryRule("学费", "学习"),
        CategoryRule("考试", "学习"),
        CategoryRule("教材", "学习"),
        CategoryRule("文具", "学习"),
        CategoryRule("打印", "学习"),
        CategoryRule("学习", "学习"),
        CategoryRule("教育", "学习"),
        // 娱乐
        CategoryRule("腾讯视频", "娱乐"),
        CategoryRule("网易云", "娱乐"),
        CategoryRule("爱奇艺", "娱乐"),
        CategoryRule("电影票", "娱乐"),
        CategoryRule("剧本杀", "娱乐"),
        CategoryRule("羽毛球", "娱乐"),
        CategoryRule("台球", "娱乐"),
        CategoryRule("电影", "娱乐"),
        CategoryRule("游戏", "娱乐"),
        CategoryRule("会员", "娱乐"),
        CategoryRule("KTV", "娱乐"),
        CategoryRule("唱歌", "娱乐"),
        CategoryRule("密室", "娱乐"),
        CategoryRule("门票", "娱乐"),
        CategoryRule("旅游", "娱乐"),
        CategoryRule("景点", "娱乐"),
        CategoryRule("健身", "娱乐"),
        CategoryRule("游泳", "娱乐"),
        CategoryRule("球馆", "娱乐"),
        CategoryRule("娱乐", "娱乐"),
        // 人情礼物
        CategoryRule("人情礼物", "人情礼物"),
        CategoryRule("结婚礼金", "人情礼物"),
        CategoryRule("随份子", "人情礼物"),
        CategoryRule("份子钱", "人情礼物"),
        CategoryRule("发红包", "人情礼物"),
        CategoryRule("礼金", "人情礼物"),
        CategoryRule("礼物", "人情礼物"),
        CategoryRule("送礼", "人情礼物"),
        CategoryRule("红包", "人情礼物"),
        CategoryRule("请客", "人情礼物"),
        CategoryRule("孝敬", "人情礼物"),
        CategoryRule("人情", "人情礼物"),
        // 购物 (includes daily goods & convenience stores)
        CategoryRule("生活用品", "购物"),
        CategoryRule("日用品", "购物"),
        CategoryRule("洗衣液", "购物"),
        CategoryRule("洗发水", "购物"),
        CategoryRule("沐浴露", "购物"),
        CategoryRule("垃圾袋", "购物"),
        CategoryRule("便利店", "购物"),
        CategoryRule("拼多多", "购物"),
        CategoryRule("优衣库", "购物"),
        CategoryRule("化妆品", "购物"),
        CategoryRule("护肤品", "购物"),
        CategoryRule("买衣服", "购物"),
        CategoryRule("7-11", "购物"),
        CategoryRule("711", "购物"),
        CategoryRule("淘宝", "购物"),
        CategoryRule("京东", "购物"),
        CategoryRule("天猫", "购物"),
        CategoryRule("衣服", "购物"),
        CategoryRule("鞋子", "购物"),
        CategoryRule("裤子", "购物"),
        CategoryRule("数码", "购物"),
        CategoryRule("耳机", "购物"),
        CategoryRule("键盘", "购物"),
        CategoryRule("手机", "购物"),
        CategoryRule("网购", "购物"),
        CategoryRule("购物", "购物"),
        CategoryRule("商场", "购物"),
        CategoryRule("快递", "购物"),
        CategoryRule("运费", "购物"),
        CategoryRule("纸巾", "购物"),
        CategoryRule("牙膏", "购物"),
        CategoryRule("牙刷", "购物"),
        CategoryRule("罗森", "购物"),
        CategoryRule("全家", "购物"),
        CategoryRule("超市", "购物"),
        CategoryRule("日用", "购物"),
        // 其他支出
        CategoryRule("其他支出", "其他支出"),
        CategoryRule("剪头发", "其他支出"),
        CategoryRule("理发", "其他支出"),
        CategoryRule("杂费", "其他支出"),
        CategoryRule("杂项", "其他支出"),
    )

    internal val INCOME_CATEGORY_RULES: List<CategoryRule> = listOf(
        CategoryRule("发工资", "工资", forIncome = true),
        CategoryRule("工资", "工资", forIncome = true),
        CategoryRule("薪水", "工资", forIncome = true),
        CategoryRule("薪资", "工资", forIncome = true),
        CategoryRule("月薪", "工资", forIncome = true),
        CategoryRule("底薪", "工资", forIncome = true),
        CategoryRule("年终奖", "奖金", forIncome = true),
        CategoryRule("绩效奖", "奖金", forIncome = true),
        CategoryRule("发奖金", "奖金", forIncome = true),
        CategoryRule("奖金", "奖金", forIncome = true),
        CategoryRule("绩效", "奖金", forIncome = true),
        CategoryRule("提成", "奖金", forIncome = true),
        CategoryRule("补贴", "奖金", forIncome = true),
        CategoryRule("津贴", "奖金", forIncome = true),
        CategoryRule("过节费", "奖金", forIncome = true),
        CategoryRule("理财收益", "理财收益", forIncome = true),
        CategoryRule("基金收益", "理财收益", forIncome = true),
        CategoryRule("股票收益", "理财收益", forIncome = true),
        CategoryRule("余额宝收益", "理财收益", forIncome = true),
        CategoryRule("理财", "理财收益", forIncome = true),
        CategoryRule("分红", "理财收益", forIncome = true),
        CategoryRule("股息", "理财收益", forIncome = true),
        CategoryRule("利息", "理财收益", forIncome = true),
        CategoryRule("收益", "理财收益", forIncome = true),
        CategoryRule("兼职副业", "兼职副业", forIncome = true),
        CategoryRule("兼职报酬", "兼职副业", forIncome = true),
        CategoryRule("兼职", "兼职副业", forIncome = true),
        CategoryRule("副业", "兼职副业", forIncome = true),
        CategoryRule("外快", "兼职副业", forIncome = true),
        CategoryRule("稿费", "兼职副业", forIncome = true),
        CategoryRule("私活", "兼职副业", forIncome = true),
        CategoryRule("劳务费", "兼职副业", forIncome = true),
        CategoryRule("咨询费", "兼职副业", forIncome = true),
        CategoryRule("红包收入", "红包", forIncome = true),
        CategoryRule("收到红包", "红包", forIncome = true),
        CategoryRule("收红包", "红包", forIncome = true),
        CategoryRule("抢红包", "红包", forIncome = true),
        CategoryRule("红包", "红包", forIncome = true),
        CategoryRule("报销", "其他收入", forIncome = true),
        CategoryRule("其他收入", "其他收入", forIncome = true),
        CategoryRule("卖出", "其他收入", forIncome = true),
        CategoryRule("收款", "其他收入", forIncome = true),
        CategoryRule("收租", "其他收入", forIncome = true),
        CategoryRule("返现", "其他收入", forIncome = true),
        CategoryRule("中奖", "其他收入", forIncome = true),
    )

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
        val rules = if (type == TransactionType.INCOME) INCOME_CATEGORY_RULES else EXPENSE_CATEGORY_RULES
        for (rule in rules) {
            if (text.contains(rule.keyword, ignoreCase = true)) {
                return rule.categoryHint
            }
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
