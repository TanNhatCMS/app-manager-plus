package com.app.manager.data.manager

import java.util.UUID

/** Native callbacks belong to one request, not just a package that may already be installing again. */
sealed class InstallationResult {
    abstract val packageName: String
    abstract val requestId: String?
    data class Success(override val packageName: String, override val requestId: String? = null) : InstallationResult()
    data class Failed(
        override val packageName: String,
        val error: String,
        val statusCode: Int = -1,
        val silentInstallRefused: Boolean = false,
        override val requestId: String? = null
    ) : InstallationResult()
    data class PendingUserAction(override val packageName: String, override val requestId: String? = null) : InstallationResult()
}

data class NativeInstallRequest(val packageName: String, val id: String = UUID.randomUUID().toString()) {
    fun accepts(result: InstallationResult): Boolean =
        result.packageName == packageName && result.requestId == id
}
