package com.nullcost.feature.settings

import com.nullcost.core.database.dao.CategoryDao
import com.nullcost.core.database.dao.TagDao
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Tag
import com.nullcost.core.ui.components.CategoryIconCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Direction for single-step list reordering.
 */
enum class MoveDirection {
    UP,
    DOWN,
}

/**
 * Offline repository managing first-level quick categories and optional cross-category tags.
 * Categories are strictly soft-archived; tags are archived first and may be permanently deleted
 * after explicit user confirmation (atomically detaching historical transaction-tag links without
 * modifying transactions themselves).
 */
class CategoryTagRepository(
    private val categoryDao: CategoryDao,
    private val tagDao: TagDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val seedMutex = Mutex()

    /**
     * Seeds built-in expense and income categories once on an empty database.
     * Thread-safe and idempotent: never overwrites user edits or re-seeds after archiving.
     *
     * @return true if initial seed rows were inserted, false if categories already existed.
     */
    suspend fun ensureDefaultCategoriesSeeded(): Boolean = seedMutex.withLock {
        if (categoryDao.count() > 0) {
            return@withLock false
        }
        categoryDao.insertAll(DefaultCategorySeeds.buildInitialEntities(nowEpochMillis = clock()))
        true
    }

    fun observeCategories(type: CategoryType): Flow<List<Category>> =
        categoryDao.observeAllByType(type).map { list -> list.map { it.toDomain() } }

    fun observeActiveCategories(type: CategoryType): Flow<List<Category>> =
        categoryDao.observeActiveByType(type).map { list -> list.map { it.toDomain() } }

    suspend fun addCategory(
        name: String,
        type: CategoryType,
        iconKey: String,
        colorArgb: Long,
    ): Result<Long> {
        val trimmedName = name.trim()
        val sameType = categoryDao.getAll().filter { it.type == type }
        val error = validateCategoryName(trimmedName, sameType, excludeId = null)
        if (error != null) {
            return Result.failure(IllegalArgumentException(error))
        }
        val nextSortOrder = (sameType.filterNot { it.archived }.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val entity = CategoryEntity(
            name = trimmedName,
            type = type,
            iconKey = resolveIconKey(iconKey),
            colorArgb = colorArgb,
            sortOrder = nextSortOrder,
            isBuiltIn = false,
            archived = false,
            createdAtEpochMillis = clock(),
        )
        return Result.success(categoryDao.insert(entity))
    }

    suspend fun updateCategory(
        id: Long,
        name: String,
        iconKey: String,
        colorArgb: Long,
    ): Result<Unit> {
        val existing = categoryDao.getById(id)
            ?: return Result.failure(IllegalArgumentException("未找到指定分类"))
        val trimmedName = name.trim()
        val sameType = categoryDao.getAll().filter { it.type == existing.type }
        val error = validateCategoryName(trimmedName, sameType, excludeId = id)
        if (error != null) {
            return Result.failure(IllegalArgumentException(error))
        }
        categoryDao.update(
            existing.copy(
                name = trimmedName,
                iconKey = resolveIconKey(iconKey),
                colorArgb = colorArgb,
            ),
        )
        return Result.success(Unit)
    }

    suspend fun reorderCategories(type: CategoryType, orderedIds: List<Long>): Result<Unit> {
        val validIds = categoryDao.getAll()
            .asSequence()
            .filter { it.type == type }
            .map { it.id }
            .toSet()
        val filtered = orderedIds.distinct().filter { it in validIds }
        if (filtered.isNotEmpty()) {
            categoryDao.updateSortOrders(filtered)
        }
        return Result.success(Unit)
    }

    suspend fun moveCategory(
        type: CategoryType,
        categoryId: Long,
        direction: MoveDirection,
    ): Result<Boolean> {
        val active = categoryDao.getAll()
            .filter { it.type == type && !it.archived }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val reordered = swapByDirection(active.map { it.id }, categoryId, direction)
            ?: return Result.success(false)
        categoryDao.updateSortOrders(reordered)
        return Result.success(true)
    }

    suspend fun setCategoryArchived(id: Long, archived: Boolean): Result<Unit> {
        val existing = categoryDao.getById(id)
            ?: return Result.failure(IllegalArgumentException("未找到指定分类"))
        if (!archived && existing.archived) {
            val nextSortOrder = (
                categoryDao.getAll()
                    .filter { it.type == existing.type && !it.archived }
                    .maxOfOrNull { it.sortOrder } ?: -1
                ) + 1
            categoryDao.update(existing.copy(archived = false, sortOrder = nextSortOrder))
        } else {
            categoryDao.setArchived(id = id, archived = archived)
        }
        return Result.success(Unit)
    }

    fun observeAllTags(): Flow<List<Tag>> =
        tagDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeActiveTags(): Flow<List<Tag>> =
        tagDao.observeActive().map { list -> list.map { it.toDomain() } }

    suspend fun addTag(
        name: String,
        colorArgb: Long = CategoryColorPalette.defaultTagColorArgb,
    ): Result<Long> {
        val trimmedName = name.trim()
        val allTags = tagDao.getAll()
        val error = validateTagName(trimmedName, allTags, excludeId = null)
        if (error != null) {
            return Result.failure(IllegalArgumentException(error))
        }
        val nextSortOrder = (allTags.filterNot { it.archived }.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val entity = TagEntity(
            name = trimmedName,
            colorArgb = colorArgb,
            sortOrder = nextSortOrder,
            archived = false,
            createdAtEpochMillis = clock(),
        )
        return Result.success(tagDao.insert(entity))
    }

    suspend fun updateTag(
        id: Long,
        name: String,
        colorArgb: Long,
    ): Result<Unit> {
        val existing = tagDao.getById(id)
            ?: return Result.failure(IllegalArgumentException("未找到指定标签"))
        val trimmedName = name.trim()
        val allTags = tagDao.getAll()
        val error = validateTagName(trimmedName, allTags, excludeId = id)
        if (error != null) {
            return Result.failure(IllegalArgumentException(error))
        }
        tagDao.update(
            existing.copy(
                name = trimmedName,
                colorArgb = colorArgb,
            ),
        )
        return Result.success(Unit)
    }

    suspend fun reorderTags(orderedIds: List<Long>): Result<Unit> {
        val validIds = tagDao.getAll().map { it.id }.toSet()
        val filtered = orderedIds.distinct().filter { it in validIds }
        if (filtered.isNotEmpty()) {
            tagDao.updateSortOrders(filtered)
        }
        return Result.success(Unit)
    }

    suspend fun moveTag(tagId: Long, direction: MoveDirection): Result<Boolean> {
        val active = tagDao.getAll()
            .filterNot { it.archived }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val reordered = swapByDirection(active.map { it.id }, tagId, direction)
            ?: return Result.success(false)
        tagDao.updateSortOrders(reordered)
        return Result.success(true)
    }

    suspend fun setTagArchived(id: Long, archived: Boolean): Result<Unit> {
        val existing = tagDao.getById(id)
            ?: return Result.failure(IllegalArgumentException("未找到指定标签"))
        if (!archived && existing.archived) {
            val nextSortOrder = (
                tagDao.getAll()
                    .filterNot { it.archived }
                    .maxOfOrNull { it.sortOrder } ?: -1
                ) + 1
            tagDao.update(existing.copy(archived = false, sortOrder = nextSortOrder))
        } else {
            tagDao.setArchived(id = id, archived = archived)
        }
        return Result.success(Unit)
    }

    /**
     * Counts all transaction-tag associations referencing [tagId] (including soft-deleted
     * recycle-bin transactions).
     */
    suspend fun countTransactionsForTag(tagId: Long): Int =
        tagDao.countTransactionsForTag(tagId)

    /**
     * Permanently deletes an ALREADY archived tag and atomically detaches any historical
     * transaction-tag links without deleting or modifying transactions themselves.
     * MUST only be invoked after explicit user confirmation.
     */
    suspend fun deleteArchivedTagPermanently(id: Long): Result<Unit> {
        val existing = tagDao.getById(id)
            ?: return Result.failure(IllegalArgumentException("未找到指定标签"))
        if (!existing.archived) {
            return Result.failure(IllegalArgumentException("仅支持永久删除已停用的标签，请先停用该标签"))
        }
        val deletedRows = tagDao.purgeArchivedTagAtomically(id)
        return if (deletedRows == 1) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalArgumentException("永久删除标签失败，请重试"))
        }
    }
}

private fun validateCategoryName(
    trimmedName: String,
    sameTypeCategories: List<CategoryEntity>,
    excludeId: Long?,
): String? = when {
    trimmedName.isBlank() -> "分类名称不能为空"
    sameTypeCategories.any {
        it.id != excludeId && it.name.trim().equals(trimmedName, ignoreCase = true)
    } -> "已存在同名分类「$trimmedName」"
    else -> null
}

private fun validateTagName(
    trimmedName: String,
    allTags: List<TagEntity>,
    excludeId: Long?,
): String? = when {
    trimmedName.isBlank() -> "标签名称不能为空"
    allTags.any {
        it.id != excludeId && it.name.trim().equals(trimmedName, ignoreCase = true)
    } -> "已存在同名标签「$trimmedName」"
    else -> null
}

private fun resolveIconKey(iconKey: String): String {
    val normalized = iconKey.trim().lowercase()
    return if (CategoryIconCatalog.containsKey(normalized)) {
        normalized
    } else {
        CategoryIconCatalog.DEFAULT_ICON_KEY
    }
}

private fun swapByDirection(
    ids: List<Long>,
    targetId: Long,
    direction: MoveDirection,
): List<Long>? {
    val index = ids.indexOf(targetId)
    val swapIndex = when (direction) {
        MoveDirection.UP -> index - 1
        MoveDirection.DOWN -> index + 1
    }
    if (index < 0 || swapIndex !in ids.indices) {
        return null
    }
    val mutable = ids.toMutableList()
    mutable[index] = ids[swapIndex]
    mutable[swapIndex] = ids[index]
    return mutable
}
