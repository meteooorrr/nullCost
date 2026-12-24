package com.nullcost.core.database.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * Dedicated savings goal aggregating balances of selected accounts.
 */
@Entity(
    tableName = "savings_plans",
    indices = [
        Index(value = ["archived", "targetDateEpochDay"]),
    ],
)
data class SavingsPlanEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val targetCents: Long,
    val targetDateEpochDay: Long? = null,
    val note: String = "",
    val archived: Boolean = false,
    val createdAtEpochMillis: Long = 0L,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
)

/**
 * Many-to-many link between a [SavingsPlanEntity] and its tracked [AccountEntity] entries.
 */
@Entity(
    tableName = "plan_accounts",
    primaryKeys = ["planId", "accountId"],
    foreignKeys = [
        ForeignKey(
            entity = SavingsPlanEntity::class,
            parentColumns = ["id"],
            childColumns = ["planId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["planId"]),
        Index(value = ["accountId"]),
    ],
)
data class SavingsPlanAccountCrossRef(
    val planId: Long,
    val accountId: Long,
)

/**
 * Room relation projection pairing a savings plan with its linked account cross-references.
 */
data class SavingsPlanWithAccountRefs(
    @Embedded
    val plan: SavingsPlanEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "planId",
    )
    val accountRefs: List<SavingsPlanAccountCrossRef>,
)
