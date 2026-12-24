package com.nullcost.feature.assets

import com.nullcost.core.model.Account
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Raw form input for creating a lending or borrowing record.
 */
data class LoanCreateInput(
    val direction: LoanDirection,
    val counterparty: String,
    val principalText: String,
    val occurredDateEpochDay: Long,
    val dueDateEpochDay: Long? = null,
    val accountId: Long? = null,
    val note: String = "",
)

/**
 * Validated payload for creating a lending or borrowing record.
 */
data class LoanCreateDraft(
    val direction: LoanDirection,
    val counterparty: String,
    val principal: Money,
    val occurredDateEpochDay: Long,
    val dueDateEpochDay: Long? = null,
    val accountId: Long? = null,
    val note: String = "",
)

/**
 * Raw form input for editing mutable metadata of an existing loan record.
 */
data class LoanUpdateInput(
    val loanId: Long,
    val counterparty: String,
    val occurredDateEpochDay: Long,
    val dueDateEpochDay: Long? = null,
    val note: String = "",
)

/**
 * Validated payload for editing mutable metadata of an existing loan record.
 * Direction, principal, repaid totals, and initial account linkage stay immutable.
 */
data class LoanUpdateDraft(
    val id: Long,
    val counterparty: String,
    val occurredDateEpochDay: Long,
    val dueDateEpochDay: Long? = null,
    val note: String = "",
)

/**
 * Field-level validation errors for loan creation and editing forms.
 */
data class LoanFieldErrors(
    val counterpartyError: String? = null,
    val principalError: String? = null,
    val occurredDateError: String? = null,
    val dueDateError: String? = null,
    val noteError: String? = null,
) {
    val hasErrors: Boolean
        get() = counterpartyError != null ||
            principalError != null ||
            occurredDateError != null ||
            dueDateError != null ||
            noteError != null
}

sealed interface LoanCreateValidationResult {
    data class Valid(val draft: LoanCreateDraft) : LoanCreateValidationResult
    data class Invalid(val errors: LoanFieldErrors) : LoanCreateValidationResult
}

sealed interface LoanUpdateValidationResult {
    data class Valid(val draft: LoanUpdateDraft) : LoanUpdateValidationResult
    data class Invalid(val errors: LoanFieldErrors) : LoanUpdateValidationResult
}

/**
 * Raw form input for recording a partial or full repayment against an unsettled loan.
 */
data class LoanRepaymentInput(
    val loanId: Long,
    val remainingAmount: Money,
    val amountText: String,
    val settleInFull: Boolean = false,
    val repaidDateEpochDay: Long,
    val accountId: Long? = null,
    val note: String = "",
)

/**
 * Validated payload for recording a partial or full repayment installment.
 */
data class LoanRepaymentDraft(
    val loanId: Long,
    val amount: Money = Money.ZERO,
    val settleInFull: Boolean = false,
    val repaidDateEpochDay: Long,
    val accountId: Long? = null,
    val note: String = "",
)

/**
 * Field-level validation errors for recording a loan repayment.
 */
data class LoanRepaymentFieldErrors(
    val amountError: String? = null,
    val repaidDateError: String? = null,
    val noteError: String? = null,
) {
    val hasErrors: Boolean
        get() = amountError != null ||
            repaidDateError != null ||
            noteError != null
}

sealed interface LoanRepaymentValidationResult {
    data class Valid(val draft: LoanRepaymentDraft) : LoanRepaymentValidationResult
    data class Invalid(val errors: LoanRepaymentFieldErrors) : LoanRepaymentValidationResult
}

/**
 * Pure Kotlin form parser, validator, and exact integer accounting helper for lending/borrowing.
 */
object LoanFormValidator {
    const val MAX_COUNTERPARTY_LENGTH: Int = 30
    const val MAX_NOTE_LENGTH: Int = 120
    const val MIN_DATE_YEAR: Int = 1970
    const val MAX_DATE_YEAR: Int = 2100
    val MIN_DATE_EPOCH_DAY: Long = LocalDate.of(MIN_DATE_YEAR, 1, 1).toEpochDay()
    val MAX_DATE_EPOCH_DAY: Long = LocalDate.of(MAX_DATE_YEAR, 12, 31).toEpochDay()

    private val strictIsoDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)

    fun isValidDateEpochDay(epochDay: Long): Boolean =
        epochDay in MIN_DATE_EPOCH_DAY..MAX_DATE_EPOCH_DAY

    fun formatEpochDay(epochDay: Long): String =
        LocalDate.ofEpochDay(epochDay).format(strictIsoDateFormatter)

    fun epochDayToUtcMillis(epochDay: Long): Long =
        LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun utcMillisToEpochDay(utcMillis: Long): Long =
        Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()

    fun validateForCreate(input: LoanCreateInput): LoanCreateValidationResult {
        val trimmedCounterparty = input.counterparty.trim()
        val trimmedNote = input.note.trim()
        val (principal, principalError) = parsePrincipalAmount(input.principalText)
        val errors = LoanFieldErrors(
            counterpartyError = validateLoanCounterparty(trimmedCounterparty),
            principalError = principalError,
            occurredDateError = if (isValidDateEpochDay(input.occurredDateEpochDay)) null else "借支日期无效，请重新选择",
            dueDateError = validateLoanDueDate(input.occurredDateEpochDay, input.dueDateEpochDay),
            noteError = validateLoanNote(trimmedNote),
        )
        return if (errors.hasErrors || principal == null) {
            LoanCreateValidationResult.Invalid(errors)
        } else {
            LoanCreateValidationResult.Valid(
                LoanCreateDraft(
                    direction = input.direction,
                    counterparty = trimmedCounterparty,
                    principal = principal,
                    occurredDateEpochDay = input.occurredDateEpochDay,
                    dueDateEpochDay = input.dueDateEpochDay,
                    accountId = input.accountId,
                    note = trimmedNote,
                ),
            )
        }
    }

    fun validateForUpdate(input: LoanUpdateInput): LoanUpdateValidationResult {
        require(input.loanId > 0L) { "无效的借支编号" }
        val trimmedCounterparty = input.counterparty.trim()
        val trimmedNote = input.note.trim()
        val errors = LoanFieldErrors(
            counterpartyError = validateLoanCounterparty(trimmedCounterparty),
            occurredDateError = if (isValidDateEpochDay(input.occurredDateEpochDay)) null else "借支日期无效，请重新选择",
            dueDateError = validateLoanDueDate(input.occurredDateEpochDay, input.dueDateEpochDay),
            noteError = validateLoanNote(trimmedNote),
        )
        return if (errors.hasErrors) {
            LoanUpdateValidationResult.Invalid(errors)
        } else {
            LoanUpdateValidationResult.Valid(
                LoanUpdateDraft(
                    id = input.loanId,
                    counterparty = trimmedCounterparty,
                    occurredDateEpochDay = input.occurredDateEpochDay,
                    dueDateEpochDay = input.dueDateEpochDay,
                    note = trimmedNote,
                ),
            )
        }
    }

    fun validateRepayment(input: LoanRepaymentInput): LoanRepaymentValidationResult {
        require(input.loanId > 0L) { "无效的借支编号" }
        val trimmedNote = input.note.trim()
        val (effectiveAmount, amountError) = if (input.settleInFull) {
            validateLoanFullSettlement(input.remainingAmount)
        } else {
            parseLoanRepaymentAmount(input.amountText, input.remainingAmount)
        }
        val repaidDateError = if (isValidDateEpochDay(input.repaidDateEpochDay)) {
            null
        } else {
            "还款日期无效，请重新选择"
        }
        val errors = LoanRepaymentFieldErrors(
            amountError = amountError,
            repaidDateError = repaidDateError,
            noteError = validateLoanNote(trimmedNote),
        )
        return if (errors.hasErrors || effectiveAmount == null) {
            LoanRepaymentValidationResult.Invalid(errors)
        } else {
            LoanRepaymentValidationResult.Valid(
                LoanRepaymentDraft(
                    loanId = input.loanId,
                    amount = effectiveAmount,
                    settleInFull = input.settleInFull,
                    repaidDateEpochDay = input.repaidDateEpochDay,
                    accountId = input.accountId,
                    note = trimmedNote,
                ),
            )
        }
    }

    /**
     * Exact signed balance delta applied to a linked [Account] for loan creation or repayment.
     * Preserves Net Worth conservation across both asset and liability accounts:
     * - Creation (`isRepayment = false`):
     *   - [LoanDirection.LEND]: outflow (`+amount` on liability, `-amount` on asset)
     *   - [LoanDirection.BORROW]: inflow (`-amount` on liability, `+amount` on asset)
     * - Repayment (`isRepayment = true`):
     *   - [LoanDirection.LEND]: inflow (`-amount` on liability, `+amount` on asset)
     *   - [LoanDirection.BORROW]: outflow (`+amount` on liability, `-amount` on asset)
     */
    fun loanCashflowDeltaForAccount(
        account: Account,
        direction: LoanDirection,
        amount: Money,
        isRepayment: Boolean,
    ): Money {
        require(amount.cents > 0L) { "联动资金金额必须大于 0" }
        val isOutflow = (direction == LoanDirection.LEND && !isRepayment) ||
            (direction == LoanDirection.BORROW && isRepayment)
        return if (isOutflow) {
            if (account.isLiability) amount else -amount
        } else {
            if (account.isLiability) -amount else amount
        }
    }
}

private fun validateLoanCounterparty(trimmedCounterparty: String): String? = when {
    trimmedCounterparty.isBlank() -> "请输入往来人姓名或称呼"
    trimmedCounterparty.length > LoanFormValidator.MAX_COUNTERPARTY_LENGTH ->
        "往来人不能超过 ${LoanFormValidator.MAX_COUNTERPARTY_LENGTH} 个字"
    else -> null
}

private fun parsePrincipalAmount(raw: String): Pair<Money?, String?> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null to "请输入借支金额"
    val parsed = Money.parseYuan(trimmed)
    return when {
        parsed == null -> null to "请输入有效的借支金额（最多两位小数）"
        parsed.cents <= 0L -> null to "借支金额必须大于 0"
        !AccountFormValidator.isWithinMoneyCeiling(parsed) -> null to "借支金额超出支持范围"
        else -> parsed to null
    }
}

private fun validateLoanFullSettlement(remainingAmount: Money): Pair<Money?, String?> = when {
    remainingAmount.cents <= 0L -> null to "该借支已结清，无需继续核销"
    !AccountFormValidator.isWithinMoneyCeiling(remainingAmount) -> null to "核销金额超出支持范围"
    else -> remainingAmount to null
}

private fun parseLoanRepaymentAmount(
    raw: String,
    remainingAmount: Money,
): Pair<Money?, String?> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null to "请输入核销金额"
    val parsed = Money.parseYuan(trimmed)
    return when {
        parsed == null -> null to "请输入有效的核销金额（最多两位小数）"
        parsed.cents <= 0L -> null to "核销金额必须大于 0"
        !AccountFormValidator.isWithinMoneyCeiling(parsed) -> null to "核销金额超出支持范围"
        parsed > remainingAmount -> null to "核销金额不能超过未结清余额"
        else -> parsed to null
    }
}

private fun validateLoanDueDate(
    occurredDateEpochDay: Long,
    dueDateEpochDay: Long?,
): String? = when {
    dueDateEpochDay == null -> null
    !LoanFormValidator.isValidDateEpochDay(dueDateEpochDay) -> "约定还款日无效，请重新选择"
    dueDateEpochDay < occurredDateEpochDay -> "约定还款日不能早于借支日期"
    else -> null
}

private fun validateLoanNote(trimmedNote: String): String? =
    if (trimmedNote.length > LoanFormValidator.MAX_NOTE_LENGTH) {
        "备注不能超过 ${LoanFormValidator.MAX_NOTE_LENGTH} 个字"
    } else {
        null
    }
