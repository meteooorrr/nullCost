package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExpenseParserCoreTest {
    private val parser = ChatExpenseParser()
    private val refDate = LocalDate.of(2026, 5, 14) // Thursday

    @Test
    fun parsesVerbatimExampleBuyGroceriesWechat() {
        val result = parser.parse("买菜 35.5 微信", refDate)
        assertEquals(1, result.items.size)
        assertTrue(result.unrecognizedSegments.isEmpty())
        assertEquals("买菜 35.5 微信", result.rawInput)

        val item = result.items.single()
        assertEquals(TransactionType.EXPENSE, item.type)
        assertEquals(Money(3550L), item.amount)
        assertEquals(refDate, item.localDate)
        assertEquals(refDate.toEpochDay(), item.localDateEpochDay)
        assertEquals("微信", item.accountHint)
        assertEquals(AccountType.WECHAT, item.accountTypeHint)
        assertEquals("买菜", item.categoryHint)
        assertEquals("买菜", item.note)
        assertEquals("买菜", item.merchantHint)
        assertTrue(item.confidence in 80..100)
    }

    @Test
    fun parsesVerbatimExampleTwoSpaceSeparatedItems() {
        val result = parser.parse("午饭28 奶茶15", refDate)
        assertEquals(2, result.items.size)
        assertTrue(result.unrecognizedSegments.isEmpty())

        val lunch = result.items[0]
        assertEquals(TransactionType.EXPENSE, lunch.type)
        assertEquals(Money(2800L), lunch.amount)
        assertEquals(refDate, lunch.localDate)
        assertEquals("餐饮", lunch.categoryHint)
        assertEquals("午饭", lunch.note)

        val tea = result.items[1]
        assertEquals(TransactionType.EXPENSE, tea.type)
        assertEquals(Money(1500L), tea.amount)
        assertEquals(refDate, tea.localDate)
        assertEquals("饮品", tea.categoryHint)
        assertEquals("奶茶", tea.note)
    }

    @Test
    fun parsesVerbatimExampleYesterdayTaxi() {
        val result = parser.parse("昨天打车18", refDate)
        assertEquals(1, result.items.size)

        val item = result.items.single()
        assertEquals(TransactionType.EXPENSE, item.type)
        assertEquals(Money(1800L), item.amount)
        assertEquals(refDate.minusDays(1), item.localDate)
        assertEquals("交通", item.categoryHint)
        assertEquals("打车", item.note)
    }

    @Test
    fun parsesVerbatimExampleSalaryCmb() {
        val result = parser.parse("工资 8000 招商", refDate)
        assertEquals(1, result.items.size)

        val item = result.items.single()
        assertEquals(TransactionType.INCOME, item.type)
        assertEquals(Money(800000L), item.amount)
        assertEquals(refDate, item.localDate)
        assertEquals("招商", item.accountHint)
        assertEquals(AccountType.BANK_CARD, item.accountTypeHint)
        assertEquals("工资", item.categoryHint)
        assertEquals("工资", item.note)
    }

    @Test
    fun parsesMultiLineMixedExpenseAndIncomeWithSharedDatePrefix() {
        val input = "昨天午饭28 奶茶15\n今天收到兼职报酬 500 支付宝"
        val result = parser.parse(input, refDate)
        assertEquals(3, result.items.size)
        assertTrue(result.unrecognizedSegments.isEmpty())

        assertEquals(refDate.minusDays(1), result.items[0].localDate)
        assertEquals(Money(2800L), result.items[0].amount)
        assertEquals("午饭", result.items[0].note)

        assertEquals(refDate.minusDays(1), result.items[1].localDate)
        assertEquals(Money(1500L), result.items[1].amount)
        assertEquals("奶茶", result.items[1].note)

        val freelance = result.items[2]
        assertEquals(TransactionType.INCOME, freelance.type)
        assertEquals(Money(50000L), freelance.amount)
        assertEquals(refDate, freelance.localDate)
        assertEquals("支付宝", freelance.accountHint)
        assertEquals(AccountType.ALIPAY, freelance.accountTypeHint)
        assertEquals("兼职副业", freelance.categoryHint)
    }

    @Test
    fun explicitDateOnLaterItemOverridesSharedPrefixDate() {
        val result = parser.parse("昨天打车18 今天午饭25", refDate)
        assertEquals(2, result.items.size)

        assertEquals(refDate.minusDays(1), result.items[0].localDate)
        assertEquals(Money(1800L), result.items[0].amount)
        assertEquals("交通", result.items[0].categoryHint)

        assertEquals(refDate, result.items[1].localDate)
        assertEquals(Money(2500L), result.items[1].amount)
        assertEquals("餐饮", result.items[1].categoryHint)
    }

    @Test
    fun parsesCommaSemicolonChineseCommaAndThousandsSeparatorWithoutCorruptingNumbers() {
        val result = parser.parse("买菜 1,200.50, 奶茶 15；打车 22、停车 10", refDate)
        assertEquals(4, result.items.size)
        assertEquals(Money(120050L), result.items[0].amount)
        assertEquals(Money(1500L), result.items[1].amount)
        assertEquals(Money(2200L), result.items[2].amount)
        assertEquals(Money(1000L), result.items[3].amount)
    }

    @Test
    fun parsesMultiItemWithTrailingAndLeadingAccounts() {
        val trailing = parser.parse("午饭 28 微信 奶茶 15 支付宝", refDate)
        assertEquals(2, trailing.items.size)
        assertEquals("微信", trailing.items[0].accountHint)
        assertEquals(Money(2800L), trailing.items[0].amount)
        assertEquals("支付宝", trailing.items[1].accountHint)
        assertEquals(Money(1500L), trailing.items[1].amount)

        val leading = parser.parse("微信 午饭 28 支付宝 奶茶 15", refDate)
        assertEquals(2, leading.items.size)
        assertEquals("微信", leading.items[0].accountHint)
        assertEquals("支付宝", leading.items[1].accountHint)
    }

    @Test
    fun parsesAmountFirstMultiItemAndStandaloneDateHeader() {
        val amountFirst = parser.parse("28 午饭 15 奶茶", refDate)
        assertEquals(2, amountFirst.items.size)
        assertEquals(Money(2800L), amountFirst.items[0].amount)
        assertEquals("午饭", amountFirst.items[0].note)
        assertEquals(Money(1500L), amountFirst.items[1].amount)
        assertEquals("奶茶", amountFirst.items[1].note)

        val withHeader = parser.parse("昨天，午饭28，奶茶15", refDate)
        assertEquals(2, withHeader.items.size)
        assertTrue(withHeader.unrecognizedSegments.isEmpty())
        assertEquals(refDate.minusDays(1), withHeader.items[0].localDate)
        assertEquals(refDate.minusDays(1), withHeader.items[1].localDate)
    }

    @Test
    fun parsesColloquialChineseMoneyUnitsAccurately() {
        assertEquals(Money(3550L), parser.parse("买菜 35块5 微信", refDate).items.single().amount)
        assertEquals(Money(3550L), parser.parse("买菜 35块5毛", refDate).items.single().amount)
        assertEquals(Money(3500L), parser.parse("买菜 35元", refDate).items.single().amount)
        assertEquals(Money(50L), parser.parse("停车 5毛", refDate).items.single().amount)
        assertEquals(Money(80L), parser.parse("公交 8角", refDate).items.single().amount)
        assertEquals(Money(1285L), parser.parse("零食 12块8角5分", refDate).items.single().amount)
        assertEquals(Money(1205L), parser.parse("水果 12块零5分", refDate).items.single().amount)
        assertEquals(Money(10000L), parser.parse("理发 100块钱", refDate).items.single().amount)
    }

    @Test
    fun parsesCurrencyPrefixedAndDecimalYuanFormats() {
        val grouped = parser.parse("淘宝网购 ¥1,234.50 支付宝", refDate)
        assertEquals(Money(123450L), grouped.items.single().amount)
        assertEquals("购物", grouped.items.single().categoryHint)

        val fullWidthYen = parser.parse("游戏充值 ￥120 招行信用卡", refDate)
        assertEquals(Money(12000L), fullWidthYen.items.single().amount)
        assertEquals("招行信用卡", fullWidthYen.items.single().accountHint)
        assertEquals(AccountType.CREDIT_CARD, fullWidthYen.items.single().accountTypeHint)

        assertEquals(Money(1234L), parser.parse("外卖 12.34元", refDate).items.single().amount)
        assertEquals(Money(80L), parser.parse("矿泉水 0.8", refDate).items.single().amount)
    }

    @Test
    fun rejectsMoreThanTwoDecimalPlacesAndLongOverflowGracefully() {
        val threeDecimals = parser.parse("买菜 12.345", refDate)
        assertFalse(threeDecimals.hasItems)
        assertEquals(listOf("买菜 12.345"), threeDecimals.unrecognizedSegments)

        val threeDecimalsUnit = parser.parse("买菜 12.345元", refDate)
        assertFalse(threeDecimalsUnit.hasItems)

        val overflowDecimal = parser.parse("买菜 999999999999999999999", refDate)
        assertFalse(overflowDecimal.hasItems)
        assertEquals(1, overflowDecimal.unrecognizedSegments.size)

        val overflowColloquial = parser.parse("买菜 9999999999999999999元", refDate)
        assertFalse(overflowColloquial.hasItems)
    }

    @Test
    fun preservesMixedValidItemsAndUnrecognizedSegments() {
        val result = parser.parse("午饭28，今天天气真好，奶茶15", refDate)
        assertEquals(2, result.items.size)
        assertEquals(Money(2800L), result.items[0].amount)
        assertEquals(Money(1500L), result.items[1].amount)
        assertEquals(listOf("今天天气真好"), result.unrecognizedSegments)
    }

    @Test
    fun parsesConjunctionSeparatedItemsAndFullWidthDigits() {
        val conj = parser.parse("午饭28和奶茶15", refDate)
        assertEquals(2, conj.items.size)
        assertEquals("午饭", conj.items[0].note)
        assertEquals("奶茶", conj.items[1].note)

        val fullWidth = parser.parse("买菜　３５．５　微信", refDate)
        assertEquals(1, fullWidth.items.size)
        assertEquals(Money(3550L), fullWidth.items.single().amount)
        assertEquals("微信", fullWidth.items.single().accountHint)
    }

    @Test
    fun parsesBareAmountWithLowerConfidenceAndNullHints() {
        val result = parser.parse("50", refDate)
        assertEquals(1, result.items.size)
        val item = result.items.single()
        assertEquals(TransactionType.EXPENSE, item.type)
        assertEquals(Money(5000L), item.amount)
        assertEquals("", item.note)
        assertNull(item.categoryHint)
        assertNull(item.accountHint)
        assertNull(item.merchantHint)
        assertTrue(item.confidence in 40..70)
    }
}
