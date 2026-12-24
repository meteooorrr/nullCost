package com.nullcost.core.storage

import android.net.Uri
import androidx.documentfile.provider.DocumentFile

internal fun parseNonBlankUri(uriString: String): Uri? {
    val trimmed = uriString.trim()
    return if (trimmed.isEmpty()) null else Uri.parse(trimmed)
}

internal fun DocumentFile.toSafDirectoryInfo(): SafDirectoryInfo = SafDirectoryInfo(
    uriString = uri.toString(),
    displayName = name,
    exists = exists(),
    isDirectory = isDirectory,
    canRead = canRead(),
    canWrite = canWrite(),
)

/**
 * Finds a direct child of this [DocumentFile] matching [segment], preferring an exact name match
 * and falling back to a case-insensitive match for Android's case-insensitive external storage.
 */
internal fun DocumentFile.findChildByName(segment: String): DocumentFile? {
    var caseInsensitiveMatch: DocumentFile? = null
    for (child in listFiles()) {
        val childName = child.name ?: continue
        if (childName == segment) {
            return child
        }
        if (caseInsensitiveMatch == null && childName.equals(segment, ignoreCase = true)) {
            caseInsensitiveMatch = child
        }
    }
    return caseInsensitiveMatch
}

internal fun findMatchingChildInfo(
    children: List<SafDirectoryInfo>,
    segment: String,
): SafDirectoryInfo? {
    var caseInsensitiveMatch: SafDirectoryInfo? = null
    for (child in children) {
        val childName = child.displayName ?: continue
        if (childName == segment) {
            return child
        }
        if (caseInsensitiveMatch == null && childName.equals(segment, ignoreCase = true)) {
            caseInsensitiveMatch = child
        }
    }
    return caseInsensitiveMatch
}
