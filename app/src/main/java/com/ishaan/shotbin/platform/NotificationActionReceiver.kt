package com.ishaan.shotbin.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ishaan.shotbin.ShotBinApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles notification actions and manual notification dismissal.
 * Confirmed rule: Manually dismissing a ShotBin notification marks the screenshot permanently Kept.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_KEEP = "com.ishaan.shotbin.ACTION_KEEP"
        const val ACTION_NOTIFICATION_DISMISSED = "com.ishaan.shotbin.ACTION_NOTIFICATION_DISMISSED"
        const val ACTION_SET_DEFAULT_TIMER = "com.ishaan.shotbin.ACTION_SET_DEFAULT_TIMER"
        const val ACTION_MOVE_TO_DELETED = "com.ishaan.shotbin.ACTION_MOVE_TO_DELETED"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val mediaId = intent.getLongExtra(ShotBinNotificationManager.EXTRA_MEDIA_ID, -1L)
        if (mediaId == -1L) return

        val app = context.applicationContext as? ShotBinApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_KEEP -> {
                        app.container.lifecycleEngine.markKept(mediaId, clearNotification = true)
                    }
                    ACTION_NOTIFICATION_DISMISSED -> {
                        // Confirmed decision: dismissing notification marks permanently Kept & cancels expiry.
                        app.container.lifecycleEngine.onNotificationDismissed(mediaId)
                    }
                    ACTION_MOVE_TO_DELETED -> {
                        app.container.lifecycleEngine.moveToInAppTrash(mediaId)
                    }
                    ACTION_SET_DEFAULT_TIMER -> {
                        val prefs = app.container.preferencesRepository.preferencesFlow.first()
                        val updated = app.container.lifecycleEngine.assignTimer(
                            mediaStoreId = mediaId,
                            durationMillis = prefs.defaultTimerMillis,
                            isCustomOverride = false,
                            anchorToCurrentTime = true
                        )
                        if (updated != null) {
                            app.container.notificationManager.showDecisionNotification(
                                entity = updated,
                                defaultTimerMillis = prefs.defaultTimerMillis
                            )
                            app.container.decisionQueueCoordinator.onExternalDecision(mediaId)
                        }
                        return@launch
                    }
                }
                app.container.decisionQueueCoordinator.onExternalDecision(mediaId)
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
