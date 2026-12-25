package com.nullcost.core.parser

import com.nullcost.core.model.Category
import com.nullcost.core.model.CorrectionRule
import java.time.LocalDate

/**
 * Pure-JVM 100% offline structured receipt extractor for WeChat Pay & Alipay payment-success
 * and bill-detail OCR text (F-020).
 */
class OcrReceiptParser {

    fun parse(
        rawText: String,
        referenceDate: LocalDate = LocalDate.now(),
    ): OcrReceiptParseResult? {
        val lines = OcrReceiptFieldExtractor.normalizeLines(rawText)
        if (lines.isEmpty()) return null

        val extractedAmount = OcrReceiptAmountExtractor.extract(lines) ?: return null
        val fields = OcrReceiptFieldExtractor.extractKeyValues(lines)
        val platform = OcrReceiptClassifier.detectPlatform(lines, fields)
        val pageType = OcrReceiptClassifier.detectPageType(lines, fields)
        val occurredAt = OcrReceiptFieldExtractor.extractDateTime(lines, fields, referenceDate)
        val paymentMethod = OcrReceiptFieldExtractor.extractPaymentMethod(lines, fields)

        val hasEvidence = OcrReceiptClassifier.hasReceiptEvidence(
            lines = lines,
            fields = fields,
            platform = platform,
            pageType = pageType,
            occurredAt = occurredAt,
            paymentMethod = paymentMethod,
        )
        if (!hasEvidence && !extractedAmount.isFromLabeledMainField) {
            return null
        }

        val statusText = OcrReceiptClassifier.extractStatusText(lines, fields)
        val productDescription = OcrReceiptFieldExtractor.extractProductDescription(fields)
        val merchant = OcrReceiptFieldExtractor.extractMerchant(
            lines = lines,
            fields = fields,
            amountLineIndex = extractedAmount.lineIndex,
            productDescription = productDescription,
        )
        val accountTypeHint = OcrReceiptClassifier.inferAccountType(paymentMethod)
        val direction = OcrReceiptClassifier.classifyDirection(
            lines = lines,
            fields = fields,
            statusText = statusText,
            merchant = merchant,
            productDescription = productDescription,
            explicitSign = extractedAmount.explicitSign,
        )

        val confidence = computeConfidence(
            platform = platform,
            pageType = pageType,
            hasStrongAmount = extractedAmount.hasStrongMoneySyntax,
            hasMerchant = merchant != null,
            hasDateTime = occurredAt != null,
            hasPaymentMethod = paymentMethod != null,
        )

        return OcrReceiptParseResult(
            platform = platform,
            pageType = pageType,
            transactionType = direction.transactionType,
            amount = extractedAmount.amount,
            merchant = merchant,
            productDescription = productDescription,
            occurredAt = occurredAt,
            localDate = occurredAt?.toLocalDate() ?: referenceDate,
            paymentMethod = paymentMethod,
            accountTypeHint = accountTypeHint,
            statusText = statusText,
            excludeFromStats = direction.excludeFromStats,
            excludeFromStatsReason = direction.excludeFromStatsReason,
            confidence = confidence,
            rawText = rawText,
        )
    }

    private fun computeConfidence(
        platform: OcrReceiptPlatform,
        pageType: OcrReceiptPageType,
        hasStrongAmount: Boolean,
        hasMerchant: Boolean,
        hasDateTime: Boolean,
        hasPaymentMethod: Boolean,
    ): Int {
        var score = 55
        if (platform != OcrReceiptPlatform.UNKNOWN) score += 12
        if (pageType != OcrReceiptPageType.UNKNOWN) score += 8
        if (hasStrongAmount) score += 10
        if (hasMerchant) score += 6
        if (hasDateTime) score += 5
        if (hasPaymentMethod) score += 4
        return score.coerceIn(0, 99)
    }
}

/**
 * Convenience integration for F-020: parses OCR screenshot text via [OcrReceiptParser] and
 * enriches the bridged candidate with [CategoryCorrectionEngine] using persisted [rules]
 * and [availableCategories].
 */
fun OcrReceiptParser.parseWithCorrections(
    rawText: String,
    referenceDate: LocalDate = LocalDate.now(),
    rules: List<CorrectionRule> = emptyList(),
    availableCategories: List<Category> = emptyList(),
    correctionEngine: CategoryCorrectionEngine = CategoryCorrectionEngine(),
): CorrectedOcrReceiptParseResult? {
    val receipt = parse(rawText = rawText, referenceDate = referenceDate) ?: return null
    val corrected = correctionEngine.applyTo(
        candidate = receipt.toParsedChatTransaction(),
        rules = rules,
        availableCategories = availableCategories,
    )
    return CorrectedOcrReceiptParseResult(
        receipt = receipt,
        correctedTransaction = corrected,
    )
}
