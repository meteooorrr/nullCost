package com.nullcost.core.parser

import java.util.Locale

internal data class NormalizedSummaryProfile(
    val counterpartyCompact: String,
    val noteCompact: String,
    val combinedCompact: String,
) {
    val isBlank: Boolean
        get() = combinedCompact.isEmpty()
}

internal data class SummarySimilarityScore(
    val scoreBps: Int,
    val bothBlank: Boolean,
    val oneBlank: Boolean,
)

/**
 * Pure-integer deterministic summary/counterparty/note similarity engine (basis points `0..10_000`).
 * Zero `Float`/`Double` arithmetic.
 */
internal object ImportSummarySimilarity {
    private const val MAX_BPS: Int = DuplicateDetectionConfig.MAX_SIMILARITY_BPS
    private const val CONTAINMENT_BASE_BPS: Int = 7_500
    private const val CONTAINMENT_BONUS_BPS: Int = 2_500
    private const val SUBSEQUENCE_BASE_BPS: Int = 6_500
    private const val SUBSEQUENCE_BONUS_BPS: Int = 2_500
    private const val UNIGRAM_FALLBACK_SCALE_NUM: Int = 40
    private const val UNIGRAM_FALLBACK_SCALE_DEN: Int = 100
    private const val UNIGRAM_FALLBACK_CAP_BPS: Int = 3_000

    private val NOISE_PREFIXES: List<String> = listOf(
        "微信支付",
        "支付宝",
        "财付通",
        "云闪付",
        "美团支付",
        "银联",
        "快捷支付",
        "扫码付款",
        "扫码支付",
        "商户消费",
        "pos消费",
        "网上支付",
        "消费",
        "支出",
        "收入",
        "付款",
        "收款",
        "转给",
        "wechat pay",
        "alipay",
        "payment",
    )

    private val NOISE_SEPARATOR_REGEX = Regex("""^[\s\-_:：—–·/|]+""")

    fun buildProfile(counterparty: String, note: String): NormalizedSummaryProfile {
        val normCounterparty = normalizeSegment(counterparty)
        val normNote = normalizeSegment(note)
        val combined = when {
            normCounterparty.isEmpty() -> normNote
            normNote.isEmpty() -> normCounterparty
            normNote.contains(normCounterparty) -> normNote
            normCounterparty.contains(normNote) -> normCounterparty
            else -> normCounterparty + normNote
        }
        return NormalizedSummaryProfile(
            counterpartyCompact = normCounterparty,
            noteCompact = normNote,
            combinedCompact = combined,
        )
    }

    fun compare(
        left: NormalizedSummaryProfile,
        right: NormalizedSummaryProfile,
    ): SummarySimilarityScore = when {
        left.isBlank && right.isBlank -> SummarySimilarityScore(
            scoreBps = 0,
            bothBlank = true,
            oneBlank = false,
        )
        left.isBlank || right.isBlank -> SummarySimilarityScore(
            scoreBps = 0,
            bothBlank = false,
            oneBlank = true,
        )
        else -> {
            val candidates = listOf(
                compareCompactStrings(left.combinedCompact, right.combinedCompact),
                compareNonEmptyPair(left.counterpartyCompact, right.counterpartyCompact),
                compareNonEmptyPair(left.counterpartyCompact, right.noteCompact),
                compareNonEmptyPair(left.noteCompact, right.counterpartyCompact),
                compareNonEmptyPair(left.noteCompact, right.noteCompact),
            )
            SummarySimilarityScore(
                scoreBps = candidates.max().coerceIn(0, MAX_BPS),
                bothBlank = false,
                oneBlank = false,
            )
        }
    }

    internal fun normalizeSegment(raw: String): String {
        var text = CustomBillValueParsers.toHalfWidth(BillValueParsers.cleanCellText(raw))
            .lowercase(Locale.ROOT)
        if (text.isEmpty() || text == "/") return ""

        text = stripLeadingPaymentNoise(text)
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun stripLeadingPaymentNoise(input: String): String {
        var current = input.trim()
        repeat(4) {
            val next = stripOneNoisePrefix(current) ?: return current
            current = next
        }
        return current
    }

    private fun stripOneNoisePrefix(text: String): String? {
        for (prefix in NOISE_PREFIXES) {
            if (text.startsWith(prefix) && text.length > prefix.length) {
                val after = text.substring(prefix.length)
                val trimmedAfter = NOISE_SEPARATOR_REGEX.replaceFirst(after, "")
                if (trimmedAfter.length < after.length && trimmedAfter.isNotEmpty()) {
                    return trimmedAfter
                }
            }
        }
        return null
    }

    private fun compareNonEmptyPair(a: String, b: String): Int =
        if (a.isEmpty() || b.isEmpty()) 0 else compareCompactStrings(a, b)

    private fun compareCompactStrings(a: String, b: String): Int {
        if (a == b) return MAX_BPS
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a

        val containmentBps = if (shorter.length >= 2 && longer.contains(shorter)) {
            CONTAINMENT_BASE_BPS + ((CONTAINMENT_BONUS_BPS.toLong() * shorter.length) / longer.length).toInt()
        } else {
            0
        }

        val bigramOverlap = countBigramMultisetOverlap(a, b)
        val totalBigrams = bigramCount(a).toLong() + bigramCount(b).toLong()
        val bigramDiceBps = if (totalBigrams > 0L) {
            ((2L * bigramOverlap * MAX_BPS) / totalBigrams).toInt()
        } else {
            0
        }

        val subsequenceBps = if (shorter.length >= 3 && bigramOverlap >= 1 && isSubsequence(shorter, longer)) {
            SUBSEQUENCE_BASE_BPS + ((SUBSEQUENCE_BONUS_BPS.toLong() * shorter.length) / longer.length).toInt()
        } else {
            0
        }

        val unigramFallbackBps = if (containmentBps == 0 && bigramOverlap == 0) {
            computeCappedUnigramFallback(a, b)
        } else {
            0
        }

        return maxOf(containmentBps, bigramDiceBps, subsequenceBps, unigramFallbackBps)
    }

    private fun bigramCount(text: String): Int = if (text.length <= 1) text.length else text.length - 1

    private fun countBigramMultisetOverlap(a: String, b: String): Int {
        val mapA = buildBigramCounts(a)
        val mapB = buildBigramCounts(b)
        var overlap = 0
        for ((gram, countA) in mapA) {
            val countB = mapB[gram] ?: continue
            overlap += minOf(countA, countB)
        }
        return overlap
    }

    private fun buildBigramCounts(text: String): Map<String, Int> {
        val counts = HashMap<String, Int>()
        if (text.length == 1) {
            counts[text] = 1
            return counts
        }
        for (i in 0 until text.length - 1) {
            val gram = text.substring(i, i + 2)
            counts[gram] = (counts[gram] ?: 0) + 1
        }
        return counts
    }

    private fun isSubsequence(shorter: String, longer: String): Boolean {
        var sIdx = 0
        for (ch in longer) {
            if (ch == shorter[sIdx]) {
                sIdx++
                if (sIdx == shorter.length) return true
            }
        }
        return false
    }

    private fun computeCappedUnigramFallback(a: String, b: String): Int {
        val countsA = HashMap<Char, Int>()
        for (ch in a) countsA[ch] = (countsA[ch] ?: 0) + 1
        var overlap = 0
        for (ch in b) {
            val remaining = countsA[ch] ?: 0
            if (remaining > 0) {
                overlap++
                countsA[ch] = remaining - 1
            }
        }
        val rawDice = ((2L * overlap * MAX_BPS) / (a.length.toLong() + b.length.toLong())).toInt()
        val scaled = ((rawDice.toLong() * UNIGRAM_FALLBACK_SCALE_NUM) / UNIGRAM_FALLBACK_SCALE_DEN).toInt()
        return minOf(scaled, UNIGRAM_FALLBACK_CAP_BPS)
    }
}
