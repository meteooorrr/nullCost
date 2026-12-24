package com.nullcost.feature.assets

import androidx.room.withTransaction
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.dao.AccountDao
import com.nullcost.core.database.entity.AccountEntity
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Validated payload for creating a new deposit or liability account.
 */
data class AccountCreateDraft(
    val name: String,
    val type: AccountType,
    val initialBalance: Money = Money.ZERO,
    val creditLimit: Money? = null,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val includeInNetWorth: Boolean = true,
    val iconKey: String = AccountTypeCatalog.specFor(type).iconKey,
    val colorArgb: Long = AccountTypeCatalog.specFor(type).defaultColorArgb,
    val note: String = "",
)

/**
 * Validated payload for updating an existing account's metadata while preserving balance & polarity.
 */
data class AccountUpdateDraft(
    val id: Long,
    val name: String,
    val type: AccountType,
    val creditLimit: Money? = null,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val includeInNetWorth: Boolean = true,
    val iconKey: String = AccountTypeCatalog.specFor(type).iconKey,
    val colorArgb: Long = AccountTypeCatalog.specFor(type).defaultColorArgb,
    val note: String = "",
)

/**
 * Offline repository managing deposit and liability account details.
 * Accounts are strictly archived (`archived = true`) and never physically deleted.
 */
class AssetsRepository(
    private val database: NullCostDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val accountDao: AccountDao = database.accountDao()

    fun observeAllAccounts(): Flow<List<Account>> =
        accountDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    fun observeActiveAccounts(): Flow<List<Account>> =
        accountDao.observeActive().map { entities -> entities.map { it.toDomain() } }

    suspend fun getAccountById(id: Long): Account? =
        accountDao.getById(id)?.toDomain()

    suspend fun createAccount(draft: AccountCreateDraft): Long {
        val trimmedName = validateAccountName(draft.name)
        require(AccountFormValidator.isWithinMoneyCeiling(draft.initialBalance)) {
            "账户余额超出支持范围"
        }

        val isLiability = draft.type.defaultIsLiability
        val effectiveLimit = if (isLiability) draft.creditLimit else null
        val effectiveBillingDay = if (isLiability) draft.billingDay else null
        val effectiveDueDay = if (isLiability) draft.dueDay else null
        validateLiabilityMetadata(effectiveLimit, effectiveBillingDay, effectiveDueDay)

        val resolvedIconKey = draft.iconKey.trim().ifEmpty { AccountTypeCatalog.specFor(draft.type).iconKey }

        return database.withTransaction {
            val nextSortOrder = (
                accountDao.getAll()
                    .filter { it.isLiability == isLiability }
                    .maxOfOrNull { it.sortOrder } ?: -1
                ) + 1
            val now = clock()
            val entity = AccountEntity(
                name = trimmedName,
                type = draft.type,
                balanceCents = draft.initialBalance.cents,
                isLiability = isLiability,
                creditLimitCents = effectiveLimit?.cents,
                billingDay = effectiveBillingDay,
                dueDay = effectiveDueDay,
                includeInNetWorth = draft.includeInNetWorth,
                iconKey = resolvedIconKey,
                colorArgb = draft.colorArgb,
                sortOrder = nextSortOrder,
                note = draft.note.trim(),
                archived = false,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            accountDao.insert(entity)
        }
    }

    suspend fun updateAccount(draft: AccountUpdateDraft) {
        val trimmedName = validateAccountName(draft.name)
        val resolvedIconKey = draft.iconKey.trim().ifEmpty { AccountTypeCatalog.specFor(draft.type).iconKey }

        database.withTransaction {
            val existing = accountDao.getById(draft.id)
                ?: throw IllegalArgumentException("未找到指定账户")
            require(draft.type.defaultIsLiability == existing.isLiability) {
                "编辑账户不支持切换资产与负债类型"
            }

            val effectiveLimit = if (existing.isLiability) draft.creditLimit else null
            val effectiveBillingDay = if (existing.isLiability) draft.billingDay else null
            val effectiveDueDay = if (existing.isLiability) draft.dueDay else null
            validateLiabilityMetadata(effectiveLimit, effectiveBillingDay, effectiveDueDay)

            val updated = existing.copy(
                name = trimmedName,
                type = draft.type,
                creditLimitCents = effectiveLimit?.cents,
                billingDay = effectiveBillingDay,
                dueDay = effectiveDueDay,
                includeInNetWorth = draft.includeInNetWorth,
                iconKey = resolvedIconKey,
                colorArgb = draft.colorArgb,
                note = draft.note.trim(),
                updatedAtEpochMillis = clock(),
            )
            accountDao.update(updated)
        }
    }

    suspend fun archiveAccount(accountId: Long) {
        val existing = accountDao.getById(accountId)
            ?: throw IllegalArgumentException("未找到指定账户")
        accountDao.setArchived(
            id = existing.id,
            archived = true,
            updatedAtEpochMillis = clock(),
        )
    }

    suspend fun restoreAccount(accountId: Long) {
        val existing = accountDao.getById(accountId)
            ?: throw IllegalArgumentException("未找到指定账户")
        accountDao.setArchived(
            id = existing.id,
            archived = false,
            updatedAtEpochMillis = clock(),
        )
    }

    private fun validateAccountName(rawName: String): String {
        val trimmed = rawName.trim()
        require(trimmed.isNotBlank()) { "账户名称不能为空" }
        require(trimmed.length <= AccountFormValidator.MAX_NAME_LENGTH) {
            "账户名称不能超过 ${AccountFormValidator.MAX_NAME_LENGTH} 个字"
        }
        return trimmed
    }

    private fun validateLiabilityMetadata(
        creditLimit: Money?,
        billingDay: Int?,
        dueDay: Int?,
    ) {
        creditLimit?.let {
            require(it.cents >= 0L) { "信用额度不能为负数" }
            require(AccountFormValidator.isWithinMoneyCeiling(it)) { "信用额度超出支持范围" }
        }
        billingDay?.let {
            require(it in AccountFormValidator.MIN_MONTH_DAY..AccountFormValidator.MAX_MONTH_DAY) {
                "账单日必须在 1 到 31 之间"
            }
        }
        dueDay?.let {
            require(it in AccountFormValidator.MIN_MONTH_DAY..AccountFormValidator.MAX_MONTH_DAY) {
                "还款日必须在 1 到 31 之间"
            }
        }
    }
}
