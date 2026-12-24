package com.nullcost.core.storage

import android.content.Context
import android.content.SharedPreferences

/**
 * Persisted metadata for the user-authorized SAF root tree (`Documents/NullCost/`).
 */
data class SafDirectoryBinding(
    val treeUriString: String,
    val displayName: String?,
    val boundAtEpochMillis: Long,
) {
    init {
        require(treeUriString.isNotBlank()) { "SAF treeUriString must not be blank." }
        require(boundAtEpochMillis >= 0L) { "boundAtEpochMillis must be non-negative." }
    }
}

/**
 * Local preference store for remembering the user's bound SAF tree URI.
 *
 * Clearing the binding only resets local app metadata on explicit user re-bind and NEVER removes
 * any user files inside the public SAF directory.
 */
interface SafTreeUriStore {
    fun readBinding(): SafDirectoryBinding?

    fun saveBinding(binding: SafDirectoryBinding)

    fun clearBinding()
}

/**
 * [SafTreeUriStore] backed by app-private [SharedPreferences].
 */
class SharedPreferencesSafTreeUriStore(
    private val preferences: SharedPreferences,
) : SafTreeUriStore {
    constructor(
        context: Context,
        preferencesName: String = DEFAULT_PREFERENCES_NAME,
    ) : this(
        preferences = context.applicationContext.getSharedPreferences(
            preferencesName,
            Context.MODE_PRIVATE,
        ),
    )

    override fun readBinding(): SafDirectoryBinding? {
        val treeUriString = preferences.getString(KEY_TREE_URI, null)?.trim()
        if (treeUriString.isNullOrEmpty()) {
            return null
        }
        val displayName = preferences.getString(KEY_DISPLAY_NAME, null)?.trim()?.ifEmpty { null }
        val boundAt = preferences.getLong(KEY_BOUND_AT_EPOCH_MILLIS, 0L).coerceAtLeast(0L)
        return SafDirectoryBinding(
            treeUriString = treeUriString,
            displayName = displayName,
            boundAtEpochMillis = boundAt,
        )
    }

    override fun saveBinding(binding: SafDirectoryBinding) {
        preferences.edit()
            .putString(KEY_TREE_URI, binding.treeUriString.trim())
            .putString(KEY_DISPLAY_NAME, binding.displayName?.trim()?.ifEmpty { null })
            .putLong(KEY_BOUND_AT_EPOCH_MILLIS, binding.boundAtEpochMillis)
            .apply()
    }

    override fun clearBinding() {
        preferences.edit()
            .remove(KEY_TREE_URI)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_BOUND_AT_EPOCH_MILLIS)
            .apply()
    }

    companion object {
        const val DEFAULT_PREFERENCES_NAME: String = "nullcost_saf_storage"
        private const val KEY_TREE_URI: String = "saf_tree_uri"
        private const val KEY_DISPLAY_NAME: String = "saf_display_name"
        private const val KEY_BOUND_AT_EPOCH_MILLIS: String = "saf_bound_at_epoch_millis"
    }
}
