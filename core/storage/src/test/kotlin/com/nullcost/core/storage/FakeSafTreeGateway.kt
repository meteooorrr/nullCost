package com.nullcost.core.storage

import android.content.Intent
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal class FakeSafTreeGateway : SafTreeGateway {
    private data class FakeNode(
        val name: String,
        val uriString: String,
        val isDirectory: Boolean,
        var exists: Boolean = true,
        var canRead: Boolean = true,
        var canWrite: Boolean = true,
        var mimeType: String? = null,
        var content: ByteArray = ByteArray(0),
        val children: LinkedHashMap<String, FakeNode> = LinkedHashMap(),
    ) {
        val isWritableDirectory: Boolean
            get() = exists && isDirectory && canWrite

        val info: SafDirectoryInfo
            get() = SafDirectoryInfo(
                uriString = uriString,
                displayName = name,
                exists = exists,
                isDirectory = isDirectory,
                canRead = canRead,
                canWrite = canWrite,
            )
    }

    private val roots = LinkedHashMap<String, FakeNode>()
    private val permissions = LinkedHashMap<String, SafPersistedPermission>()
    private val nodesByUri = LinkedHashMap<String, FakeNode>()

    var inspectDirectChildrenCount: Int = 0
    var findDirectoryCount: Int = 0
    var ensureDirectoryPathCount: Int = 0
    var failOpenOutputStream: Boolean = false
    var failWriteIoExceptionMessage: String? = null

    fun registerRoot(
        treeUriString: String,
        displayName: String,
        canRead: Boolean = true,
        canWrite: Boolean = true,
    ) {
        val node = FakeNode(
            name = displayName,
            uriString = treeUriString,
            isDirectory = true,
            canRead = canRead,
            canWrite = canWrite,
        )
        roots[treeUriString] = node
        nodesByUri[treeUriString] = node
    }

    fun seedExistingDirectory(treeUriString: String, directoryName: String) {
        val root = roots[treeUriString] ?: error("Root missing: $treeUriString")
        val uri = "${root.uriString}/$directoryName"
        val node = FakeNode(name = directoryName, uriString = uri, isDirectory = true)
        root.children[directoryName] = node
        nodesByUri[uri] = node
    }

    fun updatePersistedPermission(treeUriString: String, read: Boolean, write: Boolean) {
        if (!read && !write) {
            permissions.remove(treeUriString)
        } else {
            permissions[treeUriString] = SafPersistedPermission(treeUriString, read, write)
        }
    }

    fun setRootAvailable(treeUriString: String, available: Boolean) {
        roots[treeUriString]?.exists = available
    }

    fun simulateExternalSubdirectoryRemoval(treeUriString: String, subdirName: String) {
        roots[treeUriString]?.children?.remove(subdirName)
    }

    fun seedExistingFile(
        treeUriString: String,
        directorySegments: List<String>,
        fileName: String,
        content: String,
    ) {
        val parent = resolveNode(treeUriString, directorySegments)
            ?: error("Parent directory missing for seeding: $directorySegments")
        val uri = "${parent.uriString}/$fileName"
        val node = FakeNode(
            name = fileName,
            uriString = uri,
            isDirectory = false,
            content = content.toByteArray(),
        )
        parent.children[fileName] = node
        nodesByUri[uri] = node
    }

    fun readFileContent(
        treeUriString: String,
        directorySegments: List<String>,
        fileName: String,
    ): String? = readFileBytes(treeUriString, directorySegments, fileName)?.decodeToString()

    fun readFileBytes(
        treeUriString: String,
        directorySegments: List<String>,
        fileName: String,
    ): ByteArray? {
        val parent = resolveNode(treeUriString, directorySegments) ?: return null
        return parent.children[fileName]?.content?.copyOf()
    }

    override fun buildOpenDocumentTreeIntent(initialTreeUri: Uri?): Intent =
        AndroidSafTreeGateway.buildOpenDocumentTreeIntent(initialTreeUri)

    override fun takePersistableReadWritePermission(treeUriString: String): Boolean {
        val root = roots[treeUriString] ?: return false
        permissions[treeUriString] = SafPersistedPermission(
            treeUriString = treeUriString,
            isReadPermission = root.canRead,
            isWritePermission = root.canWrite,
        )
        return true
    }

    override fun getPersistedPermissions(): List<SafPersistedPermission> =
        permissions.values.toList()

    override fun inspectRootDirectory(treeUriString: String): SafDirectoryInfo? =
        roots[treeUriString]?.info

    override fun inspectDirectChildren(treeUriString: String): List<SafDirectoryInfo> {
        inspectDirectChildrenCount += 1
        val root = roots[treeUriString]?.takeIf { it.exists && it.isDirectory && it.canRead }
            ?: return emptyList()
        return root.children.values.map { it.info }
    }

    override fun findDirectory(treeUriString: String, pathSegments: List<String>): SafDirectoryInfo? {
        findDirectoryCount += 1
        return resolveNode(treeUriString, pathSegments)?.info
    }

    override fun ensureDirectoryPath(
        treeUriString: String,
        pathSegments: List<String>,
    ): SafEnsureDirectoryResult {
        ensureDirectoryPathCount += 1
        var current = roots[treeUriString]?.takeIf { it.isWritableDirectory }
            ?: return SafEnsureDirectoryResult(null, emptyList(), "根目录不可写")
        val created = mutableListOf<String>()
        for (segment in pathSegments) {
            val existing = current.children[segment]
                ?: current.children.values.firstOrNull { it.name.equals(segment, ignoreCase = true) }
            if (existing != null) {
                if (!existing.isDirectory) {
                    return SafEnsureDirectoryResult(null, created, "路径冲突：$segment 不是目录")
                }
                current = existing
            } else {
                val childUri = "${current.uriString}/$segment"
                val createdNode = FakeNode(name = segment, uriString = childUri, isDirectory = true)
                current.children[segment] = createdNode
                nodesByUri[childUri] = createdNode
                created.add(segment)
                current = createdNode
            }
        }
        return SafEnsureDirectoryResult(current.info, created)
    }

    override fun listChildNames(treeUriString: String, pathSegments: List<String>): Set<String> =
        resolveNode(treeUriString, pathSegments)?.children?.keys?.toSet().orEmpty()

    override fun createAppendOnlyFile(
        treeUriString: String,
        directorySegments: List<String>,
        desiredFileName: String,
        mimeType: String,
    ): SafDocumentHandle? {
        val ensured = ensureDirectoryPath(treeUriString, directorySegments)
        if (!ensured.succeeded) {
            return null
        }
        val targetDir = resolveNode(treeUriString, directorySegments) ?: return null
        val uniqueName = StorageDirectorySpec.resolveUniqueAppendOnlyFileName(
            desiredFileName = desiredFileName,
            existingFileNames = targetDir.children.keys,
        )
        val fileUri = "${targetDir.uriString}/$uniqueName"
        val fileNode = FakeNode(
            name = uniqueName,
            uriString = fileUri,
            isDirectory = false,
            mimeType = mimeType,
        )
        targetDir.children[uniqueName] = fileNode
        nodesByUri[fileUri] = fileNode
        return SafDocumentHandle(
            uriString = fileUri,
            displayName = uniqueName,
            mimeType = mimeType,
            relativePath = (directorySegments + uniqueName).joinToString("/"),
        )
    }

    override fun openInputStream(documentUriString: String): InputStream? =
        nodesByUri[documentUriString]?.let { ByteArrayInputStream(it.content) }

    override fun openOutputStream(documentUriString: String): OutputStream? {
        if (failOpenOutputStream) {
            return null
        }
        val node = nodesByUri[documentUriString] ?: return null
        val ioFailure = failWriteIoExceptionMessage
        if (ioFailure != null) {
            return object : OutputStream() {
                override fun write(b: Int) {
                    throw IOException(ioFailure)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    throw IOException(ioFailure)
                }
            }
        }
        return object : ByteArrayOutputStream() {
            override fun close() {
                super.close()
                node.content = toByteArray()
            }
        }
    }

    private fun resolveNode(treeUriString: String, segments: List<String>): FakeNode? {
        var current = roots[treeUriString] ?: return null
        if (!current.exists || !current.isDirectory) {
            return null
        }
        for (segment in segments) {
            current = current.children[segment]
                ?: current.children.values.firstOrNull { it.name.equals(segment, ignoreCase = true) }
                ?: return null
        }
        return current
    }
}
