package com.nullcost.feature.assets

import com.nullcost.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BalanceCalibrationValidatorTest {
    @Test
    fun validateComputesExactSignedDeltaForAssetUpwardDownwardAndNegativeTargets() {
        val upward = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ofCents(100_000L),
                targetBalanceText = "1,250.50",
                note = "  月末对账  ",
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(125_050L), upward.draft.targetBalance)
        assertEquals(Money.ofCents(25_050L), upward.delta)
        assertEquals("月末对账", upward.draft.note)

        val downward = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ofCents(100_000L),
                targetBalanceText = "800",
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(80_000L), downward.draft.targetBalance)
        assertEquals(Money.ofCents(-20_000L), downward.delta)

        val negativeViaToggle = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ofCents(10_000L),
                targetBalanceText = "50.25",
                targetBalanceNegative = true,
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(-5_025L), negativeViaToggle.draft.targetBalance)
        assertEquals(Money.ofCents(-15_025L), negativeViaToggle.delta)

        val negativeWithoutDoubleNegation = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ofCents(10_000L),
                targetBalanceText = "-50.25",
                targetBalanceNegative = true,
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(-5_025L), negativeWithoutDoubleNegation.draft.targetBalance)
        assertEquals(Money.ofCents(-15_025L), negativeWithoutDoubleNegation.delta)
    }

    @Test
    fun validateComputesExactSignedDeltaForLiabilityDebtAndOverpayment() {
        val increaseDebt = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 2L,
                currentBalance = Money.ofCents(50_000L),
                targetBalanceText = "800.00",
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(80_000L), increaseDebt.draft.targetBalance)
        assertEquals(Money.ofCents(30_000L), increaseDebt.delta)

        val overpayment = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 2L,
                currentBalance = Money.ofCents(50_000L),
                targetBalanceText = "120.50",
                targetBalanceNegative = true,
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(-12_050L), overpayment.draft.targetBalance)
        assertEquals(Money.ofCents(-62_050L), overpayment.delta)

        val clearToZero = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 2L,
                currentBalance = Money.ofCents(50_000L),
                targetBalanceText = "0.00",
                targetBalanceNegative = true,
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ZERO, clearToZero.draft.targetBalance)
        assertEquals(Money.ofCents(-50_000L), clearToZero.delta)
    }

    @Test
    fun validateRejectsBlankMalformedZeroDeltaOverCeilingAndOverLongNote() {
        val blank = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ZERO,
                targetBalanceText = "   ",
            ),
        ) as BalanceCalibrationValidationResult.Invalid
        assertEquals("请输入目标余额", blank.errors.targetBalanceError)

        val zeroDelta = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ofCents(12_345L),
                targetBalanceText = "123.45",
            ),
        ) as BalanceCalibrationValidationResult.Invalid
        assertEquals("目标余额与当前余额一致，无需校准", zeroDelta.errors.targetBalanceError)

        listOf("12.345", "12.", ".50", "abc").forEach { bad ->
            val result = BalanceCalibrationFormValidator.validate(
                BalanceCalibrationFormInput(
                    accountId = 1L,
                    currentBalance = Money.ZERO,
                    targetBalanceText = bad,
                ),
            )
            assertTrue("Expected '$bad' to fail", result is BalanceCalibrationValidationResult.Invalid)
            assertNotNull((result as BalanceCalibrationValidationResult.Invalid).errors.targetBalanceError)
        }

        listOf("1000000000000.00", "-1000000000000.00", "92233720368547758.07").forEach { huge ->
            val result = BalanceCalibrationFormValidator.validate(
                BalanceCalibrationFormInput(
                    accountId = 1L,
                    currentBalance = Money.ZERO,
                    targetBalanceText = huge,
                ),
            )
            assertTrue("Expected '$huge' to fail", result is BalanceCalibrationValidationResult.Invalid)
            assertNotNull((result as BalanceCalibrationValidationResult.Invalid).errors.targetBalanceError)
        }

        val longNote = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ZERO,
                targetBalanceText = "10",
                note = "注".repeat(BalanceCalibrationFormValidator.MAX_NOTE_LENGTH + 1),
            ),
        ) as BalanceCalibrationValidationResult.Invalid
        assertNull(longNote.errors.targetBalanceError)
        assertNotNull(longNote.errors.noteError)
    }

    @Test
    fun parseTargetBalancePreviewHandlesBlankMalformedCeilingAndSignToggle() {
        assertNull(BalanceCalibrationFormValidator.parseTargetBalancePreview("", applyNegativeSign = false))
        assertNull(BalanceCalibrationFormValidator.parseTargetBalancePreview("12.345", applyNegativeSign = false))
        assertNull(
            BalanceCalibrationFormValidator.parseTargetBalancePreview(
                "1000000000000.00",
                applyNegativeSign = false,
            ),
        )
        assertEquals(
            Money.ofCents(50_025L),
            BalanceCalibrationFormValidator.parseTargetBalancePreview("500.25", applyNegativeSign = false),
        )
        assertEquals(
            Money.ofCents(-50_025L),
            BalanceCalibrationFormValidator.parseTargetBalancePreview("500.25", applyNegativeSign = true),
        )
        assertNull(
            BalanceCalibrationFormValidator.parseTargetBalancePreview("+500.25", applyNegativeSign = true),
        )
        assertNull(
            BalanceCalibrationFormValidator.parseTargetBalancePreview("¥+500.25", applyNegativeSign = true),
        )
    }

    @Test
    fun validateHandlesMaxRangeDeltaLongMinOverflowAndContradictorySignCombinations() {
        val maxAbs = AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS
        val fullSpan = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ofCents(-maxAbs),
                targetBalanceText = "999999999999.99",
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(maxAbs), fullSpan.draft.targetBalance)
        assertEquals(Money.ofCents(maxAbs * 2L), fullSpan.delta)

        val longMinOverflow = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ofCents(Long.MIN_VALUE),
                targetBalanceText = "10.00",
            ),
        ) as BalanceCalibrationValidationResult.Invalid
        assertEquals("校准差额超出支持范围", longMinOverflow.errors.targetBalanceError)

        val explicitPlusOnNegative = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ZERO,
                targetBalanceText = "+50.25",
                targetBalanceNegative = true,
            ),
        ) as BalanceCalibrationValidationResult.Invalid
        assertNotNull(explicitPlusOnNegative.errors.targetBalanceError)

        val explicitMinusOnPositive = BalanceCalibrationFormValidator.validate(
            BalanceCalibrationFormInput(
                accountId = 1L,
                currentBalance = Money.ZERO,
                targetBalanceText = "-50.25",
                targetBalanceNegative = false,
            ),
        ) as BalanceCalibrationValidationResult.Valid
        assertEquals(Money.ofCents(-5_025L), explicitMinusOnPositive.draft.targetBalance)
    }
}
