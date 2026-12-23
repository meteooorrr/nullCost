package com.nullcost.core.model

import kotlinx.serialization.Serializable

/**
 * Direction of a first-level quick category.
 */
@Serializable
enum class CategoryType {
    EXPENSE,
    INCOME,
}

/**
 * First-level quick bookkeeping category.
 * Archiving a category hides it from quick entry without affecting historical statistics.
 */
@Serializable
data class Category(
    val id: Long = 0L,
    val name: String,
    val type: CategoryType,
    val iconKey: String,
    val colorArgb: Long,
    val sortOrder: Int = 0,
    val isBuiltIn: Boolean = false,
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
) {
    init {
        require(name.isNotBlank()) { "Category name must not be blank" }
        require(iconKey.isNotBlank()) { "Category iconKey must not be blank" }
    }
}

/**
 * Optional cross-category tag attached to transactions.
 */
@Serializable
data class Tag(
    val id: Long = 0L,
    val name: String,
    val colorArgb: Long = DEFAULT_TAG_COLOR_ARGB,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
) {
    init {
        require(name.isNotBlank()) { "Tag name must not be blank" }
    }

    companion object {
        const val DEFAULT_TAG_COLOR_ARGB: Long = 0xFF607D8BL
    }
}
