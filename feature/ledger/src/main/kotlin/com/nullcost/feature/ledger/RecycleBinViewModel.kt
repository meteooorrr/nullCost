package com.nullcost.feature.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nullcost.core.model.Transaction
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Pure-Kotlin DI ViewModel driving the recycle bin screen: observing soft-deleted transactions,
 * one-tap restore, and explicit two-step confirmed permanent deletion.
 */
class RecycleBinViewModel(
    private val repository: LedgerRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val transactionRestorer: suspend (Long) -> Transaction = repository::restoreTransaction,
    private val transactionPurger: suspend (Long) -> Unit = repository::purgeDeletedTransaction,
) : ViewModel() {
    private val localState = MutableStateFlow(LocalRecycleBinState())

    private val catalogFlow = combine(
        repository.observeAllCategories(),
        repository.observeAllTags(),
        repository.observeAllAccounts(),
    ) { categories, tags, accounts ->
        LedgerCatalogSnapshot(
            allCategories = categories,
            allTags = tags,
            allAccounts = accounts,
        )
    }

    val uiState: StateFlow<RecycleBinUiState> = combine(
        repository.observeDeletedTransactions(),
        catalogFlow,
        localState,
    ) { deletedTransactions, catalog, local ->
        buildRecycleBinUiState(
            deletedTransactions = deletedTransactions,
            catalog = catalog,
            localState = local,
            fallbackNowMillis = clock(),
            zoneId = zoneId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = RecycleBinUiState(),
    )

    fun restoreTransaction(transactionId: Long) {
        if (localState.value.inFlightTransactionId != null) return
        localState.update { it.copy(inFlightTransactionId = transactionId) }
        viewModelScope.launch {
            runCatching { transactionRestorer(transactionId) }.fold(
                onSuccess = {
                    localState.update { current ->
                        current.copy(
                            pendingPurgeTransactionId = current.pendingPurgeTransactionId
                                .takeUnless { it == transactionId },
                            inFlightTransactionId = null,
                            statusMessage = "已恢复流水",
                        )
                    }
                },
                onFailure = { error ->
                    localState.update { current ->
                        current.copy(
                            inFlightTransactionId = null,
                            statusMessage = error.message ?: "恢复流水失败，请稍后重试",
                        )
                    }
                },
            )
        }
    }

    fun requestPurge(transactionId: Long) {
        if (localState.value.inFlightTransactionId != null) return
        if (uiState.value.items.none { it.transaction.id == transactionId }) return
        localState.update { it.copy(pendingPurgeTransactionId = transactionId) }
    }

    fun dismissPurgeDialog() {
        if (localState.value.inFlightTransactionId != null) return
        localState.update { it.copy(pendingPurgeTransactionId = null) }
    }

    fun confirmPurge() {
        val currentLocal = localState.value
        if (currentLocal.inFlightTransactionId != null) return
        val targetId = currentLocal.pendingPurgeTransactionId ?: return

        localState.update { it.copy(inFlightTransactionId = targetId) }
        viewModelScope.launch {
            runCatching { transactionPurger(targetId) }.fold(
                onSuccess = {
                    localState.update { current ->
                        current.copy(
                            pendingPurgeTransactionId = null,
                            inFlightTransactionId = null,
                            statusMessage = "已彻底删除该笔流水",
                        )
                    }
                },
                onFailure = { error ->
                    localState.update { current ->
                        current.copy(
                            pendingPurgeTransactionId = null,
                            inFlightTransactionId = null,
                            statusMessage = error.message ?: "彻底删除失败，请稍后重试",
                        )
                    }
                },
            )
        }
    }

    fun clearStatusMessage() {
        localState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun factory(
            repository: LedgerRepository,
            clock: () -> Long = System::currentTimeMillis,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(RecycleBinViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return RecycleBinViewModel(
                    repository = repository,
                    clock = clock,
                    zoneId = zoneId,
                ) as T
            }
        }
    }
}
