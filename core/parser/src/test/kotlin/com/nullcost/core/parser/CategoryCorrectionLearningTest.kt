package com.nullcost.core.parser

import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryCorrectionLearningTest {
    private val engine = CategoryCorrectionEngine()
    private val chatParser = ChatExpenseParser()
    private val refDate = LocalDate.of(2026, 5, 14)

    private val categories = listOf(
        Category(id = 1L, name = "餐饮", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFFE06D53L),
        Category(id = 3L, name = "饮品", type = CategoryType.EXPENSE, iconKey = "coffee", colorArgb = 0xFFA1785CL),
        Category(id = 5L, name = "购物", type = CategoryType.EXPENSE, iconKey = "shopping", colorArgb = 0xFFE57399L),
        Category(id = 101L, name = "办公招待", type = CategoryType.EXPENSE, iconKey = "food", colorArgb = 0xFF4A8FE7L),
        Category(id = 102L, name = "宠物日常", type = CategoryType.EXPENSE, iconKey = "other", colorArgb = 0xFF4CAF7DL),
    )

    @Test
    fun learnsNewNormalizedMerchantRuleAndTakesEffectImmediately() {
        val learned = engine.learn(
            existingRules = emptyList(),
            request = CorrectionLearningRequest(
                targetCategoryId = 101L,
                targetTransactionType = TransactionType.EXPENSE,
                merchant = "  STARBUCKS  ",
                note = "买咖啡",
                nowEpochMillis = 1_700_000_000_000L,
            ),
        )

        assertTrue(learned.hasChanges)
        assertEquals(1, learned.rulesToUpsert.size)
        val rule = learned.rulesToUpsert.single()
        assertEquals(0L, rule.id)
        assertEquals("starbucks", rule.pattern)
        assertEquals(CorrectionMatchType.MERCHANT, rule.matchType)
        assertEquals(101L, rule.targetCategoryId)
        assertEquals(TransactionType.EXPENSE, rule.targetTransactionType)
        assertTrue(rule.isUserDefined)
        assertEquals(1, rule.hitCount)
        assertEquals(1_700_000_000_000L, rule.createdAtEpochMillis)
        assertEquals(1_700_000_000_000L, rule.updatedAtEpochMillis)
        assertEquals(CorrectionLearnAction.CREATED, learned.changes.single().action)
        assertTrue(learned.summaryMessage.contains("starbucks"))

        val immediateMatch = engine.match(
            CategoryCorrectionRequest(
                merchant = "Ｓｔａｒｂｕｃｋｓ",
                note = "拿铁",
                transactionType = TransactionType.EXPENSE,
            ),
            rules = learned.mergedRules,
            availableCategories = categories,
        )
        assertNotNull(immediateMatch)
        assertEquals(101L, immediateMatch!!.categoryId)
        assertEquals("办公招待", immediateMatch.categoryName)
        assertEquals(CategoryMatchSource.USER_MERCHANT, immediateMatch.source)
    }

    @Test
    fun reinforcesExistingRulePreservingIdAndCreatedTimestampWhileIncrementingHitCount() {
        val existing = CorrectionRule(
            id = 42L,
            pattern = "老王面馆",
            matchType = CorrectionMatchType.MERCHANT,
            targetCategoryId = 1L,
            targetTransactionType = TransactionType.EXPENSE,
            isUserDefined = true,
            hitCount = 3,
            createdAtEpochMillis = 1000L,
            updatedAtEpochMillis = 2000L,
        )

        val learned = engine.learn(
            existingRules = listOf(existing),
            request = CorrectionLearningRequest(
                targetCategoryId = 1L,
                targetTransactionType = TransactionType.EXPENSE,
                merchant = "  老王面馆 ",
                nowEpochMillis = 5000L,
            ),
        )

        assertEquals(1, learned.changes.size)
        val change = learned.changes.single()
        assertEquals(CorrectionLearnAction.REINFORCED, change.action)
        assertEquals(42L, change.rule.id)
        assertEquals(1000L, change.rule.createdAtEpochMillis)
        assertEquals(5000L, change.rule.updatedAtEpochMillis)
        assertEquals(4, change.rule.hitCount)
        assertEquals(1L, change.rule.targetCategoryId)
        assertEquals(1, learned.mergedRules.size)
    }

    @Test
    fun overridesExistingRuleWhenUserSelectsNewCategoryAndTakesEffectImmediately() {
        val existing = CorrectionRule(
            id = 55L,
            pattern = "STARBUCKS",
            matchType = CorrectionMatchType.MERCHANT,
            targetCategoryId = 3L,
            targetTransactionType = TransactionType.EXPENSE,
            isUserDefined = true,
            hitCount = 7,
            createdAtEpochMillis = 1000L,
            updatedAtEpochMillis = 2000L,
        )

        val learned = engine.learn(
            existingRules = listOf(existing),
            request = CorrectionLearningRequest(
                targetCategoryId = 101L,
                targetTransactionType = TransactionType.EXPENSE,
                merchant = "starbucks",
                nowEpochMillis = 8000L,
            ),
        )

        val change = learned.changes.single()
        assertEquals(CorrectionLearnAction.OVERRIDDEN, change.action)
        assertEquals(3L, change.previousCategoryId)
        assertEquals(55L, change.rule.id)
        assertEquals("starbucks", change.rule.pattern)
        assertEquals(101L, change.rule.targetCategoryId)
        assertEquals(1000L, change.rule.createdAtEpochMillis)
        assertEquals(8000L, change.rule.updatedAtEpochMillis)
        assertEquals(1, change.rule.hitCount)
        assertEquals(1, learned.mergedRules.size)

        val match = engine.match(
            CategoryCorrectionRequest(merchant = "Starbucks", note = "咖啡", transactionType = TransactionType.EXPENSE),
            rules = learned.mergedRules,
            availableCategories = categories,
        )
        assertEquals(101L, match?.categoryId)
        assertEquals("办公招待", match?.categoryName)
    }

    @Test
    fun extractsHighSignalKeywordWhenMerchantIsAbsentOrInvalid() {
        val fromNote = engine.learn(
            existingRules = emptyList(),
            request = CorrectionLearningRequest(
                targetCategoryId = 102L,
                targetTransactionType = TransactionType.EXPENSE,
                merchant = "12345",
                note = "昨天用微信买猫砂 68",
                nowEpochMillis = 3000L,
            ),
        )
        assertEquals(1, fromNote.rulesToUpsert.size)
        val rule = fromNote.rulesToUpsert.single()
        assertEquals(CorrectionMatchType.KEYWORD, rule.matchType)
        assertEquals("猫砂", rule.pattern)
        assertEquals(102L, rule.targetCategoryId)

        val match = engine.match(
            CategoryCorrectionRequest(note = "囤了一袋豆腐猫砂", transactionType = TransactionType.EXPENSE),
            rules = fromNote.mergedRules,
            availableCategories = categories,
        )
        assertEquals(102L, match?.categoryId)
        assertEquals(CategoryMatchSource.USER_KEYWORD, match?.source)
    }

    @Test
    fun refusesToLearnDirtyPatternsAmountsDatesStopwordsOrPureAccounts() {
        val dirtyInputs = listOf(
            CorrectionLearningRequest(
                targetCategoryId = 1L,
                merchant = "",
                note = "",
                rawText = "",
                nowEpochMillis = 1L,
            ),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "   ", note = "!!!", nowEpochMillis = 1L),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "a", note = "吃", nowEpochMillis = 1L),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "123456", note = "35.50", nowEpochMillis = 1L),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "35元", note = "35块5", nowEpochMillis = 1L),
            CorrectionLearningRequest(
                targetCategoryId = 1L,
                merchant = "2026-05-14",
                note = "5月12日",
                nowEpochMillis = 1L,
            ),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "昨天", note = "今天", nowEpochMillis = 1L),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "12点半", note = "尾号1234", nowEpochMillis = 1L),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "微信", note = "支付宝", nowEpochMillis = 1L),
            CorrectionLearningRequest(targetCategoryId = 1L, merchant = "花了", note = "消费", nowEpochMillis = 1L),
        )

        for (request in dirtyInputs) {
            val result = engine.learn(existingRules = emptyList(), request = request)
            assertFalse("Expected no rule learned for $request", result.hasChanges)
            assertTrue(result.rulesToUpsert.isEmpty())
            assertEquals("", result.summaryMessage)
        }
    }

    @Test
    fun allowsLearningKnownNumericBrandsAndExplicitKeywords() {
        val learned711 = engine.learn(
            existingRules = emptyList(),
            request = CorrectionLearningRequest(
                targetCategoryId = 101L,
                targetTransactionType = TransactionType.EXPENSE,
                merchant = "７－１１",
                explicitKeywords = listOf("加班补给", "12345", "今天"),
                nowEpochMillis = 4000L,
            ),
        )

        assertEquals(2, learned711.rulesToUpsert.size)
        val firstRule = learned711.rulesToUpsert[0]
        val secondRule = learned711.rulesToUpsert[1]
        assertEquals(CorrectionMatchType.MERCHANT, firstRule.matchType)
        assertEquals("7-11", firstRule.pattern)
        assertEquals(CorrectionMatchType.KEYWORD, secondRule.matchType)
        assertEquals("加班补给", secondRule.pattern)
    }

    @Test
    fun protectsLegitimateNumericBrandsAcrossMerchantAndNoteOnlyKeywordPaths() {
        val brandExpectations = listOf(
            "7-11" to "7-11",
            "85度C" to "85度c",
            "85°C" to "85度c",
            "85℃" to "85度c",
            "12306" to "12306",
            "1点点" to "1点点",
            "361度" to "361度",
            "7天" to "7天",
        )

        for ((rawBrand, expectedNormalized) in brandExpectations) {
            val merchantLearned = engine.learn(
                existingRules = emptyList(),
                request = CorrectionLearningRequest(
                    targetCategoryId = 101L,
                    targetTransactionType = TransactionType.EXPENSE,
                    merchant = rawBrand,
                    nowEpochMillis = 5000L,
                ),
            )
            assertTrue("Expected merchant rule learned for '$rawBrand'", merchantLearned.hasChanges)
            val mRule = merchantLearned.rulesToUpsert.single()
            assertEquals(CorrectionMatchType.MERCHANT, mRule.matchType)
            assertEquals(expectedNormalized, mRule.pattern)

            val noteOnlyLearned = engine.learn(
                existingRules = emptyList(),
                request = CorrectionLearningRequest(
                    targetCategoryId = 101L,
                    targetTransactionType = TransactionType.EXPENSE,
                    merchant = null,
                    note = rawBrand,
                    nowEpochMillis = 5000L,
                ),
            )
            assertTrue("Expected note-only keyword rule learned for '$rawBrand'", noteOnlyLearned.hasChanges)
            val kRule = noteOnlyLearned.rulesToUpsert.single()
            assertEquals(CorrectionMatchType.KEYWORD, kRule.matchType)
            assertEquals(expectedNormalized, kRule.pattern)
        }

        // Cross-variant degree matching: learning 85°C matches 85度C and 85℃ immediately
        val learned85 = engine.learn(
            existingRules = emptyList(),
            request = CorrectionLearningRequest(
                targetCategoryId = 101L,
                targetTransactionType = TransactionType.EXPENSE,
                merchant = "85°C",
                nowEpochMillis = 6000L,
            ),
        )
        assertEquals(
            101L,
            engine.match(
                CategoryCorrectionRequest(merchant = "85度C", transactionType = TransactionType.EXPENSE),
                rules = learned85.mergedRules,
            )?.categoryId,
        )
        assertEquals(
            101L,
            engine.match(
                CategoryCorrectionRequest(merchant = "85℃", transactionType = TransactionType.EXPENSE),
                rules = learned85.mergedRules,
            )?.categoryId,
        )
    }

    @Test
    fun refundLearningNormalizesToExpenseSoSubsequentExpensesKeepMatchingNewCategory() {
        val createdFromRefund = engine.learn(
            existingRules = emptyList(),
            request = CorrectionLearningRequest(
                targetCategoryId = 5L,
                targetTransactionType = TransactionType.REFUND,
                merchant = "山姆会员店",
                nowEpochMillis = 1000L,
            ),
        )
        val createdRule = createdFromRefund.rulesToUpsert.single()
        assertEquals(TransactionType.EXPENSE, createdRule.targetTransactionType)
        assertEquals(
            5L,
            engine.match(
                CategoryCorrectionRequest(merchant = "山姆会员店", transactionType = TransactionType.EXPENSE),
                rules = createdFromRefund.mergedRules,
            )?.categoryId,
        )

        val overriddenFromRefund = engine.learn(
            existingRules = createdFromRefund.mergedRules,
            request = CorrectionLearningRequest(
                targetCategoryId = 101L,
                targetTransactionType = TransactionType.REFUND,
                merchant = "山姆会员店",
                nowEpochMillis = 2000L,
            ),
        )
        val updatedRule = overriddenFromRefund.rulesToUpsert.single()
        assertEquals(CorrectionLearnAction.OVERRIDDEN, overriddenFromRefund.changes.single().action)
        assertEquals(TransactionType.EXPENSE, updatedRule.targetTransactionType)
        assertEquals(101L, updatedRule.targetCategoryId)

        assertEquals(
            101L,
            engine.match(
                CategoryCorrectionRequest(merchant = "山姆会员店", transactionType = TransactionType.EXPENSE),
                rules = overriddenFromRefund.mergedRules,
            )?.categoryId,
        )
        assertEquals(
            101L,
            engine.match(
                CategoryCorrectionRequest(merchant = "山姆会员店", transactionType = TransactionType.REFUND),
                rules = overriddenFromRefund.mergedRules,
            )?.categoryId,
        )
    }

    @Test
    fun ignoresInternalTransferTypesWhenLearning() {
        val internalTypes = listOf(
            TransactionType.TRANSFER,
            TransactionType.DEBT_REPAYMENT,
            TransactionType.BALANCE_ADJUSTMENT,
        )
        for (internalType in internalTypes) {
            val result = engine.learn(
                existingRules = emptyList(),
                request = CorrectionLearningRequest(
                    targetCategoryId = 101L,
                    targetTransactionType = internalType,
                    merchant = "招商银行",
                    note = "信用卡还款",
                    nowEpochMillis = 9000L,
                ),
            )
            assertFalse("Expected no rule learned for $internalType", result.hasChanges)
            assertTrue(result.rulesToUpsert.isEmpty())
            assertEquals("", result.summaryMessage)
        }
    }

    @Test
    fun integratesEndToEndWithChatExpenseParserLearnAndImmediateReclassification() {
        // Step 1: Parse before any user rules -> built-in default maps 星巴克 to 饮品 (id=3)
        val firstPass = chatParser.parseWithCorrections(
            input = "用微信在星巴克买拿铁 32",
            referenceDate = refDate,
            rules = emptyList(),
            availableCategories = categories,
            correctionEngine = engine,
        )
        assertEquals(1, firstPass.items.size)
        val firstItem = firstPass.items.single()
        assertEquals(Money(3200L), firstItem.transaction.amount)
        assertEquals(3L, firstItem.resolvedCategoryId)
        assertEquals("饮品", firstItem.resolvedCategoryName)
        assertFalse(firstItem.isUserCorrected)

        // Step 2: User edits category on confirmation card to 办公招待 (id=101)
        val learned = engine.learnFromCandidate(
            existingRules = emptyList(),
            candidate = firstItem.transaction,
            targetCategoryId = 101L,
            nowEpochMillis = 10_000L,
        )
        assertTrue(learned.hasChanges)
        assertEquals(CorrectionMatchType.MERCHANT, learned.rulesToUpsert.single().matchType)
        assertEquals("星巴克", learned.rulesToUpsert.single().pattern)

        // Step 3: Next chat parse immediately applies learned rule and overrides default 饮品 -> 办公招待
        val secondPass = chatParser.parseWithCorrections(
            input = "昨天午饭28 星巴克美式35",
            referenceDate = refDate,
            rules = learned.mergedRules,
            availableCategories = categories,
            correctionEngine = engine,
        )
        assertEquals(2, secondPass.items.size)

        val lunch = secondPass.items[0]
        assertEquals(1L, lunch.resolvedCategoryId)
        assertEquals("餐饮", lunch.resolvedCategoryName)
        assertFalse(lunch.isUserCorrected)

        val starbucks = secondPass.items[1]
        assertEquals(101L, starbucks.resolvedCategoryId)
        assertEquals("办公招待", starbucks.resolvedCategoryName)
        assertEquals("办公招待", starbucks.transaction.categoryHint)
        assertTrue(starbucks.isUserCorrected)
        assertEquals(CategoryMatchSource.USER_MERCHANT, starbucks.categoryMatch?.source)

        // Without availableCategories catalog, user rule override clears stale default categoryHint
        val withoutCatalog = chatParser.parseWithCorrections(
            input = "星巴克美式 35",
            referenceDate = refDate,
            rules = learned.mergedRules,
            availableCategories = emptyList(),
            correctionEngine = engine,
        )
        val itemNoCatalog = withoutCatalog.items.single()
        assertEquals(101L, itemNoCatalog.resolvedCategoryId)
        assertEquals(null, itemNoCatalog.resolvedCategoryName)
        assertEquals(null, itemNoCatalog.transaction.categoryHint)
        assertTrue(itemNoCatalog.isUserCorrected)
    }
}
