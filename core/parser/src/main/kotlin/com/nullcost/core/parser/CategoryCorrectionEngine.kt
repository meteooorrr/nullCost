package com.nullcost.core.parser

import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.TransactionType
import java.time.LocalDate

/**
 * Pure-JVM 100% offline local keyword/merchant auto-correction dictionary engine (F-018).
 *
 * Strict matching priority:
 * 1. User-defined [CorrectionMatchType.MERCHANT] exact normalized merchant match.
 * 2. User-defined [CorrectionMatchType.KEYWORD] match (longest pattern > highest hitCount >
 *    most recent updatedAtEpochMillis > exact transaction-type specificity > pattern/id tie-break).
 * 3. Pre-seeded non-user [CorrectionRule] entries (if supplied by caller), merchant before keyword.
 * 4. Built-in [DefaultCategoryDictionary] aligned 1:1 with the 18 default categories.
 */
class CategoryCorrectionEngine(
    private val learner: CorrectionRuleLearner = CorrectionRuleLearner(),
) {

    fun match(
        request: CategoryCorrectionRequest,
        rules: List<CorrectionRule> = emptyList(),
        availableCategories: List<Category> = emptyList(),
    ): CategoryCorrectionMatch? {
        val normalizedMerchant = request.merchant?.let(CorrectionPatternNormalizer::normalize)?.ifEmpty { null }
        val searchTexts = buildNormalizedSearchTexts(normalizedMerchant, request.note, request.rawText)
        if (normalizedMerchant == null && searchTexts.isEmpty()) {
            return null
        }

        val categoryIndex = CategoryLookupIndex.from(availableCategories)
        val eligibleRules = prepareEligibleRules(rules, request.transactionType, categoryIndex)

        return matchMerchantTier(eligibleRules, normalizedMerchant, userDefined = true, categoryIndex)
            ?: matchKeywordTier(eligibleRules, searchTexts, userDefined = true, categoryIndex)
            ?: matchMerchantTier(eligibleRules, normalizedMerchant, userDefined = false, categoryIndex)
            ?: matchKeywordTier(eligibleRules, searchTexts, userDefined = false, categoryIndex)
            ?: matchBuiltInDictionary(searchTexts, request.transactionType, categoryIndex)
    }

    fun match(
        candidate: ParsedChatTransaction,
        rules: List<CorrectionRule> = emptyList(),
        availableCategories: List<Category> = emptyList(),
    ): CategoryCorrectionMatch? = match(
        request = CategoryCorrectionRequest(
            merchant = candidate.merchantHint,
            note = candidate.note,
            rawText = candidate.rawSegment,
            transactionType = candidate.type,
        ),
        rules = rules,
        availableCategories = availableCategories,
    )

    fun applyTo(
        candidate: ParsedChatTransaction,
        rules: List<CorrectionRule> = emptyList(),
        availableCategories: List<Category> = emptyList(),
    ): CorrectedChatTransaction {
        val categoryMatch = match(candidate, rules, availableCategories)
        val updatedCandidate = when {
            categoryMatch == null -> candidate
            categoryMatch.categoryName != null -> candidate.copy(categoryHint = categoryMatch.categoryName)
            else -> candidate.copy(categoryHint = null)
        }
        return CorrectedChatTransaction(
            transaction = updatedCandidate,
            categoryMatch = categoryMatch,
        )
    }

    fun applyTo(
        parseResult: ChatParseResult,
        rules: List<CorrectionRule> = emptyList(),
        availableCategories: List<Category> = emptyList(),
    ): CorrectedChatParseResult = CorrectedChatParseResult(
        items = parseResult.items.map { applyTo(it, rules, availableCategories) },
        unrecognizedSegments = parseResult.unrecognizedSegments,
        rawInput = parseResult.rawInput,
    )

    fun learn(
        existingRules: List<CorrectionRule>,
        request: CorrectionLearningRequest,
    ): CorrectionLearningResult = learner.learn(existingRules, request)

    fun learnFromCandidate(
        existingRules: List<CorrectionRule>,
        candidate: ParsedChatTransaction,
        targetCategoryId: Long,
        nowEpochMillis: Long,
        explicitKeywords: List<String> = emptyList(),
    ): CorrectionLearningResult = learner.learnFromCandidate(
        existingRules = existingRules,
        candidate = candidate,
        targetCategoryId = targetCategoryId,
        nowEpochMillis = nowEpochMillis,
        explicitKeywords = explicitKeywords,
    )

    private fun buildNormalizedSearchTexts(
        normalizedMerchant: String?,
        note: String?,
        rawText: String?,
    ): List<String> {
        val result = LinkedHashSet<String>(3)
        if (!normalizedMerchant.isNullOrEmpty()) result.add(normalizedMerchant)
        note?.let(CorrectionPatternNormalizer::normalize)?.takeIf { it.isNotEmpty() }?.let(result::add)
        rawText?.let(CorrectionPatternNormalizer::normalize)?.takeIf { it.isNotEmpty() }?.let(result::add)
        return result.toList()
    }

    private fun prepareEligibleRules(
        rules: List<CorrectionRule>,
        requestType: TransactionType?,
        categoryIndex: CategoryLookupIndex,
    ): List<PreparedRule> = rules.mapNotNull { rule ->
        val normalizedPattern = CorrectionPatternNormalizer.normalize(rule.pattern)
        val typeRank = typeMatchRank(rule.targetTransactionType, requestType)
        val eligible = CorrectionPatternNormalizer.isValidPattern(normalizedPattern) &&
            typeRank != TYPE_INCOMPATIBLE &&
            categoryIndex.isRuleCategoryAllowed(rule.targetCategoryId, requestType)
        if (eligible) {
            PreparedRule(
                rule = rule,
                normalizedPattern = normalizedPattern,
                typeRank = typeRank,
            )
        } else {
            null
        }
    }

    private fun matchMerchantTier(
        eligibleRules: List<PreparedRule>,
        normalizedMerchant: String?,
        userDefined: Boolean,
        categoryIndex: CategoryLookupIndex,
    ): CategoryCorrectionMatch? {
        if (normalizedMerchant == null) return null
        val winner = eligibleRules
            .asSequence()
            .filter {
                it.rule.isUserDefined == userDefined &&
                    it.rule.matchType == CorrectionMatchType.MERCHANT &&
                    it.normalizedPattern == normalizedMerchant
            }
            .sortedWith(MERCHANT_COMPARATOR)
            .firstOrNull()
            ?: return null

        val source = if (userDefined) {
            CategoryMatchSource.USER_MERCHANT
        } else {
            CategoryMatchSource.BUILT_IN_MERCHANT
        }
        val confidence = if (userDefined) CONFIDENCE_USER_MERCHANT else CONFIDENCE_BUILT_IN_MERCHANT
        val prefix = if (userDefined) "命中用户商户规则" else "命中预置商户规则"
        return CategoryCorrectionMatch(
            categoryId = winner.rule.targetCategoryId,
            categoryName = categoryIndex.nameForId(winner.rule.targetCategoryId),
            matchedRule = winner.rule,
            source = source,
            matchType = CorrectionMatchType.MERCHANT,
            matchedPattern = winner.normalizedPattern,
            confidence = confidence,
            reason = "$prefix：${winner.normalizedPattern}",
        )
    }

    private fun matchKeywordTier(
        eligibleRules: List<PreparedRule>,
        searchTexts: List<String>,
        userDefined: Boolean,
        categoryIndex: CategoryLookupIndex,
    ): CategoryCorrectionMatch? {
        if (searchTexts.isEmpty()) return null
        val winner = eligibleRules
            .asSequence()
            .filter {
                it.rule.isUserDefined == userDefined &&
                    it.rule.matchType == CorrectionMatchType.KEYWORD &&
                    searchTexts.any { text -> CorrectionPatternNormalizer.containsPattern(text, it.normalizedPattern) }
            }
            .sortedWith(KEYWORD_COMPARATOR)
            .firstOrNull()
            ?: return null

        val source = if (userDefined) {
            CategoryMatchSource.USER_KEYWORD
        } else {
            CategoryMatchSource.BUILT_IN_KEYWORD
        }
        val confidence = if (userDefined) CONFIDENCE_USER_KEYWORD else CONFIDENCE_BUILT_IN_KEYWORD
        val prefix = if (userDefined) "命中用户关键词规则" else "命中预置关键词规则"
        return CategoryCorrectionMatch(
            categoryId = winner.rule.targetCategoryId,
            categoryName = categoryIndex.nameForId(winner.rule.targetCategoryId),
            matchedRule = winner.rule,
            source = source,
            matchType = CorrectionMatchType.KEYWORD,
            matchedPattern = winner.normalizedPattern,
            confidence = confidence,
            reason = "$prefix：${winner.normalizedPattern}",
        )
    }

    private fun matchBuiltInDictionary(
        searchTexts: List<String>,
        requestType: TransactionType?,
        categoryIndex: CategoryLookupIndex,
    ): CategoryCorrectionMatch? {
        val entry = DefaultCategoryDictionary.match(searchTexts, requestType) ?: return null
        val normalizedKeyword = CorrectionPatternNormalizer.normalize(entry.keyword)
        val resolvedId = categoryIndex.idForBuiltInName(entry.categoryName, entry.categoryType)
        return CategoryCorrectionMatch(
            categoryId = resolvedId,
            categoryName = entry.categoryName,
            matchedRule = null,
            source = CategoryMatchSource.BUILT_IN_DEFAULT,
            matchType = CorrectionMatchType.KEYWORD,
            matchedPattern = normalizedKeyword,
            confidence = CONFIDENCE_BUILT_IN_DEFAULT,
            reason = "命中内置分类词典：$normalizedKeyword -> ${entry.categoryName}",
        )
    }

    private fun typeMatchRank(ruleType: TransactionType?, requestType: TransactionType?): Int = when {
        requestType == null -> if (ruleType == null) TYPE_RANK_EXACT else TYPE_RANK_GENERIC
        ruleType == requestType -> TYPE_RANK_EXACT
        ruleType == null -> TYPE_RANK_GENERIC
        requestType == TransactionType.REFUND && ruleType == TransactionType.EXPENSE -> TYPE_RANK_COMPATIBLE
        requestType == TransactionType.EXPENSE && ruleType == TransactionType.REFUND -> TYPE_RANK_COMPATIBLE
        else -> TYPE_INCOMPATIBLE
    }

    private data class PreparedRule(
        val rule: CorrectionRule,
        val normalizedPattern: String,
        val typeRank: Int,
    )

    private class CategoryLookupIndex private constructor(
        private val hasCatalog: Boolean,
        private val activeById: Map<Long, Category>,
        private val activeByNameAndType: Map<Pair<String, CategoryType>, Category>,
    ) {
        fun isRuleCategoryAllowed(categoryId: Long, requestType: TransactionType?): Boolean {
            if (!hasCatalog) return true
            val category = activeById[categoryId] ?: return false
            val expectedType = when (requestType) {
                TransactionType.EXPENSE, TransactionType.REFUND -> CategoryType.EXPENSE
                TransactionType.INCOME -> CategoryType.INCOME
                else -> null
            }
            return expectedType == null || category.type == expectedType
        }

        fun nameForId(categoryId: Long): String? = activeById[categoryId]?.name

        fun idForBuiltInName(name: String, categoryType: CategoryType): Long? =
            activeByNameAndType[name to categoryType]?.id

        companion object {
            fun from(categories: List<Category>): CategoryLookupIndex {
                if (categories.isEmpty()) {
                    return CategoryLookupIndex(
                        hasCatalog = false,
                        activeById = emptyMap(),
                        activeByNameAndType = emptyMap(),
                    )
                }
                val active = categories.filterNot { it.archived }
                return CategoryLookupIndex(
                    hasCatalog = true,
                    activeById = active.associateBy { it.id },
                    activeByNameAndType = active.associateBy { it.name.trim() to it.type },
                )
            }
        }
    }

    private companion object {
        const val TYPE_INCOMPATIBLE: Int = -1
        const val TYPE_RANK_GENERIC: Int = 1
        const val TYPE_RANK_COMPATIBLE: Int = 2
        const val TYPE_RANK_EXACT: Int = 3

        const val CONFIDENCE_USER_MERCHANT: Int = 98
        const val CONFIDENCE_USER_KEYWORD: Int = 90
        const val CONFIDENCE_BUILT_IN_MERCHANT: Int = 85
        const val CONFIDENCE_BUILT_IN_KEYWORD: Int = 80
        const val CONFIDENCE_BUILT_IN_DEFAULT: Int = 75

        val MERCHANT_COMPARATOR: Comparator<PreparedRule> =
            compareByDescending<PreparedRule> { it.typeRank }
                .thenByDescending { it.rule.hitCount }
                .thenByDescending { it.rule.updatedAtEpochMillis }
                .thenBy { it.normalizedPattern }
                .thenBy { it.rule.id }

        val KEYWORD_COMPARATOR: Comparator<PreparedRule> =
            compareByDescending<PreparedRule> { it.normalizedPattern.length }
                .thenByDescending { it.rule.hitCount }
                .thenByDescending { it.rule.updatedAtEpochMillis }
                .thenByDescending { it.typeRank }
                .thenBy { it.normalizedPattern }
                .thenBy { it.rule.id }
    }
}

/**
 * Convenience integration for F-019: parses chat input via [ChatExpenseParser] and immediately
 * enriches every candidate with [CategoryCorrectionEngine] using persisted [rules] and [availableCategories].
 */
fun ChatExpenseParser.parseWithCorrections(
    input: String,
    referenceDate: LocalDate = LocalDate.now(),
    rules: List<CorrectionRule> = emptyList(),
    availableCategories: List<Category> = emptyList(),
    correctionEngine: CategoryCorrectionEngine = CategoryCorrectionEngine(),
): CorrectedChatParseResult = correctionEngine.applyTo(
    parseResult = parse(input = input, referenceDate = referenceDate),
    rules = rules,
    availableCategories = availableCategories,
)
