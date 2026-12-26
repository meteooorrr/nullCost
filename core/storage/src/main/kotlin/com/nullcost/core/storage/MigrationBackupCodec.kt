package com.nullcost.core.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Security bounds enforced while decoding untrusted migration backup ZIP bundles.
 */
data class MigrationBackupSecurityLimits(
    val maxZipBytes: Int = DEFAULT_MAX_ZIP_BYTES,
    val maxEntryCount: Int = DEFAULT_MAX_ENTRY_COUNT,
    val maxSingleEntryUncompressedBytes: Long = DEFAULT_MAX_UNCOMPRESSED_BYTES,
    val maxTotalUncompressedBytes: Long = DEFAULT_MAX_UNCOMPRESSED_BYTES,
    val maxDecompressionRatio: Int = DEFAULT_MAX_DECOMPRESSION_RATIO,
    val minBytesForRatioCheck: Long = DEFAULT_MIN_BYTES_FOR_RATIO_CHECK,
) {
    init {
        require(maxZipBytes > 0) { "maxZipBytes must be positive" }
        require(maxEntryCount >= 2) { "maxEntryCount must be at least 2" }
        require(maxSingleEntryUncompressedBytes > 0L) { "maxSingleEntryUncompressedBytes must be positive" }
        require(maxTotalUncompressedBytes > 0L) { "maxTotalUncompressedBytes must be positive" }
        require(maxDecompressionRatio > 0) { "maxDecompressionRatio must be positive" }
        require(minBytesForRatioCheck >= 0L) { "minBytesForRatioCheck must not be negative" }
    }

    companion object {
        const val DEFAULT_MAX_ZIP_BYTES: Int = 50 * 1024 * 1024
        const val DEFAULT_MAX_ENTRY_COUNT: Int = 8
        const val DEFAULT_MAX_UNCOMPRESSED_BYTES: Long = 64L * 1024 * 1024
        const val DEFAULT_MAX_DECOMPRESSION_RATIO: Int = 100
        const val DEFAULT_MIN_BYTES_FOR_RATIO_CHECK: Long = 16L * 1024
    }
}

/**
 * Pure deterministic ZIP encoder and security-hardened verifier/decoder for nullCost migration
 * backup bundles (`manifest.json` + `snapshot.json` with SHA-256 verification and full 11-table
 * primary-key & foreign-key integrity checks).
 */
class MigrationBackupCodec(
    val limits: MigrationBackupSecurityLimits = MigrationBackupSecurityLimits(),
) {
    private val canonicalJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
        prettyPrint = false
    }

    private val manifestReadJson = Json {
        ignoreUnknownKeys = true
    }

    fun encode(snapshot: MigrationBackupSnapshot): ByteArray =
        encodeWithManifest(snapshot).zipBytes

    fun encodeWithManifest(snapshot: MigrationBackupSnapshot): EncodedMigrationBackup {
        val canonical = snapshot.canonicalized()
        require(canonical.formatVersion in SUPPORTED_FORMAT_RANGE) {
            "Unsupported backup format version: ${canonical.formatVersion}"
        }
        require(
            canonical.databaseSchemaVersion in 1..MigrationBackupContract.SUPPORTED_MAX_DATABASE_SCHEMA_VERSION,
        ) {
            "Unsupported database schema version: ${canonical.databaseSchemaVersion}"
        }
        val integrityError = validateSnapshotIntegrity(canonical)
        require(integrityError == null) {
            "Cannot encode inconsistent migration snapshot: $integrityError"
        }

        val snapshotBytes = canonicalJson.encodeToString(canonical).toByteArray(Charsets.UTF_8)
        val manifest = MigrationBackupManifest(
            formatVersion = canonical.formatVersion,
            databaseSchemaVersion = canonical.databaseSchemaVersion,
            appId = MigrationBackupContract.BACKUP_APP_ID,
            exportedAtEpochMillis = canonical.exportedAtEpochMillis,
            payloadFileName = MigrationBackupContract.SNAPSHOT_ENTRY_NAME,
            payloadSha256 = sha256Hex(snapshotBytes),
            payloadByteSize = snapshotBytes.size.toLong(),
            recordCounts = canonical.computeRecordCounts(),
        )
        val manifestBytes = canonicalJson.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        val zipBytes = writeDeterministicZip(
            manifestBytes = manifestBytes,
            snapshotBytes = snapshotBytes,
        )
        return EncodedMigrationBackup(manifest = manifest, zipBytes = zipBytes)
    }

    fun decodeAndVerify(zipBytes: ByteArray): MigrationBackupReadResult {
        val zipRead = readEntriesSafely(zipBytes)
        if (zipRead.failure != null) {
            return zipRead.failure
        }
        val entries = zipRead.entries
        val manifestBytes = entries[MigrationBackupContract.MANIFEST_ENTRY_NAME]
            ?: return invalid(
                MigrationBackupErrorCode.MISSING_REQUIRED_ENTRY,
                "备份包缺少必需的清单文件 manifest.json。",
            )
        val snapshotBytes = entries[MigrationBackupContract.SNAPSHOT_ENTRY_NAME]
            ?: return invalid(
                MigrationBackupErrorCode.MISSING_REQUIRED_ENTRY,
                "备份包缺少必需的数据文件 snapshot.json。",
            )

        return verifyAndDecodePayload(
            manifestBytes = manifestBytes,
            snapshotBytes = snapshotBytes,
            zipByteSize = zipBytes.size.toLong(),
        )
    }

    private fun verifyAndDecodePayload(
        manifestBytes: ByteArray,
        snapshotBytes: ByteArray,
        zipByteSize: Long,
    ): MigrationBackupReadResult {
        val manifest = parseManifest(manifestBytes)
            ?: return invalid(MigrationBackupErrorCode.INVALID_JSON, "备份清单 manifest.json 格式无效或已损坏。")

        val headerError = validateManifestHeader(manifest, snapshotBytes)
        if (headerError != null) {
            return headerError
        }

        val snapshot = parseSnapshot(snapshotBytes)
            ?: return invalid(MigrationBackupErrorCode.INVALID_JSON, "备份数据 snapshot.json 格式无效或字段不合法。")

        val integrityError = validateManifestSnapshotConsistency(manifest, snapshot)
            ?: validateSnapshotIntegrity(snapshot)
        return if (integrityError != null) {
            invalid(MigrationBackupErrorCode.INTEGRITY_VIOLATION, integrityError)
        } else {
            MigrationBackupReadResult.Valid(
                manifest = manifest,
                snapshot = snapshot.canonicalized(),
                zipByteSize = zipByteSize,
            )
        }
    }

    private fun validateManifestHeader(
        manifest: MigrationBackupManifest,
        snapshotBytes: ByteArray,
    ): MigrationBackupReadResult.Invalid? = when {
        manifest.appId != MigrationBackupContract.BACKUP_APP_ID -> invalid(
            MigrationBackupErrorCode.INTEGRITY_VIOLATION,
            "备份包应用标识不匹配：${manifest.appId}。",
        )

        manifest.payloadFileName != MigrationBackupContract.SNAPSHOT_ENTRY_NAME -> invalid(
            MigrationBackupErrorCode.INTEGRITY_VIOLATION,
            "备份清单指定的载荷文件名不受支持：${manifest.payloadFileName}。",
        )

        manifest.formatVersion !in SUPPORTED_FORMAT_RANGE ->
            invalid(
                MigrationBackupErrorCode.UNSUPPORTED_VERSION,
                "不支持的备份包格式版本：V${manifest.formatVersion}（当前仅支持 V1）。",
            )

        manifest.databaseSchemaVersion !in 1..MigrationBackupContract.SUPPORTED_MAX_DATABASE_SCHEMA_VERSION ->
            invalid(
                MigrationBackupErrorCode.UNSUPPORTED_VERSION,
                "不支持的数据库结构版本：V${manifest.databaseSchemaVersion}（当前仅支持 V1）。",
            )

        manifest.payloadByteSize != snapshotBytes.size.toLong() -> invalid(
            MigrationBackupErrorCode.CHECKSUM_MISMATCH,
            "备份数据大小与清单不一致，文件可能已损坏或被截断。",
        )

        !isValidSha256Hex(manifest.payloadSha256) ||
            !sha256Hex(snapshotBytes).equals(manifest.payloadSha256, ignoreCase = true) -> invalid(
            MigrationBackupErrorCode.CHECKSUM_MISMATCH,
            "备份包 SHA-256 校验和不匹配，文件内容可能已被篡改或损坏。",
        )

        else -> null
    }

    private fun validateManifestSnapshotConsistency(
        manifest: MigrationBackupManifest,
        snapshot: MigrationBackupSnapshot,
    ): String? = when {
        snapshot.formatVersion != manifest.formatVersion ->
            "快照格式版本（V${snapshot.formatVersion}）与清单版本（V${manifest.formatVersion}）不一致。"
        snapshot.databaseSchemaVersion != manifest.databaseSchemaVersion ->
            "快照数据库版本（V${snapshot.databaseSchemaVersion}）与清单版本（V${manifest.databaseSchemaVersion}）不一致。"
        snapshot.exportedAtEpochMillis != manifest.exportedAtEpochMillis ->
            "快照导出时间戳与清单不一致。"
        snapshot.computeRecordCounts() != manifest.recordCounts ->
            "快照各表记录数与清单统计不一致，拒绝恢复。"
        else -> null
    }

    private fun parseManifest(bytes: ByteArray): MigrationBackupManifest? = try {
        manifestReadJson.decodeFromString<MigrationBackupManifest>(bytes.toString(Charsets.UTF_8))
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun parseSnapshot(bytes: ByteArray): MigrationBackupSnapshot? = try {
        canonicalJson.decodeFromString<MigrationBackupSnapshot>(bytes.toString(Charsets.UTF_8))
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun readEntriesSafely(zipBytes: ByteArray): ZipReadOutcome {
        val preCheck = preValidateZipBytes(zipBytes)
        if (preCheck != null) {
            return ZipReadOutcome(failure = preCheck)
        }

        val zipSize = zipBytes.size.toLong().coerceAtLeast(1L)
        return try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                readAllEntriesFromStream(zis = zis, zipSize = zipSize)
            }
        } catch (_: ZipException) {
            ZipReadOutcome(failure = invalid(MigrationBackupErrorCode.INVALID_ZIP, "备份包不是有效的 ZIP 文件或已损坏。"))
        } catch (_: EOFException) {
            ZipReadOutcome(failure = invalid(MigrationBackupErrorCode.INVALID_ZIP, "备份包已截断或不完整。"))
        } catch (_: IOException) {
            ZipReadOutcome(failure = invalid(MigrationBackupErrorCode.INVALID_ZIP, "读取备份包 ZIP 内容失败。"))
        }
    }

    private fun readAllEntriesFromStream(
        zis: ZipInputStream,
        zipSize: Long,
    ): ZipReadOutcome {
        val entries = LinkedHashMap<String, ByteArray>()
        var totalUncompressed = 0L
        var entry = zis.nextEntry
        while (entry != null) {
            val step = processZipEntry(
                zis = zis,
                entry = entry,
                entries = entries,
                currentTotalUncompressed = totalUncompressed,
                zipSize = zipSize,
            )
            if (step.failure != null) {
                return ZipReadOutcome(failure = step.failure)
            }
            totalUncompressed = step.updatedTotalUncompressed
            zis.closeEntry()
            entry = zis.nextEntry
        }
        return if (entries.isEmpty()) {
            ZipReadOutcome(failure = invalid(MigrationBackupErrorCode.INVALID_ZIP, "ZIP 文件不包含任何有效条目。"))
        } else {
            ZipReadOutcome(entries = entries)
        }
    }

    private fun preValidateZipBytes(zipBytes: ByteArray): MigrationBackupReadResult.Invalid? = when {
        zipBytes.isEmpty() -> invalid(MigrationBackupErrorCode.EMPTY_INPUT, "所选备份文件为空。")
        zipBytes.size > limits.maxZipBytes -> invalid(
            MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED,
            "备份文件体积超出安全上限（最大 ${limits.maxZipBytes / BYTES_PER_MIB} MB）。",
        )
        !hasZipLocalHeaderSignature(zipBytes) -> invalid(
            MigrationBackupErrorCode.INVALID_ZIP,
            "文件头不是有效的 ZIP 压缩包。",
        )
        else -> null
    }

    private fun processZipEntry(
        zis: ZipInputStream,
        entry: ZipEntry,
        entries: MutableMap<String, ByteArray>,
        currentTotalUncompressed: Long,
        zipSize: Long,
    ): EntryReadOutcome {
        if (entries.size >= limits.maxEntryCount) {
            return EntryReadOutcome(
                failure = invalid(
                    MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED,
                    "备份包内条目数量超出安全上限（最多 ${limits.maxEntryCount} 项）。",
                ),
            )
        }
        val nameError = validateZipEntryName(entry, entries.keys)
        if (nameError != null) {
            return EntryReadOutcome(failure = nameError)
        }

        val streamOutcome = readBoundedEntryBytes(
            zis = zis,
            entry = entry,
            currentTotalUncompressed = currentTotalUncompressed,
            zipSize = zipSize,
        )
        if (streamOutcome.failure != null) {
            return EntryReadOutcome(failure = streamOutcome.failure)
        }
        entries[entry.name] = streamOutcome.bytes
        return EntryReadOutcome(updatedTotalUncompressed = streamOutcome.updatedTotalUncompressed)
    }

    private fun validateZipEntryName(
        entry: ZipEntry,
        seenNames: Set<String>,
    ): MigrationBackupReadResult.Invalid? {
        val name = entry.name
        return when {
            entry.isDirectory || isPathTraversalOrUnsafeName(name) -> invalid(
                MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED,
                "备份包包含非法或可疑路径条目：$name。",
            )
            name in seenNames -> invalid(
                MigrationBackupErrorCode.INVALID_ZIP,
                "备份包包含重复条目：$name。",
            )
            name !in ALLOWED_ENTRY_NAMES -> invalid(
                MigrationBackupErrorCode.INVALID_ZIP,
                "备份包包含未知条目：$name。",
            )
            else -> null
        }
    }

    private fun readBoundedEntryBytes(
        zis: ZipInputStream,
        entry: ZipEntry,
        currentTotalUncompressed: Long,
        zipSize: Long,
    ): BoundedBytesOutcome {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var entryRead = 0L
        var totalRead = currentTotalUncompressed

        while (true) {
            val count = zis.read(buffer)
            if (count < 0) break
            entryRead += count
            totalRead += count
            val ratioViolation = isDecompressionRatioExceeded(
                entryRead = entryRead,
                totalRead = totalRead,
                entryCompressedSize = entry.compressedSize,
                zipSize = zipSize,
            )
            if (entryRead > limits.maxSingleEntryUncompressedBytes ||
                totalRead > limits.maxTotalUncompressedBytes ||
                ratioViolation
            ) {
                return BoundedBytesOutcome(
                    failure = invalid(
                        MigrationBackupErrorCode.SECURITY_LIMIT_EXCEEDED,
                        "备份包解压体积或压缩比超出安全阈值，已中止读取。",
                    ),
                )
            }
            out.write(buffer, 0, count)
        }
        return BoundedBytesOutcome(bytes = out.toByteArray(), updatedTotalUncompressed = totalRead)
    }

    private fun isDecompressionRatioExceeded(
        entryRead: Long,
        totalRead: Long,
        entryCompressedSize: Long,
        zipSize: Long,
    ): Boolean {
        val totalExceeded = totalRead > limits.minBytesForRatioCheck &&
            totalRead > zipSize * limits.maxDecompressionRatio
        val entryExceeded = entryCompressedSize > 0L &&
            entryRead > limits.minBytesForRatioCheck &&
            entryRead > entryCompressedSize * limits.maxDecompressionRatio
        return totalExceeded || entryExceeded
    }

    private fun writeDeterministicZip(
        manifestBytes: ByteArray,
        snapshotBytes: ByteArray,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zos ->
            zos.setLevel(Deflater.DEFAULT_COMPRESSION)
            writeZipEntry(zos, MigrationBackupContract.MANIFEST_ENTRY_NAME, manifestBytes)
            writeZipEntry(zos, MigrationBackupContract.SNAPSHOT_ENTRY_NAME, snapshotBytes)
        }
        return output.toByteArray()
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name).apply {
            // Use API 1+ setTime(Long) rather than Java 9 / Android API 35 setTimeLocal(LocalDateTime).
            time = DETERMINISTIC_ZIP_EPOCH_MILLIS
        }
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private data class ZipReadOutcome(
        val entries: Map<String, ByteArray> = emptyMap(),
        val failure: MigrationBackupReadResult.Invalid? = null,
    )

    private data class EntryReadOutcome(
        val updatedTotalUncompressed: Long = 0L,
        val failure: MigrationBackupReadResult.Invalid? = null,
    )

    private data class BoundedBytesOutcome(
        val bytes: ByteArray = ByteArray(0),
        val updatedTotalUncompressed: Long = 0L,
        val failure: MigrationBackupReadResult.Invalid? = null,
    )

    companion object {
        private const val STREAM_BUFFER_SIZE: Int = 8192
        private const val BYTES_PER_MIB: Int = 1024 * 1024
        private const val SHA256_HEX_LENGTH: Int = 64
        private const val DETERMINISTIC_ZIP_EPOCH_MILLIS: Long = 1_577_836_800_000L // 2020-01-01T00:00:00Z
        private val SUPPORTED_FORMAT_RANGE: IntRange =
            MigrationBackupContract.SUPPORTED_MIN_FORMAT_VERSION..MigrationBackupContract.SUPPORTED_MAX_FORMAT_VERSION
        private val ALLOWED_ENTRY_NAMES: Set<String> = setOf(
            MigrationBackupContract.MANIFEST_ENTRY_NAME,
            MigrationBackupContract.SNAPSHOT_ENTRY_NAME,
        )

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val chars = CharArray(digest.size * 2)
            val hexDigits = "0123456789abcdef"
            for (i in digest.indices) {
                val value = digest[i].toInt() and 0xFF
                chars[i * 2] = hexDigits[value ushr 4]
                chars[i * 2 + 1] = hexDigits[value and 0x0F]
            }
            return String(chars)
        }

        internal fun validateSnapshotIntegrity(snapshot: MigrationBackupSnapshot): String? =
            MigrationSnapshotIntegrityValidator.validate(snapshot)

        private fun hasZipLocalHeaderSignature(bytes: ByteArray): Boolean =
            bytes.size >= 4 &&
                bytes[0] == 0x50.toByte() &&
                bytes[1] == 0x4B.toByte() &&
                bytes[2] == 0x03.toByte() &&
                bytes[3] == 0x04.toByte()

        private fun isPathTraversalOrUnsafeName(name: String): Boolean =
            name.isBlank() ||
                name.startsWith('/') ||
                name.startsWith('\\') ||
                name.contains("..") ||
                name.contains('/') ||
                name.contains('\\') ||
                name.contains(':') ||
                name.any { it.code < 0x20 || it.code == 0x7F }

        private fun isValidSha256Hex(value: String): Boolean =
            value.length == SHA256_HEX_LENGTH && value.lowercase(Locale.US).all { ch ->
                ch in '0'..'9' || ch in 'a'..'f'
            }

        private fun invalid(
            code: MigrationBackupErrorCode,
            message: String,
        ): MigrationBackupReadResult.Invalid = MigrationBackupReadResult.Invalid(
            errorCode = code,
            message = message,
        )
    }
}
