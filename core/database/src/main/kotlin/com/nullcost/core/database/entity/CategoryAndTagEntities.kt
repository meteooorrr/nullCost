package com.nullcost.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Tag

/**
 * First-level quick bookkeeping category.
 * Archiving hides a category from quick entry while preserving historical statistics.
 */
@Entity(
    tableName = "categories",
    indices = [
        Index(value = ["type", "archived", "sortOrder"]),
        Index(value = ["type", "name"]),
    ],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val type: CategoryType,
    val iconKey: String,
    val colorArgb: Long,
    val sortOrder: Int = 0,
    val isBuiltIn: Boolean = false,
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
)

/**
 * Optional cross-category tag.
 */
@Entity(
    tableName = "tags",
    indices = [
        Index(value = ["archived", "sortOrder"]),
        Index(value = ["name"]),
    ],
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val colorArgb: Long = Tag.DEFAULT_TAG_COLOR_ARGB,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
)

/**
 * Many-to-many association between transactions and tags.
 */
@Entity(
    tableName = "transaction_tags",
    primaryKeys = ["transactionId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["transactionId"]),
        Index(value = ["tagId"]),
    ],
)
data class TransactionTagCrossRef(
    val transactionId: Long,
    val tagId: Long,
)
