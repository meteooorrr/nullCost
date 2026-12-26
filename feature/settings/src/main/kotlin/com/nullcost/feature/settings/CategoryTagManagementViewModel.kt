package com.nullcost.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.Category
import com.nullcost.core.model.CategoryType
import com.nullcost.core.model.Tag
import com.nullcost.core.ui.components.CategoryIconCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Dialog editing state for creating or updating a first-level quick category.
 */
data class CategoryEditorState(
    val editingCategoryId: Long? = null,
    val type: CategoryType = CategoryType.EXPENSE,
    val name: String = "",
    val iconKey: String = CategoryIconCatalog.DEFAULT_ICON_KEY,
    val colorArgb: Long = CategoryColorPalette.defaultExpenseColorArgb,
    val errorMessage: String? = null,
) {
    val isEditing: Boolean
        get() = editingCategoryId != null
}

/**
 * Dialog editing state for creating or updating an optional tag.
 */
data class TagEditorState(
    val editingTagId: Long? = null,
    val name: String = "",
    val colorArgb: Long = CategoryColorPalette.defaultTagColorArgb,
    val errorMessage: String? = null,
) {
    val isEditing: Boolean
        get() = editingTagId != null
}

/**
 * Confirmation payload for permanently deleting an already-archived tag, including
 * the count of historical transactions (including recycle bin) that will be detached.
 */
data class PendingPermanentDeleteTag(
    val tag: Tag,
    val linkedTransactionCount: Int,
)

/**
 * Immutable UI state for Settings Hub, Category Management, and Tag Management screens.
 */
data class CategoryTagUiState(
    val isInitialized: Boolean = false,
    val selectedCategoryType: CategoryType = CategoryType.EXPENSE,
    val expenseCategories: List<Category> = emptyList(),
    val incomeCategories: List<Category> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val categoryEditor: CategoryEditorState? = null,
    val tagEditor: TagEditorState? = null,
    val pendingArchiveCategory: Category? = null,
    val pendingArchiveTag: Tag? = null,
    val pendingPermanentDeleteTag: PendingPermanentDeleteTag? = null,
    val feedbackMessage: String? = null,
) {
    val currentCategories: List<Category>
        get() = when (selectedCategoryType) {
            CategoryType.EXPENSE -> expenseCategories
            CategoryType.INCOME -> incomeCategories
        }

    val activeCategories: List<Category>
        get() = currentCategories.filterNot { it.archived }

    val archivedCategories: List<Category>
        get() = currentCategories.filter { it.archived }

    val activeExpenseCount: Int
        get() = expenseCategories.count { !it.archived }

    val activeIncomeCount: Int
        get() = incomeCategories.count { !it.archived }

    val activeTags: List<Tag>
        get() = tags.filterNot { it.archived }

    val archivedTags: List<Tag>
        get() = tags.filter { it.archived }
}

private data class LocalInteractionState(
    val isInitialized: Boolean = false,
    val selectedCategoryType: CategoryType = CategoryType.EXPENSE,
    val categoryEditor: CategoryEditorState? = null,
    val tagEditor: TagEditorState? = null,
    val pendingArchiveCategory: Category? = null,
    val pendingArchiveTag: Tag? = null,
    val pendingPermanentDeleteTag: PendingPermanentDeleteTag? = null,
    val isDeletingTag: Boolean = false,
    val feedbackMessage: String? = null,
)

/**
 * ViewModel for custom 1-level quick categories and optional tags using pure Kotlin DI.
 */
class CategoryTagManagementViewModel(
    private val repository: CategoryTagRepository,
) : ViewModel() {
    private val interactionState = MutableStateFlow(LocalInteractionState())

    val uiState: StateFlow<CategoryTagUiState> = combine(
        repository.observeCategories(CategoryType.EXPENSE),
        repository.observeCategories(CategoryType.INCOME),
        repository.observeAllTags(),
        interactionState,
    ) { expenseCategories, incomeCategories, tags, local ->
        CategoryTagUiState(
            isInitialized = local.isInitialized,
            selectedCategoryType = local.selectedCategoryType,
            expenseCategories = expenseCategories,
            incomeCategories = incomeCategories,
            tags = tags,
            categoryEditor = local.categoryEditor,
            tagEditor = local.tagEditor,
            pendingArchiveCategory = local.pendingArchiveCategory,
            pendingArchiveTag = local.pendingArchiveTag,
            pendingPermanentDeleteTag = local.pendingPermanentDeleteTag?.takeIf { pending ->
                tags.any { it.id == pending.tag.id && it.archived }
            },
            feedbackMessage = local.feedbackMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CategoryTagUiState(),
    )

    init {
        viewModelScope.launch {
            repository.ensureDefaultCategoriesSeeded()
            interactionState.update { it.copy(isInitialized = true) }
        }
    }

    fun selectCategoryType(type: CategoryType) {
        interactionState.update { it.copy(selectedCategoryType = type) }
    }

    fun openCategoryEditor(existing: Category? = null) {
        val currentType = existing?.type ?: interactionState.value.selectedCategoryType
        val defaultColor = if (currentType == CategoryType.EXPENSE) {
            CategoryColorPalette.defaultExpenseColorArgb
        } else {
            CategoryColorPalette.defaultIncomeColorArgb
        }
        val editor = if (existing == null) {
            CategoryEditorState(
                type = currentType,
                iconKey = CategoryIconCatalog.DEFAULT_ICON_KEY,
                colorArgb = defaultColor,
            )
        } else {
            CategoryEditorState(
                editingCategoryId = existing.id,
                type = existing.type,
                name = existing.name,
                iconKey = existing.iconKey,
                colorArgb = existing.colorArgb,
            )
        }
        interactionState.update { it.copy(categoryEditor = editor) }
    }

    fun updateCategoryEditor(
        name: String? = null,
        iconKey: String? = null,
        colorArgb: Long? = null,
    ) {
        interactionState.update { state ->
            val current = state.categoryEditor ?: return@update state
            state.copy(
                categoryEditor = current.copy(
                    name = name ?: current.name,
                    iconKey = iconKey ?: current.iconKey,
                    colorArgb = colorArgb ?: current.colorArgb,
                    errorMessage = null,
                ),
            )
        }
    }

    fun saveCategoryEditor() {
        val editor = interactionState.value.categoryEditor ?: return
        viewModelScope.launch {
            val result = if (editor.editingCategoryId == null) {
                repository.addCategory(
                    name = editor.name,
                    type = editor.type,
                    iconKey = editor.iconKey,
                    colorArgb = editor.colorArgb,
                ).map { Unit }
            } else {
                repository.updateCategory(
                    id = editor.editingCategoryId,
                    name = editor.name,
                    iconKey = editor.iconKey,
                    colorArgb = editor.colorArgb,
                )
            }
            result.fold(
                onSuccess = {
                    val feedback = if (editor.isEditing) "分类已更新" else "分类已新增"
                    interactionState.update {
                        it.copy(categoryEditor = null, feedbackMessage = feedback)
                    }
                },
                onFailure = { error ->
                    interactionState.update { state ->
                        state.copy(
                            categoryEditor = state.categoryEditor?.copy(
                                errorMessage = error.message ?: "保存分类失败",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun moveCategory(categoryId: Long, direction: MoveDirection) {
        val type = interactionState.value.selectedCategoryType
        viewModelScope.launch {
            repository.moveCategory(type = type, categoryId = categoryId, direction = direction)
        }
    }

    fun requestArchiveCategory(category: Category?) {
        interactionState.update { it.copy(pendingArchiveCategory = category) }
    }

    fun confirmArchiveCategory() {
        val target = interactionState.value.pendingArchiveCategory ?: return
        interactionState.update { it.copy(pendingArchiveCategory = null) }
        viewModelScope.launch {
            repository.setCategoryArchived(id = target.id, archived = true)
            interactionState.update {
                it.copy(
                    feedbackMessage = "已停用分类「${target.name}」，历史统计不受影响",
                )
            }
        }
    }

    fun restoreCategory(categoryId: Long) {
        viewModelScope.launch {
            repository.setCategoryArchived(id = categoryId, archived = false).onSuccess {
                interactionState.update { it.copy(feedbackMessage = "已恢复启用分类") }
            }
        }
    }

    fun openTagEditor(existing: Tag? = null) {
        val editor = if (existing == null) {
            TagEditorState(colorArgb = CategoryColorPalette.defaultTagColorArgb)
        } else {
            TagEditorState(
                editingTagId = existing.id,
                name = existing.name,
                colorArgb = existing.colorArgb,
            )
        }
        interactionState.update { it.copy(tagEditor = editor) }
    }

    fun updateTagEditor(
        name: String? = null,
        colorArgb: Long? = null,
    ) {
        interactionState.update { state ->
            val current = state.tagEditor ?: return@update state
            state.copy(
                tagEditor = current.copy(
                    name = name ?: current.name,
                    colorArgb = colorArgb ?: current.colorArgb,
                    errorMessage = null,
                ),
            )
        }
    }

    fun saveTagEditor() {
        val editor = interactionState.value.tagEditor ?: return
        viewModelScope.launch {
            val result = if (editor.editingTagId == null) {
                repository.addTag(name = editor.name, colorArgb = editor.colorArgb).map { Unit }
            } else {
                repository.updateTag(
                    id = editor.editingTagId,
                    name = editor.name,
                    colorArgb = editor.colorArgb,
                )
            }
            result.fold(
                onSuccess = {
                    val feedback = if (editor.isEditing) "标签已更新" else "标签已新增"
                    interactionState.update {
                        it.copy(tagEditor = null, feedbackMessage = feedback)
                    }
                },
                onFailure = { error ->
                    interactionState.update { state ->
                        state.copy(
                            tagEditor = state.tagEditor?.copy(
                                errorMessage = error.message ?: "保存标签失败",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun moveTag(tagId: Long, direction: MoveDirection) {
        viewModelScope.launch {
            repository.moveTag(tagId = tagId, direction = direction)
        }
    }

    fun requestArchiveTag(tag: Tag?) {
        interactionState.update { it.copy(pendingArchiveTag = tag) }
    }

    fun confirmArchiveTag() {
        val target = interactionState.value.pendingArchiveTag ?: return
        interactionState.update { it.copy(pendingArchiveTag = null) }
        viewModelScope.launch {
            repository.setTagArchived(id = target.id, archived = true)
            interactionState.update {
                it.copy(
                    feedbackMessage = "已停用标签「${target.name}」",
                )
            }
        }
    }

    fun restoreTag(tagId: Long) {
        viewModelScope.launch {
            repository.setTagArchived(id = tagId, archived = false).onSuccess {
                interactionState.update { state ->
                    state.copy(
                        pendingPermanentDeleteTag = state.pendingPermanentDeleteTag
                            ?.takeUnless { it.tag.id == tagId },
                        feedbackMessage = "已恢复启用标签",
                    )
                }
            }
        }
    }

    fun requestPermanentDeleteTag(tag: Tag?) {
        if (tag == null) {
            interactionState.update { it.copy(pendingPermanentDeleteTag = null) }
            return
        }
        if (!tag.archived) {
            interactionState.update {
                it.copy(feedbackMessage = "仅支持永久删除已停用的标签，请先停用该标签")
            }
            return
        }
        var acquired = false
        interactionState.update { state ->
            if (state.isDeletingTag) {
                acquired = false
                state
            } else {
                acquired = true
                state.copy(isDeletingTag = true)
            }
        }
        if (!acquired) return
        viewModelScope.launch {
            runCatching { repository.countTransactionsForTag(tag.id) }.fold(
                onSuccess = { linkedCount ->
                    interactionState.update { state ->
                        state.copy(
                            isDeletingTag = false,
                            pendingPermanentDeleteTag = PendingPermanentDeleteTag(
                                tag = tag,
                                linkedTransactionCount = linkedCount,
                            ),
                        )
                    }
                },
                onFailure = { error ->
                    interactionState.update { state ->
                        state.copy(
                            isDeletingTag = false,
                            feedbackMessage = error.message ?: "检查标签关联失败",
                        )
                    }
                },
            )
        }
    }

    fun confirmPermanentDeleteTag() {
        var target: PendingPermanentDeleteTag? = null
        interactionState.update { state ->
            val pending = state.pendingPermanentDeleteTag
            if (pending == null || state.isDeletingTag) {
                state
            } else {
                target = pending
                state.copy(pendingPermanentDeleteTag = null, isDeletingTag = true)
            }
        }
        val confirmed = target ?: return
        viewModelScope.launch {
            repository.deleteArchivedTagPermanently(confirmed.tag.id).fold(
                onSuccess = {
                    val feedback = if (confirmed.linkedTransactionCount > 0) {
                        "已永久删除标签「${confirmed.tag.name}」，并解除 ${confirmed.linkedTransactionCount} 笔账单关联"
                    } else {
                        "已永久删除标签「${confirmed.tag.name}」"
                    }
                    interactionState.update {
                        it.copy(isDeletingTag = false, feedbackMessage = feedback)
                    }
                },
                onFailure = { error ->
                    interactionState.update {
                        it.copy(
                            isDeletingTag = false,
                            feedbackMessage = error.message ?: "永久删除标签失败",
                        )
                    }
                },
            )
        }
    }

    fun dismissEditor() {
        interactionState.update { it.copy(categoryEditor = null, tagEditor = null) }
    }

    fun clearFeedbackMessage() {
        interactionState.update { it.copy(feedbackMessage = null) }
    }

    companion object {
        fun factory(repository: CategoryTagRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(CategoryTagManagementViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return CategoryTagManagementViewModel(repository = repository) as T
                }
            }
    }
}
