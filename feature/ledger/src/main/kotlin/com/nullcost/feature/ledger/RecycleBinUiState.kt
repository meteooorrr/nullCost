package com.nullcost.feature.ledger

import com.nullcost.core.model.Transaction
import com.nullcost.core.ui.MoneyMaskFormatter
import java.time.Instant
import java.time.ZoneId

/**
 * Presentation model for a soft-deleted transaction inside the recycle bin.
 */
data class RecycleBinTransactionItem(
    val ledgerItem: LedgerTransactionItem,
    val deletedAtEpochMillis: Long,
    val deletedAtLabel: String,
) {
    val transaction: Transaction
        get() = ledgerItem.transaction
}

/**
 * Immutable UI state for the recycle bin screen.
 */
data class RecycleBinUiState(
    val items: List<RecycleBinTransactionItem> = emptyList(),
    val pendingPurgeItem: RecycleBinTransactionItem? = null,
    val inFlightTransactionId: Long? = null,
    val statusMessage: String? = null,
) {
    val isActionInFlight: Boolean
        get() = inFlightTransactionId != null
}

internal data class LocalRecycleBinState(
    val pendingPurgeTransactionId: Long? = null,
    val inFlightTransactionId: Long? = null,
    val statusMessage: String? = null,
)

internal fun buildRecycleBinUiState(
    deletedTransactions: List<Transaction>,
    catalog: LedgerCatalogSnapshot,
    localState: LocalRecycleBinState,
    fallbackNowMillis: Long,
    zoneId: ZoneId,
): RecycleBinUiState {
    val categoriesById = catalog.allCategories.associateBy { it.id }
    val accountsById = catalog.allAccounts.associateBy { it.id }
    val tagsById = catalog.allTags.associateBy { it.id }

    val items = deletedTransactions
        .sortedWith(
            compareByDescending<Transaction> { it.deletedAtEpochMillis ?: Long.MIN_VALUE }
                .thenByDescending { it.id },
        )
        .map { tx ->
            val deletedAt = tx.deletedAtEpochMillis ?: fallbackNowMillis
            RecycleBinTransactionItem(
                ledgerItem = tx.toLedgerTransactionItem(
                    categoriesById = categoriesById,
                    accountsById = accountsById,
                    tagsById = tagsById,
                    zoneId = zoneId,
                ),
                deletedAtEpochMillis = deletedAt,
                deletedAtLabel = formatDeletedAtLabel(deletedAt, zoneId),
            )
        }

    val pendingPurgeItem = localState.pendingPurgeTransactionId?.let { targetId ->
        items.firstOrNull { it.transaction.id == targetId }
    }

    return RecycleBinUiState(
        items = items,
        pendingPurgeItem = pendingPurgeItem,
        inFlightTransactionId = localState.inFlightTransactionId,
        statusMessage = localState.statusMessage,
    )
}

internal fun formatDeletedAtLabel(
    deletedAtEpochMillis: Long,
    zoneId: ZoneId,
): String {
    val zoned = Instant.ofEpochMilli(deletedAtEpochMillis).atZone(zoneId)
    return "删除于 %04d-%02d-%02d %02d:%02d".format(
        zoned.year,
        zoned.monthValue,
        zoned.dayOfMonth,
        zoned.hour,
        zoned.minute,
    )
}

internal fun formatPurgeConfirmMessage(
    item: RecycleBinTransactionItem,
    hideAmounts: Boolean,
): String {
    val amountDisplay = MoneyMaskFormatter.formatForTransactionType(
        amount = item.transaction.amount,
        type = item.transaction.type,
        hideAmounts = hideAmounts,
    )
    return "确定要彻底删除「${item.ledgerItem.title}」（$amountDisplay）吗？此操作将永久移除该条记录且无法恢复。"
}
