package com.app.manager.presentation.bloc

import com.app.manager.domain.model.AppConfig
import com.app.manager.domain.model.AppStatus

/**
 * Represents all possible events that can occur in the app
 */
sealed class AppEvent {
    data object LoadApps : AppEvent()
    data object RefreshApps : AppEvent()
    
    // New improved UX events
    data object LoadAppsFromCacheFirst : AppEvent()
    data object BackgroundRefreshApps : AppEvent()
    data class UpdateSingleApp(val app: com.app.manager.domain.model.RevancedApp) : AppEvent()
    
    /** @param entryKey identifies the catalog entry (stable/dev share a packageName) — see [com.app.manager.domain.model.RevancedApp.entryKey]. */
    data class DownloadApp(val packageName: String, val downloadUrl: String, val entryKey: String? = null) : AppEvent()
    data class InstallApp(val packageName: String, val apkFilePath: String) : AppEvent()
    data class UninstallApp(val packageName: String) : AppEvent()
    /** Proceed with a MicroG uninstall after the dependent-apps warning was confirmed. */
    data class ConfirmUninstallMicroG(val packageName: String) : AppEvent()
    /** Opens the reinstall options dialog — install over, or uninstall then auto-reinstall. */
    data class ShowReinstallConfirmation(val packageName: String, val entryKey: String? = null) : AppEvent()
    data class ReinstallApp(val packageName: String, val entryKey: String? = null) : AppEvent()
    /** Reinstall without uninstalling — the new build installs straight over the app, keeping its data. */
    data class ReinstallOver(val packageName: String, val entryKey: String? = null) : AppEvent()
    /** Fetch the latest SAI fork release and install it as the replacement installer. */
    data object DownloadSaiInstaller : AppEvent()
    /** Refresh the installed SAI version shown in the Settings plugin section. */
    data object LoadSaiStatus : AppEvent()
    /** Query the fork's latest GitHub release for the Settings plugin section. */
    data object SaiCheckUpdate : AppEvent()
    /** Open the battery-optimization screen for microG (HyperOS 3 suspends it otherwise). */
    data class OpenMicrogBatterySettings(val packageName: String) : AppEvent()
    data class OpenApp(val packageName: String) : AppEvent()
    data class UpdateAppProgress(val packageName: String, val progress: Float) : AppEvent()
    data class UpdateAppStatus(val packageName: String, val status: AppStatus) : AppEvent()
    data class ShowError(val message: String) : AppEvent()
    
    // New events for improved flow
    data class RetryInstallation(val packageName: String, val apkFilePath: String, val shouldUninstallFirst: Boolean = false) : AppEvent()
    /** @param entryKey identifies the catalog entry being cancelled — see [com.app.manager.domain.model.RevancedApp.entryKey]. */
    data class CancelDownload(val packageName: String, val entryKey: String? = null) : AppEvent()
    data class ConfirmUninstallBeforeReinstall(val packageName: String, val apkFilePath: String) : AppEvent()
    data class ShowConfirmationDialog(val title: String, val message: String, val onConfirm: AppEvent, val onCancel: AppEvent? = null) : AppEvent()
    data object DismissDialog : AppEvent()
    data class DismissDialogAndUpdateStatus(val packageName: String, val status: AppStatus) : AppEvent()

    data class DownloadCompleted(val packageName: String, val filePath: String) : AppEvent()
    data class DownloadFailed(val packageName: String, val error: String) : AppEvent()
    data class InstallationCompleted(val packageName: String, val success: Boolean) : AppEvent()
    
    // Concurrent downloads events - simplified for auto-install
    data class AutoInstallAllCompleted(
        val completedPackages: List<String>,
        val completedNames: List<String>, 
        val completedPaths: List<String>,
        val failedPackages: List<String>,
        val failedNames: List<String>,
        val failedErrors: List<String>
    ) : AppEvent()
    
    // Configuration events
    data object ShowLogsDialog : AppEvent()
    /** User confirmed the first-run MicroG suggestion; [apps] are the entries to download. */
    data class ConfirmMicroGSuggestion(val apps: List<com.app.manager.domain.model.RevancedApp>) : AppEvent()
    data object ClearLogs : AppEvent()
    data class SaveConfiguration(val config: AppConfig) : AppEvent()
    data class UpdateCompactMode(val enabled: Boolean) : AppEvent()
    data object LoadConfiguration : AppEvent()
    
    // Favorites
    data class ToggleFavorite(val packageName: String) : AppEvent()

    // Vendor & beta events (V2)
    data class ToggleShowBeta(val enabled: Boolean) : AppEvent()
    data object ClearDownloadCache : AppEvent()
    
    // Search events
    data class SearchApps(val query: String) : AppEvent()
    data object ClearSearch : AppEvent()

    // Filter events
    data class SetFilter(val filter: AppFilterOption) : AppEvent()
    data class SetSort(val sort: AppSortOption) : AppEvent()

    // Update-all & update prompt
    /** Download (then sequentially install) every app that has an update available. */
    data object UpdateAll : AppEvent()
    /** Install the apps ticked in the update prompt. */
    data class InstallSelectedUpdates(val apps: List<com.app.manager.domain.model.RevancedApp>) : AppEvent()
    data object SkipUpdatePromptToday : AppEvent()
    data object TurnOffUpdatePrompt : AppEvent()
}
