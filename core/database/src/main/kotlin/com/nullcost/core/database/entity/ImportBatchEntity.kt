package com.nullcost.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nullcost.core.model.ImportSource

/**
 * Audit metadata for a historical bill import batch.
 */
@Entity(
    tableName = "import_batches",
    indices = [
        Index(value = ["createdAtEpochMillis"]),
        Index(value = ["revertedAtEpochMillis"]),
    ],
)
data class ImportBatchEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val source: ImportSource,
    val fileName: String,
    val importedCount: Int,
    val skippedDuplicateCount: Int = 0,
    val createdAtEpochMillis: Long = 0L,
    val revertedAtEpochMillis: Long? = null,
)
