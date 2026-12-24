package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExpenseParserEdgeCasesTest {
    private val parser = ChatExpenseParser()
    private val refDate = LocalDate.of(2026, 5, 14) // Thursday

    @Test
    fun parsesRelativeDaysTodayYesterdayDayBeforeAndThreeDaysAgo() {
        assertEquals(refDate, parser.parse("今日早饭 12", refDate).items.single().localDate)
        assertEquals(refDate.minusDays(1), parser.parse("昨日晚饭 45", refDate).items.single().localDate)
        assertEquals(refDate.minusDays(2), parser.parse("前天地铁 6", refDate).items.single().localDate)
        assertEquals(refDate.minusDays(3), parser.parse("大前天咖啡 22", refDate).items.single().localDate)
    }

    @Test
    fun parsesRelativeWeekdaysLastWeekAndThisWeek() {
        // refDate = 2026-05-14 (Thu); Monday of this week = 2026-05-11
        assertEquals(LocalDate.of(2026, 5, 4), parser.parse("上周一午饭 25", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2026, 5, 10), parser.parse("上周日聚餐 180", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2026, 5, 11), parser.parse("本周一打车 20", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2026, 5, 17), parser.parse("本周日看电影 49", refDate).items.single().localDate)
    }

    @Test
    fun parsesExplicitFullAndShortDatesWithoutMisinterpretingAsAmounts() {
        assertEquals(LocalDate.of(2025, 5, 12), parser.parse("2025-05-12 午饭 28", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2025, 5, 12), parser.parse("2025/5/12 午饭 28", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2025, 5, 12), parser.parse("2025.05.12 午饭 28", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2025, 5, 12), parser.parse("2025年5月12日 午饭 28", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2026, 5, 12), parser.parse("5月12日 午饭 28", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2026, 5, 12), parser.parse("5月12号 午饭 28", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2026, 5, 12), parser.parse("05-12 午饭 28", refDate).items.single().localDate)
        assertEquals(LocalDate.of(2026, 5, 12), parser.parse("5/12 午饭 28", refDate).items.single().localDate)
    }

    @Test
    fun validatesLeapYearDatesAndHandlesInvalidCalendarDatesSafely() {
        val validLeap = parser.parse("2024-02-29 午饭 28", refDate)
        assertEquals(1, validLeap.items.size)
        assertEquals(LocalDate.of(2024, 2, 29), validLeap.items.single().localDate)
        assertEquals(Money(2800L), validLeap.items.single().amount)

        val invalidLeapWithItem = parser.parse("2025-02-29 午饭 28", refDate)
        assertEquals(1, invalidLeapWithItem.items.size)
        assertEquals(refDate, invalidLeapWithItem.items.single().localDate)
        assertEquals(Money(2800L), invalidLeapWithItem.items.single().amount)
        assertEquals("午饭", invalidLeapWithItem.items.single().note)

        val invalidLeapOnly = parser.parse("2025-02-29", refDate)
        assertFalse(invalidLeapOnly.hasItems)
        assertEquals(listOf("2025-02-29"), invalidLeapOnly.unrecognizedSegments)
    }

    @Test
    fun disambiguatesCardLastFourDigitsQuantitiesAndTimesFromAmounts() {
        val cardDigits = parser.parse("买菜 35.5 招行 尾号1234", refDate)
        assertEquals(1, cardDigits.items.size)
        assertEquals(Money(3550L), cardDigits.items.single().amount)
        assertEquals("招行", cardDigits.items.single().accountHint)
        assertEquals(AccountType.BANK_CARD, cardDigits.items.single().accountTypeHint)
        assertEquals("买菜", cardDigits.items.single().note)

        val cups = parser.parse("2杯奶茶36", refDate)
        assertEquals(1, cups.items.size)
        assertEquals(Money(3600L), cups.items.single().amount)
        assertEquals("2杯奶茶", cups.items.single().note)
        assertEquals("奶茶", cups.items.single().merchantHint)

        val weight = parser.parse("3斤苹果 15.8", refDate)
        assertEquals(1, weight.items.size)
        assertEquals(Money(1580L), weight.items.single().amount)

        val box = parser.parse("1箱牛奶 58 微信", refDate)
        assertEquals(1, box.items.size)
        assertEquals(Money(5800L), box.items.single().amount)

        val timeColon = parser.parse("12:30午饭28", refDate)
        assertEquals(1, timeColon.items.size)
        assertEquals(Money(2800L), timeColon.items.single().amount)
        assertEquals("午饭", timeColon.items.single().note)

        val minutes = parser.parse("打车 15分钟 28元", refDate)
        assertEquals(1, minutes.items.size)
        assertEquals(Money(2800L), minutes.items.single().amount)

        val noSpaceAlipay = parser.parse("午饭50支付宝", refDate)
        assertEquals(1, noSpaceAlipay.items.size)
        assertEquals(Money(5000L), noSpaceAlipay.items.single().amount)
        assertEquals("支付宝", noSpaceAlipay.items.single().accountHint)

        val noSpaceMerchant = parser.parse("88盒马 199天猫", refDate)
        assertEquals(2, noSpaceMerchant.items.size)
        assertEquals(Money(8800L), noSpaceMerchant.items[0].amount)
        assertEquals(Money(19900L), noSpaceMerchant.items[1].amount)
    }

    @Test
    fun detectsRefundsExplicitlyAndNeverEmitsBalanceAdjustment() {
        val taobaoRefund = parser.parse("淘宝退款 88.5 支付宝", refDate)
        val item1 = taobaoRefund.items.single()
        assertEquals(TransactionType.REFUND, item1.type)
        assertEquals(Money(8850L), item1.amount)
        assertEquals("支付宝", item1.accountHint)
        assertEquals("购物", item1.categoryHint)

        val receivedRefund = parser.parse("收到退货退款 120 微信", refDate)
        val item2 = receivedRefund.items.single()
        assertEquals(TransactionType.REFUND, item2.type)
        assertEquals(Money(12000L), item2.amount)
        assertNotEquals(TransactionType.BALANCE_ADJUSTMENT, item2.type)
    }

    @Test
    fun disambiguatesReimbursementIncomeVsReimbursableExpense() {
        val companyReimburse = parser.parse("公司报销500", refDate).items.single()
        assertEquals(TransactionType.INCOME, companyReimburse.type)
        assertEquals(Money(50000L), companyReimburse.amount)
        assertEquals("其他收入", companyReimburse.categoryHint)

        val arrivedReimburse = parser.parse("报销到账 320 招行", refDate).items.single()
        assertEquals(TransactionType.INCOME, arrivedReimburse.type)
        assertEquals("其他收入", arrivedReimburse.categoryHint)
        assertEquals("招行", arrivedReimburse.accountHint)

        val mealToReimburse = parser.parse("报销餐费50", refDate).items.single()
        assertEquals(TransactionType.EXPENSE, mealToReimburse.type)
        assertEquals(Money(5000L), mealToReimburse.amount)
        assertEquals("餐饮", mealToReimburse.categoryHint)

        val taxiToReimburse = parser.parse("报销打车 38", refDate).items.single()
        assertEquals(TransactionType.EXPENSE, taxiToReimburse.type)
        assertEquals("交通", taxiToReimburse.categoryHint)
    }

    @Test
    fun detectsDiverseIncomeCategories() {
        val bonus = parser.parse("年终奖 15000 工行", refDate).items.single()
        assertEquals(TransactionType.INCOME, bonus.type)
        assertEquals(Money(1500000L), bonus.amount)
        assertEquals("奖金", bonus.categoryHint)
        assertEquals("工行", bonus.accountHint)
        assertEquals(AccountType.BANK_CARD, bonus.accountTypeHint)

        val dividend = parser.parse("理财收益 125.6 支付宝", refDate).items.single()
        assertEquals(TransactionType.INCOME, dividend.type)
        assertEquals(Money(12560L), dividend.amount)
        assertEquals("理财收益", dividend.categoryHint)

        val redPacket = parser.parse("收到红包 200 微信", refDate).items.single()
        assertEquals(TransactionType.INCOME, redPacket.type)
        assertEquals(Money(20000L), redPacket.amount)
        assertEquals("红包", redPacket.categoryHint)
    }

    @Test
    fun detectsAllAccountTypesAndStripsPrepositions() {
        assertEquals(AccountType.WECHAT, parser.parse("买水 5 wx", refDate).items.single().accountTypeHint)
        assertEquals(AccountType.WECHAT, parser.parse("买菜 20 微信零钱", refDate).items.single().accountTypeHint)
        assertEquals(AccountType.ALIPAY, parser.parse("打车 18 zfb", refDate).items.single().accountTypeHint)
        assertEquals(AccountType.HUABEI, parser.parse("买衣服 299 花呗", refDate).items.single().accountTypeHint)
        assertEquals(AccountType.CREDIT_CARD, parser.parse("酒店 450 广发信用卡", refDate).items.single().accountTypeHint)
        assertEquals(AccountType.CASH, parser.parse("随份子 500 现金", refDate).items.single().accountTypeHint)
        assertEquals(AccountType.BANK_CARD, parser.parse("交房租 2800 建行", refDate).items.single().accountTypeHint)

        val withPrep = parser.parse("用微信在星巴克买拿铁 32", refDate).items.single()
        assertEquals("微信", withPrep.accountHint)
        assertEquals(AccountType.WECHAT, withPrep.accountTypeHint)
        assertEquals("星巴克", withPrep.merchantHint)
        assertEquals("饮品", withPrep.categoryHint)
        assertFalse(withPrep.note.contains("用微信"))
    }

    @Test
    fun mapsAllBuiltInExpenseCategoriesAccurately() {
        assertEquals("买菜", parser.parse("菜市场买菜 28", refDate).items.single().categoryHint)
        assertEquals("饮品", parser.parse("瑞幸咖啡 19.9", refDate).items.single().categoryHint)
        assertEquals("购物", parser.parse("买纸巾 25.8", refDate).items.single().categoryHint)
        assertEquals("娱乐", parser.parse("看电影 49.9", refDate).items.single().categoryHint)
        assertEquals("住房", parser.parse("交房租 2800", refDate).items.single().categoryHint)
        assertEquals("水电通讯", parser.parse("交水电费 180", refDate).items.single().categoryHint)
        assertEquals("医疗", parser.parse("药店买药 45", refDate).items.single().categoryHint)
        assertEquals("学习", parser.parse("买书 68", refDate).items.single().categoryHint)
        assertEquals("水电通讯", parser.parse("充话费 100", refDate).items.single().categoryHint)
        assertEquals("人情礼物", parser.parse("发红包 200", refDate).items.single().categoryHint)
        assertEquals("其他支出", parser.parse("宠物医院 300", refDate).items.single().categoryHint)
        assertEquals("其他支出", parser.parse("杂费 15", refDate).items.single().categoryHint)
    }

    @Test
    fun rejectsEmptyBlankGibberishNoAmountZeroAndNegativeInputs() {
        val empty = parser.parse("", refDate)
        assertFalse(empty.hasItems)
        assertTrue(empty.unrecognizedSegments.isEmpty())

        val blank = parser.parse("   \n\t  ", refDate)
        assertFalse(blank.hasItems)
        assertTrue(blank.unrecognizedSegments.isEmpty())

        val gibberish = parser.parse("asdfghjkl", refDate)
        assertFalse(gibberish.hasItems)
        assertEquals(listOf("asdfghjkl"), gibberish.unrecognizedSegments)

        val noAmount = parser.parse("今天逛街很开心", refDate)
        assertFalse(noAmount.hasItems)
        assertEquals(listOf("今天逛街很开心"), noAmount.unrecognizedSegments)

        assertFalse(parser.parse("买菜 0", refDate).hasItems)
        assertFalse(parser.parse("午餐 0.00", refDate).hasItems)
        assertFalse(parser.parse("停车 0元", refDate).hasItems)
        assertFalse(parser.parse("买菜 -35", refDate).hasItems)
        assertFalse(parser.parse("-28", refDate).hasItems)
        assertFalse(parser.parse("买菜 -35块5", refDate).hasItems)
    }

    @Test
    fun parsesChineseTimeExpressionsWithoutMisparsingAsAmounts() {
        val halfPast = parser.parse("12点半午饭28", refDate)
        assertEquals(1, halfPast.items.size)
        assertEquals(Money(2800L), halfPast.items.single().amount)
        assertEquals("午饭", halfPast.items.single().note)

        val hourMinute = parser.parse("8点30分打车 19", refDate)
        assertEquals(1, hourMinute.items.size)
        assertEquals(Money(1900L), hourMinute.items.single().amount)
        assertEquals("打车", hourMinute.items.single().note)
    }

    @Test
    fun parsesKnownNumericBrandNamesWithoutMisparsingBrandDigits() {
        val store711 = parser.parse("711买矿泉水 6 微信", refDate)
        assertEquals(1, store711.items.size)
        assertEquals(Money(600L), store711.items.single().amount)
        assertEquals("711", store711.items.single().merchantHint)

        val rail = parser.parse("12306买高铁票 358 支付宝", refDate)
        assertEquals(1, rail.items.size)
        assertEquals(Money(35800L), rail.items.single().amount)
        assertEquals("交通", rail.items.single().categoryHint)
        assertEquals("12306", rail.items.single().merchantHint)

        val medicine = parser.parse("999感冒灵 24.5", refDate)
        assertEquals(1, medicine.items.size)
        assertEquals(Money(2450L), medicine.items.single().amount)
        assertEquals("医疗", medicine.items.single().categoryHint)
    }

    @Test
    fun parsesCardLastFourAloneAsBankCardAccountHint() {
        val result = parser.parse("买菜 35.5 尾号8888", refDate)
        assertEquals(1, result.items.size)
        val item = result.items.single()
        assertEquals(Money(3550L), item.amount)
        assertEquals("尾号8888", item.accountHint)
        assertEquals(AccountType.BANK_CARD, item.accountTypeHint)
        assertEquals("买菜", item.note)
    }

    @Test
    fun parsesSubYuanFenFormatsAndRejectsNegativeColloquialAmounts() {
        assertEquals(Money(5L), parser.parse("塑料袋 5分", refDate).items.single().amount)
        assertEquals(Money(85L), parser.parse("买糖 8毛5分", refDate).items.single().amount)
        assertFalse(parser.parse("买糖 -5毛", refDate).hasItems)
        assertFalse(parser.parse("买菜 -12.5元", refDate).hasItems)
    }

    @Test
    fun resetsPropagatedDateAcrossNewlines() {
        val result = parser.parse("昨天午饭28 奶茶15\n打车20", refDate)
        assertEquals(3, result.items.size)
        assertEquals(refDate.minusDays(1), result.items[0].localDate)
        assertEquals(refDate.minusDays(1), result.items[1].localDate)
        assertEquals(refDate, result.items[2].localDate)
        assertEquals("交通", result.items[2].categoryHint)
    }

    @Test
    fun rejectsInvalidNumericAndDateShapesWithoutCrashing() {
        assertFalse(parser.parse("买菜 12.3.4", refDate).hasItems)

        val invalidMonth = parser.parse("2025-13-01 午饭 28", refDate)
        assertEquals(1, invalidMonth.items.size)
        assertEquals(refDate, invalidMonth.items.single().localDate)
        assertEquals(Money(2800L), invalidMonth.items.single().amount)

        val invalidCnLeap = parser.parse("2025年2月29日 午饭 28", refDate)
        assertEquals(1, invalidCnLeap.items.size)
        assertEquals(refDate, invalidCnLeap.items.single().localDate)
        assertEquals(Money(2800L), invalidCnLeap.items.single().amount)

        val invalidShortLeap = parser.parse("02-29 午饭 28", refDate)
        assertEquals(1, invalidShortLeap.items.size)
        assertEquals(refDate, invalidShortLeap.items.single().localDate)
        assertEquals(Money(2800L), invalidShortLeap.items.single().amount)
    }
}
