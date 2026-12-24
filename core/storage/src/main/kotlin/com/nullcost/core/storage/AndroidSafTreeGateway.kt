package com.nullcost.core.storage

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Production Android SAF implementation of [SafTreeGateway].
 *
 * Uses `Intent.ACTION_OPEN_DOCUMENT_TREE`, persistable URI permissions, and [DocumentFile] with
 * strictly append-only operations (zero file/folder deletion).
 */
class AndroidSafTreeGateway(
    context: Context,
    private val documentFileResolver: (Context, Uri) -> DocumentFile? = DocumentFile::fromTreeUri,
) : SafTreeGateway {
    private val appContext: Context = context.applicationContext
    private val contentResolver: ContentResolver = appContext.contentResolver

    override fun buildOpenDocumentTreeIntent(initialTreeUri: Uri?): Intent =
        Companion.buildOpenDocumentTreeIntent(initialTreeUri)

    override fun takePersistableReadWritePermission(treeUriString: String): Boolean {
        val uri = parseNonBlankUri(treeUriString) ?: return false
        val permissionFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            contentResolver.takePersistableUriPermission(uri, permissionFlags)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    override fun getPersistedPermissions(): List<SafPersistedPermission> =
        contentResolver.persistedUriPermissions.map { permission ->
            SafPersistedPermission(
                treeUriString = permission.uri.toString(),
                isReadPermission = permission.isReadPermission,
                isWritePermission = permission.isWritePermission,
            )
        }

    override fun inspectRootDirectory(treeUriString: String): SafDirectoryInfo? =
        resolveRootDocumentFile(treeUriString)?.toSafDirectoryInfo()

    override fun inspectDirectChildren(treeUriString: String): List<SafDirectoryInfo> {
        val root = resolveRootDocumentFile(treeUriString)
            ?.takeIf { it.exists() && it.isDirectory && it.canRead() }
            ?: return emptyList()
        return root.listFiles().map { it.toSafDirectoryInfo() }
    }

    override fun findDirectory(
        treeUriString: String,
        pathSegments: List<String>,
    ): SafDirectoryInfo? {
        val target = resolveDirectoryDocumentFile(treeUriString, pathSegments) ?: return null
        return target.toSafDirectoryInfo()
    }

    override fun ensureDirectoryPath(
        treeUriString: String,
        pathSegments: List<String>,
    ): SafEnsureDirectoryResult {
        val ensured = ensureDirectoryDocumentFile(treeUriString, pathSegments)
        return SafEnsureDirectoryResult(
            directory = ensured.directory?.toSafDirectoryInfo(),
            createdSegments = ensured.createdSegments,
            errorMessage = ensured.errorMessage,
        )
    }

    override fun listChildNames(
        treeUriString: String,
        pathSegments: List<String>,
    ): Set<String> {
        val directory = resolveDirectoryDocumentFile(treeUriString, pathSegments) ?: return emptySet()
        if (!directory.exists() || !directory.isDirectory || !directory.canRead()) {
            return emptySet()
        }
        return directory.listFiles().mapNotNull { it.name }.toSet()
    }

    override fun createAppendOnlyFile(
        treeUriString: String,
        directorySegments: List<String>,
        desiredFileName: String,
        mimeType: String,
    ): SafDocumentHandle? {
        val ensured = ensureDirectoryDocumentFile(treeUriString, directorySegments)
        val targetDir = ensured.directory
        if (!ensured.succeeded || targetDir == null || !targetDir.canWrite()) {
            return null
        }

        val existingNames = targetDir.listFiles().mapNotNull { it.name }.toSet()
        val uniqueName = StorageDirectorySpec.resolveUniqueAppendOnlyFileName(
            desiredFileName = desiredFileName,
            existingFileNames = existingNames,
        )
        val creationArgs = resolveDocumentCreationArgs(
            uniqueFileName = uniqueName,
            requestedMimeType = mimeType,
        )
        val created = targetDir.createFile(creationArgs.mimeType, creationArgs.displayName)
            ?: return null
        val actualDisplayName = created.name?.takeIf { it.isNotBlank() } ?: uniqueName
        val relativePath = (directorySegments + actualDisplayName).joinToString("/")
        return SafDocumentHandle(
            uriString = created.uri.toString(),
            displayName = actualDisplayName,
            mimeType = created.type ?: mimeType,
            relativePath = relativePath,
        )
    }

    override fun openInputStream(documentUriString: String): InputStream? {
        val uri = parseNonBlankUri(documentUriString) ?: return null
        return try {
            contentResolver.openInputStream(uri)
        } catch (_: FileNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun openOutputStream(documentUriString: String): OutputStream? {
        val uri = parseNonBlankUri(documentUriString) ?: return null
        return try {
            contentResolver.openOutputStream(uri, WRITE_MODE)
        } catch (_: FileNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun resolveRootDocumentFile(treeUriString: String): DocumentFile? {
        val uri = parseNonBlankUri(treeUriString) ?: return null
        return try {
            documentFileResolver(appContext, uri)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun resolveDirectoryDocumentFile(
        treeUriString: String,
        pathSegments: List<String>,
    ): DocumentFile? {
        val root = resolveRootDocumentFile(treeUriString)?.takeIf { it.exists() && it.isDirectory }
            ?: return null
        return pathSegments.fold<String, DocumentFile?>(root) { current, segment ->
            if (current == null || !isSafeDirectorySegment(segment)) {
                null
            } else {
                current.findChildByName(segment)
            }
        }
    }

    private fun ensureDirectoryDocumentFile(
        treeUriString: String,
        pathSegments: List<String>,
    ): InternalEnsureResult {
        val root = resolveRootDocumentFile(treeUriString)
        val invalidRootError = when {
            root == null || !root.exists() || !root.isDirectory -> "绑定的 SAF 根目录不可访问或已失效。"
            !root.canWrite() -> "绑定的 SAF 根目录缺少写入权限。"
            else -> null
        }
        if (invalidRootError != null || root == null) {
            return InternalEnsureResult(
                directory = null,
                createdSegments = emptyList(),
                errorMessage = invalidRootError ?: "无法访问 SAF 根目录。",
            )
        }

        var current: DocumentFile = root
        val created = mutableListOf<String>()
        for (segment in pathSegments) {
            val stepResult = ensureChildDirectory(current, segment)
            if (stepResult.directory == null) {
                return InternalEnsureResult(
                    directory = null,
                    createdSegments = created,
                    errorMessage = stepResult.errorMessage,
                )
            }
            if (stepResult.wasCreated) {
                created.add(segment)
            }
            current = stepResult.directory
        }
        return InternalEnsureResult(
            directory = current,
            createdSegments = created,
            errorMessage = null,
        )
    }

    private fun ensureChildDirectory(
        parent: DocumentFile,
        segment: String,
    ): ChildDirectoryStep {
        if (!isSafeDirectorySegment(segment)) {
            return ChildDirectoryStep(errorMessage = "非法子目录名称：$segment")
        }
        val existing = parent.findChildByName(segment)
        return when {
            existing != null && existing.isDirectory -> ChildDirectoryStep(directory = existing)
            existing != null -> ChildDirectoryStep(errorMessage = "路径冲突：$segment 已存在且不是目录。")
            else -> {
                val created = parent.createDirectory(segment)
                if (created == null) {
                    ChildDirectoryStep(errorMessage = "无法创建规范子目录：$segment")
                } else {
                    ChildDirectoryStep(directory = created, wasCreated = true)
                }
            }
        }
    }

    private data class InternalEnsureResult(
        val directory: DocumentFile?,
        val createdSegments: List<String>,
        val errorMessage: String?,
    ) {
        val succeeded: Boolean
            get() = directory != null && errorMessage == null
    }

    private data class ChildDirectoryStep(
        val directory: DocumentFile? = null,
        val wasCreated: Boolean = false,
        val errorMessage: String? = null,
    )

    companion object {
        const val EXTERNAL_STORAGE_AUTHORITY: String = "com.android.externalstorage.documents"
        const val PRIMARY_STORAGE_PREFIX: String = "primary:"
        const val MIME_OCTET_STREAM: String = "application/octet-stream"
        private const val WRITE_MODE: String = "w"

        /**
         * Builds an [Intent.ACTION_OPEN_DOCUMENT_TREE] intent configured for persistable read/write
         * access, with optional [DocumentsContract.EXTRA_INITIAL_URI] hint (API 26+).
         */
        fun buildOpenDocumentTreeIntent(initialTreeUri: Uri? = null): Intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                )
                if (initialTreeUri != null) {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialTreeUri)
                }
            }

        /**
         * Builds the recommended Android external-storage initial URI hint pointing to
         * `Documents/NullCost` (for use with [DocumentsContract.EXTRA_INITIAL_URI] on API 26+).
         */
        fun buildRecommendedInitialTreeUri(
            relativePath: String = StorageDirectorySpec.RECOMMENDED_ROOT_RELATIVE_PATH,
        ): Uri {
            val normalizedPath = relativePath.trim().trim('/')
            val documentId = if (normalizedPath.isEmpty()) {
                PRIMARY_STORAGE_PREFIX
            } else {
                "$PRIMARY_STORAGE_PREFIX$normalizedPath"
            }
            return DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, documentId)
        }

        /**
         * Resolves `DocumentFile.createFile(mimeType, displayName)` arguments so that Android's
         * `DocumentsProvider` does not append a duplicate file extension (e.g., `.csv.csv` when
         * `MimeTypeMap` maps `csv` to `text/comma-separated-values` while caller passes `text/csv`).
         */
        fun resolveDocumentCreationArgs(
            uniqueFileName: String,
            requestedMimeType: String,
            extensionForMime: (String) -> String? = { mime ->
                MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            },
            mimeForExtension: (String) -> String? = { ext ->
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            },
        ): SafCreateFileArgs {
            val effectiveMime = requestedMimeType.trim().ifEmpty { MIME_OCTET_STREAM }
            val (_, extWithDot) = StorageDirectorySpec.splitFileName(uniqueFileName)
            if (extWithDot.isEmpty() || effectiveMime.equals(MIME_OCTET_STREAM, ignoreCase = true)) {
                return SafCreateFileArgs(mimeType = effectiveMime, displayName = uniqueFileName)
            }

            val extLower = extWithDot.removePrefix(".").lowercase(Locale.US)
            val providerMimeForExt = mimeForExtension(extLower)
            val providerExtForMime = extensionForMime(effectiveMime)
            val safeMime = when {
                providerMimeForExt != null &&
                    providerMimeForExt.equals(effectiveMime, ignoreCase = true) -> effectiveMime
                providerExtForMime.isNullOrBlank() -> effectiveMime
                else -> MIME_OCTET_STREAM
            }
            return SafCreateFileArgs(mimeType = safeMime, displayName = uniqueFileName)
        }
    }
}
