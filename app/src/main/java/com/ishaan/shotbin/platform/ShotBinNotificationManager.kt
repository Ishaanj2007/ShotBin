package com.ishaan.shotbin.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.core.net.toUri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ishaan.shotbin.MainActivity
import com.ishaan.shotbin.R
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.domain.NotificationCleaner

sealed interface NotificationDeliveryResult {
    data object Posted : NotificationDeliveryResult
    data object PermissionDenied : NotificationDeliveryResult
    data object NotificationsDisabled : NotificationDeliveryResult
    data object ChannelDisabled : NotificationDeliveryResult
    data class Failed(val reason: String) : NotificationDeliveryResult
}

class ShotBinNotificationManager(
    private val context: Context,
    private val permissionCheck: (() -> Boolean)? = null,
    private val notificationsEnabledCheck: (() -> Boolean)? = null,
    private val channelEnabledCheck: ((String) -> Boolean)? = null,
    private val notifyPoster: ((Int, android.app.Notification) -> Unit)? = null
) : NotificationCleaner {

    companion object {
        const val CHANNEL_ALERTS = "shotbin_screenshot_alerts"
        const val CHANNEL_EXPIRY = "shotbin_expiry_alerts"
        const val CHANNEL_MONITORING = "shotbin_monitoring_service"

        const val MONITORING_NOTIFICATION_ID = 9_901

        const val EXTRA_MEDIA_ID = "extra_media_id"
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_OPEN_TIMER_ID = "extra_open_timer_id"
        const val EXTRA_REQUEST_DELETE_ID = "extra_request_delete_id"

        const val TAB_PENDING = "pending"
        const val TAB_DELETED = "deleted"
        const val TAB_KEPT = "kept"

        const val TAB_INBOX = "inbox"
        const val TAB_TRASH = "trash"
        const val TAB_SAVED = "saved"

        private const val RETENTION_BATCH_NOTIFICATION_ID = 9_900
    }

    fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.notif_channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_alerts_desc)
            enableVibration(false)
        }

        val expiryChannel = NotificationChannel(
            CHANNEL_EXPIRY,
            context.getString(R.string.notif_channel_expiry_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_expiry_desc)
        }

        val monitoringChannel = NotificationChannel(
            CHANNEL_MONITORING,
            context.getString(R.string.notif_channel_monitoring_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_monitoring_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        manager.createNotificationChannel(alertsChannel)
        manager.createNotificationChannel(expiryChannel)
        manager.createNotificationChannel(monitoringChannel)
    }

    fun buildMonitoringNotification(): android.app.Notification {
        ensureChannels()
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            MONITORING_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(context, ScreenshotMonitoringService::class.java).apply {
            action = ScreenshotMonitoringService.ACTION_STOP_MONITORING
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            MONITORING_NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_MONITORING)
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle("ShotBin is monitoring screenshots")
            .setContentText("New screenshots are detected automatically so you can manage their expiry.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("New screenshots are detected automatically so you can manage their expiry.")
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppPendingIntent)
            .addAction(0, "Stop monitoring", stopPendingIntent)
            .build()
    }

    fun hasNotificationPermission(): Boolean {
        permissionCheck?.let { return runCatching { it() }.getOrDefault(false) }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun areNotificationsEnabled(): Boolean {
        notificationsEnabledCheck?.let { return runCatching { it() }.getOrDefault(false) }
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
    }

    fun isChannelEnabled(channelId: String): Boolean {
        channelEnabledCheck?.let { return runCatching { it(channelId) }.getOrDefault(false) }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val channel = manager.getNotificationChannel(channelId) ?: return true
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun showDecisionNotification(
        entity: ScreenshotEntity,
        defaultTimerMillis: Long
    ): NotificationDeliveryResult {
        if (!hasNotificationPermission()) {
            return NotificationDeliveryResult.PermissionDenied
        }
        if (!areNotificationsEnabled()) {
            return NotificationDeliveryResult.NotificationsDisabled
        }
        ensureChannels()
        if (!isChannelEnabled(CHANNEL_ALERTS)) {
            return NotificationDeliveryResult.ChannelDisabled
        }

        val notifId = notificationIdFor(entity.mediaStoreId)
        val thumbnail = loadThumbnail(entity.contentUri)

        val (title, subtitle) = when (entity.lifecycleState) {
            LifecycleState.KEPT -> {
                "Screenshot saved" to "Protected from scheduled cleanup · Set a timer or delete anytime"
            }
            LifecycleState.TIMED -> {
                val label = entity.timerDurationMillis?.let { TimerPresets.formatDuration(it) } ?: "Timed"
                "Scheduled for cleanup in $label" to "Dismiss notification to save permanently"
            }
            else -> {
                "New screenshot in Inbox" to "Save, delete, or schedule cleanup · Dismiss to save"
            }
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(
                EXTRA_OPEN_TAB,
                if (entity.lifecycleState == LifecycleState.KEPT) TAB_KEPT else TAB_PENDING
            )
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId + 1,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Confirmed product decision: manually dismissing a ShotBin notification permanently Keeps it.
        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_NOTIFICATION_DISMISSED
            putExtra(EXTRA_MEDIA_ID, entity.mediaStoreId)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val keepIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_KEEP
            putExtra(EXTRA_MEDIA_ID, entity.mediaStoreId)
        }
        val keepPending = PendingIntent.getBroadcast(
            context,
            notifId + 3,
            keepIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timerIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_TIMER_ID, entity.mediaStoreId)
        }
        val timerPending = PendingIntent.getActivity(
            context,
            notifId + 4,
            timerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val deleteIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MOVE_TO_DELETED
            putExtra(EXTRA_MEDIA_ID, entity.mediaStoreId)
        }
        val deletePending = PendingIntent.getBroadcast(
            context,
            notifId + 5,
            deleteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentPending)
            .setDeleteIntent(dismissPending)
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(0, context.getString(R.string.action_keep), keepPending)
            .addAction(0, context.getString(R.string.action_change_timer), timerPending)
            .addAction(0, context.getString(R.string.action_delete), deletePending)

        if (thumbnail != null) {
            builder.setLargeIcon(thumbnail)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(thumbnail)
                    .bigLargeIcon(null as Bitmap?)
                    .setSummaryText(subtitle)
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
        }

        // Quick-apply default timer action when already auto-kept from 5s timeout
        if (entity.lifecycleState == LifecycleState.KEPT) {
            val defaultLabel = TimerPresets.formatDuration(defaultTimerMillis)
            val quickTimerIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_SET_DEFAULT_TIMER
                putExtra(EXTRA_MEDIA_ID, entity.mediaStoreId)
            }
            val quickTimerPending = PendingIntent.getBroadcast(
                context,
                notifId + 6,
                quickTimerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.clearActions()
            builder.addAction(0, "Set $defaultLabel", quickTimerPending)
            builder.addAction(0, context.getString(R.string.action_change_timer), timerPending)
            builder.addAction(0, context.getString(R.string.action_delete), deletePending)
        }

        val notification = builder.build()
        return runCatching {
            val poster = notifyPoster
            if (poster != null) {
                poster(notifId, notification)
                NotificationDeliveryResult.Posted
            } else if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                NotificationDeliveryResult.PermissionDenied
            } else {
                NotificationManagerCompat.from(context).notify(notifId, notification)
                NotificationDeliveryResult.Posted
            }
        }.getOrElse { err ->
            NotificationDeliveryResult.Failed(err.javaClass.simpleName)
        }
    }

    /**
     * Emits at most one batch notification when items in ShotBin's Deleted queue cross their
     * 30-day retention window and await user confirmation for Android Trash / permanent deletion.
     */
    fun showRetentionBatchNotification(dueCount: Int) {
        if (dueCount <= 0 || !hasNotificationPermission()) return
        ensureChannels()

        val openDeletedIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_DELETED)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            RETENTION_BATCH_NOTIFICATION_ID,
            openDeletedIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "$dueCount screenshot${if (dueCount == 1) "" else "s"} ready for removal"
        val text = "Open Trash to move them to Android Trash or delete permanently."

        val notification = NotificationCompat.Builder(context, CHANNEL_EXPIRY)
            .setSmallIcon(android.R.drawable.ic_menu_delete)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                NotificationManagerCompat.from(context)
                    .notify(RETENTION_BATCH_NOTIFICATION_ID, notification)
            }
        }
    }

    override fun dismissNotification(mediaStoreId: Long) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationIdFor(mediaStoreId))
        }
    }

    private fun notificationIdFor(mediaStoreId: Long): Int =
        10_000 + ((mediaStoreId and 0x0FFF_FFFFL).toInt() % 50_000)

    private fun loadThumbnail(uriString: String): Bitmap? {
        return runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uriString.toUri())
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val maxDim = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                val sample = (maxDim / 360).coerceAtLeast(1)
                decoder.setTargetSampleSize(sample)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }
}
