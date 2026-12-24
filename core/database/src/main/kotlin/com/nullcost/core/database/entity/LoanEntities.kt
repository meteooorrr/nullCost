package com.nullcost.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nullcost.core.model.LoanDirection

/**
 * Personal lending/borrowing ledger entry with soft deletion support.
 */
@Entity(
    tableName = "loans",
    indices = [
        Index(value = ["deletedAtEpochMillis", "direction", "settled"]),
        Index(value = ["counterparty"]),
    ],
)
data class LoanEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val direction: LoanDirection,
    val counterparty: String,
    val principalCents: Long,
    val repaidCents: Long = 0L,
    val occurredDateEpochDay: Long,
    val dueDateEpochDay: Long? = null,
    val accountId: Long? = null,
    val note: String = "",
    val settled: Boolean = repaidCents >= principalCents,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val deletedAtEpochMillis: Long? = null,
)

/**
 * Incremental repayment installment against a [LoanEntity].
 */
@Entity(
    tableName = "loan_repayments",
    foreignKeys = [
        ForeignKey(
            entity = LoanEntity::class,
            parentColumns = ["id"],
            childColumns = ["loanId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["loanId", "repaidDateEpochDay"]),
        Index(value = ["linkedTransactionId"]),
    ],
)
data class LoanRepaymentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val loanId: Long,
    val amountCents: Long,
    val repaidDateEpochDay: Long,
    val accountId: Long? = null,
    val linkedTransactionId: Long? = null,
    val note: String = "",
    val createdAtEpochMillis: Long = 0L,
)
