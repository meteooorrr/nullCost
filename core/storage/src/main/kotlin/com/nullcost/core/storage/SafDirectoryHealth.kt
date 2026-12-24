package com.nullcost.core.storage

/**
 * Health state of the user-authorized public SAF directory (`Documents/NullCost/`).
 */
enum class SafHealthStatus {
    NOT_BOUND,
    PERMISSION_REVOKED,
    READ_ONLY_PERMISSION,
    DIRECTORY_UNAVAILABLE,
    SUBDIRECTORIES_MISSING,
    HEALTHY,
}

/**
 * Actionable Chinese guidance for UI layers (such as `:feature:settings`) to inform the user of
 * directory status and guide re-authorization or subdirectory repair.
 */
data class SafReauthorizationGuidance(
    val title: String,
    val reason: String,
    val actionLabel: String,
    val requiresReauthorization: Boolean,
    val canAutoRepairSubdirectories: Boolean,
)

/**
 * Complete diagnostic snapshot returned by [SafStorageManager.checkHealth].
 */
data class SafDirectoryHealth(
    val status: SafHealthStatus,
    val binding: SafDirectoryBinding?,
    val rootDisplayName: String?,
    val existingSubdirectories: List<StorageSubdirectory>,
    val missingSubdirectories: List<StorageSubdirectory>,
    val guidance: SafReauthorizationGuidance,
) {
    val isHealthy: Boolean
        get() = status == SafHealthStatus.HEALTHY

    val isWritableRootAvailable: Boolean
        get() = status == SafHealthStatus.HEALTHY || status == SafHealthStatus.SUBDIRECTORIES_MISSING
}

/**
 * Outcome of binding a user-selected SAF directory via [SafStorageManager.bindDirectory].
 */
data class SafBindResult(
    val succeeded: Boolean,
    val health: SafDirectoryHealth,
    val createdSubdirectories: List<StorageSubdirectory>,
    val errorMessage: String? = null,
)

/**
 * Outcome of creating an append-only export/attachment file via
 * [SafStorageManager.createAppendOnlyFile].
 */
data class SafAppendFileResult(
    val succeeded: Boolean,
    val document: SafDocumentHandle? = null,
    val health: SafDirectoryHealth,
    val errorMessage: String? = null,
)

internal object SafGuidanceFactory {
    fun buildGuidance(
        status: SafHealthStatus,
        missingSubdirectories: List<StorageSubdirectory> = emptyList(),
        repairFailureReasons: List<String> = emptyList(),
    ): SafReauthorizationGuidance = when (status) {
        SafHealthStatus.NOT_BOUND -> SafReauthorizationGuidance(
            title = "尚未绑定公开存储目录",
            reason = "请选择推荐目录 Documents/NullCost/，以便按年份导出明文 CSV、" +
                "统计图表、凭证截图与一键迁移备份包（严格只增不删）。",
            actionLabel = "选择并绑定目录",
            requiresReauthorization = true,
            canAutoRepairSubdirectories = false,
        )

        SafHealthStatus.PERMISSION_REVOKED -> SafReauthorizationGuidance(
            title = "目录授权已失效",
            reason = "系统已回收之前授予的目录访问权限（如重装应用或手动撤销权限）。" +
                "请重新选择原 Documents/NullCost/ 目录以恢复访问，历史文件不会被删除。",
            actionLabel = "重新授权目录",
            requiresReauthorization = true,
            canAutoRepairSubdirectories = false,
        )

        SafHealthStatus.READ_ONLY_PERMISSION -> SafReauthorizationGuidance(
            title = "缺少目录写入权限",
            reason = "当前目录仅保留了只读权限，无法新增导出 CSV、统计图或备份包。" +
                "请重新授权并允许读写访问。",
            actionLabel = "重新授予读写权限",
            requiresReauthorization = true,
            canAutoRepairSubdirectories = false,
        )

        SafHealthStatus.DIRECTORY_UNAVAILABLE -> SafReauthorizationGuidance(
            title = "绑定目录不可访问",
            reason = "已绑定的目录可能已在文件管理器中被移动、重命名或移除。" +
                "请重新选择或重建 Documents/NullCost/ 目录。",
            actionLabel = "重新选择目录",
            requiresReauthorization = true,
            canAutoRepairSubdirectories = false,
        )

        SafHealthStatus.SUBDIRECTORIES_MISSING -> buildMissingSubdirectoriesGuidance(
            missingSubdirectories = missingSubdirectories,
            repairFailureReasons = repairFailureReasons,
        )

        SafHealthStatus.HEALTHY -> SafReauthorizationGuidance(
            title = "公开目录状态正常",
            reason = "已具备持久读写权限，records/、backups/、charts/、imports/、receipts/ " +
                "五个规范子目录均已就绪，严格遵循只增不删原则。",
            actionLabel = "更改目录",
            requiresReauthorization = false,
            canAutoRepairSubdirectories = false,
        )
    }

    private fun buildMissingSubdirectoriesGuidance(
        missingSubdirectories: List<StorageSubdirectory>,
        repairFailureReasons: List<String>,
    ): SafReauthorizationGuidance {
        val missingNames = missingSubdirectories.joinToString("、") { "${it.directoryName}/" }
        return if (repairFailureReasons.isEmpty()) {
            SafReauthorizationGuidance(
                title = "部分规范子目录缺失",
                reason = "当前目录缺少规范子目录：$missingNames。" +
                    "可一键自动补建缺失目录，不会修改或删除任何现有文件。",
                actionLabel = "补建缺失子目录",
                requiresReauthorization = false,
                canAutoRepairSubdirectories = true,
            )
        } else {
            val details = repairFailureReasons.joinToString("；")
            SafReauthorizationGuidance(
                title = "部分规范子目录修复失败",
                reason = "无法自动补建规范子目录（$missingNames）：$details。" +
                    "请先在文件管理器中处理同名文件冲突或检查权限，应用绝不会自动删除现有文件。",
                actionLabel = "重新检查目录",
                requiresReauthorization = false,
                canAutoRepairSubdirectories = false,
            )
        }
    }
}
