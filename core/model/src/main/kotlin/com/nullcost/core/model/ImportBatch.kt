package com.nullcost.core.model

import kotlinx.serialization.Serializable

/**
 * Source format of a historical bill import batch.
 */
@Serializable
enum class ImportSource {
    WECHAT,
    ALIPAY,
    CUSTOM_CSV,
    CUSTOM_XLSX,
}

/**
 * Audit metadata for a historical bill import batch, enabling batch-level soft revert.
 */
@Serializable
data class ImportBatch(
    val id: Long = 0L,
    val source: ImportSource,
    val fileName: String,
    val importedCount: Int,
    val skippedDuplicateCount: Int = 0,
    val createdAtEpochMillis: Long = 0L,
    val revertedAtEpochMillis: Long? = null,
) {
    init {
        require(fileName.isNotBlank()) { "Import file name must not be blank" }
        require(importedCount >= 0) { "Imported count must not be negative" }
        require(skippedDuplicateCount >= 0) { "Skipped duplicate count must not be negative" }
    }

    val isReverted: Boolean
        get() = revertedAtEpochMillis != null
}
