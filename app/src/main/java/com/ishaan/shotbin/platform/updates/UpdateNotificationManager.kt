package com.ishaan.shotbin.platform.updates

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ishaan.shotbin.MainActivity
import com.ishaan.shotbin.R
import com.ishaan.shotbin.data.updates.UpdateInfo

/**
 * Manages the dedicated `ShotBin Updates` notification channel, strictly separated from
 * screenshot decision and retention expiry channels.
 */
class UpdateNotificationManager(
    private val context: Context
) {
    companion object {
        const val CHANNEL_UPDATES = "shotbin_updates"
        const val UPDATE_NOTIFICATION_ID = 9_950
        const val EXTRA_OPEN_UPDATE_DETAILS = "extra_open_update_details"
    }

    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_UPDATES,
            context.getString(R.string.notif_channel_updates_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_updates_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
    }

    /**
     * Posts a concise update notification if notification permission is granted.
     * Returns `true` when the notification was posted, `false` when permission is missing
     * or posting was suppressed.
     */
    fun showUpdateAvailableNotification(update: UpdateInfo): Boolean {
        if (!hasNotificationPermission()) return false
        ensureChannel()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_UPDATE_DETAILS, true)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_shotbin_notification)
            .setContentTitle("ShotBin v${update.normalizedVersion} available")
            .setContentText("A new version is ready to download. Tap to see what's new.")
            .setContentIntent(contentPending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .build()

        return runCatching {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }

    fun cancelUpdateNotification() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(UPDATE_NOTIFICATION_ID)
        }
    }
}
