package com.nullcost.feature.assets

import com.nullcost.core.model.Money
import java.time.LocalDate
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavingsPlanFormValidatorTest {
    @Test
    fun validatesValidCreateAndUpdateDraftsWithDeduplicatedAccountsAndExactCents() {
        val targetDate = LocalDate.of(2027, 12, 31).toEpochDay()
        val result = SavingsPlanFormValidator.validateForCreate(
            SavingsPlanFormInput(
                name = "  买房首付  ",
                targetAmountText = "¥250,000.5",
                targetDateEpochDay = targetDate,
                linkedAccountIds = listOf(5L, 2L, 5L, 1L),
                note = "  每月定存  ",
            ),
        )
        assertTrue(result is SavingsPlanCreateValidationResult.Valid)
        val draft = (result as SavingsPlanCreateValidationResult.Valid).draft
        assertEquals("买房首付", draft.name)
        assertEquals(Money.ofCents(25_000_050L), draft.targetAmount)
        assertEquals(targetDate, draft.targetDateEpochDay)
        assertEquals(listOf(1L, 2L, 5L), draft.linkedAccountIds)
        assertEquals("每月定存", draft.note)

        val updateResult = SavingsPlanFormValidator.validateForUpdate(
            planId = 7L,
            input = SavingsPlanFormInput(
                name = "旅游基金",
                targetAmountText = "0.01",
                targetDateEpochDay = null,
                linkedAccountIds = emptyList(),
                note = "",
            ),
        )
        assertTrue(updateResult is SavingsPlanUpdateValidationResult.Valid)
        val updateDraft = (updateResult as SavingsPlanUpdateValidationResult.Valid).draft
        assertEquals(7L, updateDraft.id)
        assertEquals(Money.ofCents(1L), updateDraft.targetAmount)
        assertNull(updateDraft.targetDateEpochDay)
        assertTrue(updateDraft.linkedAccountIds.isEmpty())
    }

    @Test
    fun rejectsBlankAndOverlongNameAndNote() {
        val blankResult = SavingsPlanFormValidator.validateForCreate(
            SavingsPlanFormInput(name = "   ", targetAmountText = "1000"),
        )
        assertTrue(blankResult is SavingsPlanCreateValidationResult.Invalid)
        assertNotNull((blankResult as SavingsPlanCreateValidationResult.Invalid).errors.nameError)

        val exactMaxName = "a".repeat(SavingsPlanFormValidator.MAX_NAME_LENGTH)
        val exactMaxNote = "b".repeat(SavingsPlanFormValidator.MAX_NOTE_LENGTH)
        val boundaryValid = SavingsPlanFormValidator.validateForCreate(
            SavingsPlanFormInput(name = exactMaxName, targetAmountText = "500", note = exactMaxNote),
        )
        assertTrue(boundaryValid is SavingsPlanCreateValidationResult.Valid)

        val overlong = SavingsPlanFormValidator.validateForCreate(
            SavingsPlanFormInput(
                name = "a".repeat(SavingsPlanFormValidator.MAX_NAME_LENGTH + 1),
                targetAmountText = "500",
                note = "b".repeat(SavingsPlanFormValidator.MAX_NOTE_LENGTH + 1),
            ),
        )
        assertTrue(overlong is SavingsPlanCreateValidationResult.Invalid)
        val errors = (overlong as SavingsPlanCreateValidationResult.Invalid).errors
        assertNotNull(errors.nameError)
        assertNotNull(errors.noteError)
    }

    @Test
    fun rejectsZeroNegativeInvalidDecimalAndOverflowTargetAmounts() {
        val invalidInputs = listOf(
            "",
            "   ",
            "0",
            "0.00",
            "-100",
            "-0.01",
            "12.345",
            "abc",
            "1000000000000.00",
            "99999999999999999999",
        )
        invalidInputs.forEach { raw ->
            val result = SavingsPlanFormValidator.validateForCreate(
                SavingsPlanFormInput(name = "测试计划", targetAmountText = raw),
            )
            assertTrue(
                "Expected target amount '$raw' to fail validation",
                result is SavingsPlanCreateValidationResult.Invalid,
            )
            val errors = (result as SavingsPlanCreateValidationResult.Invalid).errors
            assertNotNull("Expected targetAmountError for '$raw'", errors.targetAmountError)
        }
    }

    @Test
    fun validatesTargetDateBoundsAndStrictIsoParsing() {
        assertEquals(
            LocalDate.of(2028, 2, 29).toEpochDay(),
            SavingsPlanFormValidator.parseIsoDateToEpochDay("2028-02-29"),
        )
        assertNull(SavingsPlanFormValidator.parseIsoDateToEpochDay("2025-02-29"))
        assertNull(SavingsPlanFormValidator.parseIsoDateToEpochDay("2025-02-30"))
        assertNull(SavingsPlanFormValidator.parseIsoDateToEpochDay("2025/05/01"))
        assertNull(SavingsPlanFormValidator.parseIsoDateToEpochDay("1969-12-31"))
        assertNull(SavingsPlanFormValidator.parseIsoDateToEpochDay("2101-01-01"))
        assertNull(SavingsPlanFormValidator.parseIsoDateToEpochDay(""))

        val epochDay = LocalDate.of(2026, 8, 15).toEpochDay()
        assertEquals("2026-08-15", SavingsPlanFormValidator.formatEpochDay(epochDay))
        assertEquals(
            epochDay,
            SavingsPlanFormValidator.utcMillisToEpochDay(
                SavingsPlanFormValidator.epochDayToUtcMillis(epochDay),
            ),
        )

        assertFalse(
            SavingsPlanFormValidator.isValidTargetDateEpochDay(
                SavingsPlanFormValidator.MIN_TARGET_DATE_EPOCH_DAY - 1L,
            ),
        )
        assertFalse(
            SavingsPlanFormValidator.isValidTargetDateEpochDay(
                SavingsPlanFormValidator.MAX_TARGET_DATE_EPOCH_DAY + 1L,
            ),
        )
        val invalidDateResult = SavingsPlanFormValidator.validateForCreate(
            SavingsPlanFormInput(
                name = "无效日期",
                targetAmountText = "1000",
                targetDateEpochDay = SavingsPlanFormValidator.MAX_TARGET_DATE_EPOCH_DAY + 10L,
            ),
        )
        assertTrue(invalidDateResult is SavingsPlanCreateValidationResult.Invalid)
        assertNotNull((invalidDateResult as SavingsPlanCreateValidationResult.Invalid).errors.targetDateError)
    }

    @Test
    fun formatsProgressBasisPointsWithPureIntegerPrecision() {
        assertEquals("0%", formatProgressPercentage(-50))
        assertEquals("0%", formatProgressPercentage(0))
        assertEquals("<0.1%", formatProgressPercentage(5))
        assertEquals("0.1%", formatProgressPercentage(10))
        assertEquals("33.3%", formatProgressPercentage(3_333))
        assertEquals("50%", formatProgressPercentage(5_000))
        assertEquals("50.5%", formatProgressPercentage(5_050))
        assertEquals("99.9%", formatProgressPercentage(9_999))
        assertEquals("100%", formatProgressPercentage(10_000))
        assertEquals("100%", formatProgressPercentage(15_000))
    }

    @Test
    fun epochDayUtcMillisRoundTripIsStableUnderNegativeUtcTimezone() {
        val originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        try {
            val testDates = listOf(
                LocalDate.of(1970, 1, 1),
                LocalDate.of(2026, 6, 15),
                LocalDate.of(2028, 2, 29),
                LocalDate.of(2100, 12, 31),
            )
            testDates.forEach { date ->
                val epochDay = date.toEpochDay()
                val utcMillis = SavingsPlanFormValidator.epochDayToUtcMillis(epochDay)
                assertEquals(epochDay, SavingsPlanFormValidator.utcMillisToEpochDay(utcMillis))
            }
        } finally {
            TimeZone.setDefault(originalTimeZone)
        }
    }
}
