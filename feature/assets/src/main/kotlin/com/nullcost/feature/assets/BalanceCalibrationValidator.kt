package com.nullcost.feature.assets

import com.nullcost.core.model.Money

/**
 * Raw form input collected from the manual balance calibration dialog.
 */
data class BalanceCalibrationFormInput(
    val accountId: Long,
    val currentBalance: Money,
    val targetBalanceText: String,
    val targetBalanceNegative: Boolean = false,
    val note: String = "",
)

/**
 * Field-level validation error messages for the manual balance calibration dialog.
 */
data class BalanceCalibrationFieldErrors(
    val targetBalanceError: String? = null,
    val noteError: String? = null,
) {
    val hasErrors: Boolean
        get() = targetBalanceError != null || noteError != null
}

sealed interface BalanceCalibrationValidationResult {
    data class Valid(
        val draft: BalanceCalibrationDraft,
        val delta: Money,
    ) : BalanceCalibrationValidationResult

    data class Invalid(
        val errors: BalanceCalibrationFieldErrors,
    ) : BalanceCalibrationValidationResult
}

/**
 * Pure Kotlin parser and validator for manual balance calibration using exact integer [Money] math.
 */
object BalanceCalibrationFormValidator {
    const val MAX_NOTE_LENGTH: Int = 100

    /**
     * Parses [raw] into a signed [Money] target balance within [AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS],
     * or returns `null` when blank, malformed, or out of ceiling.
     */
    fun parseTargetBalancePreview(
        raw: String,
        applyNegativeSign: Boolean,
    ): Money? {
        val trimmed = raw.trim()
        val conflictingPlus = applyNegativeSign && hasExplicitPlusPrefix(trimmed)
        val parsed = if (trimmed.isEmpty() || conflictingPlus) null else Money.parseYuan(trimmed)
        return when {
            parsed == null -> null
            !AccountFormValidator.isWithinMoneyCeiling(parsed) -> null
            applyNegativeSign && parsed.isPositive -> -parsed
            else -> parsed
        }
    }

    fun validate(input: BalanceCalibrationFormInput): BalanceCalibrationValidationResult {
        val trimmedTarget = input.targetBalanceText.trim()
        val trimmedNote = input.note.trim()
        val noteError = if (trimmedNote.length > MAX_NOTE_LENGTH) {
            "校准备注不能超过 $MAX_NOTE_LENGTH 个字"
        } else {
            null
        }
        val parsedTarget = parseAndValidateTarget(
            trimmedTarget = trimmedTarget,
            applyNegativeSign = input.targetBalanceNegative,
            currentBalance = input.currentBalance,
        )
        val errors = BalanceCalibrationFieldErrors(
            targetBalanceError = parsedTarget.error,
            noteError = noteError,
        )
        return if (errors.hasErrors || parsedTarget.target == null || parsedTarget.delta == null) {
            BalanceCalibrationValidationResult.Invalid(errors)
        } else {
            BalanceCalibrationValidationResult.Valid(
                draft = BalanceCalibrationDraft(
                    accountId = input.accountId,
                    targetBalance = parsedTarget.target,
                    note = trimmedNote,
                ),
                delta = parsedTarget.delta,
            )
        }
    }

    private fun parseAndValidateTarget(
        trimmedTarget: String,
        applyNegativeSign: Boolean,
        currentBalance: Money,
    ): ParsedTargetResult {
        val conflictingPlus = applyNegativeSign && hasExplicitPlusPrefix(trimmedTarget)
        val parsed = if (trimmedTarget.isEmpty() || conflictingPlus) null else Money.parseYuan(trimmedTarget)
        return when {
            trimmedTarget.isEmpty() -> ParsedTargetResult(error = "请输入目标余额")
            conflictingPlus -> ParsedTargetResult(error = "请通过正负切换按钮选择符号，勿输入冲突的「+」号")
            parsed == null -> ParsedTargetResult(error = "请输入有效金额（最多两位小数）")
            !AccountFormValidator.isWithinMoneyCeiling(parsed) -> ParsedTargetResult(error = "目标余额超出支持范围")
            else -> computeSignedDelta(
                parsed = parsed,
                applyNegativeSign = applyNegativeSign,
                currentBalance = currentBalance,
            )
        }
    }

    private fun hasExplicitPlusPrefix(trimmed: String): Boolean {
        if (trimmed.startsWith('+')) return true
        val afterCurrency = when {
            trimmed.startsWith('¥') || trimmed.startsWith('￥') -> trimmed.substring(1).trimStart()
            trimmed.startsWith("CNY", ignoreCase = true) -> trimmed.substring(3).trimStart()
            trimmed.startsWith("RMB", ignoreCase = true) -> trimmed.substring(3).trimStart()
            else -> return false
        }
        return afterCurrency.startsWith('+')
    }

    private fun computeSignedDelta(
        parsed: Money,
        applyNegativeSign: Boolean,
        currentBalance: Money,
    ): ParsedTargetResult {
        val signedTarget = if (applyNegativeSign && parsed.isPositive) -parsed else parsed
        val deltaCents = runCatching {
            Math.subtractExact(signedTarget.cents, currentBalance.cents)
        }.getOrNull()
        return when {
            deltaCents == null -> ParsedTargetResult(error = "校准差额超出支持范围")
            deltaCents == 0L -> ParsedTargetResult(error = "目标余额与当前余额一致，无需校准")
            else -> ParsedTargetResult(target = signedTarget, delta = Money.ofCents(deltaCents))
        }
    }

    private data class ParsedTargetResult(
        val target: Money? = null,
        val delta: Money? = null,
        val error: String? = null,
    )
}
