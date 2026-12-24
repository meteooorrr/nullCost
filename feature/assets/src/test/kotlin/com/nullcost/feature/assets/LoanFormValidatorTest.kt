package com.nullcost.feature.assets

import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType
import com.nullcost.core.model.LoanDirection
import com.nullcost.core.model.Money
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoanFormValidatorTest {
    private val today: Long = LocalDate.of(2026, 6, 15).toEpochDay()

    @Test
    fun validateForCreateAcceptsValidLendAndBorrowInputsWithTrimming() {
        val result = LoanFormValidator.validateForCreate(
            LoanCreateInput(
                direction = LoanDirection.LEND,
                counterparty = "  张三  ",
                principalText = "1,250.50",
                occurredDateEpochDay = today,
                dueDateEpochDay = today + 30L,
                accountId = 7L,
                note = "  垫付机票  ",
            ),
        )
        assertTrue(result is LoanCreateValidationResult.Valid)
        val draft = (result as LoanCreateValidationResult.Valid).draft
        assertEquals(LoanDirection.LEND, draft.direction)
        assertEquals("张三", draft.counterparty)
        assertEquals(Money.ofCents(125_050L), draft.principal)
        assertEquals(today, draft.occurredDateEpochDay)
        assertEquals(today + 30L, draft.dueDateEpochDay)
        assertEquals(7L, draft.accountId)
        assertEquals("垫付机票", draft.note)
    }

    @Test
    fun validateForCreateRejectsBlankOverlongNegativeZeroOutOfRangeAndInvalidDueDates() {
        val blankRes = LoanFormValidator.validateForCreate(
            LoanCreateInput(
                direction = LoanDirection.BORROW,
                counterparty = "   ",
                principalText = "0",
                occurredDateEpochDay = LoanFormValidator.MIN_DATE_EPOCH_DAY - 1L,
                dueDateEpochDay = LoanFormValidator.MAX_DATE_EPOCH_DAY + 1L,
                note = "x".repeat(LoanFormValidator.MAX_NOTE_LENGTH + 1),
            ),
        )
        val blankErrors = (blankRes as LoanCreateValidationResult.Invalid).errors
        assertTrue(blankErrors.hasErrors)
        assertEquals("请输入往来人姓名或称呼", blankErrors.counterpartyError)
        assertEquals("借支金额必须大于 0", blankErrors.principalError)
        assertEquals("借支日期无效，请重新选择", blankErrors.occurredDateError)
        assertEquals("约定还款日无效，请重新选择", blankErrors.dueDateError)
        assertEquals("备注不能超过 120 个字", blankErrors.noteError)

        val dueBeforeOccurred = LoanFormValidator.validateForCreate(
            LoanCreateInput(
                direction = LoanDirection.LEND,
                counterparty = "a".repeat(LoanFormValidator.MAX_COUNTERPARTY_LENGTH + 1),
                principalText = "1000000000000.00",
                occurredDateEpochDay = today,
                dueDateEpochDay = today - 1L,
            ),
        )
        val orderErrors = (dueBeforeOccurred as LoanCreateValidationResult.Invalid).errors
        assertEquals("往来人不能超过 30 个字", orderErrors.counterpartyError)
        assertEquals("借支金额超出支持范围", orderErrors.principalError)
        assertEquals("约定还款日不能早于借支日期", orderErrors.dueDateError)
    }

    @Test
    fun validateForUpdateValidatesMutableFieldsAndDueDateOrder() {
        val valid = LoanFormValidator.validateForUpdate(
            LoanUpdateInput(
                loanId = 5L,
                counterparty = "  李四  ",
                occurredDateEpochDay = today,
                dueDateEpochDay = today,
                note = "  当日约定  ",
            ),
        )
        assertTrue(valid is LoanUpdateValidationResult.Valid)
        val draft = (valid as LoanUpdateValidationResult.Valid).draft
        assertEquals(5L, draft.id)
        assertEquals("李四", draft.counterparty)
        assertEquals(today, draft.dueDateEpochDay)
        assertEquals("当日约定", draft.note)

        val invalid = LoanFormValidator.validateForUpdate(
            LoanUpdateInput(
                loanId = 5L,
                counterparty = "李四",
                occurredDateEpochDay = today,
                dueDateEpochDay = today - 2L,
            ),
        )
        assertTrue(invalid is LoanUpdateValidationResult.Invalid)
        assertEquals(
            "约定还款日不能早于借支日期",
            (invalid as LoanUpdateValidationResult.Invalid).errors.dueDateError,
        )
    }

    @Test
    fun validateRepaymentCoversPartialFullPrivacySafeAndOverRepaymentWithoutLeakingDigits() {
        val remaining = Money.ofCents(60_000L)

        val partial = LoanFormValidator.validateRepayment(
            LoanRepaymentInput(
                loanId = 2L,
                remainingAmount = remaining,
                amountText = "250.50",
                settleInFull = false,
                repaidDateEpochDay = today,
                accountId = 3L,
                note = "第一笔",
            ),
        )
        assertTrue(partial is LoanRepaymentValidationResult.Valid)
        val partialDraft = (partial as LoanRepaymentValidationResult.Valid).draft
        assertEquals(Money.ofCents(25_050L), partialDraft.amount)
        assertFalse(partialDraft.settleInFull)

        // Over-repayment error MUST NOT expose remaining digits (e.g. "600.00")
        val over = LoanFormValidator.validateRepayment(
            LoanRepaymentInput(
                loanId = 2L,
                remainingAmount = remaining,
                amountText = "600.01",
                settleInFull = false,
                repaidDateEpochDay = today,
            ),
        )
        val overError = (over as LoanRepaymentValidationResult.Invalid).errors.amountError
        assertEquals("核销金额不能超过未结清余额", overError)
        assertFalse(overError!!.contains("600"))

        // Full settlement works even with blank amountText (privacy-safe)
        val full = LoanFormValidator.validateRepayment(
            LoanRepaymentInput(
                loanId = 2L,
                remainingAmount = remaining,
                amountText = "",
                settleInFull = true,
                repaidDateEpochDay = today,
            ),
        )
        assertTrue(full is LoanRepaymentValidationResult.Valid)
        val fullDraft = (full as LoanRepaymentValidationResult.Valid).draft
        assertTrue(fullDraft.settleInFull)
        assertEquals(remaining, fullDraft.amount)

        // Zero remaining rejects full settlement
        val settledAlready = LoanFormValidator.validateRepayment(
            LoanRepaymentInput(
                loanId = 2L,
                remainingAmount = Money.ZERO,
                amountText = "",
                settleInFull = true,
                repaidDateEpochDay = today,
            ),
        )
        assertTrue(settledAlready is LoanRepaymentValidationResult.Invalid)
        assertEquals(
            "该借支已结清，无需继续核销",
            (settledAlready as LoanRepaymentValidationResult.Invalid).errors.amountError,
        )
    }

    @Test
    fun loanCashflowDeltaForAccountConservesNetWorthAcrossAssetAndLiabilityAccounts() {
        val assetAccount = Account(
            id = 1L,
            name = "招商储蓄卡",
            type = AccountType.BANK_CARD,
            balance = Money.ofYuan(10_000L),
            isLiability = false,
        )
        val liabilityAccount = Account(
            id = 2L,
            name = "招行信用卡",
            type = AccountType.CREDIT_CARD,
            balance = Money.ofYuan(2_000L),
            isLiability = true,
        )
        val amt = Money.ofYuan(500L)

        // Creation
        assertEquals(
            Money.ofYuan(-500L),
            LoanFormValidator.loanCashflowDeltaForAccount(assetAccount, LoanDirection.LEND, amt, isRepayment = false),
        )
        assertEquals(
            Money.ofYuan(500L),
            LoanFormValidator.loanCashflowDeltaForAccount(
                liabilityAccount,
                LoanDirection.LEND,
                amt,
                isRepayment = false,
            ),
        )
        assertEquals(
            Money.ofYuan(500L),
            LoanFormValidator.loanCashflowDeltaForAccount(
                assetAccount,
                LoanDirection.BORROW,
                amt,
                isRepayment = false,
            ),
        )
        assertEquals(
            Money.ofYuan(-500L),
            LoanFormValidator.loanCashflowDeltaForAccount(
                liabilityAccount,
                LoanDirection.BORROW,
                amt,
                isRepayment = false,
            ),
        )

        // Repayment
        assertEquals(
            Money.ofYuan(500L),
            LoanFormValidator.loanCashflowDeltaForAccount(assetAccount, LoanDirection.LEND, amt, isRepayment = true),
        )
        assertEquals(
            Money.ofYuan(-500L),
            LoanFormValidator.loanCashflowDeltaForAccount(
                liabilityAccount,
                LoanDirection.LEND,
                amt,
                isRepayment = true,
            ),
        )
        assertEquals(
            Money.ofYuan(-500L),
            LoanFormValidator.loanCashflowDeltaForAccount(
                assetAccount,
                LoanDirection.BORROW,
                amt,
                isRepayment = true,
            ),
        )
        assertEquals(
            Money.ofYuan(500L),
            LoanFormValidator.loanCashflowDeltaForAccount(
                liabilityAccount,
                LoanDirection.BORROW,
                amt,
                isRepayment = true,
            ),
        )
    }

    @Test
    fun dateConversionHelpersRoundTripAcrossEpochDayAndUtcMillis() {
        assertEquals("2026-06-15", LoanFormValidator.formatEpochDay(today))
        val utcMillis = LoanFormValidator.epochDayToUtcMillis(today)
        assertEquals(today, LoanFormValidator.utcMillisToEpochDay(utcMillis))
        assertTrue(LoanFormValidator.isValidDateEpochDay(LoanFormValidator.MIN_DATE_EPOCH_DAY))
        assertTrue(LoanFormValidator.isValidDateEpochDay(LoanFormValidator.MAX_DATE_EPOCH_DAY))
        assertFalse(LoanFormValidator.isValidDateEpochDay(LoanFormValidator.MIN_DATE_EPOCH_DAY - 1L))
        assertNull(LoanFieldErrors().counterpartyError)

        val includedAccount = Account(
            id = 1L,
            name = "招商卡",
            type = AccountType.BANK_CARD,
            includeInNetWorth = true,
        )
        val excludedAccount = includedAccount.copy(name = "代管卡", includeInNetWorth = false)
        assertTrue(
            loanAccountCashflowHint(includedAccount, LoanDirection.LEND, isRepayment = false)
                .endsWith("（净资产守恒）"),
        )
        assertTrue(
            loanAccountCashflowHint(excludedAccount, LoanDirection.LEND, isRepayment = false)
                .endsWith("（该账户不计入净资产）"),
        )
    }
}
