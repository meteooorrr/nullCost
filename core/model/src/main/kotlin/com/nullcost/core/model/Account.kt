package com.nullcost.core.model

import kotlinx.serialization.Serializable

/**
 * Built-in asset and liability account types.
 */
@Serializable
enum class AccountType(val defaultIsLiability: Boolean) {
    BANK_CARD(defaultIsLiability = false),
    ALIPAY(defaultIsLiability = false),
    WECHAT(defaultIsLiability = false),
    CASH(defaultIsLiability = false),
    INVESTMENT(defaultIsLiability = false),
    CREDIT_CARD(defaultIsLiability = true),
    HUABEI(defaultIsLiability = true),
    OTHER_ASSET(defaultIsLiability = false),
    OTHER_LIABILITY(defaultIsLiability = true),
}

/**
 * Deposit or liability account.
 *
 * Sign convention:
 * - For asset accounts ([isLiability] == false), [balance] is the amount held (positive = asset).
 * - For liability accounts ([isLiability] == true), [balance] is the amount owed (positive = debt owed;
 *   negative represents overpayment/credit in the user's favor).
 */
@Serializable
data class Account(
    val id: Long = 0L,
    val name: String,
    val type: AccountType,
    val balance: Money = Money.ZERO,
    val isLiability: Boolean = type.defaultIsLiability,
    val creditLimit: Money? = null,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val includeInNetWorth: Boolean = true,
    val iconKey: String = "",
    val colorArgb: Long = DEFAULT_ACCOUNT_COLOR_ARGB,
    val sortOrder: Int = 0,
    val note: String = "",
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
) {
    init {
        require(name.isNotBlank()) { "Account name must not be blank" }
        creditLimit?.let {
            require(it.cents >= 0L) { "Credit limit must be non-negative" }
        }
        billingDay?.let {
            require(it in 1..31) { "Billing day must be in 1..31" }
        }
        dueDay?.let {
            require(it in 1..31) { "Due day must be in 1..31" }
        }
    }

    /** Signed contribution of this account to net worth. */
    val netWorthContribution: Money
        get() = if (isLiability) -balance else balance

    /** Remaining credit limit for liability accounts that configure [creditLimit]. */
    val availableCredit: Money?
        get() = creditLimit?.let { it - balance }

    companion object {
        const val DEFAULT_ACCOUNT_COLOR_ARGB: Long = 0xFF455A64L
    }
}
