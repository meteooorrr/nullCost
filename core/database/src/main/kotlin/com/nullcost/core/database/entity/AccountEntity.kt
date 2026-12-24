package com.nullcost.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nullcost.core.model.Account
import com.nullcost.core.model.AccountType

/**
 * Deposit or liability account with exact integer-cent balance ([balanceCents]).
 */
@Entity(
    tableName = "accounts",
    indices = [
        Index(value = ["archived", "isLiability", "sortOrder"]),
    ],
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val type: AccountType,
    val balanceCents: Long = 0L,
    val isLiability: Boolean = type.defaultIsLiability,
    val creditLimitCents: Long? = null,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val includeInNetWorth: Boolean = true,
    val iconKey: String = "",
    val colorArgb: Long = Account.DEFAULT_ACCOUNT_COLOR_ARGB,
    val sortOrder: Int = 0,
    val note: String = "",
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
)
