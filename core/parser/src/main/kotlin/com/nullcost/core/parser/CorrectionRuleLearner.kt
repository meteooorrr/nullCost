package com.nullcost.core.parser

import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.TransactionType

/**
 * Pure-JVM stateless learner that creates, reinforces, or overrides user-defined
 * [CorrectionRule] entries when a user modifies or confirms a category classification.
 *
 * Uniqueness key `(matchType, normalizedPattern, isUserDefined = true)` mirrors
 * `:core:database`'s `CorrectionRuleEntity` unique index so every entry in
 * [CorrectionLearningResult.rulesToUpsert] can be persisted directly via `insertOrReplace`.
 */
class CorrectionRuleLearner {

    fun learn(
        existingRules: List<CorrectionRule>,
        request: CorrectionLearningRequest,
    ): CorrectionLearningResult {
        if (request.targetTransactionType?.isInternalTransfer == true) {
            return CorrectionLearningResult(
                changes = emptyList(),
                mergedRules = existingRules,
                summaryMessage = "",
            )
        }

        val targets = collectLearningTargets(request)
        if (targets.isEmpty()) {
            return CorrectionLearningResult(
                changes = emptyList(),
                mergedRules = existingRules,
                summaryMessage = "",
            )
        }

        val workingRules = existingRules.toMutableList()
        val changes = mutableListOf<LearnedRuleChange>()
        for ((matchType, normalizedPattern) in targets) {
            changes.add(upsertSingleRule(workingRules, matchType, normalizedPattern, request))
        }

        return CorrectionLearningResult(
            changes = changes,
            mergedRules = workingRules,
            summaryMessage = buildSummaryMessage(changes),
        )
    }

    fun learnFromCandidate(
        existingRules: List<CorrectionRule>,
        candidate: ParsedChatTransaction,
        targetCategoryId: Long,
        nowEpochMillis: Long,
        explicitKeywords: List<String> = emptyList(),
    ): CorrectionLearningResult = learn(
        existingRules = existingRules,
        request = CorrectionLearningRequest(
            targetCategoryId = targetCategoryId,
            targetTransactionType = candidate.type,
            merchant = candidate.merchantHint,
            note = candidate.note,
            rawText = candidate.rawSegment,
            explicitKeywords = explicitKeywords,
            nowEpochMillis = nowEpochMillis,
        ),
    )

    private fun collectLearningTargets(
        request: CorrectionLearningRequest,
    ): List<Pair<CorrectionMatchType, String>> {
        val targets = LinkedHashSet<Pair<CorrectionMatchType, String>>()
        val normalizedMerchant = request.merchant?.let(CorrectionPatternNormalizer::normalize)
        val learnedMerchant = normalizedMerchant != null &&
            CorrectionPatternNormalizer.isLearnablePattern(normalizedMerchant, CorrectionMatchType.MERCHANT)
        if (learnedMerchant) {
            targets.add(CorrectionMatchType.MERCHANT to normalizedMerchant!!)
        }

        for (explicit in request.explicitKeywords) {
            val normalizedKeyword = CorrectionPatternNormalizer.normalize(explicit)
            if (CorrectionPatternNormalizer.isLearnablePattern(normalizedKeyword, CorrectionMatchType.KEYWORD)) {
                targets.add(CorrectionMatchType.KEYWORD to normalizedKeyword)
            }
        }

        if (!learnedMerchant && targets.isEmpty()) {
            for (keyword in CorrectionPatternNormalizer.extractHighSignalKeywords(request.note, request.rawText)) {
                targets.add(CorrectionMatchType.KEYWORD to keyword)
            }
        }
        return targets.toList()
    }

    private fun upsertSingleRule(
        workingRules: MutableList<CorrectionRule>,
        matchType: CorrectionMatchType,
        normalizedPattern: String,
        request: CorrectionLearningRequest,
    ): LearnedRuleChange {
        val normalizedTargetType = normalizeRuleTransactionType(request.targetTransactionType)
        val matchingIndices = findMatchingUserRuleIndices(workingRules, matchType, normalizedPattern)
        if (matchingIndices.isEmpty()) {
            val created = CorrectionRule(
                id = 0L,
                pattern = normalizedPattern,
                matchType = matchType,
                targetCategoryId = request.targetCategoryId,
                targetTransactionType = normalizedTargetType,
                isUserDefined = true,
                hitCount = 1,
                createdAtEpochMillis = request.nowEpochMillis,
                updatedAtEpochMillis = request.nowEpochMillis,
            )
            workingRules.add(created)
            return LearnedRuleChange(rule = created, action = CorrectionLearnAction.CREATED)
        }

        val primaryIndex = pickPrimaryIndex(workingRules, matchingIndices, normalizedPattern)
        val existing = workingRules[primaryIndex]
        val isSameCategory = existing.targetCategoryId == request.targetCategoryId
        val nextRule = buildUpdatedRule(existing, normalizedPattern, request, normalizedTargetType, isSameCategory)
        workingRules[primaryIndex] = nextRule
        removeStaleDuplicates(workingRules, matchingIndices, primaryIndex)

        return LearnedRuleChange(
            rule = nextRule,
            action = if (isSameCategory) CorrectionLearnAction.REINFORCED else CorrectionLearnAction.OVERRIDDEN,
            previousCategoryId = if (isSameCategory) null else existing.targetCategoryId,
        )
    }

    private fun buildUpdatedRule(
        existing: CorrectionRule,
        normalizedPattern: String,
        request: CorrectionLearningRequest,
        normalizedTargetType: TransactionType?,
        isSameCategory: Boolean,
    ): CorrectionRule = if (isSameCategory) {
        val nextHits = if (existing.hitCount < Int.MAX_VALUE) existing.hitCount + 1 else Int.MAX_VALUE
        existing.copy(
            pattern = normalizedPattern,
            targetTransactionType = mergeSameCategoryTransactionType(
                existingType = normalizeRuleTransactionType(existing.targetTransactionType),
                incomingType = normalizedTargetType,
            ),
            hitCount = nextHits,
            updatedAtEpochMillis = request.nowEpochMillis,
        )
    } else {
        existing.copy(
            pattern = normalizedPattern,
            targetCategoryId = request.targetCategoryId,
            targetTransactionType = normalizedTargetType,
            hitCount = 1,
            updatedAtEpochMillis = request.nowEpochMillis,
        )
    }

    private fun findMatchingUserRuleIndices(
        rules: List<CorrectionRule>,
        matchType: CorrectionMatchType,
        normalizedPattern: String,
    ): List<Int> = rules.indices.filter { idx ->
        val candidate = rules[idx]
        candidate.isUserDefined &&
            candidate.matchType == matchType &&
            CorrectionPatternNormalizer.normalize(candidate.pattern) == normalizedPattern
    }

    private fun pickPrimaryIndex(
        rules: List<CorrectionRule>,
        indices: List<Int>,
        normalizedPattern: String,
    ): Int = indices.sortedWith(
        compareBy<Int> { if (rules[it].pattern == normalizedPattern) 0 else 1 }
            .thenByDescending { rules[it].hitCount }
            .thenByDescending { rules[it].updatedAtEpochMillis }
            .thenBy { rules[it].id },
    ).first()

    private fun removeStaleDuplicates(
        workingRules: MutableList<CorrectionRule>,
        matchingIndices: List<Int>,
        keepIndex: Int,
    ) {
        for (idx in matchingIndices.asReversed()) {
            if (idx != keepIndex) {
                workingRules.removeAt(idx)
            }
        }
    }

    private fun normalizeRuleTransactionType(type: TransactionType?): TransactionType? =
        if (type == TransactionType.REFUND) TransactionType.EXPENSE else type

    private fun mergeSameCategoryTransactionType(
        existingType: TransactionType?,
        incomingType: TransactionType?,
    ): TransactionType? = when {
        existingType == null -> null
        incomingType == null -> existingType
        existingType == incomingType -> existingType
        else -> incomingType
    }

    private fun buildSummaryMessage(changes: List<LearnedRuleChange>): String {
        val primary = changes.first()
        val scopeLabel = if (primary.rule.matchType == CorrectionMatchType.MERCHANT) "商户" else "关键词"
        val pattern = primary.rule.pattern
        val extraSuffix = if (changes.size > 1) "等 ${changes.size} 条规则" else ""
        return when (primary.action) {
            CorrectionLearnAction.CREATED -> "已记住偏好：$scopeLabel「$pattern」$extraSuffix"
            CorrectionLearnAction.REINFORCED -> "已强化偏好：$scopeLabel「$pattern」$extraSuffix"
            CorrectionLearnAction.OVERRIDDEN -> "已更新偏好：$scopeLabel「$pattern」$extraSuffix"
        }
    }
}
