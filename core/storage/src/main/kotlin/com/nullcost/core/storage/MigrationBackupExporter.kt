package com.nullcost.core.storage

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.util.Locale

/**
 * Append-only writer and verified reader for full migration backup bundles under SAF `backups/`.
 *
 * Naming follows [StorageDirectorySpec.backupBundleFileName] (`nullcost_backup_YYYYMMDD_HHMMSS.zip`),
 * automatically appending `_1`, `_2`, ... on filename collisions and NEVER overwriting or deleting
 * existing backups.
 */
class MigrationBackupExporter(
    private val storageManager: SafStorageManager,
    private val codec: MigrationBackupCodec = MigrationBackupCodec(),
) {
    /**
     * Deterministically encodes [snapshot] into a verified ZIP bundle in memory.
     * Useful for system document-picker (`ACTION_CREATE_DOCUMENT`) fallback when SAF is unbound.
     */
    fun encodeBackup(snapshot: MigrationBackupSnapshot): EncodedMigrationBackup =
        codec.encodeWithManifest(snapshot)

    /**
     * Encodes [snapshot] and writes it strictly append-only into SAF `backups/`.
     */
    fun exportBackup(
        snapshot: MigrationBackupSnapshot,
        timestamp: LocalDateTime,
        fileNameOverride: String? = null,
    ): MigrationBackupWriteResult {
        val desiredFileName = try {
            fileNameOverride?.takeIf { it.isNotBlank() }
                ?: StorageDirectorySpec.backupBundleFileName(timestamp)
        } catch (error: IllegalArgumentException) {
            return MigrationBackupWriteResult(
                succeeded = false,
                health = storageManager.checkHealth(),
                errorMessage = "备份时间戳超出支持范围：${error.message ?: "无效日期"}",
            )
        }

        val encoded = try {
            codec.encodeWithManifest(snapshot)
        } catch (error: IllegalArgumentException) {
            return MigrationBackupWriteResult(
                succeeded = false,
                health = storageManager.checkHealth(),
                errorMessage = "无法打包迁移备份：${error.message ?: "快照数据不合法"}",
            )
        }

        val initialHealth = storageManager.checkHealth()
        if (!initialHealth.isWritableRootAvailable) {
            return MigrationBackupWriteResult(
                succeeded = false,
                manifest = encoded.manifest,
                zipBytes = encoded.zipBytes,
                health = initialHealth,
                errorMessage = initialHealth.guidance.reason,
            )
        }

        val outcome = SafWriteHelper.writeAppendOnlyBytes(
            storageManager = storageManager,
            subdirectory = StorageSubdirectory.BACKUPS,
            desiredFileName = desiredFileName,
            mimeType = MigrationBackupContract.MIME_TYPE_ZIP,
            bytes = encoded.zipBytes,
        )
        return MigrationBackupWriteResult(
            succeeded = outcome.succeeded,
            document = outcome.document,
            manifest = encoded.manifest,
            zipBytes = encoded.zipBytes,
            bytesWritten = outcome.bytesWritten,
            health = outcome.health,
            errorMessage = outcome.errorMessage,
        )
    }

    /**
     * Writes an append-only pre-restore safety snapshot ZIP (`nullcost_backup_YYYYMMDD_HHMMSS_pre_restore.zip`)
     * into SAF `backups/` before replacing the local database.
     */
    fun writePreRestoreSafetySnapshot(
        snapshot: MigrationBackupSnapshot,
        timestamp: LocalDateTime,
    ): MigrationBackupWriteResult {
        val safetyName = try {
            val baseName = StorageDirectorySpec.backupBundleFileName(timestamp).removeSuffix(".zip")
            "$baseName${MigrationBackupContract.PRE_RESTORE_SUFFIX}.zip"
        } catch (error: IllegalArgumentException) {
            return MigrationBackupWriteResult(
                succeeded = false,
                health = storageManager.checkHealth(),
                errorMessage = "安全快照时间戳超出支持范围：${error.message ?: "无效日期"}",
            )
        }
        return exportBackup(
            snapshot = snapshot,
            timestamp = timestamp,
            fileNameOverride = safetyName,
        )
    }

    /**
     * Lists existing `.zip` backup file names currently present in SAF `backups/`, sorted descending
     * (newest timestamp first).
     */
    fun listBackupFileNames(): List<String> = storageManager
        .listFileNames(StorageSubdirectory.BACKUPS)
        .filter { it.lowercase(Locale.US).endsWith(".zip") }
        .sortedDescending()

    fun readAndVerifyBackup(zipBytes: ByteArray): MigrationBackupReadResult =
        codec.decodeAndVerify(zipBytes)

    /**
     * Reads [inputStream] with a hard byte cap ([MigrationBackupSecurityLimits.maxZipBytes]) before
     * running full ZIP, SHA-256, schema, and referential integrity verification.
     */
    fun readAndVerifyBackupFromStream(inputStream: InputStream): MigrationBackupReadResult {
        val maxBytes = codec.limits.maxZipBytes
        return try {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(STREAM_BUFFER_SIZE)
            var total = 0
            while (true) {
                val read = inputStream.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    return MigrationBackupReadResult.Invalid(
                        errorCode = MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED,
                        message = "备份文件体积超出安全上限（最大 ${maxBytes / BYTES_PER_MIB} MB）。",
                    )
                }
                out.write(buffer, 0, read)
            }
            codec.decodeAndVerify(out.toByteArray())
        } catch (_: IOException) {
            MigrationBackupReadResult.Invalid(
                errorCode = MigrationBackupErrorCode.INVALID_ZIP,
                message = "无法读取所选备份文件流。",
            )
        }
    }

    fun readAndVerifyBackupFromUri(documentUriString: String): MigrationBackupReadResult {
        val stream = storageManager.openInputStream(documentUriString)
            ?: return MigrationBackupReadResult.Invalid(
                errorCode = MigrationBackupErrorCode.INVALID_ZIP,
                message = "无法打开所选备份文件，请检查文件访问权限。",
            )
        return stream.use(::readAndVerifyBackupFromStream)
    }

    companion object {
        private const val STREAM_BUFFER_SIZE: Int = 8192
        private const val BYTES_PER_MIB: Int = 1024 * 1024
    }
}
