package com.nullcost.feature.settings

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.ImportBatchEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.model.LedgerCalculator
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.AlipayBillParser
import com.nullcost.core.parser.CategoryCorrectionEngine
import com.nullcost.core.parser.CustomBillParser
import com.nullcost.core.parser.CustomBillTablePreview
import com.nullcost.core.parser.CustomColumnMapping
import com.nullcost.core.parser.DuplicateStatus
import com.nullcost.core.parser.WeChatBillParser
import com.nullcost.core.ui.components.CategoryIconCatalog
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Offline repository driving historical bill import previews, atomic batch commits,
 * unknown category creation, and manual batch-level soft revert.
 *
 * CRITICAL ACCOUNTING INVARIANT:
 * Historical bill imports NEVER alter any existing account's current balance.
 * Every imported [TransactionEntity] is persisted with `accountId = null` and
 * `targetAccountId = null`, so untouched historical rows never touch `accountDao` on
 * [commitImport] or [revertImportBatch]. If a user later manually edits an imported row in
 * Ledger to attach an account, [revertImportBatch] cleanly rolls back that row's exact
 * integer-cent delta so Recycle Bin restoration remains consistent.
 */
class BillImportRepository(
    private val database: NullCostDatabase,
    private val correctionEngine: CategoryCorrectionEngine = CategoryCorrectionEngine(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = WeChatBillParser.DEFAULT_ZONE_ID,
) {
    fun observeImportBatches(): Flow<List<ImportBatch>> =
        database.importBatchDao().observeAll().map { entities -> entities.map { it.toDomain() } }

    fun observeActiveCategories(): Flow<List<Category>> = combine(
        database.categoryDao().observeActiveByType(CategoryType.EXPENSE),
        database.categoryDao().observeActiveByType(CategoryType.INCOME),
    ) { expenseEntities, incomeEntities ->
        (expenseEntities + incomeEntities).map { it.toDomain() }
    }

    suspend fun prepareWeChatPreview(
        bytes: ByteArray,
        fileName: String,
    ): Result<BillImportSessionPreview> {
        val safeName = fileName.trim().ifBlank { "wechat_bill.csv" }
        val parsed = WeChatBillParser.parse(bytes = bytes, fileName = safeName, zoneId = zoneId)
        if (!parsed.isSuccess) {
            return Result.failure(IllegalArgumentException(parsed.failureMessage ?: "微信账单解析失败"))
        }
        if (parsed.entries.isEmpty()) {
            val detail = if (parsed.errors.isNotEmpty()) {
                "账单中没有有效交易（共 ${parsed.errors.size} 行解析失败）"
            } else {
                "账单中未找到可导入的交易记录"
            }
            return Result.failure(IllegalArgumentException(detail))
        }
        val dateBounds = computeEpochDayBounds(parsed.entries.map { it.localDateEpochDay })
        val referenceData = loadPreviewReferenceData(dateBounds)
        return Result.success(
            BillImportPreviewBuilder.buildFromWeChat(
                parseResult = parsed,
                fileName = safeName,
                reference = referenceData,
            ),
        )
    }

    suspend fun prepareAlipayPreview(
        bytes: ByteArray,
        fileName: String,
    ): Result<BillImportSessionPreview> {
        val safeName = fileName.trim().ifBlank { "alipay_bill.csv" }
        val parsed = AlipayBillParser.parse(bytes = bytes, fileName = safeName, zoneId = zoneId)
        if (!parsed.isSuccess) {
            return Result.failure(IllegalArgumentException(parsed.failureMessage ?: "支付宝账单解析失败"))
        }
        if (parsed.entries.isEmpty()) {
            val detail = when {
                parsed.skippedRows.isNotEmpty() ->
                    "账单中仅有 ${parsed.skippedRows.size} 笔已关闭/未支付/失败交易，无可导入的有效流水"
                parsed.errors.isNotEmpty() ->
                    "账单中没有有效交易（共 ${parsed.errors.size} 行解析失败）"
                else -> "账单中未找到可导入的交易记录"
            }
            return Result.failure(IllegalArgumentException(detail))
        }
        val dateBounds = computeEpochDayBounds(parsed.entries.map { it.localDateEpochDay })
        val referenceData = loadPreviewReferenceData(dateBounds)
        return Result.success(
            BillImportPreviewBuilder.buildFromAlipay(
                parseResult = parsed,
                fileName = safeName,
                reference = referenceData,
            ),
        )
    }

    suspend fun inspectCustomTable(
        bytes: ByteArray,
        fileName: String,
        sheetIndex: Int = 0,
        headerRowIndexOverride: Int? = null,
    ): Result<CustomBillTablePreview> {
        val safeName = fileName.trim().ifBlank { "custom_bill.csv" }
        val tablePreview = CustomBillParser.inspectTable(
            bytes = bytes,
            fileName = safeName,
            sheetIndex = sheetIndex,
            headerRowIndexOverride = headerRowIndexOverride,
        )
        return if (tablePreview.isSuccess) {
            Result.success(tablePreview)
        } else {
            Result.failure(IllegalArgumentException(tablePreview.failureMessage ?: "无法读取自定义账单表格"))
        }
    }

    suspend fun prepareCustomPreview(
        bytes: ByteArray,
        fileName: String,
        mapping: CustomColumnMapping,
    ): Result<BillImportSessionPreview> {
        val safeName = fileName.trim().ifBlank { "custom_bill.csv" }
        val parsed = CustomBillParser.parse(
            bytes = bytes,
            mapping = mapping,
            fileName = safeName,
            zoneId = zoneId,
        )
        if (!parsed.isSuccess) {
            return Result.failure(IllegalArgumentException(parsed.failureMessage ?: "自定义表格解析失败"))
        }
        if (parsed.entries.isEmpty()) {
            val detail = if (parsed.malformedRows.isNotEmpty()) {
                "自定义表格中没有有效交易（共 ${parsed.malformedRows.size} 行格式异常）"
            } else {
                "自定义表格中未找到可导入的交易记录"
            }
            return Result.failure(IllegalArgumentException(detail))
        }
        val dateBounds = computeEpochDayBounds(parsed.entries.map { it.localDateEpochDay })
        val referenceData = loadPreviewReferenceData(dateBounds)
        return Result.success(
            BillImportPreviewBuilder.buildFromCustom(
                parseResult = parsed,
                fileName = safeName,
                reference = referenceData,
            ),
        )
    }

    suspend fun commitImport(preview: BillImportSessionPreview): Result<BillImportCommitResult> {
        val selectedRows = preview.rows.filterNot { it.skipImport }
        if (selectedRows.isEmpty()) {
            return Result.failure(IllegalArgumentException("没有可导入的流水，请至少保留 1 笔记录"))
        }

        val skippedDuplicateCount = preview.rows.count {
            it.skipImport && it.duplicateAssessment.status != DuplicateStatus.UNIQUE
        }

        return runCatching {
            database.withTransaction {
                val now = clock()
                val resolutionByKey = preview.unknownCategories.associateBy { it.key }
                val referencedUnknownKeys = selectedRows.mapNotNull { it.unknownCategoryKey }.toSet()
                val categoryCreation = resolveOrCreateCategories(
                    groups = preview.unknownCategories.filter { it.key in referencedUnknownKeys },
                    now = now,
                )

                val safeFileName = preview.fileName.trim().ifBlank { "historical_bill" }
                val batchId = database.importBatchDao().insert(
                    ImportBatchEntity(
                        source = preview.source,
                        fileName = safeFileName,
                        importedCount = selectedRows.size,
                        skippedDuplicateCount = skippedDuplicateCount,
                        createdAtEpochMillis = now,
                        revertedAtEpochMillis = null,
                    ),
                )

                val activeTagIdsByLowerName = database.tagDao().getAll()
                    .asSequence()
                    .filterNot { it.archived }
                    .associate { it.name.trim().lowercase() to it.id }

                val entities = selectedRows.map { row ->
                    val effectiveCategoryId = resolveEffectiveCategoryId(
                        row = row,
                        resolutionByKey = resolutionByKey,
                        createdCategoryIds = categoryCreation.categoryIdByKey,
                    )
                    // Accounting invariant: historical imports NEVER bind accountId or targetAccountId.
                    TransactionEntity(
                        type = row.type,
                        amountCents = row.amount.cents,
                        occurredAtEpochMillis = row.occurredAtEpochMillis,
                        localDateEpochDay = row.localDateEpochDay,
                        categoryId = effectiveCategoryId,
                        accountId = null,
                        targetAccountId = null,
                        note = row.note,
                        merchant = row.merchant,
                        excludeFromStats = row.excludeFromStats || row.type.isInternalTransfer,
                        refundOfId = null,
                        importBatchId = batchId,
                        receiptRelativePath = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        deletedAtEpochMillis = null,
                    )
                }

                insertTransactionsWithTags(
                    rows = selectedRows,
                    entities = entities,
                    activeTagIdsByLowerName = activeTagIdsByLowerName,
                )

                BillImportCommitResult(
                    batchId = batchId,
                    source = preview.source,
                    fileName = safeFileName,
                    importedCount = selectedRows.size,
                    skippedDuplicateCount = skippedDuplicateCount,
                    createdCategoryNames = categoryCreation.createdCategoryNames,
                )
            }
        }
    }

    suspend fun revertImportBatch(batchId: Long): Result<BillImportRevertResult> = runCatching {
        database.withTransaction {
            val batch = database.importBatchDao().getById(batchId)
                ?: throw IllegalArgumentException("未找到导入批次 #$batchId")
            check(batch.revertedAtEpochMillis == null) {
                "导入批次 #$batchId 已撤销，请勿重复操作"
            }

            val activeRows = database.transactionDao().getActiveByImportBatch(batchId)
            ensureNoExternalActiveRefunds(activeRows = activeRows, batchId = batchId)

            val now = clock()
            val linkedRows = activeRows.filter { it.accountId != null || it.targetAccountId != null }
            if (linkedRows.isNotEmpty()) {
                rollbackLinkedAccountBalances(linkedRows = linkedRows, now = now)
            }

            val softDeletedCount = database.transactionDao().softDeleteByImportBatch(
                importBatchId = batchId,
                deletedAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            val updatedBatches = database.importBatchDao().markReverted(
                id = batchId,
                revertedAtEpochMillis = now,
            )
            check(updatedBatches == 1) {
                "导入批次 #$batchId 已撤销，请勿重复操作"
            }
            BillImportRevertResult(
                batchId = batchId,
                softDeletedCount = softDeletedCount,
                revertedAtEpochMillis = now,
            )
        }
    }

    private suspend fun ensureNoExternalActiveRefunds(
        activeRows: List<TransactionEntity>,
        batchId: Long,
    ) {
        val transactionDao = database.transactionDao()
        for (row in activeRows) {
            if (row.type != TransactionType.EXPENSE) continue
            val activeRefunds = transactionDao.getRefundsForTransaction(row.id)
            check(activeRefunds.none { it.importBatchId != batchId }) {
                "该批次中存在已关联手动退款的支出记录，请先处理对应退款后再撤销整批导入"
            }
        }
    }

    private suspend fun rollbackLinkedAccountBalances(
        linkedRows: List<TransactionEntity>,
        now: Long,
    ) {
        val involvedIds = buildSet {
            for (row in linkedRows) {
                row.accountId?.let(::add)
                row.targetAccountId?.let(::add)
            }
        }
        if (involvedIds.isEmpty()) return

        val accountDao = database.accountDao()
        val accountsById = accountDao.getByIds(involvedIds.toList())
            .associate { it.id to it.toDomain() }
        val netRevertByAccountId = linkedMapOf<Long, Money>()

        for (row in linkedRows) {
            val domainTx = row.toDomain()
            val txAccountIds = listOfNotNull(row.accountId, row.targetAccountId).distinct()
            for (accountId in txAccountIds) {
                val account = accountsById[accountId] ?: continue
                val appliedDelta = LedgerCalculator.balanceDeltaForAccount(account, domainTx)
                if (!appliedDelta.isZero) {
                    val existing = netRevertByAccountId[accountId] ?: Money.ZERO
                    netRevertByAccountId[accountId] = existing - appliedDelta
                }
            }
        }

        for ((accountId, netRevertDelta) in netRevertByAccountId) {
            if (!netRevertDelta.isZero) {
                accountDao.adjustBalance(
                    id = accountId,
                    deltaCents = netRevertDelta.cents,
                    updatedAtEpochMillis = now,
                )
            }
        }
    }

    private suspend fun loadPreviewReferenceData(
        dateBounds: LongRange,
    ): BillImportPreviewBuilder.PreviewReferenceData {
        val allCategories = database.categoryDao().getAll().map { it.toDomain() }
        val activeCategories = allCategories.filterNot { it.archived }
        val categoryNamesById = allCategories.associate { it.id to it.name }
        val accountNamesById = database.accountDao().getAll().associate { it.id to it.name }
        val correctionRules = database.correctionRuleDao().getAll().map { it.toDomain() }
        val existingTransactions = database.transactionDao()
            .getByDateRange(
                startEpochDay = dateBounds.first,
                endEpochDay = dateBounds.last,
            )
            .map { it.toDomain() }
        return BillImportPreviewBuilder.PreviewReferenceData(
            existingTransactions = existingTransactions,
            activeCategories = activeCategories,
            correctionRules = correctionRules,
            categoryNamesById = categoryNamesById,
            accountNamesById = accountNamesById,
            correctionEngine = correctionEngine,
        )
    }

    private data class CategoryCreationOutcome(
        val categoryIdByKey: Map<UnknownCategoryKey, Long>,
        val createdCategoryNames: List<String>,
    )

    private suspend fun resolveOrCreateCategories(
        groups: List<UnknownCategoryGroup>,
        now: Long,
    ): CategoryCreationOutcome {
        val createRequests = groups.mapNotNull { group ->
            val action = group.resolution as? CategoryResolutionAction.CreateNew ?: return@mapNotNull null
            group.key to action
        }
        if (createRequests.isEmpty()) {
            return CategoryCreationOutcome(emptyMap(), emptyList())
        }

        val categoryDao = database.categoryDao()
        val workingCategories = categoryDao.getAll().toMutableList()
        val resolvedIds = linkedMapOf<UnknownCategoryKey, Long>()
        val createdNames = mutableListOf<String>()

        for ((key, action) in createRequests) {
            val trimmedName = action.name.trim()
            if (trimmedName.isEmpty()) continue
            val existingIndex = workingCategories.indexOfFirst {
                it.type == action.type && it.name.trim().equals(trimmedName, ignoreCase = true)
            }
            if (existingIndex >= 0) {
                val existing = workingCategories[existingIndex]
                if (existing.archived) {
                    val nextSortOrder = nextActiveCategorySortOrder(workingCategories, action.type)
                    val restored = existing.copy(archived = false, sortOrder = nextSortOrder)
                    categoryDao.update(restored)
                    workingCategories[existingIndex] = restored
                }
                resolvedIds[key] = existing.id
            } else {
                val nextSortOrder = nextActiveCategorySortOrder(workingCategories, action.type)
                val validIconKey = if (CategoryIconCatalog.containsKey(action.iconKey)) {
                    action.iconKey.trim().lowercase()
                } else {
                    CategoryIconCatalog.DEFAULT_ICON_KEY
                }
                val newEntity = CategoryEntity(
                    name = trimmedName,
                    type = action.type,
                    iconKey = validIconKey,
                    colorArgb = action.colorArgb,
                    sortOrder = nextSortOrder,
                    isBuiltIn = false,
                    archived = false,
                    createdAtEpochMillis = now,
                )
                val insertedId = categoryDao.insert(newEntity)
                workingCategories.add(newEntity.copy(id = insertedId))
                resolvedIds[key] = insertedId
                createdNames.add(trimmedName)
            }
        }
        return CategoryCreationOutcome(resolvedIds, createdNames)
    }

    private fun nextActiveCategorySortOrder(
        categories: List<CategoryEntity>,
        type: CategoryType,
    ): Int = (categories.filter { it.type == type && !it.archived }.maxOfOrNull { it.sortOrder } ?: -1) + 1

    private fun resolveEffectiveCategoryId(
        row: ImportPreviewRow,
        resolutionByKey: Map<UnknownCategoryKey, UnknownCategoryGroup>,
        createdCategoryIds: Map<UnknownCategoryKey, Long>,
    ): Long? {
        if (row.type.isInternalTransfer) return null
        val key = row.unknownCategoryKey
        if (key != null) {
            return when (val resolution = resolutionByKey[key]?.resolution) {
                is CategoryResolutionAction.MapToExisting -> resolution.categoryId
                is CategoryResolutionAction.CreateNew -> createdCategoryIds[key]
                CategoryResolutionAction.LeaveUncategorized,
                null,
                -> null
            }
        }
        return row.matchedCategoryId
    }

    private suspend fun insertTransactionsWithTags(
        rows: List<ImportPreviewRow>,
        entities: List<TransactionEntity>,
        activeTagIdsByLowerName: Map<String, Long>,
    ) {
        val transactionDao = database.transactionDao()
        var offset = 0
        while (offset < entities.size) {
            val end = minOf(offset + INSERT_CHUNK_SIZE, entities.size)
            val insertedIds = transactionDao.insertAll(entities.subList(offset, end))
            if (activeTagIdsByLowerName.isNotEmpty()) {
                linkTagsForChunk(
                    rows = rows.subList(offset, end),
                    insertedIds = insertedIds,
                    activeTagIdsByLowerName = activeTagIdsByLowerName,
                )
            }
            offset = end
        }
    }

    private suspend fun linkTagsForChunk(
        rows: List<ImportPreviewRow>,
        insertedIds: List<Long>,
        activeTagIdsByLowerName: Map<String, Long>,
    ) {
        val tagDao = database.tagDao()
        for (i in insertedIds.indices) {
            val tagNames = rows[i].tagNames
            if (tagNames.isEmpty()) continue
            val matchedTagIds = tagNames
                .mapNotNull { activeTagIdsByLowerName[it.trim().lowercase()] }
                .distinct()
            if (matchedTagIds.isNotEmpty()) {
                tagDao.replaceTransactionTags(insertedIds[i], matchedTagIds)
            }
        }
    }

    private fun computeEpochDayBounds(epochDays: List<Long>): LongRange {
        val minDay = epochDays.minOrNull() ?: 0L
        val maxDay = epochDays.maxOrNull() ?: 0L
        return (minDay - DUPLICATE_DATE_MARGIN_DAYS)..(maxDay + DUPLICATE_DATE_MARGIN_DAYS)
    }

    private companion object {
        const val DUPLICATE_DATE_MARGIN_DAYS: Long = 2L
        const val INSERT_CHUNK_SIZE: Int = 200
    }
}
