package com.nullcost.core.database

import androidx.room.migration.Migration

/**
 * Explicit Room migration registry.
 * Every schema version increment MUST register a verified [Migration] here and commit its
 * corresponding schema JSON under `core/database/schemas/`.
 */
object NullCostMigrations {
    val ALL: Array<Migration> = emptyArray()

    /**
     * Checks whether [migrations] provide a contiguous forward upgrade path from [fromVersion] to [toVersion].
     */
    fun hasContiguousPath(
        fromVersion: Int,
        toVersion: Int,
        migrations: Array<Migration> = ALL,
    ): Boolean {
        if (fromVersion > toVersion) return false
        if (fromVersion == toVersion) return true

        val byStart = migrations.groupBy { it.startVersion }
        var current = fromVersion
        val visited = HashSet<Int>()
        while (current < toVersion && visited.add(current)) {
            val next = byStart[current]
                ?.filter { it.endVersion in (current + 1)..toVersion }
                ?.maxByOrNull { it.endVersion }
                ?: return false
            current = next.endVersion
        }
        return current == toVersion
    }
}
