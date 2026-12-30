package com.app.manager.data.manager

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.app.manager.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Installs an APK through the PackageInstaller session API.
 *
 * A session is created, the APK is streamed into it, and a status broadcast receiver turns the
 * commit result into [InstallationResult] values. The first attempt per install runs without the
 * user confirmation dialog where the platform allows it; when the ROM refuses that (some HyperOS
 * builds report their own refusal as an aborted session — issue #63), the bloc retries once with
 * the system confirmation dialog, and silent attempts are dropped for the rest of the process.
 *
 * A per-session watchdog polls [PackageInstaller.getSessionInfo] so a session the system ends
 * without its status broadcast cannot leave an install waiting forever (session flows that die
 * like this are what blocked every later install with "Another install session is already open").
 * While a session runs, a foreground service ([InstallHoldService]) keeps the process alive even
 * if the user leaves the app mid-install.
 */
@Singleton
class RevancedPackageInstaller @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val _installationResults = MutableSharedFlow<InstallationResult>(extraBufferCapacity = 64)
    val installationResults: SharedFlow<InstallationResult> = _installationResults

    private val packageInstaller: PackageInstaller
        get() = context.packageManager.packageInstaller

    /** sessionId → (packageName, silent attempt?) — the status broadcast only carries the id. */
    private val activeSessions = ConcurrentHashMap<Int, SessionInfo>()

    /** Sessions whose stream write was cancelled through [cancelInstallation]. */
    private val cancelledSessionIds = ConcurrentHashMap.newKeySet<Int>()

    /** Sessions whose install currently runs under a foreground hold. */
    private val heldSessions = ConcurrentHashMap.newKeySet<Int>()

    /** Set once the platform has refused a silent session, so the next install stops asking. */
    @Volatile
    private var silentUpdatesRefused = false

    /** Set once the platform has rejected dex metadata, so later installs leave it out. */
    @Volatile
    private var dexMetadataRejected = false

    /** The confirmation dialog a backgrounded session is waiting on, run on the next ON_START. */
    @Volatile
    private var pendingConfirmation: (() -> Unit)? = null

    private val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiveContext: Context, intent: Intent) {
            val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            val session = activeSessions.remove(sessionId)
            if (session == null) {
                Log.w(TAG, "Install status for unknown session $sessionId")
                return
            }
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            Log.i(TAG, "Install session $sessionId (${session.packageName}) finished: status=$status ${message.orEmpty()}")

            when (status) {
                PackageInstaller.STATUS_SUCCESS -> {
                    releaseInstallHold(sessionId)
                    _installationResults.tryEmit(InstallationResult.Success(session.packageName, session.requestId))
                }
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    // The system asks us to show the confirmation dialog; keep the session
                    // mapped so its eventual result still resolves to this package. With the
                    // dialog asked for up front, an abort from here on is the user dismissing it.
                    session.userActionShown = true
                    activeSessions[sessionId] = session
                    showConfirmationDialog(sessionId, session.packageName, intent)
                    _installationResults.tryEmit(InstallationResult.PendingUserAction(session.packageName, session.requestId))
                }
                else -> {
                    releaseInstallHold(sessionId)
                    // A session the system killed mid-flight reports dead/abandoned; the bloc
                    // falls back to the system installer for those.
                    if (message?.contains("INSTALL_FAILED_BAD_DEX_METADATA") == true) {
                        Log.w(TAG, "Dex metadata rejected by the platform — installing without it")
                        dexMetadataRejected = true
                    }
                    // A silent attempt the ROM refused (no dialog was ever shown) is how HyperOS
                    // turns down a silent install (#63) — flag it so the caller retries with the
                    // confirmation dialog, and stop asking for silent sessions this process.
                    val refusedSilent = session.silent && !session.userActionShown &&
                        (status == PackageInstaller.STATUS_FAILURE_ABORTED ||
                            status == PackageInstaller.STATUS_FAILURE_BLOCKED)
                    if (refusedSilent) silentUpdatesRefused = true
                    _installationResults.tryEmit(
                        InstallationResult.Failed(
                            packageName = session.packageName,
                            error = message ?: "Install failed with status $status",
                            statusCode = status,
                            silentInstallRefused = refusedSilent,
                            requestId = session.requestId
                        )
                    )
                }
            }
        }
    }

    init {
        val exported = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ContextCompat.registerReceiver(
            context,
            statusReceiver,
            IntentFilter(ACTION_INSTALL_STATUS),
            if (exported) ContextCompat.RECEIVER_EXPORTED else ContextCompat.RECEIVER_NOT_EXPORTED
        )

        // A dialog asked for while the app was backgrounded is handed over again the moment the
        // app comes back to the foreground — Android drops the activity start otherwise.
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                val onForeground = pendingConfirmation
                if (onForeground != null) {
                    pendingConfirmation = null
                    runCatching { onForeground() }
                }
            }
        })
    }

    /**
     * Start an install session for [packageName] from the APK at [apkFilePath].
     *
     * @param requireUserAction force the system confirmation dialog even where a silent install
     *   would be allowed — used for the retry after a ROM refused the silent attempt (#63).
     * @return true when the session was committed.
     */
    fun installPackage(
        packageName: String,
        apkFilePath: String,
        requireUserAction: Boolean = false,
        requestId: String? = null
    ): Boolean {
        val apkFile = File(apkFilePath)
        if (!apkFile.exists()) {
            _installationResults.tryEmit(
                InstallationResult.Failed(packageName, "APK file does not exist: $apkFilePath", requestId = requestId)
            )
            return false
        }

        return runCatching {
            if (hasActiveSessionFor(packageName)) {
                // A session we still track ourselves may be waiting on its confirmation
                // dialog — refuse to open a second one. A system-side session our map does
                // not know about was left open by a killed process (it survives reboots,
                // so abandoning it here is the only way this package ever installs again).
                val inFlight = activeSessions.values.any { it.packageName == packageName }
                if (inFlight || !abandonSystemSessionsFor(packageName)) {
                    Log.w(TAG, "Install session already open for $packageName — not opening a second one")
                    _installationResults.tryEmit(
                        InstallationResult.Failed(packageName, "Another install session is already open", requestId = requestId)
                    )
                    return false
                }
                Log.i(TAG, "Abandoned stale install session for $packageName — retrying")
            }

            // Pre-checks that avoid opening a session certain to fail. The synthetic messages
            // reuse the platform's own failure names so InstallFailureReason classifies them
            // (and offers uninstall-and-retry) exactly as it would for the real thing.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                installedInfo(packageName)?.let { installed ->
                    val apkVersionCode = runCatching {
                        context.packageManager.getPackageArchiveInfo(apkFilePath, 0)?.longVersionCode
                    }.getOrNull() ?: 0L
                    if (apkVersionCode > 0 && apkVersionCode < installed.longVersionCode) {
                        Log.w(TAG, "Refusing downgrade for $packageName: apk=$apkVersionCode installed=${installed.longVersionCode}")
                        _installationResults.tryEmit(
                            InstallationResult.Failed(
                                packageName,
                                "INSTALL_FAILED_VERSION_DOWNGRADE: the new build is older than the installed one",
                                PackageInstaller.STATUS_FAILURE_INVALID,
                                requestId = requestId
                            )
                        )
                        return false
                    }
                    val apkSignatures = ApkSignatureVerifier.sha256Fingerprints(apkFilePath, context.packageManager)
                    val installedSignatures = ApkSignatureVerifier.installedSha256Fingerprints(packageName, context.packageManager)
                    if (apkSignatures != null && installedSignatures != null &&
                        apkSignatures.none { it in installedSignatures }
                    ) {
                        Log.w(TAG, "Refusing signature-conflict install for $packageName")
                        _installationResults.tryEmit(
                            InstallationResult.Failed(
                                packageName,
                                "INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match the installed build",
                                PackageInstaller.STATUS_FAILURE_CONFLICT,
                                requestId = requestId
                            )
                        )
                        return false
                    }
                }
            }

            // A full volume surfaces as a spurious "There was a problem parsing the package"
            // in the system installer on some ROMs (seen on Samsung One UI, 30-11-2026) —
            // check the session's staging volume up front so the failure classifies as
            // storage instead of sending the user chasing a corrupted APK.
            val apkBytes = apkFile.length()
            val stagingFree = runCatching {
                StatFs(Environment.getDataDirectory().path).availableBytes
            }.getOrDefault(Long.MAX_VALUE)
            if (stagingFree < apkBytes * 2 + MIN_SESSION_MARGIN_BYTES) {
                Log.w(TAG, "Refusing install of $packageName — $stagingFree bytes free, need ~${apkBytes * 2 + MIN_SESSION_MARGIN_BYTES}")
                _installationResults.tryEmit(
                    InstallationResult.Failed(
                        packageName,
                        "INSTALL_FAILED_INSUFFICIENT_STORAGE: $stagingFree bytes free, need ~${apkBytes * 2 + MIN_SESSION_MARGIN_BYTES}",
                        PackageInstaller.STATUS_FAILURE_STORAGE,
                        requestId = requestId
                    )
                )
                return false
            }

            // After one refusal, stop offering silent attempts for the rest of the process —
            // every retry would just cost another wasted session on the same ROM.
            val effectiveRequireUserAction = requireUserAction || silentUpdatesRefused

            // The int-form setRequireUserAction (and its constants) only exist from API 34; on
            // older releases the platform default applies, so the "silent" attempt is simply a
            // normal attempt there.
            val silent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !effectiveRequireUserAction
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                // SessionInfo.appPackageName comes from here, and hasActiveSessionFor /
                // abandonSystemSessionsFor match on it — without it the system only fills the
                // name in when it gets around to parsing the APK, and orphan matching on
                // mySessions silently never works.
                setAppPackageName(packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setOriginatingUid(Process.myUid())
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    // Claim update ownership so the store cannot silently replace the patched
                    // build with its own copy of the app.
                    setRequestUpdateOwnership(true)
                    setRequireUserAction(
                        if (effectiveRequireUserAction) PackageInstaller.SessionParams.USER_ACTION_REQUIRED
                        else PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                    )
                }
            }
            val sessionId = packageInstaller.createSession(params)
            activeSessions[sessionId] = SessionInfo(packageName, silent, requestId)
            startInstallHold(sessionId, packageName)

            try {
                val session = packageInstaller.openSession(sessionId)
                try {
                    session.openWrite(packageName, 0L, apkFile.length()).use { out ->
                        FileInputStream(apkFile).use { input ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                    // A sibling .dm file (when the catalog ships one) is written into the session
                    // so the app installs precompiled, like a store-installed build does.
                    dexMetadataFor(apkFile)?.let { metadata ->
                        runCatching {
                            session.openWrite(DEX_METADATA_NAME, 0L, metadata.size.toLong()).use { out ->
                                out.write(metadata)
                                session.fsync(out)
                            }
                        }.onFailure { Log.w(TAG, "Could not write dex metadata for $packageName", it) }
                    }

                    val statusIntent = Intent(ACTION_INSTALL_STATUS).setPackage(context.packageName)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    val statusSender = PendingIntent.getBroadcast(context, sessionId, statusIntent, flags)
                    session.commit(statusSender.intentSender)
                    Log.i(TAG, "Install session $sessionId committed for $packageName (silent=$silent)")
                    watchSession(sessionId, packageName)
                    true
                } finally {
                    // Releases the local fds only; a committed install keeps running via the
                    // status broadcast.
                    runCatching { session.close() }
                }
            } catch (error: Throwable) {
                // Anything that threw before the commit left the session open on the system
                // side — and this map entry blocking every later install of the package —
                // so abandon it before surfacing the failure.
                runCatching { packageInstaller.abandonSession(sessionId) }
                releaseInstallHold(sessionId)
                activeSessions.remove(sessionId)
                if (cancelledSessionIds.remove(sessionId)) {
                    Log.i(TAG, "Install of $packageName cancelled mid-stream")
                    _installationResults.tryEmit(
                        InstallationResult.Failed(
                            packageName,
                            "Installation cancelled by user",
                            PackageInstaller.STATUS_FAILURE_ABORTED,
                            requestId = requestId
                        )
                    )
                    return false
                }
                throw error
            }
        }.getOrElse { error ->
            Log.e(TAG, "Failed to start install session for $packageName", error)
            _installationResults.tryEmit(
                InstallationResult.Failed(
                    packageName,
                    error.message ?: "Failed to start install session",
                    requestId = requestId
                )
            )
            false
        }
    }

    /** Whether a session we opened is still live for [packageName] (no terminal result yet). */
    fun hasActiveSessionFor(packageName: String): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activeSessions.values.any { it.packageName == packageName } ||
                runCatching {
                    packageInstaller.mySessions.any { info -> info.appPackageName == packageName && info.isActive }
                }.getOrDefault(false)
        } else {
            activeSessions.values.any { it.packageName == packageName }
        }
    }

    /**
     * Abandon sessions left open by a killed process — they would linger forever (they even
     * survive reboots) and every new install of the same package would be refused with
     * "Another install session is already open".
     *
     * [PackageInstaller.mySessions] is already scoped to sessions this installer created, and
     * `appPackageName` is the package being installed — so the only filter needed is "active".
     * Sessions younger than [MIN_ORPHAN_AGE_MS] are kept: the app may have been relaunched
     * while their confirmation dialog is on screen and the user is about to confirm.
     */
    fun abandonOrphanedSessions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val staleBefore = System.currentTimeMillis() - MIN_ORPHAN_AGE_MS
        runCatching {
            packageInstaller.mySessions.forEach { info ->
                if (info.isActive && info.createdMillis < staleBefore) {
                    Log.w(TAG, "Abandoning orphaned install session ${info.sessionId} (${info.appPackageName})")
                    packageInstaller.abandonSession(info.sessionId)
                }
            }
        }.onFailure { Log.e(TAG, "Could not abandon orphaned install sessions", it) }
    }

    /** Abandon every active system-side session we own for [packageName]. @return true when one was abandoned. */
    private fun abandonSystemSessionsFor(packageName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching {
            packageInstaller.mySessions
                .filter { it.appPackageName == packageName && it.isActive }
                .onEach { info ->
                    Log.w(TAG, "Abandoning stale install session ${info.sessionId} for $packageName")
                    packageInstaller.abandonSession(info.sessionId)
                }
                .isNotEmpty()
        }.getOrDefault(false)
    }

    /** Cancel the live session for [packageName]. @return true when a session was cancelled. */
    fun cancelInstallation(packageName: String): Boolean {
        val entry = activeSessions.entries.firstOrNull { it.value.packageName == packageName }
        return if (entry != null) {
            // Marking first so the mid-stream writer reports a cancel instead of an I/O error.
            cancelledSessionIds.add(entry.key)
            runCatching { packageInstaller.abandonSession(entry.key) }
            releaseInstallHold(entry.key)
            activeSessions.remove(entry.key)
            true
        } else {
            abandonSystemSessionsFor(packageName)
        }
    }

    /**
     * Some systems end a session without its status broadcast, which would leave the install
     * waiting for good — and the map entry blocking every later install of the package. Poll the
     * session while it lives; once it is gone, a result that did not arrive within
     * [SESSION_GONE_GRACE] never will, so report the install as ended.
     */
    private fun watchSession(sessionId: Int, packageName: String) {
        watchdogScope.launch {
            val ended = runCatching {
                while (packageInstaller.getSessionInfo(sessionId) != null) {
                    delay(SESSION_WATCH_POLL)
                }
                true
            }.getOrDefault(false)
            if (!ended) return@launch
            delay(SESSION_GONE_GRACE)
            val endedSession = activeSessions.remove(sessionId)
            if (endedSession != null) {
                Log.w(TAG, "Session $sessionId ($packageName) ended without a status broadcast")
                releaseInstallHold(sessionId)
                _installationResults.tryEmit(
                    InstallationResult.Failed(
                        packageName,
                        "Install session ended without a status",
                        PackageInstaller.STATUS_FAILURE_ABORTED, requestId = endedSession.requestId
                    )
                )
            }
        }
    }

    private fun installedInfo(packageName: String) =
        runCatching { context.packageManager.getPackageInfo(packageName, 0) }.getOrNull()

    /** Sibling .dm of the APK (youtube-morphe.apk → youtube-morphe.dm), or null when there is none. */
    private fun dexMetadataFor(apkFile: File): ByteArray? {
        if (dexMetadataRejected) return null
        val candidate = File(apkFile.parent, apkFile.nameWithoutExtension + ".dm")
        if (!candidate.isFile) return null
        return runCatching { candidate.readBytes() }.getOrNull()
    }

    // ---- Foreground hold ----

    private fun startInstallHold(sessionId: Int, packageName: String) {
        heldSessions.add(sessionId)
        runCatching {
            val intent = Intent(context, InstallHoldService::class.java)
                .putExtra(InstallHoldService.EXTRA_PACKAGE, packageName)
            ContextCompat.startForegroundService(context, intent)
        }.onFailure { error ->
            Log.w(TAG, "Could not hold the foreground for the install of $packageName", error)
            heldSessions.remove(sessionId)
        }
    }

    private fun releaseInstallHold(sessionId: Int) {
        if (heldSessions.remove(sessionId) && heldSessions.isEmpty()) {
            runCatching { context.stopService(Intent(context, InstallHoldService::class.java)) }
        }
    }

    // ---- User confirmation ----

    private fun showConfirmationDialog(sessionId: Int, packageName: String, statusIntent: Intent) {
        runCatching {
            val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                statusIntent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                statusIntent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
            } ?: run {
                Log.w(TAG, "Pending user action without a confirmation intent")
                return@runCatching
            }
            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            if (isAppInForeground()) {
                context.startActivity(confirmIntent)
            } else {
                // Android drops an activity started from the background, which is where an
                // install that began on its own usually ends up — offer the dialog as a
                // notification, and hand it over again when the app comes back to the front.
                Log.w(TAG, "Confirmation needed while backgrounded — offering it as a notification")
                notifyPendingConfirmation(sessionId, packageName, confirmIntent)
            }
        }.onFailure { Log.e(TAG, "Could not show install confirmation dialog", it) }
    }

    private fun notifyPendingConfirmation(sessionId: Int, packageName: String, confirmIntent: Intent) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG, "Cannot post the install confirmation — notification permission missing")
                return@runCatching
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_INSTALL,
                        context.getString(R.string.install_notification_channel),
                        NotificationManager.IMPORTANCE_HIGH
                    )
                )
            }
            val tapIntent = PendingIntent.getActivity(
                context,
                sessionId,
                confirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            manager.notify(
                NOTIFICATION_ID_OFFSET + sessionId,
                NotificationCompat.Builder(context, CHANNEL_INSTALL)
                    .setSmallIcon(R.drawable.ic_stat_update)
                    .setContentTitle(context.getString(R.string.install_confirmation_notification_title))
                    .setContentText(context.getString(R.string.install_confirmation_notification_text, packageName))
                    .setContentIntent(tapIntent)
                    .setAutoCancel(true)
                    .build()
            )
            // Tapping the notification is one way back to the dialog; opening the app is the
            // other, and a session waiting on it must not look like an install that stalled.
            pendingConfirmation = {
                runCatching { manager.cancel(NOTIFICATION_ID_OFFSET + sessionId) }
                if (activeSessions.containsKey(sessionId)) runCatching { context.startActivity(confirmIntent) }
            }
        }.onFailure { Log.e(TAG, "Could not post install confirmation notification", it) }
    }

    private fun isAppInForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private data class SessionInfo(val packageName: String, val silent: Boolean, val requestId: String?) {
        /** True once the system asked for (or was given) a user action on this session. */
        var userActionShown = !silent
    }

    private companion object {
        const val TAG = "RevancedPackageInstaller"
        const val ACTION_INSTALL_STATUS = "com.app.manager.INSTALL_SESSION_STATUS"
        const val CHANNEL_INSTALL = "install_status"

        /** The name of the dex metadata in an install session, paired with the base APK by the system. */
        const val DEX_METADATA_NAME = "base.dm"

        /** Sessions older than this at startup count as orphans; younger ones may still be confirmed. */
        const val MIN_ORPHAN_AGE_MS = 5L * 60_000L

        /** Headroom the install session needs on top of the staged + installed copies. */
        const val MIN_SESSION_MARGIN_BYTES = 128L * 1024 * 1024

        /** How often a session awaiting its status is checked for. */
        const val SESSION_WATCH_POLL = 2_000L

        /** How long a vanished session's broadcast may still be late by. */
        const val SESSION_GONE_GRACE = 5_000L

        /** Install-hold/confirmation notification ids are offset so they never collide with other notices. */
        const val NOTIFICATION_ID_OFFSET = 1_000_000
    }
}
