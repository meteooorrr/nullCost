package com.nullcost.core.parser

import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.TransactionType

/**
 * Built-in default category entry aligned 1:1 with the 18 canonical default categories
 * seeded on first launch (12 expense + 6 income).
 */
data class DefaultDictionaryEntry(
    val keyword: String,
    val categoryName: String,
    val categoryType: CategoryType,
)

/**
 * Single source of truth for `:core:parser`'s built-in default classification dictionary.
 *
 * Shared by both [ChatClassifier] (F-017) and [CategoryCorrectionEngine] (F-018) so that
 * chat parsing and fallback correction matching never drift out of sync.
 */
object DefaultCategoryDictionary {
    val CANONICAL_EXPENSE_CATEGORIES: Set<String> = setOf(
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

    val CANONICAL_INCOME_CATEGORIES: Set<String> = setOf(
        "工资",
        "奖金",
        "兼职副业",
        "理财收益",
        "红包",
        "其他收入",
    )

    val ALL_CANONICAL_CATEGORIES: Set<String> =
        CANONICAL_EXPENSE_CATEGORIES + CANONICAL_INCOME_CATEGORIES

    val EXPENSE_ENTRIES: List<DefaultDictionaryEntry> = listOf(
        // 买菜 (before 购物/超市 so "超市买菜" -> 买菜)
        expenseEntry("超市买菜", "买菜"),
        expenseEntry("叮咚买菜", "买菜"),
        expenseEntry("菜市场", "买菜"),
        expenseEntry("买菜", "买菜"),
        expenseEntry("蔬菜", "买菜"),
        expenseEntry("水果", "买菜"),
        expenseEntry("盒马", "买菜"),
        expenseEntry("山姆", "买菜"),
        expenseEntry("朴朴", "买菜"),
        // 饮品 (before 购物/7-11 so "7-11咖啡" and "7-11 买水" -> 饮品)
        expenseEntry("蜜雪冰城", "饮品"),
        expenseEntry("霸王茶姬", "饮品"),
        expenseEntry("starbucks", "饮品"),
        expenseEntry("星巴克", "饮品"),
        expenseEntry("luckin", "饮品"),
        expenseEntry("矿泉水", "饮品"),
        expenseEntry("奶茶", "饮品"),
        expenseEntry("咖啡", "饮品"),
        expenseEntry("瑞幸", "饮品"),
        expenseEntry("喜茶", "饮品"),
        expenseEntry("奈雪", "饮品"),
        expenseEntry("库迪", "饮品"),
        expenseEntry("拿铁", "饮品"),
        expenseEntry("饮品", "饮品"),
        expenseEntry("饮料", "饮品"),
        expenseEntry("买水", "饮品"),
        // 餐饮
        expenseEntry("美团外卖", "餐饮"),
        expenseEntry("麦当劳", "餐饮"),
        expenseEntry("肯德基", "餐饮"),
        expenseEntry("海底捞", "餐饮"),
        expenseEntry("必胜客", "餐饮"),
        expenseEntry("饿了么", "餐饮"),
        expenseEntry("kfc", "餐饮"),
        expenseEntry("早饭", "餐饮"),
        expenseEntry("早餐", "餐饮"),
        expenseEntry("午饭", "餐饮"),
        expenseEntry("午餐", "餐饮"),
        expenseEntry("晚饭", "餐饮"),
        expenseEntry("晚餐", "餐饮"),
        expenseEntry("夜宵", "餐饮"),
        expenseEntry("外卖", "餐饮"),
        expenseEntry("食堂", "餐饮"),
        expenseEntry("零食", "餐饮"),
        expenseEntry("烧烤", "餐饮"),
        expenseEntry("火锅", "餐饮"),
        expenseEntry("聚餐", "餐饮"),
        expenseEntry("餐费", "餐饮"),
        expenseEntry("饭费", "餐饮"),
        expenseEntry("吃饭", "餐饮"),
        expenseEntry("干饭", "餐饮"),
        expenseEntry("面包", "餐饮"),
        expenseEntry("蛋糕", "餐饮"),
        expenseEntry("包子", "餐饮"),
        expenseEntry("面条", "餐饮"),
        expenseEntry("米线", "餐饮"),
        expenseEntry("米饭", "餐饮"),
        expenseEntry("米粉", "餐饮"),
        expenseEntry("餐饮", "餐饮"),
        // 交通
        expenseEntry("高德打车", "交通"),
        expenseEntry("美团单车", "交通"),
        expenseEntry("出租车", "交通"),
        expenseEntry("网约车", "交通"),
        expenseEntry("停车费", "交通"),
        expenseEntry("高速费", "交通"),
        expenseEntry("过路费", "交通"),
        expenseEntry("中石油", "交通"),
        expenseEntry("中石化", "交通"),
        expenseEntry("12306", "交通"),
        expenseEntry("打车", "交通"),
        expenseEntry("滴滴", "交通"),
        expenseEntry("地铁", "交通"),
        expenseEntry("公交", "交通"),
        expenseEntry("高铁", "交通"),
        expenseEntry("火车", "交通"),
        expenseEntry("机票", "交通"),
        expenseEntry("飞机", "交通"),
        expenseEntry("加油", "交通"),
        expenseEntry("油费", "交通"),
        expenseEntry("充电", "交通"),
        expenseEntry("停车", "交通"),
        expenseEntry("单车", "交通"),
        expenseEntry("哈啰", "交通"),
        expenseEntry("青桔", "交通"),
        expenseEntry("洗车", "交通"),
        expenseEntry("车费", "交通"),
        expenseEntry("交通", "交通"),
        // 宠物 (mapped to canonical 其他支出; before 医疗 so "宠物医院" -> 其他支出)
        expenseEntry("宠物医院", "其他支出"),
        expenseEntry("猫粮", "其他支出"),
        expenseEntry("狗粮", "其他支出"),
        expenseEntry("猫砂", "其他支出"),
        expenseEntry("宠物", "其他支出"),
        expenseEntry("猫咪", "其他支出"),
        expenseEntry("狗狗", "其他支出"),
        expenseEntry("驱虫", "其他支出"),
        // 医疗
        expenseEntry("999感冒灵", "医疗"),
        expenseEntry("保健品", "医疗"),
        expenseEntry("医院", "医疗"),
        expenseEntry("看病", "医疗"),
        expenseEntry("挂号", "医疗"),
        expenseEntry("买药", "医疗"),
        expenseEntry("药店", "医疗"),
        expenseEntry("药房", "医疗"),
        expenseEntry("体检", "医疗"),
        expenseEntry("看牙", "医疗"),
        expenseEntry("牙科", "医疗"),
        expenseEntry("门诊", "医疗"),
        expenseEntry("医疗", "医疗"),
        // 水电通讯
        expenseEntry("中国移动", "水电通讯"),
        expenseEntry("中国联通", "水电通讯"),
        expenseEntry("中国电信", "水电通讯"),
        expenseEntry("国家电网", "水电通讯"),
        expenseEntry("水电通讯", "水电通讯"),
        expenseEntry("充话费", "水电通讯"),
        expenseEntry("手机费", "水电通讯"),
        expenseEntry("水电费", "水电通讯"),
        expenseEntry("燃气费", "水电通讯"),
        expenseEntry("话费", "水电通讯"),
        expenseEntry("流量", "水电通讯"),
        expenseEntry("宽带", "水电通讯"),
        expenseEntry("网费", "水电通讯"),
        expenseEntry("水费", "水电通讯"),
        expenseEntry("电费", "水电通讯"),
        expenseEntry("燃气", "水电通讯"),
        expenseEntry("煤气", "水电通讯"),
        expenseEntry("暖气", "水电通讯"),
        expenseEntry("通讯", "水电通讯"),
        // 住房
        expenseEntry("物业费", "住房"),
        expenseEntry("房租", "住房"),
        expenseEntry("租金", "住房"),
        expenseEntry("房贷", "住房"),
        expenseEntry("物业", "住房"),
        expenseEntry("家政", "住房"),
        expenseEntry("保洁", "住房"),
        expenseEntry("住宿", "住房"),
        expenseEntry("酒店", "住房"),
        expenseEntry("民宿", "住房"),
        expenseEntry("住房", "住房"),
        expenseEntry("居住", "住房"),
        // 学习
        expenseEntry("报名费", "学习"),
        expenseEntry("买书", "学习"),
        expenseEntry("书籍", "学习"),
        expenseEntry("课程", "学习"),
        expenseEntry("网课", "学习"),
        expenseEntry("培训", "学习"),
        expenseEntry("学费", "学习"),
        expenseEntry("考试", "学习"),
        expenseEntry("教材", "学习"),
        expenseEntry("文具", "学习"),
        expenseEntry("打印", "学习"),
        expenseEntry("学习", "学习"),
        expenseEntry("教育", "学习"),
        // 娱乐
        expenseEntry("腾讯视频", "娱乐"),
        expenseEntry("网易云", "娱乐"),
        expenseEntry("爱奇艺", "娱乐"),
        expenseEntry("电影票", "娱乐"),
        expenseEntry("剧本杀", "娱乐"),
        expenseEntry("羽毛球", "娱乐"),
        expenseEntry("台球", "娱乐"),
        expenseEntry("电影", "娱乐"),
        expenseEntry("游戏", "娱乐"),
        expenseEntry("会员", "娱乐"),
        expenseEntry("KTV", "娱乐"),
        expenseEntry("唱歌", "娱乐"),
        expenseEntry("密室", "娱乐"),
        expenseEntry("门票", "娱乐"),
        expenseEntry("旅游", "娱乐"),
        expenseEntry("景点", "娱乐"),
        expenseEntry("健身", "娱乐"),
        expenseEntry("游泳", "娱乐"),
        expenseEntry("球馆", "娱乐"),
        expenseEntry("娱乐", "娱乐"),
        // 人情礼物
        expenseEntry("人情礼物", "人情礼物"),
        expenseEntry("结婚礼金", "人情礼物"),
        expenseEntry("随份子", "人情礼物"),
        expenseEntry("份子钱", "人情礼物"),
        expenseEntry("发红包", "人情礼物"),
        expenseEntry("礼金", "人情礼物"),
        expenseEntry("礼物", "人情礼物"),
        expenseEntry("送礼", "人情礼物"),
        expenseEntry("红包", "人情礼物"),
        expenseEntry("请客", "人情礼物"),
        expenseEntry("孝敬", "人情礼物"),
        expenseEntry("人情", "人情礼物"),
        // 购物 (includes daily goods & convenience stores)
        expenseEntry("生活用品", "购物"),
        expenseEntry("日用品", "购物"),
        expenseEntry("洗衣液", "购物"),
        expenseEntry("洗发水", "购物"),
        expenseEntry("沐浴露", "购物"),
        expenseEntry("垃圾袋", "购物"),
        expenseEntry("便利店", "购物"),
        expenseEntry("拼多多", "购物"),
        expenseEntry("优衣库", "购物"),
        expenseEntry("化妆品", "购物"),
        expenseEntry("护肤品", "购物"),
        expenseEntry("买衣服", "购物"),
        expenseEntry("7-eleven", "购物"),
        expenseEntry("7-11", "购物"),
        expenseEntry("711", "购物"),
        expenseEntry("淘宝", "购物"),
        expenseEntry("京东", "购物"),
        expenseEntry("天猫", "购物"),
        expenseEntry("衣服", "购物"),
        expenseEntry("鞋子", "购物"),
        expenseEntry("裤子", "购物"),
        expenseEntry("数码", "购物"),
        expenseEntry("耳机", "购物"),
        expenseEntry("键盘", "购物"),
        expenseEntry("手机", "购物"),
        expenseEntry("网购", "购物"),
        expenseEntry("购物", "购物"),
        expenseEntry("商场", "购物"),
        expenseEntry("快递", "购物"),
        expenseEntry("运费", "购物"),
        expenseEntry("纸巾", "购物"),
        expenseEntry("牙膏", "购物"),
        expenseEntry("牙刷", "购物"),
        expenseEntry("罗森", "购物"),
        expenseEntry("全家", "购物"),
        expenseEntry("超市", "购物"),
        expenseEntry("日用", "购物"),
        // 其他支出
        expenseEntry("其他支出", "其他支出"),
        expenseEntry("剪头发", "其他支出"),
        expenseEntry("理发", "其他支出"),
        expenseEntry("杂费", "其他支出"),
        expenseEntry("杂项", "其他支出"),
    )

    val INCOME_ENTRIES: List<DefaultDictionaryEntry> = listOf(
        incomeEntry("发工资", "工资"),
        incomeEntry("工资", "工资"),
        incomeEntry("发薪", "工资"),
        incomeEntry("薪水", "工资"),
        incomeEntry("薪资", "工资"),
        incomeEntry("月薪", "工资"),
        incomeEntry("底薪", "工资"),
        incomeEntry("年终奖", "奖金"),
        incomeEntry("绩效奖", "奖金"),
        incomeEntry("发奖金", "奖金"),
        incomeEntry("奖金", "奖金"),
        incomeEntry("绩效", "奖金"),
        incomeEntry("提成", "奖金"),
        incomeEntry("补贴", "奖金"),
        incomeEntry("津贴", "奖金"),
        incomeEntry("过节费", "奖金"),
        incomeEntry("理财收益", "理财收益"),
        incomeEntry("基金收益", "理财收益"),
        incomeEntry("股票收益", "理财收益"),
        incomeEntry("余额宝收益", "理财收益"),
        incomeEntry("理财", "理财收益"),
        incomeEntry("分红", "理财收益"),
        incomeEntry("股息", "理财收益"),
        incomeEntry("利息", "理财收益"),
        incomeEntry("收益", "理财收益"),
        incomeEntry("兼职副业", "兼职副业"),
        incomeEntry("兼职报酬", "兼职副业"),
        incomeEntry("兼职", "兼职副业"),
        incomeEntry("副业", "兼职副业"),
        incomeEntry("外快", "兼职副业"),
        incomeEntry("稿费", "兼职副业"),
        incomeEntry("私活", "兼职副业"),
        incomeEntry("劳务费", "兼职副业"),
        incomeEntry("咨询费", "兼职副业"),
        incomeEntry("红包收入", "红包"),
        incomeEntry("收到红包", "红包"),
        incomeEntry("收红包", "红包"),
        incomeEntry("抢红包", "红包"),
        incomeEntry("红包", "红包"),
        incomeEntry("报销", "其他收入"),
        incomeEntry("其他收入", "其他收入"),
        incomeEntry("卖出", "其他收入"),
        incomeEntry("收款", "其他收入"),
        incomeEntry("收房租", "其他收入"),
        incomeEntry("房租收入", "其他收入"),
        incomeEntry("收租", "其他收入"),
        incomeEntry("返现", "其他收入"),
        incomeEntry("中奖", "其他收入"),
        incomeEntry("收到", "其他收入"),
        incomeEntry("入账", "其他收入"),
        incomeEntry("进账", "其他收入"),
        incomeEntry("赚了", "其他收入"),
        incomeEntry("收入", "其他收入"),
    )

    private val NORMALIZED_EXPENSE_ENTRIES: List<Pair<String, DefaultDictionaryEntry>> =
        EXPENSE_ENTRIES.map { CorrectionPatternNormalizer.normalize(it.keyword) to it }

    private val NORMALIZED_INCOME_ENTRIES: List<Pair<String, DefaultDictionaryEntry>> =
        INCOME_ENTRIES.map { CorrectionPatternNormalizer.normalize(it.keyword) to it }

    /**
     * Finds the first matching built-in dictionary entry for the given normalized search texts
     * and [transactionType]. Returns null for internal transfers or when no entry matches.
     */
    fun match(
        normalizedSearchTexts: List<String>,
        transactionType: TransactionType?,
    ): DefaultDictionaryEntry? {
        if (normalizedSearchTexts.isEmpty()) return null
        val candidateLists = selectCandidateLists(transactionType)
        for (entries in candidateLists) {
            val found = findFirstMatch(entries, normalizedSearchTexts)
            if (found != null) return found
        }
        return null
    }

    private fun selectCandidateLists(
        transactionType: TransactionType?,
    ): List<List<Pair<String, DefaultDictionaryEntry>>> = when (transactionType) {
        TransactionType.EXPENSE, TransactionType.REFUND -> listOf(NORMALIZED_EXPENSE_ENTRIES)
        TransactionType.INCOME -> listOf(NORMALIZED_INCOME_ENTRIES)
        null -> listOf(NORMALIZED_EXPENSE_ENTRIES, NORMALIZED_INCOME_ENTRIES)
        TransactionType.TRANSFER,
        TransactionType.DEBT_REPAYMENT,
        TransactionType.BALANCE_ADJUSTMENT,
        -> emptyList()
    }

    private fun findFirstMatch(
        entries: List<Pair<String, DefaultDictionaryEntry>>,
        normalizedSearchTexts: List<String>,
    ): DefaultDictionaryEntry? {
        for ((normalizedKeyword, entry) in entries) {
            if (normalizedKeyword.isEmpty()) continue
            if (normalizedSearchTexts.any { CorrectionPatternNormalizer.containsPattern(it, normalizedKeyword) }) {
                return entry
            }
        }
        return null
    }

    private fun expenseEntry(keyword: String, categoryName: String): DefaultDictionaryEntry =
        DefaultDictionaryEntry(keyword = keyword, categoryName = categoryName, categoryType = CategoryType.EXPENSE)

    private fun incomeEntry(keyword: String, categoryName: String): DefaultDictionaryEntry =
        DefaultDictionaryEntry(keyword = keyword, categoryName = categoryName, categoryType = CategoryType.INCOME)
}
