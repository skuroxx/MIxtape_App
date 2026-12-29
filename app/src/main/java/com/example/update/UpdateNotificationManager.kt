package com.example.update

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/** Posts at most one system notification per genuinely newer stable release without starting a foreground service. */
interface UpdateNotifier {
    fun notifyIfNeeded(release: UpdateRelease, currentVersion: String): Boolean
}

class UpdateNotificationManager(
    private val context: Context,
    private val prefs: UpdatePreferences,
    private val poster: (Notification) -> Unit = { notification ->
        NotificationManagerCompat.from(context.applicationContext).notify(UPDATE_NOTIFICATION_ID, notification)
    },
    private val permissionChecker: (Context) -> Boolean = ::hasPostNotificationPermission
) : UpdateNotifier {

    private val appContext = context.applicationContext

    override fun notifyIfNeeded(release: UpdateRelease, currentVersion: String): Boolean {
        if (!SemVer.isNewerStable(release.versionName, currentVersion)) return false
        if (prefs.lastNotifiedVersion == release.versionName) return false
        if (!permissionChecker(appContext)) return false

        ensureChannel()

        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val viewUpdateIntent = Intent(appContext, MainActivity::class.java).apply {
            action = ACTION_OPEN_UPDATE
            putExtra(EXTRA_OPEN_UPDATE, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val immutableFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openAppPending = PendingIntent.getActivity(appContext, REQUEST_OPEN_APP, openAppIntent, immutableFlags)
        val viewUpdatePending = PendingIntent.getActivity(appContext, REQUEST_VIEW_UPDATE, viewUpdateIntent, immutableFlags)

        val notification = NotificationCompat.Builder(appContext, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mixtape_mark_white)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(appContext.resources, R.drawable.ic_app_logo))
            .setContentTitle("Mixtape update available")
            .setContentText("Version ${release.versionName} is ready to download.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(viewUpdatePending)
            .addAction(0, "Open Mixtape", openAppPending)
            .addAction(0, "View Update", viewUpdatePending)
            .build()

        return runCatching {
            poster(notification)
            prefs.lastNotifiedVersion = release.versionName
            true
        }.getOrDefault(false)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(UPDATE_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            UPDATE_CHANNEL_ID,
            appContext.getString(R.string.update_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = appContext.getString(R.string.update_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val UPDATE_CHANNEL_ID = "mixtape_updates"
        const val UPDATE_NOTIFICATION_ID = 2002
        const val ACTION_OPEN_UPDATE = "com.example.action.OPEN_UPDATE"
        const val EXTRA_OPEN_UPDATE = "extra_open_update"
        private const val REQUEST_OPEN_APP = 2010
        private const val REQUEST_VIEW_UPDATE = 2011

        fun hasPostNotificationPermission(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
    }
}
