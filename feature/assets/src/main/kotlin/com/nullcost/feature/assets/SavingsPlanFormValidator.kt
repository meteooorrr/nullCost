package com.nullcost.feature.assets

import com.nullcost.core.model.Money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Validated payload for creating a dedicated savings plan.
 */
data class SavingsPlanCreateDraft(
    val name: String,
    val targetAmount: Money,
    val targetDateEpochDay: Long? = null,
    val linkedAccountIds: List<Long> = emptyList(),
    val note: String = "",
)

/**
 * Validated payload for updating an existing savings plan's metadata and linked accounts.
 */
data class SavingsPlanUpdateDraft(
    val id: Long,
    val name: String,
    val targetAmount: Money,
    val targetDateEpochDay: Long? = null,
    val linkedAccountIds: List<Long> = emptyList(),
    val note: String = "",
)

/**
 * Raw form input collected from the savings plan creation/editing dialog.
 */
data class SavingsPlanFormInput(
    val name: String,
    val targetAmountText: String,
    val targetDateEpochDay: Long? = null,
    val linkedAccountIds: Collection<Long> = emptyList(),
    val note: String = "",
)

/**
 * Field-level validation error messages for the savings plan editor form.
 */
data class SavingsPlanFieldErrors(
    val nameError: String? = null,
    val targetAmountError: String? = null,
    val targetDateError: String? = null,
    val noteError: String? = null,
) {
    val hasErrors: Boolean
        get() = nameError != null ||
            targetAmountError != null ||
            targetDateError != null ||
            noteError != null
}

sealed interface SavingsPlanCreateValidationResult {
    data class Valid(val draft: SavingsPlanCreateDraft) : SavingsPlanCreateValidationResult
    data class Invalid(val errors: SavingsPlanFieldErrors) : SavingsPlanCreateValidationResult
}

sealed interface SavingsPlanUpdateValidationResult {
    data class Valid(val draft: SavingsPlanUpdateDraft) : SavingsPlanUpdateValidationResult
    data class Invalid(val errors: SavingsPlanFieldErrors) : SavingsPlanUpdateValidationResult
}

/**
 * Pure Kotlin form parser and validator for savings plans using exact integer [Money] arithmetic.
 */
object SavingsPlanFormValidator {
    const val MAX_NAME_LENGTH: Int = 30
    const val MAX_NOTE_LENGTH: Int = 120
    const val MIN_TARGET_YEAR: Int = 1970
    const val MAX_TARGET_YEAR: Int = 2100
    val MIN_TARGET_DATE_EPOCH_DAY: Long = LocalDate.of(MIN_TARGET_YEAR, 1, 1).toEpochDay()
    val MAX_TARGET_DATE_EPOCH_DAY: Long = LocalDate.of(MAX_TARGET_YEAR, 12, 31).toEpochDay()

    private val strictIsoDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)

    fun isValidTargetDateEpochDay(epochDay: Long): Boolean =
        epochDay in MIN_TARGET_DATE_EPOCH_DAY..MAX_TARGET_DATE_EPOCH_DAY

    fun parseIsoDateToEpochDay(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val epochDay = runCatching {
            LocalDate.parse(trimmed, strictIsoDateFormatter).toEpochDay()
        }.getOrNull() ?: return null
        return epochDay.takeIf(::isValidTargetDateEpochDay)
    }

    fun formatEpochDay(epochDay: Long): String =
        LocalDate.ofEpochDay(epochDay).format(strictIsoDateFormatter)

    fun epochDayToUtcMillis(epochDay: Long): Long =
        LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun utcMillisToEpochDay(utcMillis: Long): Long =
        Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()

    fun validateForCreate(input: SavingsPlanFormInput): SavingsPlanCreateValidationResult {
        val validated = validateCommon(input)
        return if (validated.errors.hasErrors || validated.targetAmount == null) {
            SavingsPlanCreateValidationResult.Invalid(validated.errors)
        } else {
            SavingsPlanCreateValidationResult.Valid(
                SavingsPlanCreateDraft(
                    name = validated.trimmedName,
                    targetAmount = validated.targetAmount,
                    targetDateEpochDay = input.targetDateEpochDay,
                    linkedAccountIds = validated.normalizedAccountIds,
                    note = validated.trimmedNote,
                ),
            )
        }
    }

    fun validateForUpdate(
        planId: Long,
        input: SavingsPlanFormInput,
    ): SavingsPlanUpdateValidationResult {
        require(planId > 0L) { "无效的存款计划编号" }
        val validated = validateCommon(input)
        return if (validated.errors.hasErrors || validated.targetAmount == null) {
            SavingsPlanUpdateValidationResult.Invalid(validated.errors)
        } else {
            SavingsPlanUpdateValidationResult.Valid(
                SavingsPlanUpdateDraft(
                    id = planId,
                    name = validated.trimmedName,
                    targetAmount = validated.targetAmount,
                    targetDateEpochDay = input.targetDateEpochDay,
                    linkedAccountIds = validated.normalizedAccountIds,
                    note = validated.trimmedNote,
                ),
            )
        }
    }

    private fun validateCommon(input: SavingsPlanFormInput): ValidatedPlanFields {
        val trimmedName = input.name.trim()
        val trimmedNote = input.note.trim()
        val nameError = validateName(trimmedName)
        val (targetAmount, targetAmountError) = parseTargetAmount(input.targetAmountText)
        val targetDateError = validateTargetDate(input.targetDateEpochDay)
        val noteError = validateNote(trimmedNote)

        return ValidatedPlanFields(
            trimmedName = trimmedName,
            targetAmount = targetAmount,
            normalizedAccountIds = input.linkedAccountIds.distinct().sorted(),
            trimmedNote = trimmedNote,
            errors = SavingsPlanFieldErrors(
                nameError = nameError,
                targetAmountError = targetAmountError,
                targetDateError = targetDateError,
                noteError = noteError,
            ),
        )
    }

    private fun validateName(trimmedName: String): String? = when {
        trimmedName.isBlank() -> "请输入计划名称"
        trimmedName.length > MAX_NAME_LENGTH -> "计划名称不能超过 $MAX_NAME_LENGTH 个字"
        else -> null
    }

    private fun parseTargetAmount(raw: String): Pair<Money?, String?> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null to "请输入目标金额"
        val parsed = Money.parseYuan(trimmed)
        return when {
            parsed == null -> null to "请输入有效的目标金额（最多两位小数）"
            parsed.cents <= 0L -> null to "目标金额必须大于 0"
            !AccountFormValidator.isWithinMoneyCeiling(parsed) -> null to "目标金额超出支持范围"
            else -> parsed to null
        }
    }

    private fun validateTargetDate(epochDay: Long?): String? = when {
        epochDay == null -> null
        !isValidTargetDateEpochDay(epochDay) -> "目标日期无效，请重新选择"
        else -> null
    }

    private fun validateNote(trimmedNote: String): String? = when {
        trimmedNote.length > MAX_NOTE_LENGTH -> "备注不能超过 $MAX_NOTE_LENGTH 个字"
        else -> null
    }

    private data class ValidatedPlanFields(
        val trimmedName: String,
        val targetAmount: Money?,
        val normalizedAccountIds: List<Long>,
        val trimmedNote: String,
        val errors: SavingsPlanFieldErrors,
    )
}
