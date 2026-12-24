package com.nullcost.core.storage

import android.content.Intent
import android.net.Uri
import java.io.InputStream
import java.io.OutputStream

/**
 * Snapshot of a persisted Android SAF URI permission held by the app.
 */
data class SafPersistedPermission(
    val treeUriString: String,
    val isReadPermission: Boolean,
    val isWritePermission: Boolean,
)

/**
 * Metadata snapshot of a SAF directory node.
 */
data class SafDirectoryInfo(
    val uriString: String,
    val displayName: String?,
    val exists: Boolean,
    val isDirectory: Boolean,
    val canRead: Boolean,
    val canWrite: Boolean,
) {
    private val isExistingDirectory: Boolean
        get() = exists && isDirectory

    internal val isHealthyWritableDirectory: Boolean
        get() = isExistingDirectory && canRead && canWrite
}

/**
 * Outcome of ensuring a directory path exists under a SAF tree.
 */
data class SafEnsureDirectoryResult(
    val directory: SafDirectoryInfo?,
    val createdSegments: List<String>,
    val errorMessage: String? = null,
) {
    val succeeded: Boolean
        get() = directory != null && errorMessage == null
}

/**
 * Handle to a newly created append-only file inside the SAF tree.
 */
data class SafDocumentHandle(
    val uriString: String,
    val displayName: String,
    val mimeType: String?,
    val relativePath: String,
)

/**
 * Arguments passed to Android's `DocumentFile.createFile(mimeType, displayName)` after resolving
 * MIME/extension pairs safely to avoid duplicate suffixes (such as `.csv.csv`).
 */
data class SafCreateFileArgs(
    val mimeType: String,
    val displayName: String,
)

/**
 * Strictly append-only gateway over Android SAF (`OPEN_DOCUMENT_TREE` + `DocumentFile`).
 *
 * Intentionally exposes ZERO file or directory removal operations to guarantee the public
 * `Documents/NullCost/` directory remains append-only.
 */
interface SafTreeGateway {
    fun buildOpenDocumentTreeIntent(initialTreeUri: Uri? = null): Intent

    fun takePersistableReadWritePermission(treeUriString: String): Boolean

    fun getPersistedPermissions(): List<SafPersistedPermission>

    fun inspectRootDirectory(treeUriString: String): SafDirectoryInfo?

    fun inspectDirectChildren(treeUriString: String): List<SafDirectoryInfo>

    fun findDirectory(treeUriString: String, pathSegments: List<String>): SafDirectoryInfo?

    fun ensureDirectoryPath(
        treeUriString: String,
        pathSegments: List<String>,
    ): SafEnsureDirectoryResult

    fun listChildNames(
        treeUriString: String,
        pathSegments: List<String> = emptyList(),
    ): Set<String>

    fun createAppendOnlyFile(
        treeUriString: String,
        directorySegments: List<String>,
        desiredFileName: String,
        mimeType: String,
    ): SafDocumentHandle?

    fun openInputStream(documentUriString: String): InputStream?

    fun openOutputStream(documentUriString: String): OutputStream?
}

internal fun isSafeDirectorySegment(segment: String): Boolean {
    val trimmed = segment.trim()
    return trimmed.isNotEmpty() &&
        trimmed == segment &&
        !trimmed.contains('/') &&
        !trimmed.contains('\\') &&
        !trimmed.contains("..")
}
