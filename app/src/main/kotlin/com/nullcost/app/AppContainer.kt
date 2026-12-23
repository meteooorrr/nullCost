package com.nullcost.app

import android.content.Context
import com.nullcost.core.database.DatabaseContract
import com.nullcost.core.storage.StorageDirectorySpec

/**
 * Pure-Kotlin dependency injection container wired via constructor injection.
 * Keeps multi-module fast-gate compilation fast with zero annotation-processor DI overhead.
 */
class AppContainer(
    @Suppress("UnusedPrivateProperty")
    private val appContext: Context,
) {
    val databaseName: String = DatabaseContract.DATABASE_NAME
    val storageSubdirectories: List<String> = StorageDirectorySpec.REQUIRED_SUBDIRECTORIES
}
