package com.nullcost.feature.settings

import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.Money
import com.nullcost.core.model.Transaction
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.AlipayBillParseResult
import com.nullcost.core.parser.BillImportFormat
import com.nullcost.core.parser.BillRowError
import com.nullcost.core.parser.CategoryCorrectionEngine
import com.nullcost.core.parser.CategoryCorrectionRequest
import com.nullcost.core.parser.CustomBillParseResult
import com.nullcost.core.parser.ImportCandidateRecord
import com.nullcost.core.parser.ImportDuplicateDetector
import com.nullcost.core.parser.WeChatBillParseResult
import com.nullcost.core.ui.components.CategoryIconCatalog

/**
 * Pure normalization and preview builder transforming parsed WeChat, Alipay, or Custom bills
 * into [BillImportSessionPreview] with duplicate assessments and unknown category resolutions.
 */
internal object BillImportPreviewBuilder {
    private val GENERIC_WECHAT_TRADE_TYPES: Set<String> = setOf(
        "商户消费",
        "扫二维码付款",
        "二维码收款",
        "转账",
        "群收款",
        "收付款",
        "微信红包",
        "微信红包（单发）",
        "微信红包（群红包）",
        "微信红包-退款",
        "退款",
        "其他",
    )

    private val ICON_KEYWORD_RULES: List<Pair<List<String>, String>> = listOf(
        listOf("宠物", "猫", "狗") to "pet",
        listOf("咖啡", "奶茶", "饮品", "茶", "饮料") to "coffee",
        listOf("买菜", "生鲜", "果蔬", "水果", "蔬菜") to "groceries",
        listOf("餐饮", "美食", "外卖", "零食", "饭", "餐厅") to "food",
        listOf("交通", "出行", "打车", "地铁", "公交", "高铁", "停车", "加油") to "transport",
        listOf("旅行", "旅游", "机票", "酒店", "景点") to "travel",
        listOf("数码", "电子", "手机", "电脑", "配件") to "digital",
        listOf("美容", "护肤", "化妆", "个护", "理发") to "beauty",
        listOf("运动", "健身", "球", "游泳") to "fitness",
        listOf("亲子", "母婴", "家庭", "育儿") to "family",
        listOf("住房", "房租", "物业", "家居", "家政") to "housing",
        listOf("水电", "话费", "通讯", "燃气", "宽带", "网费") to "utilities",
        listOf("娱乐", "电影", "游戏", "会员", "影音", "文娱") to "entertainment",
        listOf("医疗", "健康", "医院", "药", "体检") to "medical",
        listOf("学习", "教育", "书", "课程", "培训", "文具") to "education",
        listOf("礼物", "人情", "礼金", "送礼") to "gift",
        listOf("购物", "百货", "服饰", "日用", "网购", "超市") to "shopping",
        listOf("工资", "薪") to "salary",
        listOf("奖金", "绩效", "补贴") to "bonus",
        listOf("兼职", "副业", "外快", "稿费") to "freelance",
        listOf("理财", "收益", "分红", "利息", "基金", "股票") to "investment",
        listOf("红包") to "red_packet",
        listOf("报销") to "reimbursement",
        listOf("退款") to "refund",
    )

    private data class NormalizedBillRow(
        val sourceIndex: Int,
        val rowNumber: Int,
        val occurredAtEpochMillis: Long,
        val localDateEpochDay: Long,
        val hasExplicitTime: Boolean,
        val type: TransactionType,
        val amount: Money,
        val merchant: String,
        val note: String,
        val paymentMethodHint: String,
        val rawCategoryName: String,
        val extraCategoryContext: String,
        val tagNames: List<String>,
        val excludeFromStats: Boolean,
    )

    internal data class PreviewReferenceData(
        val existingTransactions: List<Transaction>,
        val activeCategories: List<Category>,
        val correctionRules: List<CorrectionRule>,
        val categoryNamesById: Map<Long, String>,
        val accountNamesById: Map<Long, String>,
        val correctionEngine: CategoryCorrectionEngine,
    )

    private data class PreviewBuildContext(
        val source: ImportSource,
        val fileName: String,
        val format: BillImportFormat,
        val detectedCharset: String?,
        val skippedNonSettledCount: Int,
        val malformedRows: List<BillRowError>,
        val normalizedRows: List<NormalizedBillRow>,
        val candidates: List<ImportCandidateRecord>,
        val reference: PreviewReferenceData,
    )

    fun buildFromWeChat(
        parseResult: WeChatBillParseResult,
        fileName: String,
        reference: PreviewReferenceData,
    ): BillImportSessionPreview {
        val normalized = parseResult.entries.mapIndexed { index, entry ->
            val trimmedTradeType = entry.tradeType.trim()
            val explicitCategory = if (isGenericWeChatTradeType(trimmedTradeType)) "" else trimmedTradeType
            NormalizedBillRow(
                sourceIndex = index,
                rowNumber = entry.rowNumber,
                occurredAtEpochMillis = entry.occurredAtEpochMillis,
                localDateEpochDay = entry.localDateEpochDay,
                hasExplicitTime = true,
                type = entry.transactionType,
                amount = entry.amount,
                merchant = entry.counterparty.trim(),
                note = composeReadableNote(
                    primaryParts = listOf(entry.product, entry.remark),
                    paymentMethodHint = entry.paymentMethod,
                ),
                paymentMethodHint = entry.paymentMethod.trim(),
                rawCategoryName = explicitCategory,
                extraCategoryContext = trimmedTradeType,
                tagNames = emptyList(),
                excludeFromStats = entry.excludeFromStats || entry.isNeutral,
            )
        }
        val candidates = parseResult.entries.mapIndexed { index, entry ->
            ImportCandidateRecord.fromWeChatEntry(sourceIndex = index, entry = entry)
        }
        return buildPreview(
            PreviewBuildContext(
                source = ImportSource.WECHAT,
                fileName = fileName,
                format = parseResult.format,
                detectedCharset = if (parseResult.format == BillImportFormat.CSV) "UTF-8" else null,
                skippedNonSettledCount = 0,
                malformedRows = parseResult.errors,
                normalizedRows = normalized,
                candidates = candidates,
                reference = reference,
            ),
        )
    }

    fun buildFromAlipay(
        parseResult: AlipayBillParseResult,
        fileName: String,
        reference: PreviewReferenceData,
    ): BillImportSessionPreview {
        val normalized = parseResult.entries.mapIndexed { index, entry ->
            NormalizedBillRow(
                sourceIndex = index,
                rowNumber = entry.rowNumber,
                occurredAtEpochMillis = entry.occurredAtEpochMillis,
                localDateEpochDay = entry.localDateEpochDay,
                hasExplicitTime = true,
                type = entry.transactionType,
                amount = entry.amount,
                merchant = entry.counterparty.trim(),
                note = composeReadableNote(
                    primaryParts = listOf(entry.product, entry.remark),
                    paymentMethodHint = entry.paymentMethod,
                ),
                paymentMethodHint = entry.paymentMethod.trim(),
                rawCategoryName = entry.categoryName.trim(),
                extraCategoryContext = entry.categoryName.trim(),
                tagNames = emptyList(),
                excludeFromStats = entry.excludeFromStats || entry.isNeutral,
            )
        }
        val candidates = parseResult.entries.mapIndexed { index, entry ->
            ImportCandidateRecord.fromAlipayEntry(sourceIndex = index, entry = entry)
        }
        return buildPreview(
            PreviewBuildContext(
                source = ImportSource.ALIPAY,
                fileName = fileName,
                format = parseResult.format,
                detectedCharset = parseResult.metadata.detectedCharset,
                skippedNonSettledCount = parseResult.skippedRows.size,
                malformedRows = parseResult.errors,
                normalizedRows = normalized,
                candidates = candidates,
                reference = reference,
            ),
        )
    }

    fun buildFromCustom(
        parseResult: CustomBillParseResult,
        fileName: String,
        reference: PreviewReferenceData,
    ): BillImportSessionPreview {
        val importSource = when (parseResult.format) {
            BillImportFormat.CSV -> ImportSource.CUSTOM_CSV
            BillImportFormat.XLSX -> ImportSource.CUSTOM_XLSX
        }
        val normalized = parseResult.entries.mapIndexed { index, entry ->
            NormalizedBillRow(
                sourceIndex = index,
                rowNumber = entry.rowNumber,
                occurredAtEpochMillis = entry.occurredAtEpochMillis,
                localDateEpochDay = entry.localDateEpochDay,
                hasExplicitTime = entry.hasExplicitTime,
                type = entry.transactionType,
                amount = entry.amount,
                merchant = entry.counterparty.trim(),
                note = composeReadableNote(
                    primaryParts = listOf(entry.note),
                    paymentMethodHint = entry.accountName,
                ),
                paymentMethodHint = entry.accountName.trim(),
                rawCategoryName = entry.categoryName.trim(),
                extraCategoryContext = entry.categoryName.trim(),
                tagNames = entry.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                excludeFromStats = entry.excludeFromStats || entry.isNeutral,
            )
        }
        val candidates = parseResult.entries.mapIndexed { index, entry ->
            ImportCandidateRecord.fromCustomEntry(sourceIndex = index, entry = entry)
        }
        return buildPreview(
            PreviewBuildContext(
                source = importSource,
                fileName = fileName,
                format = parseResult.format,
                detectedCharset = parseResult.detectedCharset,
                skippedNonSettledCount = 0,
                malformedRows = parseResult.malformedRows,
                normalizedRows = normalized,
                candidates = candidates,
                reference = reference,
            ),
        )
    }

    private class UnknownAccumulator(
        val key: UnknownCategoryKey,
        val sourceCategoryName: String,
        val targetCategoryType: CategoryType,
        var affectedRowCount: Int = 0,
        val suggestionVotes: MutableMap<Long, Int> = linkedMapOf(),
    )

    private fun buildPreview(context: PreviewBuildContext): BillImportSessionPreview {
        val ref = context.reference
        val duplicateReport = ImportDuplicateDetector.detectDuplicatesWithTransactions(
            candidates = context.candidates,
            existingTransactions = ref.existingTransactions,
            categoryNamesById = ref.categoryNamesById,
            accountNamesById = ref.accountNamesById,
        )
        val activeCategories = ref.activeCategories.filterNot { it.archived }
        val activeByTypeAndLowerName = activeCategories.associateBy {
            it.type to it.name.trim().lowercase()
        }
        val activeById = activeCategories.associateBy { it.id }
        val unknownAccumulators = linkedMapOf<UnknownCategoryKey, UnknownAccumulator>()

        val previewRows = context.normalizedRows.mapIndexed { idx, row ->
            val assessment = duplicateReport.assessments[idx]
            val targetCategoryType = resolveTargetCategoryType(row.type)
            val resolved = resolveRowCategory(
                row = row,
                targetCategoryType = targetCategoryType,
                activeByTypeAndLowerName = activeByTypeAndLowerName,
                activeById = activeById,
                activeCategories = activeCategories,
                correctionRules = ref.correctionRules,
                correctionEngine = ref.correctionEngine,
                unknownAccumulators = unknownAccumulators,
            )
            ImportPreviewRow(
                sourceIndex = row.sourceIndex,
                rowNumber = row.rowNumber,
                occurredAtEpochMillis = row.occurredAtEpochMillis,
                localDateEpochDay = row.localDateEpochDay,
                hasExplicitTime = row.hasExplicitTime,
                type = row.type,
                amount = row.amount,
                merchant = row.merchant,
                note = row.note,
                paymentMethodHint = row.paymentMethodHint,
                rawCategoryName = row.rawCategoryName,
                tagNames = row.tagNames,
                excludeFromStats = row.excludeFromStats,
                matchedCategoryId = resolved.categoryId,
                matchedCategoryReason = resolved.reason,
                unknownCategoryKey = resolved.unknownKey,
                duplicateAssessment = assessment,
                skipImport = assessment.defaultSkip,
            )
        }

        val unknownGroups = unknownAccumulators.values.map { acc ->
            buildUnknownCategoryGroup(
                accumulator = acc,
                activeById = activeById,
                activeCategories = activeCategories,
                correctionRules = ref.correctionRules,
                correctionEngine = ref.correctionEngine,
            )
        }

        return BillImportSessionPreview(
            source = context.source,
            fileName = context.fileName,
            format = context.format,
            detectedCharset = context.detectedCharset,
            rows = previewRows,
            unknownCategories = unknownGroups,
            skippedNonSettledCount = context.skippedNonSettledCount,
            malformedRows = context.malformedRows,
        )
    }

    private data class RowCategoryResolution(
        val categoryId: Long? = null,
        val reason: String? = null,
        val unknownKey: UnknownCategoryKey? = null,
    )

    @Suppress("LongParameterList")
    private fun resolveRowCategory(
        row: NormalizedBillRow,
        targetCategoryType: CategoryType?,
        activeByTypeAndLowerName: Map<Pair<CategoryType, String>, Category>,
        activeById: Map<Long, Category>,
        activeCategories: List<Category>,
        correctionRules: List<CorrectionRule>,
        correctionEngine: CategoryCorrectionEngine,
        unknownAccumulators: MutableMap<UnknownCategoryKey, UnknownAccumulator>,
    ): RowCategoryResolution {
        if (targetCategoryType == null) {
            return RowCategoryResolution()
        }

        val rawName = row.rawCategoryName.trim()
        if (rawName.isNotEmpty()) {
            val exact = activeByTypeAndLowerName[targetCategoryType to rawName.lowercase()]
            if (exact != null) {
                return RowCategoryResolution(
                    categoryId = exact.id,
                    reason = "精确匹配分类：${exact.name}",
                )
            }
        }

        val match = correctionEngine.match(
            request = CategoryCorrectionRequest(
                merchant = row.merchant.ifBlank { null },
                note = row.note.ifBlank { null },
                rawText = row.extraCategoryContext.ifBlank { rawName.ifBlank { null } },
                transactionType = row.type,
            ),
            rules = correctionRules,
            availableCategories = activeCategories,
        )
        val matchedActiveCategory = match?.categoryId?.let(activeById::get)
            ?.takeIf { it.type == targetCategoryType }

        val unknownKey = if (rawName.isNotEmpty()) {
            val key = UnknownCategoryKey.of(rawName, targetCategoryType)
            val acc = unknownAccumulators.getOrPut(key) {
                UnknownAccumulator(
                    key = key,
                    sourceCategoryName = rawName,
                    targetCategoryType = targetCategoryType,
                )
            }
            acc.affectedRowCount += 1
            if (matchedActiveCategory != null) {
                acc.suggestionVotes[matchedActiveCategory.id] =
                    (acc.suggestionVotes[matchedActiveCategory.id] ?: 0) + 1
            }
            key
        } else {
            null
        }

        return RowCategoryResolution(
            categoryId = matchedActiveCategory?.id,
            reason = if (matchedActiveCategory != null) match?.reason else null,
            unknownKey = unknownKey,
        )
    }

    private fun buildUnknownCategoryGroup(
        accumulator: UnknownAccumulator,
        activeById: Map<Long, Category>,
        activeCategories: List<Category>,
        correctionRules: List<CorrectionRule>,
        correctionEngine: CategoryCorrectionEngine,
    ): UnknownCategoryGroup {
        val representativeTxType = when (accumulator.targetCategoryType) {
            CategoryType.EXPENSE -> TransactionType.EXPENSE
            CategoryType.INCOME -> TransactionType.INCOME
        }
        val nameOnlyMatch = correctionEngine.match(
            request = CategoryCorrectionRequest(
                rawText = accumulator.sourceCategoryName,
                transactionType = representativeTxType,
            ),
            rules = correctionRules,
            availableCategories = activeCategories,
        )?.categoryId?.let(activeById::get)?.takeIf { it.type == accumulator.targetCategoryType }

        val votedCategoryId = accumulator.suggestionVotes.entries
            .maxByOrNull { it.value }
            ?.key
        val suggestedCategoryId = nameOnlyMatch?.id ?: votedCategoryId
        val suggestedCategory = suggestedCategoryId?.let(activeById::get)

        val defaultIconKey = suggestIconKey(
            sourceCategoryName = accumulator.sourceCategoryName,
            fallbackCategory = suggestedCategory,
        )
        val defaultColorArgb = suggestColorArgb(
            sourceCategoryName = accumulator.sourceCategoryName,
            targetCategoryType = accumulator.targetCategoryType,
            fallbackCategory = suggestedCategory,
        )
        val initialResolution = if (suggestedCategoryId != null) {
            CategoryResolutionAction.MapToExisting(suggestedCategoryId)
        } else {
            CategoryResolutionAction.LeaveUncategorized
        }

        return UnknownCategoryGroup(
            key = accumulator.key,
            sourceCategoryName = accumulator.sourceCategoryName,
            targetCategoryType = accumulator.targetCategoryType,
            affectedRowCount = accumulator.affectedRowCount,
            suggestedCategoryId = suggestedCategoryId,
            suggestedIconKey = defaultIconKey,
            suggestedColorArgb = defaultColorArgb,
            resolution = initialResolution,
        )
    }

    internal fun isGenericWeChatTradeType(tradeType: String): Boolean {
        val trimmed = tradeType.trim()
        val prefix = trimmed.substringBefore('-').trim()
        return trimmed.isEmpty() ||
            trimmed in GENERIC_WECHAT_TRADE_TYPES ||
            trimmed.endsWith("-退款") ||
            trimmed.endsWith("退款") ||
            prefix in GENERIC_WECHAT_TRADE_TYPES
    }

    internal fun resolveTargetCategoryType(type: TransactionType): CategoryType? = when (type) {
        TransactionType.EXPENSE,
        TransactionType.REFUND,
        -> CategoryType.EXPENSE

        TransactionType.INCOME -> CategoryType.INCOME

        TransactionType.TRANSFER,
        TransactionType.DEBT_REPAYMENT,
        TransactionType.BALANCE_ADJUSTMENT,
        -> null
    }

    internal fun composeReadableNote(
        primaryParts: List<String>,
        paymentMethodHint: String,
    ): String {
        val dedupedPrimary = mutableListOf<String>()
        for (raw in primaryParts) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val alreadyCovered = dedupedPrimary.any {
                it.equals(trimmed, ignoreCase = true) || it.contains(trimmed, ignoreCase = true)
            }
            if (!alreadyCovered) {
                dedupedPrimary.add(trimmed)
            }
        }
        val baseNote = dedupedPrimary.joinToString(" · ")
        val trimmedPayment = paymentMethodHint.trim()
        return when {
            trimmedPayment.isEmpty() -> baseNote
            baseNote.isEmpty() -> "支付方式：$trimmedPayment"
            baseNote.contains(trimmedPayment, ignoreCase = true) -> baseNote
            else -> "$baseNote · 支付方式：$trimmedPayment"
        }
    }

    internal fun suggestIconKey(
        sourceCategoryName: String,
        fallbackCategory: Category? = null,
    ): String {
        val lower = sourceCategoryName.trim().lowercase()
        for ((keywords, iconKey) in ICON_KEYWORD_RULES) {
            if (keywords.any { lower.contains(it) } && CategoryIconCatalog.containsKey(iconKey)) {
                return iconKey
            }
        }
        val fallbackKey = fallbackCategory?.iconKey
        return if (fallbackKey != null && CategoryIconCatalog.containsKey(fallbackKey)) {
            fallbackKey
        } else {
            CategoryIconCatalog.DEFAULT_ICON_KEY
        }
    }

    internal fun suggestColorArgb(
        sourceCategoryName: String,
        targetCategoryType: CategoryType,
        fallbackCategory: Category? = null,
    ): Long {
        if (fallbackCategory != null) {
            return fallbackCategory.colorArgb
        }
        val palette = CategoryColorPalette.colors
        if (palette.isEmpty()) {
            return if (targetCategoryType == CategoryType.INCOME) {
                CategoryColorPalette.defaultIncomeColorArgb
            } else {
                CategoryColorPalette.defaultExpenseColorArgb
            }
        }
        val index = Math.floorMod(sourceCategoryName.trim().hashCode(), palette.size)
        return palette[index]
    }
}
