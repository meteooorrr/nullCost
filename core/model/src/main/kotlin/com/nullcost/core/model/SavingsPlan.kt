package com.nullcost.core.model

import kotlinx.serialization.Serializable

/**
 * Dedicated savings goal tracked by aggregating balances of selected accounts.
 */
@Serializable
data class SavingsPlan(
    val id: Long = 0L,
    val name: String,
    val targetAmount: Money,
    val targetDateEpochDay: Long? = null,
    val linkedAccountIds: List<Long> = emptyList(),
    val note: String = "",
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
) {
    init {
        require(name.isNotBlank()) { "Savings plan name must not be blank" }
        require(targetAmount.cents > 0L) { "Savings plan target amount must be positive" }
    }
}

/**
 * Exact integer-math progress snapshot for a [SavingsPlan].
 * [progressBasisPoints] is in 0..10_000 (where 10_000 == 100.00%).
 */
@Serializable
data class SavingsPlanProgress(
    val planId: Long,
    val currentSaved: Money,
    val targetAmount: Money,
    val remainingAmount: Money,
    val progressBasisPoints: Int,
    val isCompleted: Boolean,
    val isOverdue: Boolean,
    val monthsRemaining: Int? = null,
    val requiredMonthlySavings: Money? = null,
) {
    val progressPercent: Int
        get() = progressBasisPoints / BASIS_POINTS_PER_PERCENT

    companion object {
        const val MAX_BASIS_POINTS: Int = 10_000
        const val BASIS_POINTS_PER_PERCENT: Int = 100
    }
}
