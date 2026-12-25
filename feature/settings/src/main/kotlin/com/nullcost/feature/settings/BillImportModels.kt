package com.nullcost.feature.settings

import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.model.ImportSource
import com.nullcost.core.model.Money
import com.nullcost.core.model.TransactionType
import com.nullcost.core.parser.BillImportFormat
import com.nullcost.core.parser.BillRowError
import com.nullcost.core.parser.CustomBillTablePreview
import com.nullcost.core.parser.CustomColumnMapping
import com.nullcost.core.parser.DuplicateOrigin
import com.nullcost.core.parser.DuplicateStatus
import com.nullcost.core.parser.ImportDuplicateAssessment

/**
 * Maximum file size accepted by the historical bill import picker (20 MiB).
 */
const val MAX_IMPORT_FILE_BYTES: Int = 20 * 1024 * 1024

/**
 * Top-level tabs inside the Historical Bill Import screen.
 */
enum class BillImportTab {
    WIZARD,
    HISTORY,
}

/**
 * Source format selected by the user on Step 1 of the import wizard.
 */
enum class BillImportSourceOption {
    WECHAT,
    ALIPAY,
    CUSTOM,
}

/**
 * Steps of the historical bill import wizard.
 */
enum class BillImportWizardStep {
    SELECT_FILE,
    CUSTOM_MAPPING,
    PREVIEW,
    COMPLETED,
}

/**
 * Preview list filter pills for reviewing parsed rows before commit.
 */
enum class ImportDuplicateFilter {
    ALL,
    WILL_IMPORT,
    DUPLICATES,
    NEEDS_CATEGORY,
}

/**
 * Stable lookup key grouping rows that share the same unrecognized source category name
 * and compatible [CategoryType].
 */
data class UnknownCategoryKey(
    val normalizedName: String,
    val targetCategoryType: CategoryType,
) {
    companion object {
        fun of(rawName: String, targetCategoryType: CategoryType): UnknownCategoryKey =
            UnknownCategoryKey(
                normalizedName = rawName.trim().lowercase(),
                targetCategoryType = targetCategoryType,
            )
    }
}

/**
 * User-selected resolution for an unrecognized category appearing in an imported bill.
 */
sealed interface CategoryResolutionAction {
    data class MapToExisting(val categoryId: Long) : CategoryResolutionAction

    data class CreateNew(
        val name: String,
        val type: CategoryType,
        val iconKey: String,
        val colorArgb: Long,
    ) : CategoryResolutionAction

    data object LeaveUncategorized : CategoryResolutionAction
}

/**
 * Aggregated group of preview rows sharing an unrecognized source category name.
 */
data class UnknownCategoryGroup(
    val key: UnknownCategoryKey,
    val sourceCategoryName: String,
    val targetCategoryType: CategoryType,
    val affectedRowCount: Int,
    val suggestedCategoryId: Long? = null,
    val suggestedIconKey: String = "other",
    val suggestedColorArgb: Long = CategoryColorPalette.defaultExpenseColorArgb,
    val resolution: CategoryResolutionAction = CategoryResolutionAction.LeaveUncategorized,
)

/**
 * Single normalized transaction row shown in the import preview before committing to Room.
 *
 * Accounting invariant: historical imports NEVER bind `accountId` or `targetAccountId`.
 * [paymentMethodHint] is displayed as readable context only.
 */
data class ImportPreviewRow(
    val sourceIndex: Int,
    val rowNumber: Int,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val type: TransactionType,
    val amount: Money,
    val duplicateAssessment: ImportDuplicateAssessment,
    val skipImport: Boolean,
    val hasExplicitTime: Boolean = true,
    val merchant: String = "",
    val note: String = "",
    val paymentMethodHint: String = "",
    val rawCategoryName: String = "",
    val tagNames: List<String> = emptyList(),
    val excludeFromStats: Boolean = false,
    val matchedCategoryId: Long? = null,
    val matchedCategoryReason: String? = null,
    val unknownCategoryKey: UnknownCategoryKey? = null,
)

/**
 * Full pre-commit preview session constructed from a parsed WeChat, Alipay, or Custom bill.
 */
data class BillImportSessionPreview(
    val source: ImportSource,
    val fileName: String,
    val format: BillImportFormat,
    val rows: List<ImportPreviewRow>,
    val detectedCharset: String? = null,
    val unknownCategories: List<UnknownCategoryGroup> = emptyList(),
    val skippedNonSettledCount: Int = 0,
    val malformedRows: List<BillRowError> = emptyList(),
) {
    val totalParsedCount: Int
        get() = rows.size

    val selectedImportCount: Int
        get() = rows.count { !it.skipImport }

    val skippedDuplicateCount: Int
        get() = rows.count { it.skipImport && it.duplicateAssessment.status != DuplicateStatus.UNIQUE }

    val exactDuplicateCount: Int
        get() = rows.count { it.duplicateAssessment.status == DuplicateStatus.EXACT_DUPLICATE }

    val likelyDuplicateCount: Int
        get() = rows.count { it.duplicateAssessment.status == DuplicateStatus.LIKELY_DUPLICATE }

    val intraBatchDuplicateCount: Int
        get() = rows.count { DuplicateOrigin.INTRA_BATCH in it.duplicateAssessment.origins }

    val unresolvedCategoryCount: Int
        get() = unknownCategories.count { it.resolution is CategoryResolutionAction.LeaveUncategorized }

    val selectedExpenseNetTotal: Money
        get() {
            var total = Money.ZERO
            for (row in rows) {
                if (row.skipImport || row.excludeFromStats || row.type.isInternalTransfer) continue
                when (row.type) {
                    TransactionType.EXPENSE -> total += row.amount
                    TransactionType.REFUND -> total -= row.amount
                    else -> Unit
                }
            }
            return total
        }

    val selectedIncomeTotal: Money
        get() {
            var total = Money.ZERO
            for (row in rows) {
                if (row.skipImport || row.excludeFromStats || row.type != TransactionType.INCOME) continue
                total += row.amount
            }
            return total
        }

    fun unknownCategoryFor(key: UnknownCategoryKey): UnknownCategoryGroup? =
        unknownCategories.firstOrNull { it.key == key }

    fun isRowNeedsCategory(row: ImportPreviewRow): Boolean {
        if (row.type.isInternalTransfer) return false
        val key = row.unknownCategoryKey
        return if (key != null) {
            unknownCategoryFor(key)?.resolution is CategoryResolutionAction.LeaveUncategorized
        } else {
            row.matchedCategoryId == null
        }
    }

    fun filterRows(filter: ImportDuplicateFilter): List<ImportPreviewRow> = when (filter) {
        ImportDuplicateFilter.ALL -> rows
        ImportDuplicateFilter.WILL_IMPORT -> rows.filterNot { it.skipImport }
        ImportDuplicateFilter.DUPLICATES -> rows.filter {
            it.duplicateAssessment.status != DuplicateStatus.UNIQUE
        }
        ImportDuplicateFilter.NEEDS_CATEGORY -> rows.filter { isRowNeedsCategory(it) }
    }
}

/**
 * Summary returned after atomically committing a historical bill import batch.
 */
data class BillImportCommitResult(
    val batchId: Long,
    val source: ImportSource,
    val fileName: String,
    val importedCount: Int,
    val skippedDuplicateCount: Int,
    val createdCategoryNames: List<String> = emptyList(),
)

/**
 * Summary returned after atomically soft-deleting an entire import batch.
 */
data class BillImportRevertResult(
    val batchId: Long,
    val softDeletedCount: Int,
    val revertedAtEpochMillis: Long,
)

/**
 * Immutable UI state driving the Historical Bill Import Wizard and Batch History screen.
 */
data class BillImportUiState(
    val activeTab: BillImportTab = BillImportTab.WIZARD,
    val selectedSource: BillImportSourceOption = BillImportSourceOption.WECHAT,
    val wizardStep: BillImportWizardStep = BillImportWizardStep.SELECT_FILE,
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val errorMessage: String? = null,
    val fileName: String? = null,
    val customTablePreview: CustomBillTablePreview? = null,
    val customMappingDraft: CustomColumnMapping? = null,
    val preview: BillImportSessionPreview? = null,
    val duplicateFilter: ImportDuplicateFilter = ImportDuplicateFilter.ALL,
    val batches: List<ImportBatch> = emptyList(),
    val pendingRevertBatch: ImportBatch? = null,
    val lastCommitResult: BillImportCommitResult? = null,
    val activeCategories: List<Category> = emptyList(),
    val feedbackMessage: String? = null,
    val feedbackMessageId: Long = 0L,
)
