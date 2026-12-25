package com.nullcost.core.storage

import java.io.IOException

/**
 * Strictly append-only write helper shared by [YearlyCsvExporter] and [SafArtifactExporter].
 * Creates a new unique file under a canonical subdirectory and writes raw bytes without ever
 * overwriting or deleting existing files.
 */
internal object SafWriteHelper {
    data class Outcome(
        val succeeded: Boolean,
        val document: SafDocumentHandle?,
        val bytesWritten: Long,
        val health: SafDirectoryHealth,
        val errorMessage: String? = null,
    )

    fun writeAppendOnlyBytes(
        storageManager: SafStorageManager,
        subdirectory: StorageSubdirectory,
        nestedSegments: List<String> = emptyList(),
        desiredFileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): Outcome {
        val createResult = storageManager.createAppendOnlyFile(
            subdirectory = subdirectory,
            nestedSegments = nestedSegments,
            desiredFileName = desiredFileName,
            mimeType = mimeType,
        )
        val document = createResult.document
        if (!createResult.succeeded || document == null) {
            return Outcome(
                succeeded = false,
                document = null,
                bytesWritten = 0L,
                health = createResult.health,
                errorMessage = createResult.errorMessage ?: "无法创建目标文件：$desiredFileName",
            )
        }

        val outputStream = storageManager.openOutputStream(document.uriString)
            ?: return Outcome(
                succeeded = false,
                document = document,
                bytesWritten = 0L,
                health = storageManager.checkHealth(),
                errorMessage = "无法打开文件写入流：${document.displayName}",
            )

        return try {
            outputStream.use { stream ->
                stream.write(bytes)
                stream.flush()
            }
            Outcome(
                succeeded = true,
                document = document,
                bytesWritten = bytes.size.toLong(),
                health = createResult.health,
            )
        } catch (error: IOException) {
            Outcome(
                succeeded = false,
                document = document,
                bytesWritten = 0L,
                health = storageManager.checkHealth(),
                errorMessage = "写入文件失败（${document.displayName}）：${error.message ?: "IO 异常"}",
            )
        } catch (error: SecurityException) {
            Outcome(
                succeeded = false,
                document = document,
                bytesWritten = 0L,
                health = storageManager.checkHealth(),
                errorMessage = "写入文件权限受限（${document.displayName}）：${error.message ?: "权限异常"}",
            )
        }
    }
}
