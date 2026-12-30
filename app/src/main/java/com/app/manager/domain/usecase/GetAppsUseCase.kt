package com.app.manager.domain.usecase

import com.app.manager.core.common.PatchUpdate
import com.app.manager.core.common.AppChannels
import com.app.manager.core.common.Result
import com.app.manager.core.common.VersionComparator
import com.app.manager.core.common.InstalledBuildStore
import com.app.manager.data.local.preferences.PreferencesManager
import com.app.manager.data.manager.AppManager
import com.app.manager.domain.model.AppStatus
import com.app.manager.domain.model.RevancedApp
import com.app.manager.domain.repository.AppRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Use case for getting and sorting ReVanced apps
 * Implements business logic for app retrieval and status determination
 */
class GetAppsUseCase @Inject constructor(
    private val appRepository: AppRepository,
    private val appManager: AppManager,
    private val installedBuildStore: InstalledBuildStore,
    private val preferencesManager: PreferencesManager
) {

    /**
     * Get apps with proper sorting and status checking
     * @param forceRefresh Whether to force refresh from network
     * @return Flow of Result containing sorted list of apps
     */
    operator fun invoke(forceRefresh: Boolean = false): Flow<Result<List<RevancedApp>>> {
        return appRepository.getApps(forceRefresh).map { result ->
            when (result) {
                is Result.Success -> {
                    val patchUpdatesEnabled = runCatching {
                        preferencesManager.getAppConfig().patchUpdatesEnabled
                    }.getOrDefault(true)
                    val sortedApps = result.data
                        .map { app -> determineAppStatus(app, patchUpdatesEnabled) }
                        .sortedWith(
                            compareBy<RevancedApp> { app ->
                                // Primary sort: installed apps first
                                when (app.status) {
                                    AppStatus.UP_TO_DATE,
                                    AppStatus.OTHER_CHANNEL,
                                    AppStatus.INSTALLED_NEWER,
                                    AppStatus.UPDATE_AVAILABLE -> 0
                                    else -> 1
                                }
                            }.thenBy { app ->
                                // Secondary sort: by index within each group
                                app.index
                            }
                        )
                    Result.Success(sortedApps)
                }
                is Result.Error -> result
                is Result.Loading -> result
            }
        }
    }

    /**
     * Determine the status of an app and mark patch-only updates.
     *
     * The versionName is compared against the catalog's versionName — the versionCode is useless
     * for this: some catalog entries publish versionCode 2147483647 so no installed code can
     * match, which used to keep every such app stuck on UPDATE_AVAILABLE.
     *
     * A same-versionName entry can still be an update when its provider rebuilt the app with
     * newer patches only ([PatchUpdate]); the settings switch turns that detection off.
     */
    suspend fun determineAppStatus(
        app: RevancedApp,
        patchUpdatesEnabled: Boolean = runCatching {
            preferencesManager.getAppConfig().patchUpdatesEnabled
        }.getOrDefault(true)
    ): RevancedApp {
        val installed = appManager.getInstalledVersionName(app.packageName) ?: return app.copy(
            status = AppStatus.NOT_INSTALLED, currentVersion = null, installedPatchVersion = null, installedChannel = null, isPatchUpdate = false
        )
        val installedTime = appManager.getInstalledLastUpdateTime(app.packageName) ?: 0L
        val record = installedBuildStore.findCurrentForPackage(app.packageName)?.second
        val installedPatch = if (app.patchVersion != null) {
            appManager.getInstalledPatchVersion(app.packageName) ?: record?.takeIf {
                it.versionName == installed && installedTime > 0 && it.lastUpdateTime == installedTime
            }?.patchVersion
        } else null
        val installedChannel = AppChannels.installedChannel(app, installed, installedPatch, record, installedTime)
        val enriched = app.copy(currentVersion = installed, installedPatchVersion = installedPatch, installedChannel = installedChannel)
        val cmp = VersionComparator.compare(installed, app.latestVersionName)
        val (status, isPatchUpdate) = when {
            AppChannels.isOtherChannel(enriched, installedChannel) -> AppStatus.OTHER_CHANNEL to false
            cmp > 0 -> AppStatus.INSTALLED_NEWER to false
            cmp == 0 -> {
                if (installedPatch != null && app.patchVersion != null &&
                    VersionComparator.compare(installedPatch, app.patchVersion) > 0
                ) {
                    AppStatus.INSTALLED_NEWER to false
                } else if (!patchUpdatesEnabled) {
                    AppStatus.UP_TO_DATE to false
                } else {
                    val patchNewer = PatchUpdate.hasNewerPatch(
                        app = enriched,
                        record = record,
                        installedLastUpdateTime = installedTime
                    )
                    (if (patchNewer) AppStatus.UPDATE_AVAILABLE else AppStatus.UP_TO_DATE) to patchNewer
                }
            }
            else -> AppStatus.UPDATE_AVAILABLE to false
        }
        return enriched.copy(status = status, isPatchUpdate = isPatchUpdate)
    }
}
