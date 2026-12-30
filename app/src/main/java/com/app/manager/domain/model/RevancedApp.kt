package com.app.manager.domain.model

/**
 * Domain model representing a ReVanced application
 */
data class RevancedApp(
    val packageName: String,
    val title: String,
    // Thay thế latestVersion bằng versionCode và thêm versionName
    val latestVersionCode: Long, // Sử dụng Long cho VersionCode lớn
    val latestVersionName: String, // Tên phiên bản (e.g., "1.0.0", "21.13.163")
    val currentVersion: String?, // Giữ nguyên currentVersion (tên phiên bản cài đặt)
    val description: String,
    val iconUrl: String,
    val downloadUrl: String,
    val requiresMicroG: Boolean,
    val index: Int, // Giữ lại index nếu cần sắp xếp (hoặc xóa nếu bạn muốn xóa nó)
    val status: AppStatus,
    val downloadProgress: Float = 0f,
    val vendor: String? = null,       // "morphe" | null (manager/app chung)
    val channel: String? = null,      // "stable" | "beta"
    val variant: String? = null,      // microg variant: "standard" | "hw"
    val variantLabel: String? = null, // nhãn hiển thị cho variant
    /** Epoch millis the catalog build was published — drives the "Recent" sort and the
     *  patch-only update check. Null when the catalog does not publish a date. */
    val updatedAt: Long? = null,
    /** Patches version of this catalog build (e.g. "1.40.0"), when the provider publishes one. */
    val patchVersion: String? = null,
    /** True when this entry's update is patches-only (same app versionName, newer patches). */
    val isPatchUpdate: Boolean = false,
    /** Non-null when the entry tracks a GitHub repository's Latest/Pre-release build
     *  (`"source": "github-releases"` in the catalog); the repository resolves it at load time. */
    val githubRepo: String? = null,
    /** For [githubRepo] entries: track the newest pre-release instead of the newest stable. */
    val githubPrerelease: Boolean = false,
    /** For [githubRepo] entries: prefer the launcher-icon-hidden variant of the build. */
    val githubAssetNoicon: Boolean = false,
    /** Expected SHA-256 fingerprint of the build's signing certificate (colon-separated hex).
     *  Non-null → the downloaded APK is verified against it before installing. */
    val signingSha256: String? = null,
    /** Exact MicroG package required by this build, when declared by the catalog. */
    val microgPackageName: String? = null,
    /** Patch bundle version read from the installed APK (not the catalog). */
    val installedPatchVersion: String? = null,
    /** Actual APK asset chosen for this device, null for non-variant catalog entries. */
    val downloadAbi: String? = null,
    val downloadSizeBytes: Long? = null,
    /** Channel of the build actually installed on the device. */
    val installedChannel: String? = null
) {
    val requiredMicrogPackage: String?
        get() = MicrogPackages.requiredPackage(requiresMicroG, microgPackageName, vendor, patchVersion)

    /**
     * Unique per-catalog-entry identity. Entries can share a packageName (the stable and dev
     * builds of one app) — download state, progress and files must be keyed by this, not by
     * packageName, or both cards light up and one download cancels the other.
     */
    val entryKey: String
        get() = "$packageName#${channel ?: ""}#$index"
}

/**
 * Enum representing the installation status of an app
 */
enum class AppStatus {
    NOT_INSTALLED,
    UP_TO_DATE,
    /** The device runs a build newer than this entry's latest (typically a sibling channel's build). */
    INSTALLED_NEWER,
    /** Another release channel is installed; switching is an explicit action, not an update. */
    OTHER_CHANNEL,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    INSTALLING,
    UNINSTALLING,
    READY_TO_INSTALL,
    UNKNOWN
}

/**
 * Data class for app download information
 */
data class AppDownload(
    val packageName: String,
    val url: String,
    val filePath: String? = null,
    val progress: Float = 0f,
    val isComplete: Boolean = false
)
