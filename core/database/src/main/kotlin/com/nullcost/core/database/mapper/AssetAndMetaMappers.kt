package com.nullcost.core.database.mapper

import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.entity.CorrectionRuleEntity
import com.nullcost.core.database.entity.ImportBatchEntity
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.database.entity.SavingsPlanEntity
import com.nullcost.core.database.entity.SavingsPlanWithAccountRefs
import com.nullcost.core.model.Account
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.model.LoanRepayment
import com.nullcost.core.model.Money
import com.nullcost.core.model.SavingsPlan

fun AccountEntity.toDomain(): Account = Account(
    id = id,
    name = name,
    type = type,
    balance = Money.ofCents(balanceCents),
    isLiability = isLiability,
    creditLimit = creditLimitCents?.let(Money::ofCents),
    billingDay = billingDay,
    dueDay = dueDay,
    includeInNetWorth = includeInNetWorth,
    iconKey = iconKey,
    colorArgb = colorArgb,
    sortOrder = sortOrder,
    note = note,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
)

fun Account.toEntity(): AccountEntity = AccountEntity(
    id = id,
    name = name,
    type = type,
    balanceCents = balance.cents,
    isLiability = isLiability,
    creditLimitCents = creditLimit?.cents,
    billingDay = billingDay,
    dueDay = dueDay,
    includeInNetWorth = includeInNetWorth,
    iconKey = iconKey,
    colorArgb = colorArgb,
    sortOrder = sortOrder,
    note = note,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
)

fun SavingsPlanWithAccountRefs.toDomain(): SavingsPlan = SavingsPlan(
    id = plan.id,
    name = plan.name,
    targetAmount = Money.ofCents(plan.targetCents),
    targetDateEpochDay = plan.targetDateEpochDay,
    linkedAccountIds = accountRefs.map { it.accountId }.sorted(),
    note = plan.note,
    archived = plan.archived,
    createdAtEpochMillis = plan.createdAtEpochMillis,
    updatedAtEpochMillis = plan.updatedAtEpochMillis,
)

fun SavingsPlan.toEntity(): SavingsPlanEntity = SavingsPlanEntity(
    id = id,
    name = name,
    targetCents = targetAmount.cents,
    targetDateEpochDay = targetDateEpochDay,
    note = note,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
)

fun LoanEntity.toDomain(): LoanRecord = LoanRecord(
    id = id,
    direction = direction,
    counterparty = counterparty,
    principal = Money.ofCents(principalCents),
    repaidAmount = Money.ofCents(repaidCents),
    occurredDateEpochDay = occurredDateEpochDay,
    dueDateEpochDay = dueDateEpochDay,
    accountId = accountId,
    note = note,
    settled = settled,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
    deletedAtEpochMillis = deletedAtEpochMillis,
)

fun LoanRecord.toEntity(): LoanEntity = LoanEntity(
    id = id,
    direction = direction,
    counterparty = counterparty,
    principalCents = principal.cents,
    repaidCents = repaidAmount.cents,
    occurredDateEpochDay = occurredDateEpochDay,
    dueDateEpochDay = dueDateEpochDay,
    accountId = accountId,
    note = note,
    settled = settled,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
    deletedAtEpochMillis = deletedAtEpochMillis,
)

fun LoanRepaymentEntity.toDomain(): LoanRepayment = LoanRepayment(
    id = id,
    loanId = loanId,
    amount = Money.ofCents(amountCents),
    repaidDateEpochDay = repaidDateEpochDay,
    accountId = accountId,
    linkedTransactionId = linkedTransactionId,
    note = note,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun LoanRepayment.toEntity(): LoanRepaymentEntity = LoanRepaymentEntity(
    id = id,
    loanId = loanId,
    amountCents = amount.cents,
    repaidDateEpochDay = repaidDateEpochDay,
    accountId = accountId,
    linkedTransactionId = linkedTransactionId,
    note = note,
    createdAtEpochMillis = createdAtEpochMillis,
)

fun CorrectionRuleEntity.toDomain(): CorrectionRule = CorrectionRule(
    id = id,
    pattern = pattern,
    matchType = matchType,
    targetCategoryId = targetCategoryId,
    targetTransactionType = targetTransactionType,
    isUserDefined = isUserDefined,
    hitCount = hitCount,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
)

fun CorrectionRule.toEntity(): CorrectionRuleEntity = CorrectionRuleEntity(
    id = id,
    pattern = pattern,
    matchType = matchType,
    targetCategoryId = targetCategoryId,
    targetTransactionType = targetTransactionType,
    isUserDefined = isUserDefined,
    hitCount = hitCount,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
)

fun ImportBatchEntity.toDomain(): ImportBatch = ImportBatch(
    id = id,
    source = source,
    fileName = fileName,
    importedCount = importedCount,
    skippedDuplicateCount = skippedDuplicateCount,
    createdAtEpochMillis = createdAtEpochMillis,
    revertedAtEpochMillis = revertedAtEpochMillis,
)

fun ImportBatch.toEntity(): ImportBatchEntity = ImportBatchEntity(
    id = id,
    source = source,
    fileName = fileName,
    importedCount = importedCount,
    skippedDuplicateCount = skippedDuplicateCount,
    createdAtEpochMillis = createdAtEpochMillis,
    revertedAtEpochMillis = revertedAtEpochMillis,
)
