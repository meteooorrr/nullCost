package com.nullcost.core.parser

import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import kotlin.math.abs

/**
 * Pure-JVM deterministic duplicate detection engine for historical bill imports (F-023 / F-024).
 *
 * Performance:
 * - Indexes existing ledger records and previously-seen batch candidates by `(amount.cents, type)`
 *   so detecting duplicates across thousands of historical records runs in O(1) average bucket lookup.
 *
 * Guarantees:
 * - Exact `Long`-cent amount equality is a hard prerequisite.
 * - Zero `Float`/`Double` arithmetic anywhere (uses integer basis points `0..10_000` and confidence `0..100`).
 * - Detects BOTH ledger duplicates ([DuplicateOrigin.EXISTING_LEDGER]) and duplicates within the same
 *   uploaded file ([DuplicateOrigin.INTRA_BATCH], keeping the first row unique and flagging subsequent duplicates).
 */
object ImportDuplicateDetector {
    private const val ONE_MINUTE_MILLIS: Long = 60_000L
    private const val STRONG_SIMILARITY_NEAR_TIME_BPS: Int = 6_500

    private data class DuplicateBucketKey(
        val amountCents: Long,
        val type: TransactionType,
    )

    private data class IndexedExisting(
        val record: ExistingLedgerRecord,
        val summary: NormalizedSummaryProfile,
    )

    private data class IndexedCandidate(
        val record: ImportCandidateRecord,
        val summary: NormalizedSummaryProfile,
    )

    private data class ComparableTarget(
        val epochMillis: Long,
        val epochDay: Long,
        val hasExplicitTime: Boolean,
        val summary: NormalizedSummaryProfile,
        val origin: DuplicateOrigin,
        val existingTransactionId: Long? = null,
        val batchSourceIndex: Int? = null,
    )

    fun detectDuplicatesWithTransactions(
        candidates: List<ImportCandidateRecord>,
        existingTransactions: List<Transaction>,
        categoryNamesById: Map<Long, String> = emptyMap(),
        accountNamesById: Map<Long, String> = emptyMap(),
        config: DuplicateDetectionConfig = DuplicateDetectionConfig(),
    ): ImportDuplicateReport {
        val activeRecords = existingTransactions
            .asSequence()
            .filter { !it.isDeleted && it.amount.cents > 0L }
            .map { tx ->
                ExistingLedgerRecord.fromTransaction(
                    transaction = tx,
                    categoryName = tx.categoryId?.let(categoryNamesById::get),
                    accountName = tx.accountId?.let(accountNamesById::get),
                )
            }
            .toList()
        return detectDuplicates(candidates, activeRecords, config)
    }

    fun detectDuplicates(
        candidates: List<ImportCandidateRecord>,
        existingRecords: List<ExistingLedgerRecord>,
        config: DuplicateDetectionConfig = DuplicateDetectionConfig(),
    ): ImportDuplicateReport {
        val existingBuckets = indexExistingRecords(existingRecords)
        val seenBatchBuckets = HashMap<DuplicateBucketKey, MutableList<IndexedCandidate>>()
        val assessments = ArrayList<ImportDuplicateAssessment>(candidates.size)

        var exactCount = 0
        var likelyCount = 0
        var uniqueCount = 0
        var intraBatchCount = 0

        for (candidate in candidates) {
            val indexedCandidate = IndexedCandidate(
                record = candidate,
                summary = ImportSummarySimilarity.buildProfile(candidate.counterparty, candidate.note),
            )
            val assessment = evaluateCandidate(indexedCandidate, existingBuckets, seenBatchBuckets, config)
            assessments.add(assessment)

            when (assessment.status) {
                DuplicateStatus.EXACT_DUPLICATE -> exactCount++
                DuplicateStatus.LIKELY_DUPLICATE -> likelyCount++
                DuplicateStatus.UNIQUE -> uniqueCount++
            }
            if (DuplicateOrigin.INTRA_BATCH in assessment.origins) {
                intraBatchCount++
            }
            if (config.detectIntraBatchDuplicates) {
                val key = DuplicateBucketKey(candidate.amount.cents, candidate.type)
                seenBatchBuckets.getOrPut(key) { mutableListOf() }.add(indexedCandidate)
            }
        }

        return ImportDuplicateReport(
            assessments = assessments,
            exactDuplicateCount = exactCount,
            likelyDuplicateCount = likelyCount,
            uniqueCount = uniqueCount,
            intraBatchDuplicateCount = intraBatchCount,
        )
    }

    private fun indexExistingRecords(
        existingRecords: List<ExistingLedgerRecord>,
    ): Map<DuplicateBucketKey, List<IndexedExisting>> {
        val map = HashMap<DuplicateBucketKey, MutableList<IndexedExisting>>()
        for (record in existingRecords) {
            if (record.amount.cents <= 0L) continue
            val key = DuplicateBucketKey(record.amount.cents, record.type)
            val profile = ImportSummarySimilarity.buildProfile(record.merchant, record.note)
            map.getOrPut(key) { mutableListOf() }.add(IndexedExisting(record, profile))
        }
        return map
    }

    private fun evaluateCandidate(
        candidate: IndexedCandidate,
        existingBuckets: Map<DuplicateBucketKey, List<IndexedExisting>>,
        seenBatchBuckets: Map<DuplicateBucketKey, List<IndexedCandidate>>,
        config: DuplicateDetectionConfig,
    ): ImportDuplicateAssessment {
        val matches = mutableListOf<DuplicateMatchEvidence>()
        val keysToCheck = compatibleBucketKeys(candidate.record.amount.cents, candidate.record.type, config)

        for (key in keysToCheck) {
            existingBuckets[key].orEmpty().forEach { existing ->
                val target = ComparableTarget(
                    epochMillis = existing.record.occurredAtEpochMillis,
                    epochDay = existing.record.localDateEpochDay,
                    hasExplicitTime = existing.record.hasExplicitTime,
                    summary = existing.summary,
                    origin = DuplicateOrigin.EXISTING_LEDGER,
                    existingTransactionId = existing.record.transactionId,
                )
                evaluatePair(candidate, target, config)?.let(matches::add)
            }
            if (config.detectIntraBatchDuplicates) {
                seenBatchBuckets[key].orEmpty().forEach { previous ->
                    val target = ComparableTarget(
                        epochMillis = previous.record.occurredAtEpochMillis,
                        epochDay = previous.record.localDateEpochDay,
                        hasExplicitTime = previous.record.hasExplicitTime,
                        summary = previous.summary,
                        origin = DuplicateOrigin.INTRA_BATCH,
                        batchSourceIndex = previous.record.sourceIndex,
                    )
                    evaluatePair(candidate, target, config)?.let(matches::add)
                }
            }
        }

        return aggregateAssessment(candidate.record.sourceIndex, matches)
    }

    private fun compatibleBucketKeys(
        amountCents: Long,
        type: TransactionType,
        config: DuplicateDetectionConfig,
    ): List<DuplicateBucketKey> {
        val primary = DuplicateBucketKey(amountCents, type)
        if (!config.allowRefundIncomeCrossMatch) return listOf(primary)
        return when (type) {
            TransactionType.REFUND -> listOf(primary, DuplicateBucketKey(amountCents, TransactionType.INCOME))
            TransactionType.INCOME -> listOf(primary, DuplicateBucketKey(amountCents, TransactionType.REFUND))
            else -> listOf(primary)
        }
    }

    private fun evaluatePair(
        candidate: IndexedCandidate,
        target: ComparableTarget,
        config: DuplicateDetectionConfig,
    ): DuplicateMatchEvidence? {
        val dayDelta = abs(candidate.record.localDateEpochDay - target.epochDay)
        val bothHaveTime = candidate.record.hasExplicitTime && target.hasExplicitTime
        val timeDeltaMillis = if (bothHaveTime) {
            abs(candidate.record.occurredAtEpochMillis - target.epochMillis)
        } else {
            null
        }
        if (!isWithinTemporalWindow(bothHaveTime, timeDeltaMillis, dayDelta, config)) return null

        val similarity = ImportSummarySimilarity.compare(candidate.summary, target.summary)
        val decision = if (bothHaveTime && timeDeltaMillis != null) {
            classifyWithExplicitTime(timeDeltaMillis, dayDelta, similarity, config)
        } else {
            classifyDateOnly(dayDelta, similarity, config)
        } ?: return null

        val originReason = if (target.origin == DuplicateOrigin.EXISTING_LEDGER) {
            "命中已有账本记录"
        } else {
            "同批次导入文件中存在重复记录"
        }
        return DuplicateMatchEvidence(
            origin = target.origin,
            status = decision.status,
            confidence = decision.confidence.coerceIn(0, 100),
            summarySimilarityBps = similarity.scoreBps,
            timeDeltaMillis = timeDeltaMillis,
            dayDelta = dayDelta,
            existingTransactionId = target.existingTransactionId,
            batchSourceIndex = target.batchSourceIndex,
            reasons = listOf(originReason) + decision.reasons,
        )
    }

    private fun isWithinTemporalWindow(
        bothHaveTime: Boolean,
        timeDeltaMillis: Long?,
        dayDelta: Long,
        config: DuplicateDetectionConfig,
    ): Boolean = if (bothHaveTime && timeDeltaMillis != null) {
        val allowedDays = if (config.maxDayWindow == 0L) 0L else maxOf(config.maxDayWindow, 1L)
        timeDeltaMillis <= config.maxTimeWindowMillis && dayDelta <= allowedDays
    } else {
        dayDelta <= config.maxDayWindow
    }

    private data class PairDecision(
        val status: DuplicateStatus,
        val confidence: Int,
        val reasons: List<String>,
    )

    private fun classifyWithExplicitTime(
        timeDeltaMillis: Long,
        dayDelta: Long,
        similarity: SummarySimilarityScore,
        config: DuplicateDetectionConfig,
    ): PairDecision? = if (timeDeltaMillis <= config.exactTimestampToleranceMillis) {
        classifyNearExactTimestamp(timeDeltaMillis, similarity, config)
    } else {
        classifyBroaderTimeWindow(timeDeltaMillis, dayDelta, similarity, config)
    }

    private fun classifyNearExactTimestamp(
        timeDeltaMillis: Long,
        similarity: SummarySimilarityScore,
        config: DuplicateDetectionConfig,
    ): PairDecision? {
        val simBps = similarity.scoreBps
        val exactSecond = timeDeltaMillis == 0L
        return when {
            simBps >= config.exactSimilarityThresholdBps -> PairDecision(
                status = DuplicateStatus.EXACT_DUPLICATE,
                confidence = if (exactSecond) 100 else 96,
                reasons = listOf("金额、类型、交易时间与商户/摘要高度一致"),
            )
            simBps >= STRONG_SIMILARITY_NEAR_TIME_BPS && timeDeltaMillis <= ONE_MINUTE_MILLIS -> PairDecision(
                status = DuplicateStatus.EXACT_DUPLICATE,
                confidence = 93,
                reasons = listOf("金额、类型与精确时间一致，且商户/摘要高度相似"),
            )
            simBps >= config.likelySimilarityThresholdBps -> PairDecision(
                status = DuplicateStatus.LIKELY_DUPLICATE,
                confidence = 86 + (simBps - config.likelySimilarityThresholdBps) / 500,
                reasons = listOf("金额、类型与交易时间接近，且商户/摘要相似"),
            )
            similarity.bothBlank || similarity.oneBlank -> PairDecision(
                status = DuplicateStatus.LIKELY_DUPLICATE,
                confidence = if (exactSecond) 85 else 80,
                reasons = listOf("金额、类型与交易时间高度一致（缺少可比对的摘要信息）"),
            )
            exactSecond -> PairDecision(
                status = DuplicateStatus.LIKELY_DUPLICATE,
                confidence = 76,
                reasons = listOf("金额、类型与精确时间戳完全一致（摘要存在差异）"),
            )
            else -> null
        }
    }

    private fun classifyBroaderTimeWindow(
        timeDeltaMillis: Long,
        dayDelta: Long,
        similarity: SummarySimilarityScore,
        config: DuplicateDetectionConfig,
    ): PairDecision? {
        val simBps = similarity.scoreBps
        if (simBps < config.likelySimilarityThresholdBps) return null

        val isCloseSameDay = dayDelta == 0L && timeDeltaMillis <= config.closeTimestampToleranceMillis
        return when {
            simBps >= config.exactSimilarityThresholdBps && isCloseSameDay -> PairDecision(
                status = DuplicateStatus.EXACT_DUPLICATE,
                confidence = 92,
                reasons = listOf("同日相近时间内金额、类型与商户/摘要高度一致"),
            )
            simBps >= config.exactSimilarityThresholdBps -> PairDecision(
                status = DuplicateStatus.LIKELY_DUPLICATE,
                confidence = if (dayDelta == 0L) 84 else 78,
                reasons = listOf(
                    if (dayDelta == 0L) {
                        "同日时间窗口内金额、类型与商户/摘要高度一致"
                    } else {
                        "跨日时间窗口内金额、类型与商户/摘要高度一致"
                    },
                ),
            )
            else -> PairDecision(
                status = DuplicateStatus.LIKELY_DUPLICATE,
                confidence = if (dayDelta == 0L) 74 else 66,
                reasons = listOf(
                    if (dayDelta == 0L) {
                        "同日时间窗口内金额、类型一致且摘要相似"
                    } else {
                        "跨日时间窗口内金额、类型一致且摘要相似"
                    },
                ),
            )
        }
    }

    private fun classifyDateOnly(
        dayDelta: Long,
        similarity: SummarySimilarityScore,
        config: DuplicateDetectionConfig,
    ): PairDecision? {
        val simBps = similarity.scoreBps
        return if (dayDelta == 0L) {
            when {
                simBps >= config.exactSimilarityThresholdBps -> PairDecision(
                    status = DuplicateStatus.EXACT_DUPLICATE,
                    confidence = 92,
                    reasons = listOf("同日金额、类型与商户/摘要高度一致"),
                )
                simBps >= config.likelySimilarityThresholdBps -> PairDecision(
                    status = DuplicateStatus.LIKELY_DUPLICATE,
                    confidence = 78,
                    reasons = listOf("同日金额、类型一致且商户/摘要相似"),
                )
                similarity.bothBlank || similarity.oneBlank -> PairDecision(
                    status = DuplicateStatus.LIKELY_DUPLICATE,
                    confidence = if (similarity.bothBlank) 65 else 60,
                    reasons = listOf("同日金额与类型完全一致（缺少完整摘要信息）"),
                )
                else -> null
            }
        } else {
            when {
                simBps >= config.exactSimilarityThresholdBps -> PairDecision(
                    status = DuplicateStatus.LIKELY_DUPLICATE,
                    confidence = 78,
                    reasons = listOf("跨日容差窗口内金额、类型与商户/摘要高度一致"),
                )
                simBps >= config.likelySimilarityThresholdBps -> PairDecision(
                    status = DuplicateStatus.LIKELY_DUPLICATE,
                    confidence = 65,
                    reasons = listOf("跨日容差窗口内金额、类型一致且商户/摘要相似"),
                )
                else -> null
            }
        }
    }

    private fun aggregateAssessment(
        sourceIndex: Int,
        matches: List<DuplicateMatchEvidence>,
    ): ImportDuplicateAssessment {
        if (matches.isEmpty()) {
            return ImportDuplicateAssessment(
                sourceIndex = sourceIndex,
                status = DuplicateStatus.UNIQUE,
                confidence = 0,
                defaultSkip = false,
            )
        }
        val sorted = matches.sortedWith(
            compareByDescending<DuplicateMatchEvidence> { statusRank(it.status) }
                .thenByDescending { it.confidence }
                .thenByDescending { it.summarySimilarityBps }
                .thenBy { it.origin.ordinal },
        )
        val best = sorted.first()
        val origins = sorted.mapTo(linkedSetOf()) { it.origin }
        val existingIds = sorted.mapNotNull { it.existingTransactionId }.distinct().sorted()
        val batchIndices = sorted.mapNotNull { it.batchSourceIndex }.distinct().sorted()
        val combinedReasons = buildList {
            addAll(best.reasons)
            if (DuplicateOrigin.EXISTING_LEDGER in origins && DuplicateOrigin.INTRA_BATCH in origins) {
                add("同时命中已有账本记录与同批次重复行")
            }
        }.distinct()

        return ImportDuplicateAssessment(
            sourceIndex = sourceIndex,
            status = best.status,
            confidence = best.confidence.coerceIn(0, 100),
            defaultSkip = best.status != DuplicateStatus.UNIQUE,
            origins = origins,
            matchedExistingTransactionIds = existingIds,
            matchedBatchIndices = batchIndices,
            bestMatch = best,
            reasons = combinedReasons,
        )
    }

    private fun statusRank(status: DuplicateStatus): Int = when (status) {
        DuplicateStatus.EXACT_DUPLICATE -> 2
        DuplicateStatus.LIKELY_DUPLICATE -> 1
        DuplicateStatus.UNIQUE -> 0
    }
}
