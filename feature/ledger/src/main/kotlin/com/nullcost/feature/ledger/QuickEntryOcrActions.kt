package com.nullcost.feature.ledger

import android.net.Uri
import com.nullcost.core.parser.OcrReceiptParseResult
import com.nullcost.core.parser.parseWithCorrections
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

fun QuickEntryViewModel.onOcrPickerUnavailable() {
    chatState.update {
        it.copy(
            isOcrRecognizing = false,
            ocrError = "当前设备暂不支持系统图片选择器，请使用手动或对话记账",
        )
    }
}

fun QuickEntryViewModel.clearOcrError() {
    chatState.update { it.copy(ocrError = null) }
}

fun QuickEntryViewModel.onToggleArchiveReceipt(enabled: Boolean) {
    chatState.update { it.copy(archiveReceiptOnConfirm = enabled) }
}

/**
 * Runs bundled offline Chinese OCR on a Photo-Picker-selected [imageUri] off the Main thread,
 * structures the recognized WeChat/Alipay receipt via `:core:parser`, applies persisted local
 * [com.nullcost.core.model.CorrectionRule]s, and opens the editable confirmation dialog.
 */
fun QuickEntryViewModel.onOcrPhotoPicked(imageUri: Uri?) {
    if (imageUri == null) return
    val current = chatState.value
    if (current.isOcrRecognizing || current.isParsing) return

    val recognizer = receiptOcrRecognizer
    if (recognizer == null) {
        chatState.update {
            it.copy(ocrError = "离线截图识别组件尚未就绪，请稍后重试")
        }
        return
    }

    chatState.update {
        it.copy(
            isOcrRecognizing = true,
            ocrError = null,
            inputError = null,
        )
    }

    vmScope.launch {
        val rawText = runOcrRecognition(recognizer, imageUri) ?: return@launch
        runCatching { resolveOcrReceiptDraft(rawText) }
            .onFailure { error ->
                if (error is CancellationException) throw error
            }
            .fold(
                onSuccess = { resolved -> applyOcrResolution(resolved, imageUri) },
                onFailure = { error ->
                    chatState.update {
                        it.copy(
                            isOcrRecognizing = false,
                            ocrError = error.message ?: "截图解析失败，请稍后重试",
                        )
                    }
                },
            )
    }
}

private suspend fun QuickEntryViewModel.runOcrRecognition(
    recognizer: ReceiptOcrRecognizer,
    imageUri: Uri,
): String? {
    val ocrResult = runCatching { recognizer.recognizeText(imageUri) }
        .onFailure { error ->
            if (error is CancellationException) throw error
        }
        .fold(onSuccess = { it }, onFailure = { Result.failure(it) })
    val rawText = ocrResult.getOrNull()
    val errorMsg = when {
        ocrResult.isFailure || rawText == null -> "截图文字识别失败，请确认图片清晰后重试"
        rawText.isBlank() -> "未在截图中识别到文字，请选择微信或支付宝支付/账单截图"
        else -> null
    }
    if (errorMsg != null) {
        chatState.update { it.copy(isOcrRecognizing = false, ocrError = errorMsg) }
        return null
    }
    return rawText
}

private suspend fun QuickEntryViewModel.resolveOcrReceiptDraft(
    rawText: String,
): Pair<ChatConfirmationDraftItem, Boolean>? {
    val rules = repository.getCorrectionRules()
    val activeCategories = repository.observeAllCategories().first().filterNot { it.archived }
    val activeAccounts = repository.observeActiveAccounts().first()
    val todayDate = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
    val correctedOcr = ocrParser.parseWithCorrections(
        rawText = rawText,
        referenceDate = todayDate,
        rules = rules,
        availableCategories = activeCategories,
        correctionEngine = correctionEngine,
    ) ?: return null

    val draftItem = ChatQuickEntryResolver.resolveOcrDraftItem(
        correctedOcr = correctedOcr,
        activeCategories = activeCategories,
        activeAccounts = activeAccounts,
        zoneId = zoneId,
        nextDraftId = ::allocateChatDraftId,
    )
    val canArchive = receiptArchiver?.let { archiver ->
        runCatching { archiver.isAvailable() }
            .onFailure { error ->
                if (error is CancellationException) throw error
            }
            .getOrDefault(false)
    } == true
    return draftItem to canArchive
}

private fun QuickEntryViewModel.applyOcrResolution(
    resolved: Pair<ChatConfirmationDraftItem, Boolean>?,
    imageUri: Uri,
) {
    if (resolved == null) {
        chatState.update {
            it.copy(
                isOcrRecognizing = false,
                isConfirmationOpen = false,
                ocrError = "未能识别为微信或支付宝支付/账单截图，请换一张包含金额的截图",
            )
        }
        return
    }
    val (draftItem, canArchive) = resolved
    chatState.update {
        it.copy(
            isOcrRecognizing = false,
            ocrError = null,
            isConfirmationOpen = true,
            draftItems = listOf(draftItem),
            unrecognizedSegments = emptyList(),
            learningBannerMessage = null,
            confirmationError = null,
            pendingReceiptUri = imageUri.toString(),
            canArchiveReceipt = canArchive,
            archiveReceiptOnConfirm = false,
        )
    }
}

internal fun buildOcrSourceBadge(receipt: OcrReceiptParseResult): String =
    "${receipt.platform.displayName}截图识别"

internal fun buildOcrSourceDetail(receipt: OcrReceiptParseResult): String? {
    val parts = buildList {
        receipt.merchant?.trim()?.takeIf { it.isNotEmpty() }?.let { add("商户：$it") }
        receipt.paymentMethod?.trim()?.takeIf { it.isNotEmpty() }?.let { add("方式：$it") }
        receipt.occurredAt?.let { dt ->
            add("时间：%02d:%02d".format(dt.hour, dt.minute))
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

internal fun buildOcrArchiveFileName(
    date: LocalDate,
    merchant: String?,
    nowMillis: Long,
): String {
    val datePart = "%04d%02d%02d".format(date.year, date.monthValue, date.dayOfMonth)
    val merchantPart = merchant
        ?.trim()
        ?.take(16)
        ?.takeIf { it.isNotEmpty() }
        ?.let { "_$it" }
        .orEmpty()
    val suffix = (nowMillis % 100_000L).toString().padStart(5, '0')
    return "ocr_${datePart}${merchantPart}_$suffix"
}

internal fun resolveUpdatedExactTimestamp(
    existingExactEpochMillis: Long?,
    newLocalDateEpochDay: Long,
    zoneId: ZoneId,
): Long? {
    if (existingExactEpochMillis == null) return null
    val existingTime = Instant.ofEpochMilli(existingExactEpochMillis).atZone(zoneId).toLocalTime()
    return LocalDate.ofEpochDay(newLocalDateEpochDay)
        .atTime(existingTime)
        .atZone(zoneId)
        .toInstant()
        .toEpochMilli()
}
