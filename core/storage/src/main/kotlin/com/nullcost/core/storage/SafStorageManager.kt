package com.nullcost.core.storage

import android.content.Intent
import android.net.Uri
import java.io.InputStream
import java.io.OutputStream

/**
 * Coordinates SAF directory binding, health diagnostics, non-destructive subdirectory repair,
 * and append-only file creation under the user-authorized `Documents/NullCost/` root.
 */
class SafStorageManager(
    private val treeUriStore: SafTreeUriStore,
    private val gateway: SafTreeGateway,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    fun buildOpenDocumentTreeIntent(initialTreeUri: Uri? = null): Intent =
        gateway.buildOpenDocumentTreeIntent(initialTreeUri)

    fun currentBinding(): SafDirectoryBinding? = treeUriStore.readBinding()

    /**
     * Clears only the app's local remembered URI preference (for explicit user re-bind).
     * Never modifies or removes any file inside the SAF directory.
     */
    fun clearLocalBinding() {
        treeUriStore.clearBinding()
    }

    /**
     * Persists read+write permission for [treeUriString], verifies root accessibility, ensures
     * all five canonical subdirectories exist without touching existing files, and saves binding.
     */
    fun bindDirectory(treeUriString: String): SafBindResult {
        val normalizedUri = treeUriString.trim()
        val preCheck = prepareAndValidateRootForBind(normalizedUri)
        val rootInfo = preCheck.rootInfo
        if (preCheck.failure != null || rootInfo == null) {
            return preCheck.failure ?: failedBindResult(
                status = SafHealthStatus.DIRECTORY_UNAVAILABLE,
                errorMessage = "所选目录不可访问或不是有效文件夹。",
            )
        }

        val subdirOutcome = ensureCanonicalSubdirectories(normalizedUri)
        return if (subdirOutcome.failedSubdirectories.isNotEmpty()) {
            SafBindResult(
                succeeded = false,
                health = buildHealth(
                    status = SafHealthStatus.SUBDIRECTORIES_MISSING,
                    binding = null,
                    rootDisplayName = rootInfo.displayName,
                    existingSubdirectories = subdirOutcome.presentSubdirectories,
                    missingSubdirectories = subdirOutcome.failedSubdirectories,
                    repairFailureReasons = subdirOutcome.errorMessages,
                ),
                createdSubdirectories = subdirOutcome.createdSubdirectories,
                errorMessage = subdirOutcome.errorMessages.firstOrNull() ?: "无法补全规范子目录。",
            )
        } else {
            val binding = SafDirectoryBinding(
                treeUriString = normalizedUri,
                displayName = rootInfo.displayName,
                boundAtEpochMillis = clockMillis().coerceAtLeast(0L),
            )
            treeUriStore.saveBinding(binding)
            SafBindResult(
                succeeded = true,
                health = buildHealth(
                    status = SafHealthStatus.HEALTHY,
                    binding = binding,
                    rootDisplayName = rootInfo.displayName ?: binding.displayName,
                    existingSubdirectories = StorageSubdirectory.entries,
                    missingSubdirectories = emptyList(),
                ),
                createdSubdirectories = subdirOutcome.createdSubdirectories,
            )
        }
    }

    /**
     * Inspects binding metadata, persisted URI permissions, root availability, and presence of
     * all five canonical subdirectories in a single root-listing pass.
     */
    fun checkHealth(): SafDirectoryHealth {
        val rootCheck = validateWritableRootBinding()
        if (rootCheck.unhealthy != null) {
            return rootCheck.unhealthy
        }
        val binding = requireNotNull(rootCheck.binding)
        val rootInfo = requireNotNull(rootCheck.rootInfo)
        val (existing, missing) = inspectCanonicalSubdirectories(binding.treeUriString)
        val status = if (missing.isEmpty()) {
            SafHealthStatus.HEALTHY
        } else {
            SafHealthStatus.SUBDIRECTORIES_MISSING
        }
        return buildHealth(
            status = status,
            binding = binding,
            rootDisplayName = rootInfo.displayName ?: binding.displayName,
            existingSubdirectories = existing,
            missingSubdirectories = missing,
        )
    }

    /**
     * Creates ONLY missing canonical subdirectories when the root is accessible and writable.
     * Existing subdirectories and files are never modified or removed; any conflict or creation
     * failure reason is surfaced in the returned [SafDirectoryHealth.guidance].
     */
    fun repairMissingSubdirectories(): SafDirectoryHealth {
        val current = checkHealth()
        val binding = current.binding
        if (current.status != SafHealthStatus.SUBDIRECTORIES_MISSING || binding == null) {
            return current
        }

        val repairErrors = mutableListOf<String>()
        for (subdirectory in current.missingSubdirectories) {
            val ensured = gateway.ensureDirectoryPath(
                treeUriString = binding.treeUriString,
                pathSegments = listOf(subdirectory.directoryName),
            )
            if (!ensured.succeeded || ensured.directory?.canWrite != true) {
                val detail = ensured.errorMessage ?: "无法创建规范子目录：${subdirectory.directoryName}/"
                repairErrors.add(detail)
            }
        }
        val updated = checkHealth()
        return if (repairErrors.isEmpty() || updated.status != SafHealthStatus.SUBDIRECTORIES_MISSING) {
            updated
        } else {
            updated.copy(
                guidance = SafGuidanceFactory.buildGuidance(
                    status = updated.status,
                    missingSubdirectories = updated.missingSubdirectories,
                    repairFailureReasons = repairErrors,
                ),
            )
        }
    }

    /**
     * Creates a new append-only file under [subdirectory] (and optional [nestedSegments] such as
     * `listOf("2026", "05")` for `receipts/2026/05/`). Existing files are never clobbered:
     * collisions automatically receive numeric suffixes (`_1`, `_2`, ...).
     */
    fun createAppendOnlyFile(
        subdirectory: StorageSubdirectory,
        nestedSegments: List<String> = emptyList(),
        desiredFileName: String,
        mimeType: String,
    ): SafAppendFileResult {
        val rootCheck = validateWritableRootBinding()
        val binding = rootCheck.binding
        if (rootCheck.unhealthy != null || binding == null) {
            val unhealthy = rootCheck.unhealthy ?: checkHealth()
            return SafAppendFileResult(
                succeeded = false,
                document = null,
                health = unhealthy,
                errorMessage = unhealthy.guidance.reason,
            )
        }

        if (nestedSegments.any { !isSafeDirectorySegment(it) }) {
            return SafAppendFileResult(
                succeeded = false,
                document = null,
                health = checkHealth(),
                errorMessage = "嵌套子目录路径包含非法字符。",
            )
        }

        val directorySegments = listOf(subdirectory.directoryName) + nestedSegments
        val document = gateway.createAppendOnlyFile(
            treeUriString = binding.treeUriString,
            directorySegments = directorySegments,
            desiredFileName = desiredFileName,
            mimeType = mimeType,
        )
        val updatedHealth = checkHealth()
        if (document == null) {
            return SafAppendFileResult(
                succeeded = false,
                document = null,
                health = updatedHealth,
                errorMessage = "无法在 ${directorySegments.joinToString("/")}/ 中创建新文件。",
            )
        }
        return SafAppendFileResult(
            succeeded = true,
            document = document,
            health = updatedHealth,
        )
    }

    fun listFileNames(
        subdirectory: StorageSubdirectory,
        nestedSegments: List<String> = emptyList(),
    ): Set<String> {
        val binding = treeUriStore.readBinding() ?: return emptySet()
        if (nestedSegments.any { !isSafeDirectorySegment(it) }) {
            return emptySet()
        }
        return gateway.listChildNames(
            treeUriString = binding.treeUriString,
            pathSegments = listOf(subdirectory.directoryName) + nestedSegments,
        )
    }

    fun openInputStream(documentUriString: String): InputStream? =
        gateway.openInputStream(documentUriString)

    fun openOutputStream(documentUriString: String): OutputStream? =
        gateway.openOutputStream(documentUriString)

    private fun prepareAndValidateRootForBind(normalizedUri: String): BindPreCheckOutcome {
        if (normalizedUri.isEmpty()) {
            return BindPreCheckOutcome(
                failure = SafBindResult(
                    succeeded = false,
                    health = checkHealth(),
                    createdSubdirectories = emptyList(),
                    errorMessage = "未提供有效的 SAF 目录 URI。",
                ),
            )
        }
        if (!gateway.takePersistableReadWritePermission(normalizedUri)) {
            return BindPreCheckOutcome(
                failure = failedBindResult(
                    status = SafHealthStatus.PERMISSION_REVOKED,
                    errorMessage = "无法持久化该目录的读写权限，请重新通过系统目录选择器授权。",
                ),
            )
        }
        val permissionStatus = evaluatePersistedPermissionStatus(normalizedUri)
        if (permissionStatus != null) {
            val message = if (permissionStatus == SafHealthStatus.READ_ONLY_PERMISSION) {
                "所选目录仅有只读权限，无法执行只增不删写入。"
            } else {
                "目录权限未能成功持久化。"
            }
            return BindPreCheckOutcome(
                failure = failedBindResult(status = permissionStatus, errorMessage = message),
            )
        }
        val rootInfo = gateway.inspectRootDirectory(normalizedUri)
        val rootStatus = evaluateRootStatus(rootInfo)
        return if (rootStatus != null || rootInfo == null) {
            val effectiveStatus = rootStatus ?: SafHealthStatus.DIRECTORY_UNAVAILABLE
            BindPreCheckOutcome(
                failure = failedBindResult(
                    status = effectiveStatus,
                    errorMessage = SafGuidanceFactory.buildGuidance(effectiveStatus).reason,
                ),
            )
        } else {
            BindPreCheckOutcome(rootInfo = rootInfo)
        }
    }

    private fun validateWritableRootBinding(): RootBindingCheck {
        val binding = treeUriStore.readBinding()
            ?: return RootBindingCheck(
                unhealthy = buildHealth(
                    status = SafHealthStatus.NOT_BOUND,
                    binding = null,
                    rootDisplayName = null,
                    existingSubdirectories = emptyList(),
                    missingSubdirectories = StorageSubdirectory.entries,
                ),
            )

        val permissionStatus = evaluatePersistedPermissionStatus(binding.treeUriString)
        if (permissionStatus != null) {
            return RootBindingCheck(
                unhealthy = buildHealth(
                    status = permissionStatus,
                    binding = binding,
                    rootDisplayName = binding.displayName,
                    existingSubdirectories = emptyList(),
                    missingSubdirectories = StorageSubdirectory.entries,
                ),
            )
        }

        val rootInfo = gateway.inspectRootDirectory(binding.treeUriString)
        val rootStatus = evaluateRootStatus(rootInfo)
        return if (rootStatus != null || rootInfo == null) {
            RootBindingCheck(
                unhealthy = buildHealth(
                    status = rootStatus ?: SafHealthStatus.DIRECTORY_UNAVAILABLE,
                    binding = binding,
                    rootDisplayName = rootInfo?.displayName ?: binding.displayName,
                    existingSubdirectories = emptyList(),
                    missingSubdirectories = StorageSubdirectory.entries,
                ),
            )
        } else {
            RootBindingCheck(binding = binding, rootInfo = rootInfo)
        }
    }

    private fun evaluatePersistedPermissionStatus(treeUriString: String): SafHealthStatus? {
        val persisted = gateway.getPersistedPermissions()
            .firstOrNull { it.treeUriString == treeUriString }
        return when {
            persisted == null || !persisted.isReadPermission -> SafHealthStatus.PERMISSION_REVOKED
            !persisted.isWritePermission -> SafHealthStatus.READ_ONLY_PERMISSION
            else -> null
        }
    }

    private fun evaluateRootStatus(rootInfo: SafDirectoryInfo?): SafHealthStatus? = when {
        rootInfo == null || !rootInfo.exists || !rootInfo.isDirectory ->
            SafHealthStatus.DIRECTORY_UNAVAILABLE
        !rootInfo.canRead -> SafHealthStatus.PERMISSION_REVOKED
        !rootInfo.canWrite -> SafHealthStatus.READ_ONLY_PERMISSION
        else -> null
    }

    private fun inspectCanonicalSubdirectories(
        treeUriString: String,
    ): Pair<List<StorageSubdirectory>, List<StorageSubdirectory>> {
        val directChildren = gateway.inspectDirectChildren(treeUriString)
        val existing = mutableListOf<StorageSubdirectory>()
        val missing = mutableListOf<StorageSubdirectory>()
        for (subdirectory in StorageSubdirectory.entries) {
            val info = findMatchingChildInfo(directChildren, subdirectory.directoryName)
            if (info?.isHealthyWritableDirectory == true) {
                existing.add(subdirectory)
            } else {
                missing.add(subdirectory)
            }
        }
        return existing to missing
    }

    private fun ensureCanonicalSubdirectories(treeUriString: String): SubdirectoryEnsureOutcome {
        val directChildren = gateway.inspectDirectChildren(treeUriString)
        val present = mutableListOf<StorageSubdirectory>()
        val created = mutableListOf<StorageSubdirectory>()
        val failed = mutableListOf<StorageSubdirectory>()
        val errorMessages = mutableListOf<String>()

        for (subdirectory in StorageSubdirectory.entries) {
            val existing = findMatchingChildInfo(directChildren, subdirectory.directoryName)
            if (existing?.isHealthyWritableDirectory == true) {
                present.add(subdirectory)
                continue
            }
            val ensured = gateway.ensureDirectoryPath(
                treeUriString = treeUriString,
                pathSegments = listOf(subdirectory.directoryName),
            )
            if (ensured.succeeded && ensured.directory?.canWrite == true) {
                present.add(subdirectory)
                if (ensured.createdSegments.isNotEmpty()) {
                    created.add(subdirectory)
                }
            } else {
                failed.add(subdirectory)
                errorMessages.add(
                    ensured.errorMessage ?: "无法创建规范子目录：${subdirectory.directoryName}/",
                )
            }
        }

        return SubdirectoryEnsureOutcome(
            presentSubdirectories = present,
            createdSubdirectories = created,
            failedSubdirectories = failed,
            errorMessages = errorMessages,
        )
    }

    private fun failedBindResult(
        status: SafHealthStatus,
        errorMessage: String,
    ): SafBindResult = SafBindResult(
        succeeded = false,
        health = buildHealth(
            status = status,
            binding = null,
            rootDisplayName = null,
            existingSubdirectories = emptyList(),
            missingSubdirectories = StorageSubdirectory.entries,
        ),
        createdSubdirectories = emptyList(),
        errorMessage = errorMessage,
    )

    private fun buildHealth(
        status: SafHealthStatus,
        binding: SafDirectoryBinding?,
        rootDisplayName: String?,
        existingSubdirectories: List<StorageSubdirectory>,
        missingSubdirectories: List<StorageSubdirectory>,
        repairFailureReasons: List<String> = emptyList(),
    ): SafDirectoryHealth = SafDirectoryHealth(
        status = status,
        binding = binding,
        rootDisplayName = rootDisplayName,
        existingSubdirectories = existingSubdirectories,
        missingSubdirectories = missingSubdirectories,
        guidance = SafGuidanceFactory.buildGuidance(
            status = status,
            missingSubdirectories = missingSubdirectories,
            repairFailureReasons = repairFailureReasons,
        ),
    )

    private data class BindPreCheckOutcome(
        val rootInfo: SafDirectoryInfo? = null,
        val failure: SafBindResult? = null,
    )

    private data class RootBindingCheck(
        val binding: SafDirectoryBinding? = null,
        val rootInfo: SafDirectoryInfo? = null,
        val unhealthy: SafDirectoryHealth? = null,
    )

    private data class SubdirectoryEnsureOutcome(
        val presentSubdirectories: List<StorageSubdirectory>,
        val createdSubdirectories: List<StorageSubdirectory>,
        val failedSubdirectories: List<StorageSubdirectory>,
        val errorMessages: List<String>,
    )
}
