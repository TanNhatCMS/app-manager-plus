package com.app.manager.presentation.bloc

import com.app.manager.domain.model.AppConfig
import com.app.manager.domain.model.AppStatus
import com.app.manager.domain.model.RevancedApp

/**
 * Represents the different states of the main app screen
 */
sealed class AppState {
    data object Loading : AppState()
    data class Success(
        val apps: List<RevancedApp>,
        val searchQuery: String = "",
        val filterOption: AppFilterOption = AppFilterOption.ALL,
        val sortOption: AppSortOption = AppSortOption.CATALOG,
        val dialogState: DialogState? = null,
        val config: AppConfig = AppConfig(),
        val logs: List<AppLogEntry> = emptyList(),
        val favorites: Set<String> = emptySet(),
        val saiStatus: SaiStatus = SaiStatus()
    ) : AppState() {
        /**
         * Returns filtered and sorted apps based on search query, active filter option,
         * favorites and sort option.
         */
        val filteredApps: List<RevancedApp>
            get() {
                val searched = if (searchQuery.isBlank()) apps else apps.filter { app ->
                    app.title.contains(searchQuery, ignoreCase = true) ||
                    app.packageName.contains(searchQuery, ignoreCase = true)
                }
                val filtered = when (filterOption) {
                    AppFilterOption.ALL -> searched
                    AppFilterOption.INSTALLED -> searched.filter {
                        it.status != AppStatus.NOT_INSTALLED && it.status != AppStatus.UNKNOWN
                    }
                    AppFilterOption.NOT_INSTALLED -> searched.filter {
                        it.status == AppStatus.NOT_INSTALLED
                    }
                    AppFilterOption.UPDATES_AVAILABLE -> searched.filter {
                        it.status == AppStatus.UPDATE_AVAILABLE
                    }
                    AppFilterOption.FAVORITES -> searched.filter {
                        it.packageName in favorites
                    }
                }
                return when (sortOption) {
                    AppSortOption.CATALOG -> filtered
                    AppSortOption.RECENTLY_UPDATED -> filtered.sortedByDescending { it.updatedAt ?: 0L }
                    AppSortOption.NAME_ASC -> filtered.sortedBy { it.title.lowercase() }
                }
            }
    }
    data class Error(
        val message: String, 
        val dialogState: DialogState? = null,
        val config: AppConfig = AppConfig(),
        val logs: List<AppLogEntry> = emptyList(),
        val saiStatus: SaiStatus = SaiStatus()
    ) : AppState()
}

/**
 * SAI fork plugin status for the Settings "Plugin SAI" section: what is installed on the
 * device, what the fork's latest release is, and the live download progress when the
 * plugin APK is being fetched.
 */
data class SaiStatus(
    val installedVersion: String? = null,
    val latestVersion: String? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f
)

data class AppLogEntry(
    val timestamp: String,
    val level: String,
    val message: String
)

/**
 * Represents dialog states for confirmations
 */
sealed class DialogState {
    data class Confirmation(
        val title: String,
        val message: String,
        val onConfirmAction: () -> Unit,
        val onCancelAction: (() -> Unit)? = null
    ) : DialogState()

    /** "Cài lại" choices: install the new build over the existing app, or uninstall first. */
    data class ReinstallOptions(
        val title: String,
        val message: String,
        val onInstallOver: () -> Unit,
        val onUninstallThenReinstall: () -> Unit,
        val onDismiss: () -> Unit
    ) : DialogState()
    
    data class Progress(
        val title: String,
        val message: String,
        val progress: Float? = null
    ) : DialogState()

    data class Logs(
        val logs: List<AppLogEntry>,
        val onClear: () -> Unit,
        val onClose: () -> Unit
    ) : DialogState()

    /** First-run suggestion popup (e.g. install MicroG for apps that need it). */
    data class Suggestions(
        val apps: List<RevancedApp>,
        val onConfirm: (List<RevancedApp>) -> Unit,
        val onDismiss: () -> Unit
    ) : DialogState()

    /** "N updates available" prompt shown once per session on launch (respects daily snooze). */
    data class UpdatePrompt(
        val apps: List<RevancedApp>,
        val onInstallSelected: (List<RevancedApp>) -> Unit,
        val onSkipToday: () -> Unit,
        val onTurnOff: () -> Unit,
        val onDismiss: () -> Unit
    ) : DialogState()
}

/**
 * Represents individual app states for UI updates
 */
data class AppUiState(
    val app: RevancedApp,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)
