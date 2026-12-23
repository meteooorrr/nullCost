package com.nullcost.core.model

import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsTest {
    private val json = Json { encodeDefaults = true }

    @Test
    fun transactionFlagsAndValidationEnforceInvariants() {
        val day = LocalDate.of(2026, 5, 10).toEpochDay()
        val expense = Transaction(
            id = 1L,
            type = TransactionType.EXPENSE,
            amount = Money(3550L),
            occurredAtEpochMillis = 1_778_400_000_000L,
            localDateEpochDay = day,
            categoryId = 10L,
            accountId = 2L,
            note = "买菜",
            tagIds = listOf(1L, 2L),
        )
        assertTrue(expense.countsInDailyStats)
        assertFalse(expense.isDeleted)
        assertFalse(expense.isRefund)

        val reimbursable = expense.copy(excludeFromStats = true)
        assertFalse(reimbursable.countsInDailyStats)

        val softDeleted = expense.copy(deletedAtEpochMillis = 1_778_400_100_000L)
        assertTrue(softDeleted.isDeleted)
        assertFalse(softDeleted.countsInDailyStats)

        val refund = Transaction(
            id = 2L,
            type = TransactionType.REFUND,
            amount = Money(1000L),
            occurredAtEpochMillis = 1_778_400_200_000L,
            localDateEpochDay = day,
            refundOfId = 1L,
        )
        assertTrue(refund.isRefund)
        assertTrue(refund.countsInDailyStats)

        val adjustment = Transaction(
            id = 3L,
            type = TransactionType.BALANCE_ADJUSTMENT,
            amount = Money(-500L),
            occurredAtEpochMillis = 1_778_400_300_000L,
            localDateEpochDay = day,
            accountId = 2L,
        )
        assertFalse(adjustment.countsInDailyStats)
        assertTrue(adjustment.type.isInternalTransfer)

        assertThrows(IllegalArgumentException::class.java) {
            Transaction(
                type = TransactionType.EXPENSE,
                amount = Money(-1L),
                occurredAtEpochMillis = 0L,
                localDateEpochDay = day,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Transaction(
                id = 5L,
                type = TransactionType.REFUND,
                amount = Money(100L),
                occurredAtEpochMillis = 0L,
                localDateEpochDay = day,
                refundOfId = 5L,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Transaction(
                type = TransactionType.TRANSFER,
                amount = Money(100L),
                occurredAtEpochMillis = 0L,
                localDateEpochDay = day,
                accountId = 1L,
                targetAccountId = 1L,
            )
        }
    }

    @Test
    fun accountSignConventionAndCreditCardValidations() {
        val bank = Account(
            id = 1L,
            name = "招商储蓄卡",
            type = AccountType.BANK_CARD,
            balance = Money.ofYuan(5000),
        )
        assertFalse(bank.isLiability)
        assertEquals(Money.ofYuan(5000), bank.netWorthContribution)
        assertNull(bank.availableCredit)

        val creditCard = Account(
            id = 2L,
            name = "招商信用卡",
            type = AccountType.CREDIT_CARD,
            balance = Money.ofYuan(1200),
            creditLimit = Money.ofYuan(20_000),
            billingDay = 5,
            dueDay = 23,
        )
        assertTrue(creditCard.isLiability)
        assertEquals(Money.ofYuan(-1200), creditCard.netWorthContribution)
        assertEquals(Money.ofYuan(18_800), creditCard.availableCredit)

        assertThrows(IllegalArgumentException::class.java) {
            creditCard.copy(billingDay = 32)
        }
        assertThrows(IllegalArgumentException::class.java) {
            creditCard.copy(dueDay = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            creditCard.copy(creditLimit = Money(-1L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            bank.copy(name = "   ")
        }
    }

    @Test
    fun loanRecordTracksRemainingAndSettledState() {
        val day = LocalDate.of(2026, 3, 1).toEpochDay()
        val loan = LoanRecord(
            id = 1L,
            direction = LoanDirection.LEND,
            counterparty = "张三",
            principal = Money.ofYuan(1000),
            repaidAmount = Money.ofYuan(300),
            occurredDateEpochDay = day,
        )
        assertFalse(loan.settled)
        assertEquals(Money.ofYuan(700), loan.remainingAmount)

        val fullyRepaid = loan.copy(repaidAmount = Money.ofYuan(1000), settled = true)
        assertEquals(Money.ZERO, fullyRepaid.remainingAmount)

        val repayment = LoanRepayment(
            id = 1L,
            loanId = 1L,
            amount = Money.ofYuan(300),
            repaidDateEpochDay = day + 10,
        )
        assertEquals(Money.ofYuan(300), repayment.amount)

        assertThrows(IllegalArgumentException::class.java) {
            loan.copy(principal = Money.ZERO)
        }
        assertThrows(IllegalArgumentException::class.java) {
            repayment.copy(amount = Money.ZERO)
        }
    }

    @Test
    fun categoryTagCorrectionRuleAndImportBatchSerializeCleanly() {
        val category = Category(
            id = 1L,
            name = "餐饮",
            type = CategoryType.EXPENSE,
            iconKey = "restaurant",
            colorArgb = 0xFFFF7043L,
            isBuiltIn = true,
        )
        val tag = Tag(id = 2L, name = "出差")
        val rule = CorrectionRule(
            id = 3L,
            pattern = "瑞幸咖啡",
            matchType = CorrectionMatchType.MERCHANT,
            targetCategoryId = 1L,
            hitCount = 4,
        )
        val batch = ImportBatch(
            id = 4L,
            source = ImportSource.WECHAT,
            fileName = "wechat_2025.csv",
            importedCount = 128,
            skippedDuplicateCount = 3,
        )
        assertFalse(batch.isReverted)
        assertTrue(batch.copy(revertedAtEpochMillis = 999L).isReverted)

        assertEquals(category, json.decodeFromString<Category>(json.encodeToString(category)))
        assertEquals(tag, json.decodeFromString<Tag>(json.encodeToString(tag)))
        assertEquals(rule, json.decodeFromString<CorrectionRule>(json.encodeToString(rule)))
        assertEquals(batch, json.decodeFromString<ImportBatch>(json.encodeToString(batch)))

        assertThrows(IllegalArgumentException::class.java) {
            category.copy(name = "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            rule.copy(pattern = "  ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            batch.copy(importedCount = -1)
        }
    }
}
