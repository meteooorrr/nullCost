package com.nullcost.core.parser

import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryCorrectionMatchingTest {
    private val engine = CategoryCorrectionEngine()

    private val sampleCategories = listOf(
        Category(id = 1L, name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE06D53L),
        Category(id = 2L, name = "买菜", type = CategoryType.EXPENSE, iconKey = "groceries", colorArgb = 0xFF4CAF7DL),
        Category(id = 3L, name = "饮品", type = CategoryType.EXPENSE, iconKey = "coffee", colorArgb = 0xFFA1785CL),
        Category(id = 4L, name = "交通", type = CategoryType.EXPENSE, iconKey = "transport", colorArgb = 0xFF4A8FE7L),
        Category(id = 5L, name = "购物", type = CategoryType.EXPENSE, iconKey = "shopping", colorArgb = 0xFFE57399L),
        Category(id = 8L, name = "娱乐", type = CategoryType.EXPENSE, iconKey = "entertainment", colorArgb = 0xFF9C72D8L),
        Category(id = 12L, name = "其他支出", type = CategoryType.EXPENSE, iconKey = "other", colorArgb = 0xFF607D8BL),
        Category(id = 21L, name = "工资", type = CategoryType.INCOME, iconKey = "salary", colorArgb = 0xFF1F8A70L),
        Category(id = 25L, name = "红包", type = CategoryType.INCOME, iconKey = "red_packet", colorArgb = 0xFFD9534FL),
        Category(id = 26L, name = "其他收入", type = CategoryType.INCOME, iconKey = "other", colorArgb = 0xFF607D8BL),
        Category(id = 101L, name = "办公招待", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFF4A8FE7L),
        Category(
            id = 102L,
            name = "已停用分类",
            type = CategoryType.EXPENSE,
            iconKey = "other",
            colorArgb = 0xFF607D8BL,
            archived = true,
        ),
    )

    @Test
    fun builtInDictionaryAlignsExactlyWithAllEighteenCanonicalCategories() {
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

        assertEquals(12, DefaultCategoryDictionary.CANONICAL_EXPENSE_CATEGORIES.size)
        assertEquals(6, DefaultCategoryDictionary.CANONICAL_INCOME_CATEGORIES.size)
        assertEquals(18, DefaultCategoryDictionary.ALL_CANONICAL_CATEGORIES.size)
        assertEquals(expectedExpense, DefaultCategoryDictionary.CANONICAL_EXPENSE_CATEGORIES)
        assertEquals(expectedIncome, DefaultCategoryDictionary.CANONICAL_INCOME_CATEGORIES)

        for (entry in DefaultCategoryDictionary.EXPENSE_ENTRIES) {
            assertEquals(CategoryType.EXPENSE, entry.categoryType)
            assertTrue(
                "Unexpected expense category '${entry.categoryName}'",
                entry.categoryName in expectedExpense,
            )
        }
        for (entry in DefaultCategoryDictionary.INCOME_ENTRIES) {
            assertEquals(CategoryType.INCOME, entry.categoryType)
            assertTrue(
                "Unexpected income category '${entry.categoryName}'",
                entry.categoryName in expectedIncome,
            )
        }
    }

    @Test
    fun normalizesFullWidthWhitespacePunctuationAndCaseConsistently() {
        assertEquals("starbucks", CorrectionPatternNormalizer.normalize("  STARBUCKS  "))
        assertEquals("starbucks", CorrectionPatternNormalizer.normalize("Ｓｔａｒｂｕｃｋｓ!!"))
        assertEquals("starbucks coffee", CorrectionPatternNormalizer.normalize("Starbucks\u3000  Coffee"))
        assertEquals("ktv", CorrectionPatternNormalizer.normalize("  KTV！！ "))
        assertEquals("7-11", CorrectionPatternNormalizer.normalize("７－１１"))
        assertEquals("7-11 中关村店", CorrectionPatternNormalizer.normalize("7-11（中关村店）"))
        assertEquals("85度c", CorrectionPatternNormalizer.normalize("85°C"))
        assertEquals("85度c", CorrectionPatternNormalizer.normalize("85℃"))
        assertEquals("85度c", CorrectionPatternNormalizer.normalize("85度C"))
        assertEquals("361度", CorrectionPatternNormalizer.normalize("361°"))
        assertEquals("星巴克 北京", CorrectionPatternNormalizer.normalize("星巴克·北京"))
        assertEquals("", CorrectionPatternNormalizer.normalize("   ---!!!   "))

        assertTrue(CorrectionPatternNormalizer.isValidPattern("7-11"))
        assertTrue(CorrectionPatternNormalizer.isValidPattern("ktv"))
        assertTrue(CorrectionPatternNormalizer.isValidPattern("starbucks"))
        assertFalse(CorrectionPatternNormalizer.isValidPattern(""))
        assertFalse(CorrectionPatternNormalizer.isValidPattern("a"))
        assertFalse(CorrectionPatternNormalizer.isValidPattern("吃"))
        assertFalse(CorrectionPatternNormalizer.isValidPattern("12345"))
        assertFalse(CorrectionPatternNormalizer.isValidPattern("2026-05-14"))
    }

    @Test
    fun matchesExactUserMerchantWithNormalizationAndOverridesBuiltInDefault() {
        val rules = listOf(
            CorrectionRule(
                id = 10L,
                pattern = "Starbucks",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 101L,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = true,
                hitCount = 1,
                updatedAtEpochMillis = 1000L,
            ),
        )

        val match = engine.match(
            request = CategoryCorrectionRequest(
                merchant = "  ＳＴＡＲＢＵＣＫＳ ",
                note = "买拿铁咖啡",
                transactionType = TransactionType.EXPENSE,
            ),
            rules = rules,
            availableCategories = sampleCategories,
        )

        assertNotNull(match)
        assertEquals(101L, match!!.categoryId)
        assertEquals("办公招待", match.categoryName)
        assertEquals(CategoryMatchSource.USER_MERCHANT, match.source)
        assertEquals(CorrectionMatchType.MERCHANT, match.matchType)
        assertEquals("starbucks", match.matchedPattern)
        assertEquals(10L, match.matchedRule?.id)
        assertTrue(match.isUserRule)
    }

    @Test
    fun userMerchantStrictlyOutranksLongerAndHigherHitUserKeyword() {
        val rules = listOf(
            CorrectionRule(
                id = 1L,
                pattern = "星巴克",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 101L,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = true,
                hitCount = 1,
                updatedAtEpochMillis = 100L,
            ),
            CorrectionRule(
                id = 2L,
                pattern = "星巴克大杯生椰拿铁",
                matchType = CorrectionMatchType.KEYWORD,
                targetCategoryId = 3L,
                targetTransactionType = TransactionType.EXPENSE,
                isUserDefined = true,
                hitCount = 99,
                updatedAtEpochMillis = 9999L,
            ),
        )

        val match = engine.match(
            request = CategoryCorrectionRequest(
                merchant = "星巴克",
                note = "星巴克大杯生椰拿铁",
                transactionType = TransactionType.EXPENSE,
            ),
            rules = rules,
            availableCategories = sampleCategories,
        )

        assertNotNull(match)
        assertEquals(CategoryMatchSource.USER_MERCHANT, match!!.source)
        assertEquals(101L, match.categoryId)
        assertEquals(1L, match.matchedRule?.id)
    }

    @Test
    fun userKeywordOverridesBuiltInDefaultAndPresetRules() {
        val rules = listOf(
            CorrectionRule(
                id = 1L,
                pattern = "7-11",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 5L,
                isUserDefined = false,
                hitCount = 50,
            ),
            CorrectionRule(
                id = 2L,
                pattern = "7-11",
                matchType = CorrectionMatchType.KEYWORD,
                targetCategoryId = 101L,
                isUserDefined = true,
                hitCount = 1,
            ),
        )

        val match = engine.match(
            request = CategoryCorrectionRequest(
                merchant = "7-11",
                note = "7-11 买水",
                transactionType = TransactionType.EXPENSE,
            ),
            rules = rules,
            availableCategories = sampleCategories,
        )

        assertNotNull(match)
        assertEquals(CategoryMatchSource.USER_KEYWORD, match!!.source)
        assertEquals(101L, match.categoryId)
        assertEquals("7-11", match.matchedPattern)
    }

    @Test
    fun resolvesUserKeywordConflictsDeterministicallyByLengthHitCountRecencyAndId() {
        // 1. Longer/more specific pattern wins over shorter pattern even with lower hitCount
        val lengthConflict = listOf(
            keywordRule(id = 1L, pattern = "咖啡", categoryId = 3L, hitCount = 50, updatedAt = 5000L),
            keywordRule(id = 2L, pattern = "瑞幸咖啡", categoryId = 101L, hitCount = 1, updatedAt = 1000L),
        )
        val lengthWinner = engine.match(
            CategoryCorrectionRequest(note = "瑞幸咖啡", transactionType = TransactionType.EXPENSE),
            rules = lengthConflict,
        )
        assertEquals(101L, lengthWinner?.categoryId)
        assertEquals(2L, lengthWinner?.matchedRule?.id)

        // 2. Equal length -> higher hitCount wins over newer timestamp
        val hitConflict = listOf(
            keywordRule(id = 3L, pattern = "团建", categoryId = 1L, hitCount = 2, updatedAt = 9000L),
            keywordRule(id = 4L, pattern = "聚餐", categoryId = 101L, hitCount = 8, updatedAt = 1000L),
        )
        val hitWinner = engine.match(
            CategoryCorrectionRequest(note = "公司团建聚餐", transactionType = TransactionType.EXPENSE),
            rules = hitConflict,
        )
        assertEquals(101L, hitWinner?.categoryId)
        assertEquals(4L, hitWinner?.matchedRule?.id)

        // 3. Equal length & hitCount -> newer updatedAtEpochMillis wins
        val recencyConflict = listOf(
            keywordRule(id = 5L, pattern = "团建", categoryId = 1L, hitCount = 4, updatedAt = 1000L),
            keywordRule(id = 6L, pattern = "聚餐", categoryId = 101L, hitCount = 4, updatedAt = 2000L),
        )
        val recencyWinner = engine.match(
            CategoryCorrectionRequest(note = "公司团建聚餐", transactionType = TransactionType.EXPENSE),
            rules = recencyConflict,
        )
        assertEquals(101L, recencyWinner?.categoryId)
        assertEquals(6L, recencyWinner?.matchedRule?.id)

        // 4. Full tie -> lexicographical pattern / id deterministic tie-break
        val fullTie = listOf(
            keywordRule(id = 9L, pattern = "bb", categoryId = 5L, hitCount = 3, updatedAt = 2000L),
            keywordRule(id = 8L, pattern = "aa", categoryId = 1L, hitCount = 3, updatedAt = 2000L),
        )
        val tieWinner = engine.match(
            CategoryCorrectionRequest(note = "aa bb", transactionType = TransactionType.EXPENSE),
            rules = fullTie,
        )
        assertEquals(1L, tieWinner?.categoryId)
        assertEquals(8L, tieWinner?.matchedRule?.id)
    }

    @Test
    fun enforcesIncomeExpenseGenericAndInternalTransferConstraints() {
        val rules = listOf(
            CorrectionRule(
                id = 1L,
                pattern = "公司发放",
                matchType = CorrectionMatchType.KEYWORD,
                targetCategoryId = 21L,
                targetTransactionType = TransactionType.INCOME,
            ),
            CorrectionRule(
                id = 5L,
                pattern = "通用标签",
                matchType = CorrectionMatchType.KEYWORD,
                targetCategoryId = 101L,
                targetTransactionType = null,
            ),
        )

        assertNull(
            engine.match(
                CategoryCorrectionRequest(note = "公司发放", transactionType = TransactionType.EXPENSE),
                rules = rules,
            ),
        )
        assertEquals(
            21L,
            engine.match(
                CategoryCorrectionRequest(note = "公司发放", transactionType = TransactionType.INCOME),
                rules = rules,
            )?.categoryId,
        )
        assertEquals(
            101L,
            engine.match(
                CategoryCorrectionRequest(note = "通用标签", transactionType = TransactionType.EXPENSE),
                rules = rules,
            )?.categoryId,
        )
        assertEquals(
            101L,
            engine.match(
                CategoryCorrectionRequest(note = "通用标签", transactionType = TransactionType.INCOME),
                rules = rules,
            )?.categoryId,
        )
        assertNull(
            engine.match(
                CategoryCorrectionRequest(note = "星巴克", transactionType = TransactionType.TRANSFER),
            ),
        )
    }

    @Test
    fun matchesRefundAndExpenseBidirectionallyWithDefensiveExactTypePreference() {
        // Note: Room's unique index (matchType, pattern, isUserDefined) prevents coexisting same-key
        // rules in SQLite; passing two "京东" rules below exercises defensive in-memory tie-breaking.
        val rules = listOf(
            CorrectionRule(
                id = 2L,
                pattern = "淘宝",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 5L,
                targetTransactionType = TransactionType.EXPENSE,
            ),
            CorrectionRule(
                id = 3L,
                pattern = "京东",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 5L,
                targetTransactionType = TransactionType.EXPENSE,
            ),
            CorrectionRule(
                id = 4L,
                pattern = "京东",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 12L,
                targetTransactionType = TransactionType.REFUND,
            ),
            CorrectionRule(
                id = 5L,
                pattern = "拼多多",
                matchType = CorrectionMatchType.MERCHANT,
                targetCategoryId = 5L,
                targetTransactionType = TransactionType.REFUND,
            ),
        )

        val taobaoRefund = engine.match(
            CategoryCorrectionRequest(merchant = "淘宝", note = "淘宝退款", transactionType = TransactionType.REFUND),
            rules = rules,
        )
        assertEquals(5L, taobaoRefund?.categoryId)
        assertEquals(CategoryMatchSource.USER_MERCHANT, taobaoRefund?.source)

        val jdRefund = engine.match(
            CategoryCorrectionRequest(merchant = "京东", note = "京东退款", transactionType = TransactionType.REFUND),
            rules = rules,
        )
        assertEquals(12L, jdRefund?.categoryId)
        assertEquals(4L, jdRefund?.matchedRule?.id)

        val jdExpense = engine.match(
            CategoryCorrectionRequest(merchant = "京东", note = "京东买东西", transactionType = TransactionType.EXPENSE),
            rules = rules,
        )
        assertEquals(5L, jdExpense?.categoryId)
        assertEquals(3L, jdExpense?.matchedRule?.id)

        // Legacy/external REFUND-typed rule also falls back cleanly for EXPENSE transactions
        val pddExpense = engine.match(
            CategoryCorrectionRequest(merchant = "拼多多", note = "拼多多购物", transactionType = TransactionType.EXPENSE),
            rules = rules,
        )
        assertEquals(5L, pddExpense?.categoryId)
        assertEquals(5L, pddExpense?.matchedRule?.id)
    }

    @Test
    fun fallsBackToBuiltInDefaultDictionaryAndResolvesCategoryIdFromCatalog() {
        val ktvMatch = engine.match(
            CategoryCorrectionRequest(note = "晚上去KTV", transactionType = TransactionType.EXPENSE),
            availableCategories = sampleCategories,
        )
        assertNotNull(ktvMatch)
        assertEquals(CategoryMatchSource.BUILT_IN_DEFAULT, ktvMatch!!.source)
        assertEquals("娱乐", ktvMatch.categoryName)
        assertEquals(8L, ktvMatch.categoryId)
        assertNull(ktvMatch.matchedRule)
        assertFalse(ktvMatch.isUserRule)

        val refundDefault = engine.match(
            CategoryCorrectionRequest(note = "淘宝退货退款", transactionType = TransactionType.REFUND),
            availableCategories = sampleCategories,
        )
        assertEquals("购物", refundDefault?.categoryName)
        assertEquals(5L, refundDefault?.categoryId)

        val incomeDefault = engine.match(
            CategoryCorrectionRequest(note = "收到红包", transactionType = TransactionType.INCOME),
            availableCategories = sampleCategories,
        )
        assertEquals("红包", incomeDefault?.categoryName)
        assertEquals(25L, incomeDefault?.categoryId)
    }

    @Test
    fun skipsArchivedOrDirectionMismatchedCategoriesWhenCatalogIsProvided() {
        val rules = listOf(
            CorrectionRule(
                id = 1L,
                pattern = "星巴克",
                matchType = CorrectionMatchType.MERCHANT,
                // archived category
                targetCategoryId = 102L,
                targetTransactionType = TransactionType.EXPENSE,
            ),
            CorrectionRule(
                id = 2L,
                pattern = "公司奖金",
                matchType = CorrectionMatchType.KEYWORD,
                // EXPENSE category on generic rule
                targetCategoryId = 101L,
                targetTransactionType = null,
            ),
        )

        // Archived user rule is skipped and falls back to built-in 饮品 (id=3)
        val starbucksMatch = engine.match(
            CategoryCorrectionRequest(merchant = "星巴克", note = "星巴克", transactionType = TransactionType.EXPENSE),
            rules = rules,
            availableCategories = sampleCategories,
        )
        assertEquals(CategoryMatchSource.BUILT_IN_DEFAULT, starbucksMatch?.source)
        assertEquals(3L, starbucksMatch?.categoryId)
        assertEquals("饮品", starbucksMatch?.categoryName)

        // Generic rule pointing to EXPENSE category is ignored for INCOME transaction
        val bonusMatch = engine.match(
            CategoryCorrectionRequest(note = "公司奖金", transactionType = TransactionType.INCOME),
            rules = rules,
            availableCategories = sampleCategories,
        )
        assertEquals(CategoryMatchSource.BUILT_IN_DEFAULT, bonusMatch?.source)
        assertEquals("奖金", bonusMatch?.categoryName)
    }

    @Test
    fun guardsAgainstDirtyPatternsBlankInputsAndFalseAsciiSubstringHits() {
        val dirtyRules = listOf(
            keywordRule(id = 1L, pattern = "12345", categoryId = 101L),
            keywordRule(id = 2L, pattern = "!!!", categoryId = 101L),
            keywordRule(id = 3L, pattern = "a", categoryId = 101L),
            keywordRule(id = 4L, pattern = "bus", categoryId = 4L),
        )

        assertNull(
            engine.match(
                CategoryCorrectionRequest(
                    merchant = "  ",
                    note = "   ",
                    rawText = "12345",
                    transactionType = TransactionType.EXPENSE,
                ),
                rules = dirtyRules,
            ),
        )
        assertNull(
            engine.match(
                CategoryCorrectionRequest(note = "business trip", transactionType = TransactionType.EXPENSE),
                rules = dirtyRules,
            ),
        )
        assertEquals(
            4L,
            engine.match(
                CategoryCorrectionRequest(note = "坐bus回家", transactionType = TransactionType.EXPENSE),
                rules = dirtyRules,
            )?.categoryId,
        )
    }

    private fun keywordRule(
        id: Long,
        pattern: String,
        categoryId: Long,
        hitCount: Int = 0,
        updatedAt: Long = 0L,
    ): CorrectionRule = CorrectionRule(
        id = id,
        pattern = pattern,
        matchType = CorrectionMatchType.KEYWORD,
        targetCategoryId = categoryId,
        hitCount = hitCount,
        updatedAtEpochMillis = updatedAt,
    )
}
