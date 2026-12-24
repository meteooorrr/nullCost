package com.nullcost.feature.assets

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money

/**
 * Raw form input collected from the account creation/editing dialog.
 */
data class AccountFormInput(
    val name: String,
    val type: AccountType,
    val initialBalanceText: String,
    val creditLimitText: String,
    val billingDayText: String,
    val dueDayText: String,
    val includeInNetWorth: Boolean,
    val colorArgb: Long,
    val note: String,
    val initialBalanceNegative: Boolean = false,
)

/**
 * Field-level validation error messages for the account editor form.
 */
data class AccountFieldErrors(
    val nameError: String? = null,
    val balanceError: String? = null,
    val creditLimitError: String? = null,
    val billingDayError: String? = null,
    val dueDayError: String? = null,
) {
    val hasErrors: Boolean
        get() = nameError != null ||
            balanceError != null ||
            creditLimitError != null ||
            billingDayError != null ||
            dueDayError != null
}

sealed interface AccountCreateValidationResult {
    data class Valid(val draft: AccountCreateDraft) : AccountCreateValidationResult
    data class Invalid(val errors: AccountFieldErrors) : AccountCreateValidationResult
}

sealed interface AccountUpdateValidationResult {
    data class Valid(val draft: AccountUpdateDraft) : AccountUpdateValidationResult
    data class Invalid(val errors: AccountFieldErrors) : AccountUpdateValidationResult
}

/**
 * Pure Kotlin form parser and validator using exact integer [Money] arithmetic.
 */
object AccountFormValidator {
    const val MAX_NAME_LENGTH: Int = 40
    const val MIN_MONTH_DAY: Int = 1
    const val MAX_MONTH_DAY: Int = 31

    /** Safe magnitude ceiling (12 integer yuan digits = 9,999.99 亿元) to prevent Long overflow in sums/diffs. */
    const val MAX_ABS_ACCOUNT_MONEY_CENTS: Long = 999_999_999_999_99L

    fun isWithinMoneyCeiling(money: Money): Boolean =
        money.cents in -MAX_ABS_ACCOUNT_MONEY_CENTS..MAX_ABS_ACCOUNT_MONEY_CENTS

    fun validateForCreate(input: AccountFormInput): AccountCreateValidationResult {
        val trimmedName = input.name.trim()
        val nameError = validateName(trimmedName)
        val parsedBalance = parseOptionalBalance(
            raw = input.initialBalanceText,
            applyNegativeSign = input.initialBalanceNegative,
        )
        val liabilityFields = parseLiabilityFields(input)

        val errors = AccountFieldErrors(
            nameError = nameError,
            balanceError = parsedBalance.error,
            creditLimitError = liabilityFields.creditLimitError,
            billingDayError = liabilityFields.billingDayError,
            dueDayError = liabilityFields.dueDayError,
        )
        return if (errors.hasErrors) {
            AccountCreateValidationResult.Invalid(errors)
        } else {
            AccountCreateValidationResult.Valid(
                AccountCreateDraft(
                    name = trimmedName,
                    type = input.type,
                    initialBalance = parsedBalance.value,
                    creditLimit = liabilityFields.creditLimit,
                    billingDay = liabilityFields.billingDay,
                    dueDay = liabilityFields.dueDay,
                    includeInNetWorth = input.includeInNetWorth,
                    iconKey = AccountTypeCatalog.specFor(input.type).iconKey,
                    colorArgb = input.colorArgb,
                    note = input.note.trim(),
                ),
            )
        }
    }

    fun validateForUpdate(
        accountId: Long,
        expectedIsLiability: Boolean,
        input: AccountFormInput,
    ): AccountUpdateValidationResult {
        require(input.type.defaultIsLiability == expectedIsLiability) {
            "编辑账户不支持切换资产与负债类型"
        }
        val trimmedName = input.name.trim()
        val nameError = validateName(trimmedName)
        val liabilityFields = parseLiabilityFields(input)

        val errors = AccountFieldErrors(
            nameError = nameError,
            creditLimitError = liabilityFields.creditLimitError,
            billingDayError = liabilityFields.billingDayError,
            dueDayError = liabilityFields.dueDayError,
        )
        return if (errors.hasErrors) {
            AccountUpdateValidationResult.Invalid(errors)
        } else {
            AccountUpdateValidationResult.Valid(
                AccountUpdateDraft(
                    id = accountId,
                    name = trimmedName,
                    type = input.type,
                    creditLimit = liabilityFields.creditLimit,
                    billingDay = liabilityFields.billingDay,
                    dueDay = liabilityFields.dueDay,
                    includeInNetWorth = input.includeInNetWorth,
                    iconKey = AccountTypeCatalog.specFor(input.type).iconKey,
                    colorArgb = input.colorArgb,
                    note = input.note.trim(),
                ),
            )
        }
    }

    fun formatMonthDay(day: Int): String = "每月${day}日"

    private fun validateName(trimmedName: String): String? = when {
        trimmedName.isBlank() -> "请输入账户名称"
        trimmedName.length > MAX_NAME_LENGTH -> "账户名称不能超过 $MAX_NAME_LENGTH 个字"
        else -> null
    }

    private fun parseOptionalBalance(
        raw: String,
        applyNegativeSign: Boolean,
    ): ParsedMoneyResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return ParsedMoneyResult(value = Money.ZERO, error = null)
        }
        val parsed = Money.parseYuan(trimmed)
            ?: return ParsedMoneyResult(value = Money.ZERO, error = "请输入有效金额（最多两位小数）")
        if (!isWithinMoneyCeiling(parsed)) {
            return ParsedMoneyResult(value = Money.ZERO, error = "金额超出支持范围")
        }
        val signed = if (applyNegativeSign && parsed.isPositive) -parsed else parsed
        return ParsedMoneyResult(value = signed, error = null)
    }

    private fun parseLiabilityFields(input: AccountFormInput): ParsedLiabilityFields {
        if (!input.type.defaultIsLiability) {
            return ParsedLiabilityFields()
        }
        val limitParsed = parseOptionalCreditLimit(input.creditLimitText)
        val billingParsed = parseOptionalDay(input.billingDayText, "账单日")
        val dueParsed = parseOptionalDay(input.dueDayText, "还款日")
        return ParsedLiabilityFields(
            creditLimit = limitParsed.first,
            creditLimitError = limitParsed.second,
            billingDay = billingParsed.first,
            billingDayError = billingParsed.second,
            dueDay = dueParsed.first,
            dueDayError = dueParsed.second,
        )
    }

    private fun parseOptionalCreditLimit(raw: String): Pair<Money?, String?> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null to null
        val parsed = Money.parseYuan(trimmed)
        return when {
            parsed == null -> null to "请输入有效的信用额度（最多两位小数）"
            parsed.isNegative -> null to "信用额度不能为负数"
            !isWithinMoneyCeiling(parsed) -> null to "信用额度超出支持范围"
            else -> parsed to null
        }
    }

    private fun parseOptionalDay(raw: String, label: String): Pair<Int?, String?> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null to null
        val day = trimmed.toIntOrNull()
        return if (day != null && day in MIN_MONTH_DAY..MAX_MONTH_DAY) {
            day to null
        } else {
            null to "${label}需为 $MIN_MONTH_DAY-$MAX_MONTH_DAY 的整数"
        }
    }

    private data class ParsedMoneyResult(
        val value: Money,
        val error: String?,
    )

    private data class ParsedLiabilityFields(
        val creditLimit: Money? = null,
        val creditLimitError: String? = null,
        val billingDay: Int? = null,
        val billingDayError: String? = null,
        val dueDay: Int? = null,
        val dueDayError: String? = null,
    )
}
