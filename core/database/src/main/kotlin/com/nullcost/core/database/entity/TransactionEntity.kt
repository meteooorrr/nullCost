package com.nullcost.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nullcost.core.model.TransactionType

/**
 * Room entity representing a ledger transaction.
 * Monetary amount is stored strictly as integer cents ([amountCents]).
 * Manual deletion sets [deletedAtEpochMillis] (soft delete to recycle bin).
 */
@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["deletedAtEpochMillis", "localDateEpochDay", "occurredAtEpochMillis"]),
        Index(value = ["categoryId"]),
        Index(value = ["accountId"]),
        Index(value = ["targetAccountId"]),
        Index(value = ["refundOfId"]),
        Index(value = ["importBatchId"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val type: TransactionType,
    val amountCents: Long,
    val occurredAtEpochMillis: Long,
    val localDateEpochDay: Long,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val targetAccountId: Long? = null,
    val note: String = "",
    val merchant: String = "",
    val excludeFromStats: Boolean = false,
    val refundOfId: Long? = null,
    val importBatchId: Long? = null,
    val receiptRelativePath: String? = null,
    val createdAtEpochMillis: Long = occurredAtEpochMillis,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val deletedAtEpochMillis: Long? = null,
)
