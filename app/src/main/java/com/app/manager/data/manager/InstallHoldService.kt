package com.app.manager.data.manager

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.app.manager.R

/**
 * Foreground service that keeps the process alive for the duration of an install session.
 *
 * Some systems kill the app's process as soon as it leaves the screen — which orphans the live
 * PackageInstaller session (it survives reboots) and blocked every later install of the same
 * package with "Another install session is already open". The installer starts this hold before
 * committing a session and releases it on the session's terminal result.
 */
class InstallHoldService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val packageName = intent?.getStringExtra(EXTRA_PACKAGE) ?: ""
        startForeground(NOTIFICATION_ID, buildNotification(packageName))
        return START_NOT_STICKY
    }

    private fun buildNotification(packageName: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_INSTALL,
                    getString(R.string.install_notification_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val text = if (packageName.isBlank()) {
            getString(R.string.install_hold_notification_title)
        } else {
            getString(R.string.install_hold_notification_text, packageName)
        }
        return NotificationCompat.Builder(this, CHANNEL_INSTALL)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(getString(R.string.install_hold_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val EXTRA_PACKAGE = "package_name"
        const val CHANNEL_INSTALL = "install_status"

        /** One fixed id: the hold replaces itself on every new install. */
        const val NOTIFICATION_ID = 900_001
    }
}
