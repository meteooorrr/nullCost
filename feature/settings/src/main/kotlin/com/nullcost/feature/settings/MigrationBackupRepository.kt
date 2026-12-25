package com.nullcost.feature.settings

import android.content.Intent
import android.database.SQLException
import androidx.room.withTransaction
import com.nullcost.core.database.DatabaseContract
import com.nullcost.core.database.NullCostDatabase
import com.nullcost.core.database.dao.FullDatabaseEntities
import com.nullcost.core.database.entity.SavingsPlanAccountCrossRef
import com.nullcost.core.database.entity.TransactionTagCrossRef
import com.nullcost.core.database.mapper.toDomain
import com.nullcost.core.database.mapper.toEntity
import com.nullcost.core.storage.AndroidSafTreeGateway
import com.nullcost.core.storage.CsvReferenceNames
import com.nullcost.core.storage.EncodedMigrationBackup
import com.nullcost.core.storage.MigrationBackupCodec
import com.nullcost.core.storage.MigrationBackupContract
import com.nullcost.core.storage.MigrationBackupErrorCode
import com.nullcost.core.storage.MigrationBackupExporter
import com.nullcost.core.storage.MigrationBackupManifest
import com.nullcost.core.storage.MigrationBackupReadResult
import com.nullcost.core.storage.MigrationBackupRecordCounts
import com.nullcost.core.storage.MigrationBackupSnapshot
import com.nullcost.core.storage.SafBindResult
import com.nullcost.core.storage.SafDirectoryHealth
import com.nullcost.core.storage.SafDocumentHandle
import com.nullcost.core.storage.SafStorageManager
import com.nullcost.core.storage.SavingsPlanAccountLink
import com.nullcost.core.storage.StorageDirectorySpec
import com.nullcost.core.storage.TransactionTagLink
import com.nullcost.core.storage.YearlyCsvExportOptions
import com.nullcost.core.storage.YearlyCsvExportResult
import com.nullcost.core.storage.YearlyCsvExporter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Verified metadata summary displayed to the user in the restore confirmation dialog before
 * overwriting the local database.
 */
data class MigrationBackupPreview(
    val manifest: MigrationBackupManifest,
    val zipByteSize: Long,
) {
    val exportedAtEpochMillis: Long
        get() = manifest.exportedAtEpochMillis

    val formatVersion: Int
        get() = manifest.formatVersion

    val databaseSchemaVersion: Int
        get() = manifest.databaseSchemaVersion

    val payloadSha256: String
        get() = manifest.payloadSha256

    val recordCounts: MigrationBackupRecordCounts
        get() = manifest.recordCounts
}

/**
 * Outcome of inspecting and verifying an incoming migration backup ZIP prior to user confirmation.
 */
sealed interface MigrationBackupInspectResult {
    data class Verified(val preview: MigrationBackupPreview) : MigrationBackupInspectResult

    data class Invalid(
        val errorCode: MigrationBackupErrorCode,
        val message: String,
    ) : MigrationBackupInspectResult
}

/**
 * Record of the automatic safety snapshot captured before executing a full migration restore.
 */
data class PreRestoreSafetySnapshot(
    val created: Boolean,
    val safDocument: SafDocumentHandle? = null,
    val localFilePath: String? = null,
    val recordCounts: MigrationBackupRecordCounts? = null,
)

/**
 * Result of generating a full migration backup bundle.
 * Includes [zipBytes] and [suggestedFileName] so callers can offer system "Save As" fallback even
 * if the SAF public directory has not been bound yet.
 */
data class MigrationBackupCreateResult(
    val succeeded: Boolean,
    val safDocument: SafDocumentHandle? = null,
    val suggestedFileName: String,
    val manifest: MigrationBackupManifest? = null,
    val zipBytes: ByteArray? = null,
    val health: SafDirectoryHealth,
    val errorMessage: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MigrationBackupCreateResult) return false
        return succeeded == other.succeeded &&
            safDocument == other.safDocument &&
            suggestedFileName == other.suggestedFileName &&
            manifest == other.manifest &&
            zipBytes.contentEquals(other.zipBytes) &&
            health == other.health &&
            errorMessage == other.errorMessage
    }

    override fun hashCode(): Int {
        var result = succeeded.hashCode()
        result = 31 * result + (safDocument?.hashCode() ?: 0)
        result = 31 * result + suggestedFileName.hashCode()
        result = 31 * result + (manifest?.hashCode() ?: 0)
        result = 31 * result + (zipBytes?.contentHashCode() ?: 0)
        result = 31 * result + health.hashCode()
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        return result
    }
}

/**
 * Result of executing a verified full migration restore into Room.
 */
data class MigrationBackupRestoreResult(
    val succeeded: Boolean,
    val restoredCounts: MigrationBackupRecordCounts? = null,
    val safetySnapshot: PreRestoreSafetySnapshot? = null,
    val errorCode: MigrationBackupErrorCode? = null,
    val errorMessage: String? = null,
)

/**
 * Prepared in-memory backup bundle paired with its canonical suggested filename for `CreateDocument`.
 */
data class PreparedMigrationBackupSave(
    val suggestedFileName: String,
    val encoded: EncodedMigrationBackup,
)

/**
 * Offline repository coordinating full 11-table migration backups, verified atomic restores with
 * mandatory pre-restore safety snapshots, SAF directory management, and yearly CSV export.
 */
class MigrationBackupRepository(
    private val database: NullCostDatabase,
    private val backupExporter: MigrationBackupExporter,
    private val yearlyCsvExporter: YearlyCsvExporter,
    private val safStorageManager: SafStorageManager,
    private val internalSnapshotDirProvider: () -> File? = { null },
    private val codec: MigrationBackupCodec = MigrationBackupCodec(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    fun buildOpenDocumentTreeIntent(): Intent =
        safStorageManager.buildOpenDocumentTreeIntent(
            initialTreeUri = AndroidSafTreeGateway.buildRecommendedInitialTreeUri(),
        )

    fun checkSafHealth(): SafDirectoryHealth = safStorageManager.checkHealth()

    fun bindSafDirectory(treeUriString: String): SafBindResult =
        safStorageManager.bindDirectory(treeUriString)

    fun repairSafSubdirectories(): SafDirectoryHealth =
        safStorageManager.repairMissingSubdirectories()

    fun listSafBackups(): List<String> = backupExporter.listBackupFileNames()

    /**
     * Reads all 11 Room tables inside a consistent read transaction and maps them into a canonical
     * [MigrationBackupSnapshot] preserving exact IDs, soft-deleted rows, archived flags, and `Long`-cent
     * amounts.
     */
    suspend fun captureCurrentSnapshot(): MigrationBackupSnapshot = withContext(ioDispatcher) {
        val entities = database.backupRestoreDao().readAllForBackup()
        entities.toMigrationBackupSnapshot(exportedAtEpochMillis = clockMillis())
    }

    /**
     * Captures and encodes the current database into a deterministic ZIP bundle in memory for
     * Android's system document-save (`CreateDocument`) fallback.
     */
    suspend fun prepareManualSaveBackup(
        timestamp: LocalDateTime = currentLocalDateTime(),
    ): PreparedMigrationBackupSave = withContext(ioDispatcher) {
        val snapshot = captureCurrentSnapshot()
        val encoded = backupExporter.encodeBackup(snapshot)
        PreparedMigrationBackupSave(
            suggestedFileName = StorageDirectorySpec.backupBundleFileName(timestamp),
            encoded = encoded,
        )
    }

    /**
     * Captures a full 11-table database snapshot, encodes it with SHA-256 manifest, and writes it
     * strictly append-only into SAF `backups/nullcost_backup_YYYYMMDD_HHMMSS.zip`.
     */
    suspend fun createMigrationBackup(
        timestamp: LocalDateTime = currentLocalDateTime(),
    ): MigrationBackupCreateResult = withContext(ioDispatcher) {
        val snapshot = captureCurrentSnapshot()
        val suggestedFileName = try {
            StorageDirectorySpec.backupBundleFileName(timestamp)
        } catch (_: IllegalArgumentException) {
            "nullcost_backup.zip"
        }
        val writeResult = backupExporter.exportBackup(snapshot = snapshot, timestamp = timestamp)
        MigrationBackupCreateResult(
            succeeded = writeResult.succeeded,
            safDocument = writeResult.document,
            suggestedFileName = writeResult.actualFileName ?: suggestedFileName,
            manifest = writeResult.manifest,
            zipBytes = writeResult.zipBytes,
            health = writeResult.health,
            errorMessage = writeResult.errorMessage,
        )
    }

    /**
     * Validates an incoming backup ZIP (structure, security limits, version, SHA-256, and full
     * referential integrity) without modifying the database.
     */
    fun inspectBackup(zipBytes: ByteArray): MigrationBackupInspectResult =
        when (val result = codec.decodeAndVerify(zipBytes)) {
            is MigrationBackupReadResult.Valid -> MigrationBackupInspectResult.Verified(
                preview = MigrationBackupPreview(
                    manifest = result.manifest,
                    zipByteSize = result.zipByteSize,
                ),
            )

            is MigrationBackupReadResult.Invalid -> MigrationBackupInspectResult.Invalid(
                errorCode = result.errorCode,
                message = result.message,
            )
        }

    /**
     * Executes a strictly verified, atomic full migration restore:
     * 1. Decodes & verifies incoming [zipBytes]; aborts immediately on any corruption/tampering.
     * 2. Automatically writes a pre-restore safety snapshot of the current DB (to SAF `backups/`
     *    when writable AND to app-private `pre_restore_snapshots/` when provided). If the current
     *    DB is non-empty and no safety snapshot can be created, aborts safely before touching DB.
     * 3. Replaces all 11 tables atomically inside `database.withTransaction`.
     */
    suspend fun restoreMigrationBackup(
        zipBytes: ByteArray,
        timestamp: LocalDateTime = currentLocalDateTime(),
    ): MigrationBackupRestoreResult = withContext(ioDispatcher) {
        val decoded = when (val verified = codec.decodeAndVerify(zipBytes)) {
            is MigrationBackupReadResult.Valid -> verified
            is MigrationBackupReadResult.Invalid -> return@withContext MigrationBackupRestoreResult(
                succeeded = false,
                errorCode = verified.errorCode,
                errorMessage = verified.message,
            )
        }

        val currentSnapshot = captureCurrentSnapshot()
        val currentCounts = currentSnapshot.computeRecordCounts()
        val safetySnapshot = createPreRestoreSafetySnapshot(
            currentSnapshot = currentSnapshot,
            currentCounts = currentCounts,
            timestamp = timestamp,
        )
        if (!currentCounts.isEmpty && !safetySnapshot.created) {
            return@withContext MigrationBackupRestoreResult(
                succeeded = false,
                safetySnapshot = safetySnapshot,
                errorMessage = "无法在恢复前生成当前数据安全快照，已中止恢复以保护现有数据。",
            )
        }

        return@withContext applyRestoredSnapshotAtomically(
            decoded = decoded,
            safetySnapshot = safetySnapshot,
        )
    }

    /**
     * Exports all active transactions grouped by year into SAF `records/YYYY.csv` UTF-8 BOM files.
     */
    suspend fun exportYearlyCsvs(includeDeleted: Boolean = false): YearlyCsvExportResult =
        withContext(ioDispatcher) {
            val snapshot = captureCurrentSnapshot()
            val references = CsvReferenceNames.fromModels(
                categories = snapshot.categories,
                accounts = snapshot.accounts,
                tags = snapshot.tags,
            )
            yearlyCsvExporter.exportTransactions(
                transactions = snapshot.transactions,
                references = references,
                options = YearlyCsvExportOptions(
                    includeDeleted = includeDeleted,
                    zoneId = zoneId,
                ),
            )
        }

    private fun createPreRestoreSafetySnapshot(
        currentSnapshot: MigrationBackupSnapshot,
        currentCounts: MigrationBackupRecordCounts,
        timestamp: LocalDateTime,
    ): PreRestoreSafetySnapshot {
        var safDocument: SafDocumentHandle? = null
        if (safStorageManager.checkHealth().isWritableRootAvailable) {
            val safWrite = backupExporter.writePreRestoreSafetySnapshot(
                snapshot = currentSnapshot,
                timestamp = timestamp,
            )
            if (safWrite.succeeded) {
                safDocument = safWrite.document
            }
        }

        val localFilePath = writeAppendOnlyLocalSafetySnapshot(
            currentSnapshot = currentSnapshot,
            timestamp = timestamp,
        )

        return PreRestoreSafetySnapshot(
            created = safDocument != null || localFilePath != null,
            safDocument = safDocument,
            localFilePath = localFilePath,
            recordCounts = currentCounts,
        )
    }

    private fun writeAppendOnlyLocalSafetySnapshot(
        currentSnapshot: MigrationBackupSnapshot,
        timestamp: LocalDateTime,
    ): String? {
        val targetDir = internalSnapshotDirProvider() ?: return null
        return try {
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                return null
            }
            if (!targetDir.isDirectory || !targetDir.canWrite()) {
                return null
            }
            val baseName = StorageDirectorySpec.backupBundleFileName(timestamp).removeSuffix(".zip")
            val desiredFileName = "$baseName${MigrationBackupContract.PRE_RESTORE_SUFFIX}.zip"
            val existingNames = targetDir.listFiles().orEmpty().map { it.name }.toSet()
            val uniqueName = StorageDirectorySpec.resolveUniqueAppendOnlyFileName(
                desiredFileName = desiredFileName,
                existingFileNames = existingNames,
            )
            val destination = File(targetDir, uniqueName)
            val encodedBytes = codec.encode(currentSnapshot)
            FileOutputStream(destination).use { out ->
                out.write(encodedBytes)
                out.flush()
            }
            destination.absolutePath
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private suspend fun applyRestoredSnapshotAtomically(
        decoded: MigrationBackupReadResult.Valid,
        safetySnapshot: PreRestoreSafetySnapshot,
    ): MigrationBackupRestoreResult {
        val entities = decoded.snapshot.toFullDatabaseEntities()
        return try {
            database.withTransaction {
                database.backupRestoreDao().replaceAllForConfirmedMigrationRestore(entities)
            }
            MigrationBackupRestoreResult(
                succeeded = true,
                restoredCounts = decoded.manifest.recordCounts,
                safetySnapshot = safetySnapshot,
            )
        } catch (error: SQLException) {
            restoreDbFailure(safetySnapshot, error.message)
        } catch (error: IllegalStateException) {
            restoreDbFailure(safetySnapshot, error.message)
        } catch (error: IllegalArgumentException) {
            restoreDbFailure(safetySnapshot, error.message)
        }
    }

    private fun restoreDbFailure(
        safetySnapshot: PreRestoreSafetySnapshot,
        reason: String?,
    ): MigrationBackupRestoreResult = MigrationBackupRestoreResult(
        succeeded = false,
        safetySnapshot = safetySnapshot,
        errorMessage = "全量恢复写入数据库失败，已自动回滚保留原数据：${reason ?: "数据库异常"}",
    )

    private fun currentLocalDateTime(): LocalDateTime =
        Instant.ofEpochMilli(clockMillis()).atZone(zoneId).toLocalDateTime()
}

private fun FullDatabaseEntities.toMigrationBackupSnapshot(
    exportedAtEpochMillis: Long,
): MigrationBackupSnapshot {
    val tagsByTransactionId = transactionTagRefs
        .groupBy(keySelector = { it.transactionId }, valueTransform = { it.tagId })
        .mapValues { (_, ids) -> ids.sorted() }
    val accountsByPlanId = savingsPlanAccountRefs
        .groupBy(keySelector = { it.planId }, valueTransform = { it.accountId })
        .mapValues { (_, ids) -> ids.sorted() }

    return MigrationBackupSnapshot(
        formatVersion = MigrationBackupContract.CURRENT_FORMAT_VERSION,
        databaseSchemaVersion = DatabaseContract.CURRENT_SCHEMA_VERSION,
        exportedAtEpochMillis = exportedAtEpochMillis,
        categories = categories.map { it.toDomain() },
        tags = tags.map { it.toDomain() },
        accounts = accounts.map { it.toDomain() },
        importBatches = importBatches.map { it.toDomain() },
        transactions = transactions.map { tx ->
            tx.toDomain(tagIds = tagsByTransactionId[tx.id].orEmpty())
        },
        transactionTagLinks = transactionTagRefs.map { ref ->
            TransactionTagLink(transactionId = ref.transactionId, tagId = ref.tagId)
        },
        savingsPlans = savingsPlans.map { plan ->
            com.nullcost.core.model.SavingsPlan(
                id = plan.id,
                name = plan.name,
                targetAmount = com.nullcost.core.model.Money.ofCents(plan.targetCents),
                targetDateEpochDay = plan.targetDateEpochDay,
                linkedAccountIds = accountsByPlanId[plan.id].orEmpty(),
                note = plan.note,
                archived = plan.archived,
                createdAtEpochMillis = plan.createdAtEpochMillis,
                updatedAtEpochMillis = plan.updatedAtEpochMillis,
            )
        },
        savingsPlanAccountLinks = savingsPlanAccountRefs.map { ref ->
            SavingsPlanAccountLink(planId = ref.planId, accountId = ref.accountId)
        },
        loans = loans.map { it.toDomain() },
        loanRepayments = loanRepayments.map { it.toDomain() },
        correctionRules = correctionRules.map { it.toDomain() },
    ).canonicalized()
}

private fun MigrationBackupSnapshot.toFullDatabaseEntities(): FullDatabaseEntities =
    FullDatabaseEntities(
        categories = categories.map { it.toEntity() },
        tags = tags.map { it.toEntity() },
        accounts = accounts.map { it.toEntity() },
        importBatches = importBatches.map { it.toEntity() },
        transactions = transactions.map { it.toEntity() },
        transactionTagRefs = transactionTagLinks.map { link ->
            TransactionTagCrossRef(transactionId = link.transactionId, tagId = link.tagId)
        },
        savingsPlans = savingsPlans.map { it.toEntity() },
        savingsPlanAccountRefs = savingsPlanAccountLinks.map { link ->
            SavingsPlanAccountCrossRef(planId = link.planId, accountId = link.accountId)
        },
        loans = loans.map { it.toEntity() },
        loanRepayments = loanRepayments.map { it.toEntity() },
        correctionRules = correctionRules.map { it.toEntity() },
    )
