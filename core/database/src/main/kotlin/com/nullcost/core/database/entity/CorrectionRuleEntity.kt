package com.nullcost.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nullcost.core.model.CorrectionMatchType
import com.nullcost.core.model.TransactionType

/**
 * Local offline categorization / user-correction dictionary rule.
 */
@Entity(
    tableName = "correction_rules",
    indices = [
        Index(value = ["matchType", "pattern", "isUserDefined"], unique = true),
        Index(value = ["targetCategoryId"]),
    ],
)
data class CorrectionRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val pattern: String,
    val matchType: CorrectionMatchType,
    val targetCategoryId: Long,
    val targetTransactionType: TransactionType? = null,
    val isUserDefined: Boolean = true,
    val hitCount: Int = 0,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
)
