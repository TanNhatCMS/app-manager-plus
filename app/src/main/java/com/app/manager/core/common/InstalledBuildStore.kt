package com.app.manager.core.common

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What this manager installed for one catalog entry: written when its own install succeeds, so the
 * patch version and the source channel of the build on the device are known exactly rather than
 * guessed (see [PatchUpdate]).
 *
 * Keyed by the catalog entry's key, not the package name — stable and dev entries of one app share
 * a package but track different builds, and both records can coexist for one device. Only trusted
 * while [versionName] and [lastUpdateTime] still match the installed package — any other install
 * (a browser download, another store) changes lastUpdateTime and retires it.
 */
@Serializable
data class InstalledBuildRecord(
    val packageName: String,
    val channel: String? = null,
    val versionName: String,
    val patchVersion: String? = null,
    val lastUpdateTime: Long
)

@Singleton
class InstalledBuildStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = HashMap<String, InstalledBuildRecord?>()

    fun get(entryKey: String): InstalledBuildRecord? {
        if (cache.containsKey(entryKey)) return cache[entryKey]
        val record = prefs.getString(entryKey, null)?.let { raw ->
            runCatching { json.decodeFromString<InstalledBuildRecord>(raw) }.getOrNull()
        }
        cache[entryKey] = record
        return record
    }

    fun put(entryKey: String, record: InstalledBuildRecord) {
        cache[entryKey] = record
        prefs.edit().putString(entryKey, json.encodeToString(InstalledBuildRecord.serializer(), record)).apply()
    }

    fun remove(entryKey: String) {
        cache[entryKey] = null
        prefs.edit().remove(entryKey).apply()
    }

    /** Drop every record of [packageName] — the package was uninstalled, so nothing stays attributed. */
    fun removeForPackage(packageName: String) {
        val keys = prefs.all.keys.filter { key ->
            decode(key)?.packageName == packageName || cache[key]?.packageName == packageName
        }
        keys.forEach { remove(it) }
    }

    /**
     * The record that describes what is actually installed for [packageName]: the entry whose
     * install wrote the newest record, i.e. the channel the current build came from.
     */
    fun findCurrentForPackage(packageName: String): Pair<String, InstalledBuildRecord>? {
        val records = prefs.all.keys.mapNotNull { key ->
            decode(key)?.let { key to it } ?: cache[key]?.let { key to it }
        }.filter { it.second.packageName == packageName }

        return records.maxByOrNull { it.second.lastUpdateTime }
    }

    private fun decode(key: String): InstalledBuildRecord? {
        return prefs.getString(key, null)?.let { raw ->
            runCatching { json.decodeFromString<InstalledBuildRecord>(raw) }.getOrNull()
        }
    }

    private companion object {
        const val PREFS_NAME = "installed_builds"
    }
}
