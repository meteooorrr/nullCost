package com.nullcost.core.parser

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Payment platform detected from offline OCR receipt text.
 */
enum class OcrReceiptPlatform(val displayName: String) {
    WECHAT_PAY("微信支付"),
    ALIPAY("支付宝"),
    UNKNOWN("支付截图"),
}

/**
 * Screenshot screen style detected from offline OCR receipt text.
 */
enum class OcrReceiptPageType {
    PAYMENT_SUCCESS,
    BILL_DETAIL,
    UNKNOWN,
}

/**
 * Pure-JVM structured result extracted from WeChat Pay / Alipay payment or bill-detail OCR text.
 * All monetary fields use exact integer-cent [Money] (never Float/Double).
 */
data class OcrReceiptParseResult(
    val platform: OcrReceiptPlatform,
    val pageType: OcrReceiptPageType,
    val transactionType: TransactionType,
    val amount: Money,
    val merchant: String? = null,
    val productDescription: String? = null,
    val occurredAt: LocalDateTime? = null,
    val localDate: LocalDate,
    val paymentMethod: String? = null,
    val accountTypeHint: AccountType? = null,
    val statusText: String? = null,
    val excludeFromStats: Boolean = false,
    val excludeFromStatsReason: String? = null,
    val confidence: Int,
    val rawText: String,
) {
    val localDateEpochDay: Long
        get() = localDate.toEpochDay()

    init {
        require(
            transactionType == TransactionType.EXPENSE ||
                transactionType == TransactionType.INCOME ||
                transactionType == TransactionType.REFUND,
        ) {
            "OCR receipt parser only outputs EXPENSE, INCOME, or REFUND, got $transactionType"
        }
        require(amount.cents > 0L) {
            "OCR receipt amount must be strictly positive, got ${amount.cents}"
        }
        require(confidence in 0..100) {
            "Confidence must be in 0..100, got $confidence"
        }
    }

    /**
     * Bridges this structured OCR receipt into [ParsedChatTransaction] so it flows cleanly into
     * [CategoryCorrectionEngine], confirmation cards, and [CorrectionRuleLearner].
     */
    fun toParsedChatTransaction(): ParsedChatTransaction {
        val cleanMerchant = merchant?.trim()?.takeIf { it.isNotEmpty() }
        val cleanProduct = productDescription?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedNote = buildConciseNote(
            merchant = cleanMerchant,
            product = cleanProduct,
            status = statusText?.trim()?.takeIf { it.isNotEmpty() },
            platform = platform,
        )
        val rawSummary = listOfNotNull(
            cleanMerchant,
            cleanProduct?.takeIf { it != cleanMerchant },
            paymentMethod?.trim()?.takeIf { it.isNotEmpty() },
            statusText?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" ").ifBlank { platform.displayName }

        return ParsedChatTransaction(
            type = transactionType,
            amount = amount,
            localDate = localDate,
            accountHint = paymentMethod?.trim()?.takeIf { it.isNotEmpty() },
            accountTypeHint = accountTypeHint,
            categoryHint = null,
            merchantHint = cleanMerchant,
            note = resolvedNote,
            rawSegment = rawSummary,
            confidence = confidence,
        )
    }

    private fun buildConciseNote(
        merchant: String?,
        product: String?,
        status: String?,
        platform: OcrReceiptPlatform,
    ): String = when {
        merchant != null && product != null &&
            !product.equals(merchant, ignoreCase = true) &&
            !merchant.contains(product, ignoreCase = true) -> "$merchant · $product"
        merchant != null -> merchant
        product != null -> product
        status != null -> "${platform.displayName} $status"
        else -> platform.displayName
    }
}

/**
 * Structured OCR receipt enriched with [CategoryCorrectionEngine]'s offline category recommendation.
 */
data class CorrectedOcrReceiptParseResult(
    val receipt: OcrReceiptParseResult,
    val correctedTransaction: CorrectedChatTransaction,
) {
    val occurredAt: LocalDateTime?
        get() = receipt.occurredAt

    val excludeFromStats: Boolean
        get() = receipt.excludeFromStats
}
