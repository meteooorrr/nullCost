package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.nullcost.core.database.entity.LoanEntity
import com.nullcost.core.database.entity.LoanRepaymentEntity
import com.nullcost.core.model.LoanDirection
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions")
interface LoanDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLoan(entity: LoanEntity): Long

    @Update
    suspend fun updateLoan(entity: LoanEntity): Int

    @Query("SELECT * FROM loans WHERE id = :id LIMIT 1")
    suspend fun getLoanById(id: Long): LoanEntity?

    @Query(
        """
        SELECT * FROM loans
        WHERE deletedAtEpochMillis IS NULL
        ORDER BY settled ASC, occurredDateEpochDay DESC, id DESC
        """,
    )
    fun observeActiveLoans(): Flow<List<LoanEntity>>

    @Query(
        """
        SELECT * FROM loans
        WHERE deletedAtEpochMillis IS NULL AND direction = :direction
        ORDER BY settled ASC, occurredDateEpochDay DESC, id DESC
        """,
    )
    fun observeActiveLoansByDirection(direction: LoanDirection): Flow<List<LoanEntity>>

    @Query(
        """
        SELECT * FROM loans
        WHERE deletedAtEpochMillis IS NOT NULL
        ORDER BY deletedAtEpochMillis DESC, id DESC
        """,
    )
    fun observeDeletedLoans(): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans ORDER BY id ASC")
    suspend fun getAllLoansForBackup(): List<LoanEntity>

    @Query(
        """
        UPDATE loans
        SET deletedAtEpochMillis = :deletedAtEpochMillis,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id AND deletedAtEpochMillis IS NULL
        """,
    )
    suspend fun softDeleteLoan(id: Long, deletedAtEpochMillis: Long, updatedAtEpochMillis: Long): Int

    @Query(
        """
        UPDATE loans
        SET deletedAtEpochMillis = NULL,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id AND deletedAtEpochMillis IS NOT NULL
        """,
    )
    suspend fun restoreLoan(id: Long, updatedAtEpochMillis: Long): Int

    /**
     * Permanently deletes a single loan record that is ALREADY soft-deleted.
     * MUST only be invoked after explicit user confirmation.
     */
    @Query("DELETE FROM loans WHERE id = :id AND deletedAtEpochMillis IS NOT NULL")
    suspend fun purgeDeletedLoanById(id: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRepayment(entity: LoanRepaymentEntity): Long

    @Query(
        """
        SELECT * FROM loan_repayments
        WHERE loanId = :loanId
        ORDER BY repaidDateEpochDay DESC, id DESC
        """,
    )
    fun observeRepaymentsForLoan(loanId: Long): Flow<List<LoanRepaymentEntity>>

    @Query(
        """
        SELECT * FROM loan_repayments
        WHERE loanId = :loanId
        ORDER BY repaidDateEpochDay ASC, id ASC
        """,
    )
    suspend fun getRepaymentsForLoan(loanId: Long): List<LoanRepaymentEntity>

    @Query(
        """
        SELECT * FROM loan_repayments
        ORDER BY repaidDateEpochDay DESC, id DESC
        """,
    )
    fun observeAllRepayments(): Flow<List<LoanRepaymentEntity>>

    @Query("SELECT * FROM loan_repayments ORDER BY id ASC")
    suspend fun getAllRepaymentsForBackup(): List<LoanRepaymentEntity>

    @Query(
        """
        UPDATE loans
        SET repaidCents = :repaidCents,
            settled = :settled,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :id AND deletedAtEpochMillis IS NULL AND settled = 0
        """,
    )
    suspend fun updateLoanRepaymentTotals(
        id: Long,
        repaidCents: Long,
        settled: Boolean,
        updatedAtEpochMillis: Long,
    ): Int
}
