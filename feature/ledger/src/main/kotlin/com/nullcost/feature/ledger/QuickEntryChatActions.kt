package com.nullcost.feature.ledger

import android.net.Uri
import com.nullcost.core.parser.parseWithCorrections
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

fun QuickEntryViewModel.onChatInputChange(value: String) {
    chatState.update { it.copy(input = value, inputError = null) }
}

fun QuickEntryViewModel.clearChatInput() {
    chatState.update { it.copy(input = "", inputError = null) }
}

/**
 * Parses the current conversational quick-entry text 100% offline using `:core:parser`'s
 * [com.nullcost.core.parser.ChatExpenseParser] + persisted local [com.nullcost.core.model.CorrectionRule]s,
 * and opens the multi-item editable confirmation dialog.
 */
fun QuickEntryViewModel.parseChatInput() {
    val trimmed = chatState.value.input.trim()
    if (trimmed.isEmpty()) {
        chatState.update { it.copy(inputError = "请输入记账内容，例如：午饭28 奶茶15 微信") }
        return
    }
    if (chatState.value.isParsing || chatState.value.isOcrRecognizing) return

    chatState.update { it.copy(isParsing = true, inputError = null, ocrError = null) }
    vmScope.launch {
        runCatching {
            val rules = repository.getCorrectionRules()
            val activeCategories = repository.observeAllCategories().first().filterNot { it.archived }
            val activeAccounts = repository.observeActiveAccounts().first()
            val todayDate = Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate()
            val corrected = chatParser.parseWithCorrections(
                input = trimmed,
                referenceDate = todayDate,
                rules = rules,
                availableCategories = activeCategories,
                correctionEngine = correctionEngine,
            )
            val draftItems = ChatQuickEntryResolver.resolveDraftItems(
                corrected = corrected,
                activeCategories = activeCategories,
                activeAccounts = activeAccounts,
                nextDraftId = ::allocateChatDraftId,
            )
            draftItems to corrected.unrecognizedSegments
        }.fold(
            onSuccess = { (draftItems, unrecognized) ->
                if (draftItems.isEmpty()) {
                    chatState.update {
                        it.copy(
                            isParsing = false,
                            isConfirmationOpen = false,
                            inputError = "未能识别有效金额，可尝试：午饭28 奶茶15 微信",
                        )
                    }
                } else {
                    chatState.update {
                        it.copy(
                            isParsing = false,
                            inputError = null,
                            ocrError = null,
                            isConfirmationOpen = true,
                            draftItems = draftItems,
                            unrecognizedSegments = unrecognized,
                            learningBannerMessage = null,
                            confirmationError = null,
                            pendingReceiptUri = null,
                            canArchiveReceipt = false,
                            archiveReceiptOnConfirm = false,
                        )
                    }
                }
            },
            onFailure = { error ->
                chatState.update {
                    it.copy(
                        isParsing = false,
                        inputError = error.message ?: "解析失败，请稍后重试",
                    )
                }
            },
        )
    }
}

fun QuickEntryViewModel.dismissChatConfirmation() {
    if (chatState.value.isConfirming) return
    chatState.update {
        it.copy(
            isConfirmationOpen = false,
            draftItems = emptyList(),
            unrecognizedSegments = emptyList(),
            learningBannerMessage = null,
            confirmationError = null,
            pendingReceiptUri = null,
            canArchiveReceipt = false,
            archiveReceiptOnConfirm = false,
        )
    }
}

fun QuickEntryViewModel.onChatItemSelectedToggle(draftId: Long, selected: Boolean) {
    updateChatItem(draftId) { it.copy(isSelected = selected) }
}

fun QuickEntryViewModel.onChatItemRemove(draftId: Long) {
    chatState.update { state ->
        val remaining = state.draftItems.filterNot { it.draftId == draftId }
        if (remaining.isEmpty()) {
            state.copy(
                isConfirmationOpen = false,
                draftItems = emptyList(),
                unrecognizedSegments = emptyList(),
                learningBannerMessage = null,
                confirmationError = null,
                pendingReceiptUri = null,
                canArchiveReceipt = false,
                archiveReceiptOnConfirm = false,
            )
        } else {
            state.copy(draftItems = remaining, confirmationError = null)
        }
    }
}

fun QuickEntryViewModel.onChatItemTypeChange(draftId: Long, newType: QuickEntryType) {
    if (!newType.usesCategoryGrid) return
    val categories = if (newType == QuickEntryType.INCOME) {
        uiState.value.incomeCategories
    } else {
        uiState.value.expenseCategories
    }
    updateChatItem(draftId) { item ->
        if (item.entryType == newType) {
            item
        } else {
            val retainedCategoryId = item.categoryId?.takeIf { id -> categories.any { it.id == id } }
            item.copy(
                entryType = newType,
                categoryId = retainedCategoryId,
                matchedUserRuleId = null,
                isUserCorrectedMatch = false,
                matchReason = null,
                learnedFeedback = null,
                lastLearnedCategoryId = null,
            )
        }
    }
}

fun QuickEntryViewModel.onChatItemAmountChange(draftId: Long, raw: String) {
    val sanitized = AmountInputFormatter.sanitizeDirectInput(raw)
    updateChatItem(draftId) { it.copy(amountInput = sanitized) }
}

fun QuickEntryViewModel.onChatItemAccountChange(draftId: Long, accountId: Long?) {
    updateChatItem(draftId) { it.copy(accountId = accountId) }
}

fun QuickEntryViewModel.onChatItemDateChange(draftId: Long, epochDay: Long) {
    updateChatItem(draftId) { item ->
        item.copy(
            localDateEpochDay = epochDay,
            exactOccurredAtEpochMillis = resolveUpdatedExactTimestamp(
                existingExactEpochMillis = item.exactOccurredAtEpochMillis,
                newLocalDateEpochDay = epochDay,
                zoneId = zoneId,
            ),
        )
    }
}

fun QuickEntryViewModel.onChatItemNoteChange(draftId: Long, note: String) {
    updateChatItem(draftId) { it.copy(note = note) }
}

fun QuickEntryViewModel.onChatItemExcludeFromStatsChange(draftId: Long, exclude: Boolean) {
    updateChatItem(draftId) { it.copy(excludeFromStats = exclude) }
}

/**
 * Updates a confirmation card's category and automatically learns & persists a local
 * [com.nullcost.core.model.CorrectionRule] whenever the user assigns or overrides a category.
 */
fun QuickEntryViewModel.onChatItemCategoryChange(draftId: Long, categoryId: Long) {
    val currentItem = chatState.value.draftItems.firstOrNull { it.draftId == draftId } ?: return
    if (currentItem.categoryId == categoryId) return

    val targetPool = if (currentItem.entryType == QuickEntryType.INCOME) {
        uiState.value.incomeCategories
    } else {
        uiState.value.expenseCategories
    }
    val selectedCategory = targetPool.firstOrNull { it.id == categoryId } ?: return

    updateChatItem(draftId) { item ->
        item.copy(
            categoryId = categoryId,
            matchedUserRuleId = null,
            isUserCorrectedMatch = false,
            matchReason = null,
            learnedFeedback = null,
        )
    }

    val skipLearning = (currentItem.wasDetectedAsRefund && currentItem.entryType == QuickEntryType.INCOME) ||
        currentItem.lastLearnedCategoryId == categoryId
    if (skipLearning) return

    val candidateForLearning = currentItem.sourceCandidate.copy(
        type = currentItem.entryType.transactionType,
        note = currentItem.note.ifBlank { currentItem.sourceCandidate.note },
    )
    vmScope.launch {
        correctionLearnMutex.withLock {
            runCatching {
                val existingRules = repository.getCorrectionRules()
                val learnResult = correctionEngine.learnFromCandidate(
                    existingRules = existingRules,
                    candidate = candidateForLearning,
                    targetCategoryId = categoryId,
                    nowEpochMillis = clock(),
                )
                if (!learnResult.hasChanges) {
                    null
                } else {
                    repository.upsertCorrectionRules(learnResult.rulesToUpsert)
                    val primaryPattern = learnResult.changes.first().rule.pattern
                    ChatQuickEntryResolver.buildLearnedPreferenceMessage(
                        pattern = primaryPattern,
                        categoryName = selectedCategory.name,
                    )
                }
            }.onSuccess { feedback ->
                if (feedback != null) {
                    applyLearnedFeedbackIfCurrent(
                        draftId = draftId,
                        categoryId = categoryId,
                        feedback = feedback,
                    )
                }
            }
        }
    }
}

private fun QuickEntryViewModel.applyLearnedFeedbackIfCurrent(
    draftId: Long,
    categoryId: Long,
    feedback: String,
) {
    chatState.update { state ->
        val targetStillMatches = state.isConfirmationOpen &&
            state.draftItems.any { it.draftId == draftId && it.categoryId == categoryId }
        if (!targetStillMatches) {
            state
        } else {
            val updatedItems = state.draftItems.map { item ->
                if (item.draftId == draftId) {
                    item.copy(
                        learnedFeedback = feedback,
                        lastLearnedCategoryId = categoryId,
                    )
                } else {
                    item
                }
            }
            state.copy(
                draftItems = updatedItems,
                learningBannerMessage = feedback,
            )
        }
    }
}

/**
 * Validates and atomically persists all selected confirmation card drafts in a single Room
 * transaction, clearing the chat bar and posting a privacy-maskable summary snackbar on success.
 */
fun QuickEntryViewModel.confirmChatItems() {
    val currentChat = chatState.value
    if (currentChat.isConfirming) return

    val currentUi = uiState.value
    val validation = validateChatBatchForSubmission(
        selectedItems = currentChat.selectedItems,
        expenseCategories = currentUi.expenseCategories,
        incomeCategories = currentUi.incomeCategories,
        activeAccounts = currentUi.activeAccounts,
        nowMillis = clock(),
        zoneId = zoneId,
    )
    if (validation.errorMessage != null || validation.drafts.isEmpty()) {
        chatState.update { it.copy(confirmationError = validation.errorMessage) }
        return
    }

    chatState.update { it.copy(isConfirming = true, confirmationError = null) }
    val successMessage = validation.successMessage
    val archiveUriString = if (currentChat.archiveReceiptOnConfirm && receiptArchiver != null) {
        currentChat.pendingReceiptUri
    } else {
        null
    }
    vmScope.launch {
        runCatching {
            val archivedPath = if (archiveUriString != null) {
                val primaryDraft = validation.drafts.first()
                val archiveDate = LocalDate.ofEpochDay(primaryDraft.localDateEpochDay)
                val fileName = buildOcrArchiveFileName(
                    date = archiveDate,
                    merchant = primaryDraft.merchant.ifBlank { primaryDraft.note },
                    nowMillis = clock(),
                )
                runCatching {
                    receiptArchiver?.archive(
                        imageUri = Uri.parse(archiveUriString),
                        date = archiveDate,
                        fileName = fileName,
                    )
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                }.getOrNull()
            } else {
                null
            }
            val draftsToPersist = if (archivedPath != null) {
                validation.drafts.map { it.copy(receiptRelativePath = archivedPath) }
            } else {
                validation.drafts
            }
            batchRecorder(draftsToPersist, validation.matchedRuleIds)
            archivedPath
        }.fold(
            onSuccess = { archivedPath ->
                val finalMessage = when {
                    successMessage == null -> null
                    archivedPath != null -> "$successMessage（已归档截图）"
                    else -> successMessage
                }
                chatState.value = ChatQuickEntryState()
                updateDraft { it.copy(statusMessage = finalMessage) }
            },
            onFailure = { error ->
                chatState.update {
                    it.copy(
                        isConfirming = false,
                        confirmationError = error.message ?: "批量入账失败，请重试",
                    )
                }
            },
        )
    }
}

private fun QuickEntryViewModel.updateChatItem(
    draftId: Long,
    transform: (ChatConfirmationDraftItem) -> ChatConfirmationDraftItem,
) {
    chatState.update { state ->
        state.copy(
            draftItems = state.draftItems.map { item ->
                if (item.draftId == draftId) transform(item) else item
            },
            confirmationError = null,
        )
    }
}
