package com.nullcost.core.parser

import java.util.Locale

private enum class HeaderFieldKind {
    DATE,
    AMOUNT,
    EXPENSE_AMOUNT,
    INCOME_AMOUNT,
    DIRECTION,
    CATEGORY,
    ACCOUNT,
    COUNTERPARTY,
    NOTE,
    TAG,
}

/**
 * Deterministic header-row detection and column-mapping auto-suggestion heuristics
 * for arbitrary Chinese and English CSV/XLSX bill exports.
 */
internal object CustomBillHeaderHeuristics {
    private const val MAX_HEADER_SCAN_ROWS: Int = 35
    private const val SAMPLE_SIGN_CHECK_ROWS: Int = 20

    private val FIELD_KEYWORDS: Map<HeaderFieldKind, List<String>> = mapOf(
        HeaderFieldKind.DATE to listOf(
            "交易时间", "交易创建时间", "记账时间", "记账日期", "交易日期", "发生时间", "发生日期",
            "消费时间", "消费日期", "付款时间", "账单日期", "日期时间", "时间", "日期",
            "transaction date", "trans date", "trade time", "date", "datetime", "time", "timestamp",
        ),
        HeaderFieldKind.EXPENSE_AMOUNT to listOf(
            "支出金额", "支出(元)", "支出（元）", "出账金额", "借方金额", "借方发生额", "付款金额", "支出",
            "expense amount", "debit amount", "debit", "outflow", "expense", "withdrawal",
        ),
        HeaderFieldKind.INCOME_AMOUNT to listOf(
            "收入金额", "收入(元)", "收入（元）", "入账金额", "贷方金额", "贷方发生额", "收款金额", "收入",
            "income amount", "credit amount", "credit", "inflow", "income", "deposit",
        ),
        HeaderFieldKind.AMOUNT to listOf(
            "金额(元)", "金额（元）", "交易金额", "发生额", "发生金额", "记账金额", "账单金额", "金额",
            "transaction amount", "amount", "value", "money", "price", "total", "sum",
        ),
        HeaderFieldKind.DIRECTION to listOf(
            "收/支", "收支", "收支类型", "收支方向", "资金方向", "方向", "借贷标志", "交易类型", "类型",
            "direction", "flow", "type", "in/out", "income/expense", "dr/cr", "debit/credit",
        ),
        HeaderFieldKind.CATEGORY to listOf(
            "交易分类", "账单分类", "收支分类", "消费分类", "一级分类", "分类", "类别", "科目", "类目",
            "category", "sub-category", "subcategory", "class",
        ),
        HeaderFieldKind.ACCOUNT to listOf(
            "收/付款方式", "支付方式", "付款方式", "交易账户", "资金账户", "结算账户", "账户", "账号", "钱包", "卡片",
            "account", "payment method", "wallet", "card", "bank", "source",
        ),
        HeaderFieldKind.COUNTERPARTY to listOf(
            "交易对方", "商户名称", "对方户名", "对方名称", "收款方", "付款方", "商家", "商户", "店铺",
            "counterparty", "merchant", "payee", "vendor", "shop", "store",
        ),
        HeaderFieldKind.NOTE to listOf(
            "商品说明", "商品名称", "交易说明", "摘要", "备注", "附言", "说明", "描述", "详情", "明细",
            "note", "notes", "memo", "remark", "remarks", "description", "summary", "detail", "item",
        ),
        HeaderFieldKind.TAG to listOf(
            "标签", "账单标签", "标记", "项目",
            "tag", "tags", "label", "labels",
        ),
    )

    fun locateSuggestedHeaderRow(rows: List<BillTableRow>): Int {
        if (rows.isEmpty()) return 0
        var bestIndex = rows.indexOfFirst { !CustomBillDirectionClassifier.isBlankOrDecorativeRow(it.cells) }
            .coerceAtLeast(0)
        var bestScore = -1
        val limit = minOf(rows.size, MAX_HEADER_SCAN_ROWS)

        for (index in 0 until limit) {
            val score = scoreHeaderCandidate(rows[index].cells)
            if (score > bestScore) {
                bestScore = score
                bestIndex = index
            }
        }
        return bestIndex
    }

    private data class ColumnMatchResult(
        val columns: Map<HeaderFieldKind, Int>,
        val exactKinds: Set<HeaderFieldKind>,
    )

    private data class ResolvedAmountColumns(
        val single: Int?,
        val expense: Int?,
        val income: Int?,
    )

    fun suggestMapping(
        rows: List<BillTableRow>,
        headerRowIndex: Int,
        sheetIndex: Int,
        allowXlsxNumericVariants: Boolean,
    ): CustomColumnMapping? {
        val headerRow = rows.getOrNull(headerRowIndex) ?: return null
        val matchResult = matchColumns(headerRow.cells)
        val matched = matchResult.columns
        val dateCol = matched[HeaderFieldKind.DATE] ?: return null
        val amountCols = resolveAmountColumns(matchResult) ?: return null

        val directionCol = matched[HeaderFieldKind.DIRECTION]
        val directionMode = inferDirectionMode(
            rows = rows,
            dataStartRowIndex = headerRowIndex + 1,
            amountColumnIndex = amountCols.single,
            directionColumnIndex = directionCol,
            usesSplitColumns = amountCols.single == null,
            allowXlsxNumericVariants = allowXlsxNumericVariants,
        )

        return CustomColumnMapping(
            dateColumnIndex = dateCol,
            amountColumnIndex = amountCols.single,
            expenseAmountColumnIndex = amountCols.expense,
            incomeAmountColumnIndex = amountCols.income,
            headerRowIndex = headerRowIndex,
            dataStartRowIndex = headerRowIndex + 1,
            sheetIndex = sheetIndex,
            directionColumnIndex = directionCol,
            directionMode = directionMode,
            defaultDirection = CustomBillDirection.EXPENSE,
            categoryColumnIndex = matched[HeaderFieldKind.CATEGORY],
            accountColumnIndex = matched[HeaderFieldKind.ACCOUNT],
            counterpartyColumnIndex = matched[HeaderFieldKind.COUNTERPARTY],
            noteColumnIndex = matched[HeaderFieldKind.NOTE],
            tagColumnIndex = matched[HeaderFieldKind.TAG],
        )
    }

    private fun resolveAmountColumns(matchResult: ColumnMatchResult): ResolvedAmountColumns? {
        val single = matchResult.columns[HeaderFieldKind.AMOUNT]
        val expense = matchResult.columns[HeaderFieldKind.EXPENSE_AMOUNT]
        val income = matchResult.columns[HeaderFieldKind.INCOME_AMOUNT]
        val hasSplit = expense != null && income != null && expense != income
        val exactSingle = single != null && HeaderFieldKind.AMOUNT in matchResult.exactKinds
        val exactSplit = hasSplit &&
            HeaderFieldKind.EXPENSE_AMOUNT in matchResult.exactKinds &&
            HeaderFieldKind.INCOME_AMOUNT in matchResult.exactKinds
        return when {
            exactSingle -> ResolvedAmountColumns(single = single, expense = null, income = null)
            exactSplit -> ResolvedAmountColumns(single = null, expense = expense, income = income)
            single != null -> ResolvedAmountColumns(single = single, expense = null, income = null)
            hasSplit -> ResolvedAmountColumns(single = null, expense = expense, income = income)
            else -> null
        }
    }

    private fun scoreHeaderCandidate(cells: List<String>): Int {
        val nonEmpty = cells.map(BillValueParsers::cleanCellText).filter { it.isNotEmpty() }
        if (nonEmpty.size < 2) return 0
        val matched = matchColumns(cells).columns
        val hasDate = HeaderFieldKind.DATE in matched
        val hasAmount = HeaderFieldKind.AMOUNT in matched ||
            (HeaderFieldKind.EXPENSE_AMOUNT in matched && HeaderFieldKind.INCOME_AMOUNT in matched)

        var score = matched.size * 25
        if (hasDate) score += 40
        if (hasAmount) score += 40
        if (HeaderFieldKind.DIRECTION in matched) score += 15
        if (nonEmpty.any { it.length > 40 }) score -= 20
        return score
    }

    private fun matchColumns(cells: List<String>): ColumnMatchResult {
        val result = linkedMapOf<HeaderFieldKind, Int>()
        val exactKinds = mutableSetOf<HeaderFieldKind>()
        val usedIndices = mutableSetOf<Int>()

        // Pass 1: exact keyword matches (highest precision)
        for (kind in HeaderFieldKind.entries) {
            val matchIndex = findBestColumnForKind(cells, kind, usedIndices, exactOnly = true)
            if (matchIndex != null) {
                result[kind] = matchIndex
                exactKinds.add(kind)
                usedIndices.add(matchIndex)
            }
        }
        // Pass 2: containment keyword matches for remaining kinds
        for (kind in HeaderFieldKind.entries) {
            if (kind in result) continue
            val matchIndex = findBestColumnForKind(cells, kind, usedIndices, exactOnly = false)
            if (matchIndex != null) {
                result[kind] = matchIndex
                usedIndices.add(matchIndex)
            }
        }
        return ColumnMatchResult(columns = result, exactKinds = exactKinds)
    }

    private val SPLIT_AMOUNT_MARKERS: List<String> = listOf("支出", "收入", "debit", "credit")

    private fun findBestColumnForKind(
        cells: List<String>,
        kind: HeaderFieldKind,
        usedIndices: Set<Int>,
        exactOnly: Boolean,
    ): Int? {
        val keywords = FIELD_KEYWORDS[kind].orEmpty()
        var bestIndex: Int? = null
        var bestPriority = Int.MAX_VALUE

        for (colIndex in cells.indices) {
            if (colIndex !in usedIndices) {
                val normalizedHeader = normalizeHeaderCell(cells[colIndex])
                val priority = if (normalizedHeader.isNotEmpty()) {
                    matchKeywordPriority(normalizedHeader, keywords, kind, exactOnly)
                } else {
                    null
                }
                if (priority != null && priority < bestPriority) {
                    bestPriority = priority
                    bestIndex = colIndex
                }
            }
        }
        return bestIndex
    }

    private fun matchKeywordPriority(
        header: String,
        keywords: List<String>,
        kind: HeaderFieldKind,
        exactOnly: Boolean,
    ): Int? {
        val exactIndex = keywords.indexOf(header)
        val blockedAsSplitAmount = kind == HeaderFieldKind.AMOUNT && SPLIT_AMOUNT_MARKERS.any(header::contains)
        return when {
            exactIndex >= 0 -> exactIndex
            exactOnly || blockedAsSplitAmount -> null
            else -> {
                val partialIndex = keywords.indexOfFirst { kw -> kw.length >= 2 && header.contains(kw) }
                if (partialIndex >= 0) keywords.size + partialIndex else null
            }
        }
    }

    private fun inferDirectionMode(
        rows: List<BillTableRow>,
        dataStartRowIndex: Int,
        amountColumnIndex: Int?,
        directionColumnIndex: Int?,
        usesSplitColumns: Boolean,
        allowXlsxNumericVariants: Boolean,
    ): CustomDirectionMode {
        if (usesSplitColumns) return CustomDirectionMode.AUTO
        if (directionColumnIndex != null) return CustomDirectionMode.DIRECTION_COLUMN
        if (amountColumnIndex == null) return CustomDirectionMode.DEFAULT_DIRECTION

        val endIndex = minOf(rows.size, dataStartRowIndex + SAMPLE_SIGN_CHECK_ROWS)
        var sawNegative = false
        for (i in dataStartRowIndex until endIndex) {
            val cell = rows[i].cells.getOrNull(amountColumnIndex).orEmpty()
            val parsed = CustomBillValueParsers.parseFlexibleAmount(cell, allowXlsxNumericVariants)
            if (parsed != null && parsed.signedAmount.isNegative) {
                sawNegative = true
                break
            }
        }
        return if (sawNegative) CustomDirectionMode.SIGNED_AMOUNT else CustomDirectionMode.DEFAULT_DIRECTION
    }

    private fun normalizeHeaderCell(raw: String): String =
        CustomBillValueParsers.toHalfWidth(BillValueParsers.cleanCellText(raw))
            .lowercase(Locale.ROOT)
            .replace(Regex("""\s+"""), " ")
}
