package com.nullcost.feature.assets

import com.nullcost.core.model.AccountType
import com.nullcost.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountFormValidatorTest {
    private fun baseInput(
        name: String = "测试账户",
        type: AccountType = AccountType.CREDIT_CARD,
        initialBalanceText: String = "",
        initialBalanceNegative: Boolean = false,
        creditLimitText: String = "",
        billingDayText: String = "",
        dueDayText: String = "",
        includeInNetWorth: Boolean = true,
        colorArgb: Long = 0xFFD84315L,
        note: String = "",
    ): AccountFormInput = AccountFormInput(
        name = name,
        type = type,
        initialBalanceText = initialBalanceText,
        creditLimitText = creditLimitText,
        billingDayText = billingDayText,
        dueDayText = dueDayText,
        includeInNetWorth = includeInNetWorth,
        colorArgb = colorArgb,
        note = note,
        initialBalanceNegative = initialBalanceNegative,
    )

    @Test
    fun validateForCreateDefaultsBlankBalanceToZeroAndStripsLiabilityFieldsForAsset() {
        val result = AccountFormValidator.validateForCreate(
            baseInput(
                name = "  招商银行储蓄卡  ",
                type = AccountType.BANK_CARD,
                initialBalanceText = "   ",
                creditLimitText = "20000",
                billingDayText = "5",
                dueDayText = "25",
                colorArgb = 0xFF1E88E5L,
                note = "  工资卡  ",
            ),
        )

        assertTrue(result is AccountCreateValidationResult.Valid)
        val draft = (result as AccountCreateValidationResult.Valid).draft
        assertEquals("招商银行储蓄卡", draft.name)
        assertEquals(AccountType.BANK_CARD, draft.type)
        assertEquals(Money.ZERO, draft.initialBalance)
        assertNull(draft.creditLimit)
        assertNull(draft.billingDay)
        assertNull(draft.dueDay)
        assertEquals("工资卡", draft.note)
    }

    @Test
    fun validateForCreateParsesSignedLiabilityBalanceAndOptionalCreditMetadata() {
        val result = AccountFormValidator.validateForCreate(
            baseInput(
                name = "招行信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalanceText = "3,250.75",
                creditLimitText = "20,000.00",
                billingDayText = "1",
                dueDayText = "31",
                note = "尾号 6688",
            ),
        )

        assertTrue(result is AccountCreateValidationResult.Valid)
        val draft = (result as AccountCreateValidationResult.Valid).draft
        assertEquals(Money.ofCents(325_075L), draft.initialBalance)
        assertEquals(Money.ofCents(2_000_000L), draft.creditLimit)
        assertEquals(1, draft.billingDay)
        assertEquals(31, draft.dueDay)

        val overpaymentResult = AccountFormValidator.validateForCreate(
            baseInput(
                name = "花呗",
                type = AccountType.HUABEI,
                initialBalanceText = "-128.50",
                includeInNetWorth = false,
                colorArgb = 0xFF7B1FA2L,
            ),
        )
        assertTrue(overpaymentResult is AccountCreateValidationResult.Valid)
        val overpaymentDraft = (overpaymentResult as AccountCreateValidationResult.Valid).draft
        assertEquals(Money.ofCents(-12_850L), overpaymentDraft.initialBalance)
        assertNull(overpaymentDraft.creditLimit)
        assertNull(overpaymentDraft.billingDay)
        assertNull(overpaymentDraft.dueDay)
    }

    @Test
    fun validateForCreateAppliesNegativeSignToggleWithoutDoubleNegating() {
        val toggledLiability = AccountFormValidator.validateForCreate(
            baseInput(
                name = "溢缴信用卡",
                type = AccountType.CREDIT_CARD,
                initialBalanceText = "250.50",
                initialBalanceNegative = true,
            ),
        ) as AccountCreateValidationResult.Valid
        assertEquals(Money.ofCents(-25_050L), toggledLiability.draft.initialBalance)

        val alreadyNegative = AccountFormValidator.validateForCreate(
            baseInput(
                name = "已带负号",
                type = AccountType.BANK_CARD,
                initialBalanceText = "-250.50",
                initialBalanceNegative = true,
            ),
        ) as AccountCreateValidationResult.Valid
        assertEquals(Money.ofCents(-25_050L), alreadyNegative.draft.initialBalance)

        val zeroNegative = AccountFormValidator.validateForCreate(
            baseInput(
                name = "零余额",
                type = AccountType.CREDIT_CARD,
                initialBalanceText = "0.00",
                initialBalanceNegative = true,
            ),
        ) as AccountCreateValidationResult.Valid
        assertEquals(Money.ZERO, zeroNegative.draft.initialBalance)
    }

    @Test
    fun validateForCreateRejectsBlankNameBadMoneyAndOutOfRangeDays() {
        val result = AccountFormValidator.validateForCreate(
            baseInput(
                name = "   ",
                type = AccountType.CREDIT_CARD,
                initialBalanceText = "12.345",
                creditLimitText = "-100",
                billingDayText = "0",
                dueDayText = "32",
            ),
        )

        assertTrue(result is AccountCreateValidationResult.Invalid)
        val errors = (result as AccountCreateValidationResult.Invalid).errors
        assertNotNull(errors.nameError)
        assertNotNull(errors.balanceError)
        assertNotNull(errors.creditLimitError)
        assertNotNull(errors.billingDayError)
        assertNotNull(errors.dueDayError)
    }

    @Test
    fun validateForCreateRejectsOverLongNameMalformedDecimalsAndNonDigitDays() {
        val exactMaxName = "a".repeat(AccountFormValidator.MAX_NAME_LENGTH)
        val exactMaxResult = AccountFormValidator.validateForCreate(baseInput(name = exactMaxName))
        assertTrue(exactMaxResult is AccountCreateValidationResult.Valid)

        val tooLongName = "a".repeat(AccountFormValidator.MAX_NAME_LENGTH + 1)
        val longNameResult = AccountFormValidator.validateForCreate(baseInput(name = tooLongName))
        assertTrue(longNameResult is AccountCreateValidationResult.Invalid)
        assertNotNull((longNameResult as AccountCreateValidationResult.Invalid).errors.nameError)

        listOf("12.", ".50", "1.2.3").forEach { malformed ->
            val res = AccountFormValidator.validateForCreate(baseInput(initialBalanceText = malformed))
            assertTrue("Expected '$malformed' to fail", res is AccountCreateValidationResult.Invalid)
            assertNotNull((res as AccountCreateValidationResult.Invalid).errors.balanceError)
        }

        listOf("abc", "5.0", "-1").forEach { badDay ->
            val res = AccountFormValidator.validateForCreate(
                baseInput(billingDayText = badDay, dueDayText = badDay),
            )
            assertTrue("Expected day '$badDay' to fail", res is AccountCreateValidationResult.Invalid)
            val errors = (res as AccountCreateValidationResult.Invalid).errors
            assertNotNull(errors.billingDayError)
            assertNotNull(errors.dueDayError)
        }
    }

    @Test
    fun validateForCreateEnforcesSafeMoneyCeilingAndRejectsLongOverflow() {
        val atCeiling = AccountFormValidator.validateForCreate(
            baseInput(
                initialBalanceText = "999999999999.99",
                creditLimitText = "999999999999.99",
            ),
        )
        assertTrue(atCeiling is AccountCreateValidationResult.Valid)
        val validDraft = (atCeiling as AccountCreateValidationResult.Valid).draft
        assertEquals(Money.ofCents(AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS), validDraft.initialBalance)
        assertEquals(Money.ofCents(AccountFormValidator.MAX_ABS_ACCOUNT_MONEY_CENTS), validDraft.creditLimit)

        listOf(
            "1000000000000.00",
            "-1000000000000.00",
            "92233720368547758.07",
            "-92233720368547758.08",
            "99999999999999999999.99",
        ).forEach { huge ->
            val balanceRes = AccountFormValidator.validateForCreate(baseInput(initialBalanceText = huge))
            assertTrue("Expected balance '$huge' to fail", balanceRes is AccountCreateValidationResult.Invalid)
            assertNotNull((balanceRes as AccountCreateValidationResult.Invalid).errors.balanceError)
        }

        listOf("1000000000000.00", "92233720368547758.07").forEach { hugeLimit ->
            val limitRes = AccountFormValidator.validateForCreate(baseInput(creditLimitText = hugeLimit))
            assertTrue("Expected limit '$hugeLimit' to fail", limitRes is AccountCreateValidationResult.Invalid)
            assertNotNull((limitRes as AccountCreateValidationResult.Invalid).errors.creditLimitError)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun validateForUpdateRejectsPolarityChange() {
        AccountFormValidator.validateForUpdate(
            accountId = 1L,
            expectedIsLiability = false,
            input = baseInput(name = "测试账户", type = AccountType.CREDIT_CARD),
        )
    }
}
