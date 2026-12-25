package com.nullcost.feature.settings

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

private const val URI_READ_BUFFER_SIZE: Int = 8192

internal data class BoundedUriReadOutcome(
    val bytes: ByteArray? = null,
    val errorMessage: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BoundedUriReadOutcome) return false
        return bytes.contentEquals(other.bytes) && errorMessage == other.errorMessage
    }

    override fun hashCode(): Int {
        var result = bytes?.contentHashCode() ?: 0
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        return result
    }
}

/**
 * Blocking URI I/O helpers intended to run strictly on `Dispatchers.IO` (never on the Main thread).
 */
internal object DataBackupUriIo {
    fun readBoundedBytes(
        contentResolver: ContentResolver,
        uri: Uri,
        maxBytes: Int,
        fileLabel: String = "备份文件",
    ): BoundedUriReadOutcome {
        val stream = try {
            contentResolver.openInputStream(uri)
        } catch (_: SecurityException) {
            null
        } catch (_: IOException) {
            null
        } ?: return BoundedUriReadOutcome(errorMessage = "无法打开所选$fileLabel")

        return try {
            stream.use { input ->
                readBoundedStream(input = input, maxBytes = maxBytes, fileLabel = fileLabel)
            }
        } catch (_: IOException) {
            BoundedUriReadOutcome(errorMessage = "读取${fileLabel}内容失败")
        }
    }

    fun writeBytes(
        contentResolver: ContentResolver,
        uri: Uri,
        bytes: ByteArray,
    ): Boolean = try {
        val stream = contentResolver.openOutputStream(uri, "w") ?: return false
        stream.use { out ->
            out.write(bytes)
            out.flush()
        }
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    fun queryDisplayName(contentResolver: ContentResolver, uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use(::extractDisplayNameFromCursor)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun readBoundedStream(
        input: InputStream,
        maxBytes: Int,
        fileLabel: String,
    ): BoundedUriReadOutcome {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(URI_READ_BUFFER_SIZE)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                return BoundedUriReadOutcome(errorMessage = "所选${fileLabel}超出安全体积上限")
            }
            out.write(buffer, 0, read)
        }
        return BoundedUriReadOutcome(bytes = out.toByteArray())
    }

    private fun extractDisplayNameFromCursor(cursor: Cursor): String? {
        if (!cursor.moveToFirst()) return null
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        return if (index >= 0) cursor.getString(index) else null
    }
}
