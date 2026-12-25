package com.nullcost.core.storage

import com.nullcost.core.model.Account
import com.nullcost.core.model.Category
import com.nullcost.core.model.CorrectionRule
import com.nullcost.core.model.ImportBatch
import com.nullcost.core.model.LoanRecord
import com.nullcost.core.model.LoanRepayment
import com.nullcost.core.model.SavingsPlan
import com.nullcost.core.model.Tag
import com.nullcost.core.model.Transaction
import kotlinx.serialization.Serializable

/**
 * Immutable format constants for nullCost offline migration backup bundles under `backups/`.
 */
object MigrationBackupContract {
    const val CURRENT_FORMAT_VERSION: Int = 1
    const val SUPPORTED_MIN_FORMAT_VERSION: Int = 1
    const val SUPPORTED_MAX_FORMAT_VERSION: Int = 1
    const val CURRENT_DATABASE_SCHEMA_VERSION: Int = 1
    const val SUPPORTED_MAX_DATABASE_SCHEMA_VERSION: Int = 1
    const val BACKUP_APP_ID: String = "com.nullcost.app"
    const val MANIFEST_ENTRY_NAME: String = "manifest.json"
    const val SNAPSHOT_ENTRY_NAME: String = "snapshot.json"
    const val MIME_TYPE_ZIP: String = "application/zip"
    const val PRE_RESTORE_SUFFIX: String = "_pre_restore"
}

/**
 * Explicit many-to-many join row mirroring `transaction_tags`.
 */
@Serializable
data class TransactionTagLink(
    val transactionId: Long,
    val tagId: Long,
)

/**
 * Explicit many-to-many join row mirroring `plan_accounts`.
 */
@Serializable
data class SavingsPlanAccountLink(
    val planId: Long,
    val accountId: Long,
)

/**
 * Per-table record count summary stored in `manifest.json` for fast pre-restore UI preview
 * and cross-verification against `snapshot.json`.
 */
@Serializable
data class MigrationBackupRecordCounts(
    val categories: Int = 0,
    val tags: Int = 0,
    val accounts: Int = 0,
    val importBatches: Int = 0,
    val transactions: Int = 0,
    val activeTransactions: Int = 0,
    val deletedTransactions: Int = 0,
    val transactionTagLinks: Int = 0,
    val savingsPlans: Int = 0,
    val savingsPlanAccountLinks: Int = 0,
    val loans: Int = 0,
    val deletedLoans: Int = 0,
    val loanRepayments: Int = 0,
    val correctionRules: Int = 0,
) {
    /** Total rows across all 11 Room tables. */
    val totalTableRows: Int
        get() = categories +
            tags +
            accounts +
            importBatches +
            transactions +
            transactionTagLinks +
            savingsPlans +
            savingsPlanAccountLinks +
            loans +
            loanRepayments +
            correctionRules

    val isEmpty: Boolean
        get() = totalTableRows == 0
}

/**
 * Canonical full-database snapshot covering all 11 Room tables (including soft-deleted recycle-bin
 * transactions, soft-deleted loans, and archived categories/tags/accounts/savings plans).
 *
 * Depends strictly on `:core:model` (zero `:core:database` dependency).
 */
@Serializable
data class MigrationBackupSnapshot(
    val formatVersion: Int = MigrationBackupContract.CURRENT_FORMAT_VERSION,
    val databaseSchemaVersion: Int = MigrationBackupContract.CURRENT_DATABASE_SCHEMA_VERSION,
    val exportedAtEpochMillis: Long,
    val categories: List<Category> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val importBatches: List<ImportBatch> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val transactionTagLinks: List<TransactionTagLink> = emptyList(),
    val savingsPlans: List<SavingsPlan> = emptyList(),
    val savingsPlanAccountLinks: List<SavingsPlanAccountLink> = emptyList(),
    val loans: List<LoanRecord> = emptyList(),
    val loanRepayments: List<LoanRepayment> = emptyList(),
    val correctionRules: List<CorrectionRule> = emptyList(),
) {
    fun computeRecordCounts(): MigrationBackupRecordCounts {
        val deletedTxCount = transactions.count { it.isDeleted }
        val activeTxCount = transactions.size - deletedTxCount
        val deletedLoanCount = loans.count { it.isDeleted }
        return MigrationBackupRecordCounts(
            categories = categories.size,
            tags = tags.size,
            accounts = accounts.size,
            importBatches = importBatches.size,
            transactions = transactions.size,
            activeTransactions = activeTxCount,
            deletedTransactions = deletedTxCount,
            transactionTagLinks = transactionTagLinks.size,
            savingsPlans = savingsPlans.size,
            savingsPlanAccountLinks = savingsPlanAccountLinks.size,
            loans = loans.size,
            deletedLoans = deletedLoanCount,
            loanRepayments = loanRepayments.size,
            correctionRules = correctionRules.size,
        )
    }

    /**
     * Returns a canonically ordered copy with every collection sorted deterministically by primary key,
     * ensuring byte-for-byte deterministic JSON and ZIP output for identical data.
     */
    fun canonicalized(): MigrationBackupSnapshot {
        val sortedTxLinks = transactionTagLinks.sortedWith(
            compareBy<TransactionTagLink> { it.transactionId }.thenBy { it.tagId },
        )
        val sortedPlanLinks = savingsPlanAccountLinks.sortedWith(
            compareBy<SavingsPlanAccountLink> { it.planId }.thenBy { it.accountId },
        )
        return MigrationBackupSnapshot(
            formatVersion = formatVersion,
            databaseSchemaVersion = databaseSchemaVersion,
            exportedAtEpochMillis = exportedAtEpochMillis,
            categories = categories.sortedBy { it.id },
            tags = tags.sortedBy { it.id },
            accounts = accounts.sortedBy { it.id },
            importBatches = importBatches.sortedBy { it.id },
            transactions = transactions
                .sortedBy { it.id }
                .map { tx -> tx.copy(tagIds = tx.tagIds.sorted()) },
            transactionTagLinks = sortedTxLinks,
            savingsPlans = savingsPlans
                .sortedBy { it.id }
                .map { plan -> plan.copy(linkedAccountIds = plan.linkedAccountIds.sorted()) },
            savingsPlanAccountLinks = sortedPlanLinks,
            loans = loans.sortedBy { it.id },
            loanRepayments = loanRepayments.sortedBy { it.id },
            correctionRules = correctionRules.sortedBy { it.id },
        )
    }
}

/**
 * Verification manifest written as `manifest.json` alongside `snapshot.json` inside the backup ZIP.
 */
@Serializable
data class MigrationBackupManifest(
    val formatVersion: Int,
    val databaseSchemaVersion: Int,
    val appId: String = MigrationBackupContract.BACKUP_APP_ID,
    val exportedAtEpochMillis: Long,
    val payloadFileName: String = MigrationBackupContract.SNAPSHOT_ENTRY_NAME,
    val payloadSha256: String,
    val payloadByteSize: Long,
    val recordCounts: MigrationBackupRecordCounts,
)

/**
 * In-memory encoded migration backup ready to be written to SAF `backups/` or saved via
 * Android's system document picker (`ACTION_CREATE_DOCUMENT`).
 */
data class EncodedMigrationBackup(
    val manifest: MigrationBackupManifest,
    val zipBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncodedMigrationBackup) return false
        return manifest == other.manifest && zipBytes.contentEquals(other.zipBytes)
    }

    override fun hashCode(): Int {
        var result = manifest.hashCode()
        result = 31 * result + zipBytes.contentHashCode()
        return result
    }
}

/**
 * Structured error categories for backup verification and decoding failures.
 */
enum class MigrationBackupErrorCode {
    EMPTY_INPUT,
    INVALID_ZIP,
    SECURITY_LIMIT_EXCEEDED,
    MISSING_REQUIRED_ENTRY,
    INVALID_JSON,
    UNSUPPORTED_VERSION,
    CHECKSUM_MISMATCH,
    INTEGRITY_VIOLATION,
}

/**
 * Result of reading and strictly verifying a migration backup ZIP bundle.
 */
sealed interface MigrationBackupReadResult {
    data class Valid(
        val manifest: MigrationBackupManifest,
        val snapshot: MigrationBackupSnapshot,
        val zipByteSize: Long,
    ) : MigrationBackupReadResult

    data class Invalid(
        val errorCode: MigrationBackupErrorCode,
        val message: String,
    ) : MigrationBackupReadResult
}

/**
 * Result of writing an append-only migration backup ZIP into SAF `backups/`.
 */
data class MigrationBackupWriteResult(
    val succeeded: Boolean,
    val document: SafDocumentHandle? = null,
    val manifest: MigrationBackupManifest? = null,
    val zipBytes: ByteArray? = null,
    val bytesWritten: Long = 0L,
    val health: SafDirectoryHealth,
    val errorMessage: String? = null,
) {
    val actualFileName: String?
        get() = document?.displayName

    val relativePath: String?
        get() = document?.relativePath

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MigrationBackupWriteResult) return false
        return succeeded == other.succeeded &&
            document == other.document &&
            manifest == other.manifest &&
            zipBytes.contentEquals(other.zipBytes) &&
            bytesWritten == other.bytesWritten &&
            health == other.health &&
            errorMessage == other.errorMessage
    }

    override fun hashCode(): Int {
        var result = succeeded.hashCode()
        result = 31 * result + (document?.hashCode() ?: 0)
        result = 31 * result + (manifest?.hashCode() ?: 0)
        result = 31 * result + (zipBytes?.contentHashCode() ?: 0)
        result = 31 * result + bytesWritten.hashCode()
        result = 31 * result + health.hashCode()
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        return result
    }
}
