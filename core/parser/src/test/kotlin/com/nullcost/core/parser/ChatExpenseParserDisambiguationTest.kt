package com.nullcost.core.parser

import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExpenseParserDisambiguationTest {
    private val parser = ChatExpenseParser()
    private val refDate = LocalDate.of(2026, 5, 14) // Thursday

    @Test
    fun allClassifierRulesEmitOnlyCanonicalDefaultCategorySeedNames() {
        val expectedExpense = setOf(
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
        val expectedIncome = setOf(
            "工资",
            "奖金",
            "兼职副业",
            "理财收益",
            "红包",
            "其他收入",
        )

        assertEquals(expectedExpense, ChatClassifier.CANONICAL_EXPENSE_CATEGORIES)
        assertEquals(expectedIncome, ChatClassifier.CANONICAL_INCOME_CATEGORIES)

        for (rule in ChatClassifier.EXPENSE_CATEGORY_RULES) {
            assertTrue(
                "Non-canonical expense category '${rule.categoryHint}' for keyword '${rule.keyword}'",
                rule.categoryHint in expectedExpense,
            )
        }
        for (rule in ChatClassifier.INCOME_CATEGORY_RULES) {
            assertTrue(
                "Non-canonical income category '${rule.categoryHint}' for keyword '${rule.keyword}'",
                rule.categoryHint in expectedIncome,
            )
        }
    }

    @Test
    fun masksBareChineseHourExpressionsWithoutBreakingNonTimePhrases() {
        val noonLunch = parser.parse("中午12点午饭28", refDate)
        assertEquals(1, noonLunch.items.size)
        assertEquals(Money(2800L), noonLunch.items.single().amount)
        assertEquals("餐饮", noonLunch.items.single().categoryHint)
        assertEquals("午饭", noonLunch.items.single().note)

        val eveningTaxi = parser.parse("晚上8点打车20", refDate)
        assertEquals(1, eveningTaxi.items.size)
        assertEquals(Money(2000L), eveningTaxi.items.single().amount)
        assertEquals("交通", eveningTaxi.items.single().categoryHint)
        assertEquals("打车", eveningTaxi.items.single().note)

        val exactHour = parser.parse("12点整午饭28", refDate)
        assertEquals(1, exactHour.items.size)
        assertEquals(Money(2800L), exactHour.items.single().amount)
        assertEquals("午饭", exactHour.items.single().note)

        val oClock = parser.parse("12点钟午饭28", refDate)
        assertEquals(1, oClock.items.size)
        assertEquals(Money(2800L), oClock.items.single().amount)
        assertEquals("午饭", oClock.items.single().note)

        val orderingFood = parser.parse("点餐 32", refDate)
        assertEquals(1, orderingFood.items.size)
        assertEquals(Money(3200L), orderingFood.items.single().amount)
    }

    @Test
    fun recognizesSevenElevenAsConvenienceStoreBrandUnlessDateHeader() {
        val buyWater = parser.parse("7-11 买水 6", refDate)
        assertEquals(1, buyWater.items.size)
        assertEquals(Money(600L), buyWater.items.single().amount)
        assertEquals(refDate, buyWater.items.single().localDate)
        assertEquals("7-11", buyWater.items.single().merchantHint)
        assertEquals("饮品", buyWater.items.single().categoryHint)
        assertTrue(buyWater.items.single().note.contains("7-11"))

        val coffee = parser.parse("7-11咖啡 15", refDate)
        assertEquals(1, coffee.items.size)
        assertEquals(Money(1500L), coffee.items.single().amount)
        assertEquals(refDate, coffee.items.single().localDate)
        assertEquals("7-11", coffee.items.single().merchantHint)
        assertEquals("饮品", coffee.items.single().categoryHint)
        assertTrue(coffee.items.single().note.contains("7-11"))

        val storeSpend = parser.parse("去7-11花了18", refDate)
        assertEquals(1, storeSpend.items.size)
        assertEquals(Money(1800L), storeSpend.items.single().amount)
        assertEquals(refDate, storeSpend.items.single().localDate)
        assertEquals("7-11", storeSpend.items.single().merchantHint)
        assertEquals("购物", storeSpend.items.single().categoryHint)
        assertTrue(storeSpend.items.single().note.contains("7-11"))

        val explicitJuly11 = parser.parse("07-11 午饭 28", refDate)
        assertEquals(LocalDate.of(2026, 7, 11), explicitJuly11.items.single().localDate)

        val headerJuly11 = parser.parse("7-11，午饭28", refDate)
        assertEquals(1, headerJuly11.items.size)
        assertEquals(LocalDate.of(2026, 7, 11), headerJuly11.items.single().localDate)
        assertEquals(Money(2800L), headerJuly11.items.single().amount)
    }

    @Test
    fun masksHeadcountPeopleQuantitiesWithoutSplittingBogusAmounts() {
        val twoPeople = parser.parse("2个人吃饭 120", refDate)
        assertEquals(1, twoPeople.items.size)
        assertEquals(TransactionType.EXPENSE, twoPeople.items.single().type)
        assertEquals(Money(12000L), twoPeople.items.single().amount)
        assertEquals("餐饮", twoPeople.items.single().categoryHint)
        assertEquals("2个人吃饭", twoPeople.items.single().note)
        assertEquals("吃饭", twoPeople.items.single().merchantHint)

        val threePeople = parser.parse("3个人聚餐 300", refDate)
        assertEquals(1, threePeople.items.size)
        assertEquals(Money(30000L), threePeople.items.single().amount)
        assertEquals("餐饮", threePeople.items.single().categoryHint)
        assertEquals("3个人聚餐", threePeople.items.single().note)
        assertEquals("聚餐", threePeople.items.single().merchantHint)
    }

    @Test
    fun colloquialAmountDoesNotSwallowAdjacentMaskedQuantityOrTimeDigits() {
        val adjacentQuantity = parser.parse("买菜35块5毛2杯奶茶36", refDate)
        assertEquals(2, adjacentQuantity.items.size)
        assertEquals(Money(3550L), adjacentQuantity.items[0].amount)
        assertEquals("买菜", adjacentQuantity.items[0].categoryHint)
        assertEquals("买菜", adjacentQuantity.items[0].note)
        assertEquals(Money(3600L), adjacentQuantity.items[1].amount)
        assertEquals("饮品", adjacentQuantity.items[1].categoryHint)
        assertEquals("2杯奶茶", adjacentQuantity.items[1].note)

        val adjacentTime = parser.parse("买菜35块5毛12:30午饭28", refDate)
        assertEquals(2, adjacentTime.items.size)
        assertEquals(Money(3550L), adjacentTime.items[0].amount)
        assertEquals("买菜", adjacentTime.items[0].categoryHint)
        assertEquals(Money(2800L), adjacentTime.items[1].amount)
        assertEquals("餐饮", adjacentTime.items[1].categoryHint)
        assertEquals("午饭", adjacentTime.items[1].note)
    }

    @Test
    fun doesNotFalselyMaskRiceNoodlesOrBilliardsAsUnits() {
        val riceNoodles = parser.parse("15米线", refDate)
        assertEquals(1, riceNoodles.items.size)
        assertEquals(Money(1500L), riceNoodles.items.single().amount)
        assertEquals("餐饮", riceNoodles.items.single().categoryHint)
        assertEquals("米线", riceNoodles.items.single().note)

        val billiards = parser.parse("30台球", refDate)
        assertEquals(1, billiards.items.size)
        assertEquals(Money(3000L), billiards.items.single().amount)
        assertEquals("娱乐", billiards.items.single().categoryHint)
        assertEquals("台球", billiards.items.single().note)

        val distance = parser.parse("打车 500米 12元", refDate)
        assertEquals(1, distance.items.size)
        assertEquals(Money(1200L), distance.items.single().amount)

        val devices = parser.parse("买2台风扇 200", refDate)
        assertEquals(1, devices.items.size)
        assertEquals(Money(20000L), devices.items.single().amount)
    }
}
