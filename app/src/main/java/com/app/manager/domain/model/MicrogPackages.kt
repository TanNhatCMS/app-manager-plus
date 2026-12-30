package com.app.manager.domain.model

import com.app.manager.core.common.VersionComparator

/** MicroG 8 is a separate Android package, never an update to the 7.x package. */
object MicrogPackages {
    const val LEGACY = "app.revanced.android.gms"
    const val MORPHE = "app.morphe.android.gms"
    val ALL = setOf(LEGACY, MORPHE)

    fun missing(isInstalled: (String) -> Boolean): Set<String> =
        ALL.filterNot(isInstalled).toSet()

    /** The upstream release stream changed package identity at major version 8. */
    fun forRelease(tag: String): String? {
        val major = tag.trimStart('v', 'V').substringBefore('.').toIntOrNull() ?: return null
        return if (major >= 8) MORPHE else LEGACY
    }

    /**
     * Older catalogs only had requiresMicroG. The official Morphe patch switched at
     * 2.8.0-dev.5; third-party builds remain legacy unless their catalog declares otherwise.
     */
    fun requiredPackage(requires: Boolean, explicit: String?, vendor: String?, patchVersion: String?): String? {
        if (!requires) return null
        if (!explicit.isNullOrBlank()) return explicit
        val version = patchVersion?.trimStart('v', 'V')
        return if (vendor == "morphe" && !version.isNullOrBlank() &&
            version.first().isDigit() &&
            VersionComparator.compare(version, "2.8.0-dev.5") >= 0
        ) MORPHE else LEGACY
    }
}
