package com.app.manager.core.common

import com.app.manager.domain.model.RevancedApp

/** Stable and prerelease builds sharing a package are separate update channels. */
object AppChannels {
    private val prerelease = Regex("""(?i)(?:^|[-._\s])(?:dev|beta|alpha|rc|preview|pre(?:release)?)(?=$|[-._+\s]|\d)""")
    private val stable = Regex("""(?i)^v?\d+(?:\.\d+)*(?:[-._]?(?:stable|release))?$""")

    private fun normalize(channel: String?): String? = when (channel?.lowercase()) {
        "stable" -> "stable"
        "beta", "dev", "alpha", "rc", "preview" -> "beta"
        else -> null
    }
    private fun versionChannel(version: String?): String? = when {
        version.isNullOrBlank() -> null
        prerelease.containsMatchIn(version) -> "beta"
        stable.matches(version.trim()) -> "stable"
        else -> null
    }

    fun installedChannel(
        app: RevancedApp,
        installedVersion: String,
        installedPatchVersion: String?,
        record: InstalledBuildRecord? = null,
        installedLastUpdateTime: Long = 0L
    ): String? {
        val target = normalize(app.channel) ?: return null
        val apk = versionChannel(installedVersion)
        val patch = versionChannel(installedPatchVersion)
        val catalogApk = versionChannel(app.latestVersionName)
        val catalogPatch = versionChannel(app.patchVersion)
        // A version embedded in the actual APK is stronger than a historical record.
        if (apk == "beta" || patch == "beta") return "beta"
        if ((apk == "stable" && catalogApk == "beta") ||
            (patch == "stable" && catalogPatch == "beta")) return "stable"
        val provenRecord = record?.takeIf {
            it.packageName == app.packageName && it.versionName == installedVersion &&
                installedLastUpdateTime > 0 && it.lastUpdateTime == installedLastUpdateTime
        }
        normalize(provenRecord?.channel)?.let { return it }
        if (target == "stable" && ((apk == "stable" && catalogApk == "stable") ||
            (patch == "stable" && catalogPatch == "stable"))) return "stable"
        return null
    }

    /** Package identity is for installed state; transient download/install identity is the entry. */
    fun matchesEntry(app: RevancedApp, packageName: String, entryKey: String?, requireEntryKey: Boolean): Boolean {
        if (app.packageName != packageName) return false
        if (entryKey == null || entryKey == packageName) return !requireEntryKey
        return app.entryKey == entryKey
    }

    fun isOtherChannel(app: RevancedApp, installedChannel: String?): Boolean {
        val target = normalize(app.channel) ?: return false
        // Never auto-upgrade an unconfirmed installed build to prerelease.
        val installed = normalize(installedChannel) ?: return target == "beta"
        return target != installed
    }
}
