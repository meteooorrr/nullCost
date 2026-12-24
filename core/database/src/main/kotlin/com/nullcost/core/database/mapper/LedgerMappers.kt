package com.nullcost.core.database.mapper

import com.nullcost.core.database.dao.DailySummaryRow
import com.nullcost.core.database.dao.PeriodSummaryRow
import com.nullcost.core.database.entity.CategoryEntity
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionEntity
import com.nullcost.core.model.Category
import com.nullcost.core.model.DailySummary
import com.nullcost.core.model.Money
import com.nullcost.core.model.PeriodSummary
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction

fun TransactionEntity.toDomain(tagIds: List<Long> = emptyList()): Transaction = Transaction(
    id = id,
    type = type,
    amount = Money.ofCents(amountCents),
    occurredAtEpochMillis = occurredAtEpochMillis,
    localDateEpochDay = localDateEpochDay,
    categoryId = categoryId,
    accountId = accountId,
    targetAccountId = targetAccountId,
    note = note,
    merchant = merchant,
    tagIds = tagIds,
    excludeFromStats = excludeFromStats,
    refundOfId = refundOfId,
    importBatchId = importBatchId,
    receiptRelativePath = receiptRelativePath,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
    deletedAtEpochMillis = deletedAtEpochMillis,
)

fun Transaction.toEntity(): TransactionEntity = TransactionEntity(
    id = id,
    type = type,
    amountCents = amount.cents,
    occurredAtEpochMillis = occurredAtEpochMillis,
    localDateEpochDay = localDateEpochDay,
    categoryId = categoryId,
    accountId = accountId,
    targetAccountId = targetAccountId,
    note = note,
    merchant = merchant,
    excludeFromStats = excludeFromStats,
    refundOfId = refundOfId,
    importBatchId = importBatchId,
    receiptRelativePath = receiptRelativePath,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
    deletedAtEpochMillis = deletedAtEpochMillis,
)

fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    type = type,
    iconKey = iconKey,
    colorArgb = colorArgb,
    sortOrder = sortOrder,
    isBuiltIn = isBuiltIn,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    name = name,
    type = type,
    iconKey = iconKey,
    colorArgb = colorArgb,
    sortOrder = sortOrder,
    isBuiltIn = isBuiltIn,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun TagEntity.toDomain(): Tag = Tag(
    id = id,
    name = name,
    colorArgb = colorArgb,
    sortOrder = sortOrder,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun Tag.toEntity(): TagEntity = TagEntity(
    id = id,
    name = name,
    colorArgb = colorArgb,
    sortOrder = sortOrder,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun PeriodSummaryRow.toDomain(): PeriodSummary {
    val income = Money.ofCents(totalIncomeCents)
    val expense = Money.ofCents(totalExpenseCents)
    return PeriodSummary(
        totalIncome = income,
        totalExpense = expense,
        netBalance = income - expense,
        transactionCount = transactionCount,
    )
}

fun DailySummaryRow.toDomain(): DailySummary {
    val income = Money.ofCents(totalIncomeCents)
    val expense = Money.ofCents(totalExpenseCents)
    return DailySummary(
        localDateEpochDay = localDateEpochDay,
        totalIncome = income,
        totalExpense = expense,
        netBalance = income - expense,
        transactionCount = transactionCount,
    )
}
