package com.app.manager.data.manager

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private data class PatchCache(val updatedAt: Long, val paths: List<String>, val version: String?)
    private val patchVersions = java.util.concurrent.ConcurrentHashMap<String, PatchCache>()

    suspend fun getInstalledPatchVersion(packageName: String): String? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val info = runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }.getOrNull() ?: return@withContext null
            val app = info.applicationInfo ?: return@withContext null
            val paths = listOfNotNull(app.sourceDir) + app.splitSourceDirs.orEmpty()
            val cached = patchVersions[packageName]
            if (cached != null && cached.updatedAt == info.lastUpdateTime && cached.paths == paths) {
                return@withContext cached.version
            }
            val version = com.app.manager.core.common.InstalledPatchReader.read(paths)
            patchVersions[packageName] = PatchCache(info.lastUpdateTime, paths, version)
            version
        }

    fun isAppInstalled(packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
        }.isSuccess
    }

    fun getInstalledVersion(packageName: String): String? {
        return runCatching {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode.toString()
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionName ?: "0"
            }
        }.getOrNull()
    }

    /**
     * The installed app's human-readable versionName (e.g. "19.16.39"). This is the value the
     * catalog's `versionName` is compared against — the versionCode is useless for that because
     * some catalog entries publish `versionCode: 2147483647` so no installed code can beat it.
     */
    fun getInstalledVersionName(packageName: String): String? {
        return runCatching {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            packageInfo.versionName
        }.getOrNull()
    }

    /**
     * When the installed APK was last touched by *any* installer (epoch millis, 0 when unknown).
     * The patch-update check uses it to retire install records written by this manager and to
     * date installs that predate the records.
     */
    fun getInstalledLastUpdateTime(packageName: String): Long? {
        return runCatching {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            packageInfo.lastUpdateTime
        }.getOrNull()
    }

    fun openApp(packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun uninstallApp(packageName: String): Boolean {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

