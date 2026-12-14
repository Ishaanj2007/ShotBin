package com.ishaan.shotbin.platform

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ishaan.shotbin.ShotBinApplication
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Persistent foreground service (`specialUse`) that owns the lifecycle of ShotBin's
 * [ScreenshotContentObserver] so real-time MediaStore detection stays active when ShotBin
 * is backgrounded, paused, or swiped from Recents.
 *
 * Explicit user stop via [ACTION_STOP_MONITORING] unregisters the observer and stops the service,
 * while WorkManager content-URI triggers and periodic reconciliation remain active as fallback.
 */
class ScreenshotMonitoringService : Service() {

    companion object {
        const val ACTION_START_MONITORING = "com.ishaan.shotbin.action.START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.ishaan.shotbin.action.STOP_MONITORING"
        private const val EXTRA_FROM_BOOT = "extra_from_boot"

        private val isRunning = AtomicBoolean(false)
        private val explicitStopRequested = AtomicBoolean(false)

        fun isServiceRunning(): Boolean = isRunning.get()

        fun startIfNotRunning(context: Context): Boolean {
            if (isRunning.get()) return true
            return start(context, fromBoot = false)
        }

        fun start(context: Context, fromBoot: Boolean = false): Boolean {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ScreenshotMonitoringService::class.java).apply {
                action = ACTION_START_MONITORING
                putExtra(EXTRA_FROM_BOOT, fromBoot)
            }
            return runCatching {
                ContextCompat.startForegroundService(appContext, intent)
                true
            }.onFailure { err ->
                val diagnostics = (appContext as? ShotBinApplication)?.container?.detectionDiagnostics
                diagnostics?.record(
                    type = DetectionEventType.HOST_UNAVAILABLE,
                    detail = "Foreground monitoring service start rejected (fromBoot=$fromBoot, err=${err.javaClass.simpleName})",
                    isError = !fromBoot
                )
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ScreenshotMonitoringService::class.java).apply {
                action = ACTION_STOP_MONITORING
            }
            runCatching { appContext.startService(intent) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? ShotBinApplication
        if (app == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_STOP_MONITORING) {
            explicitStopRequested.set(true)
            isRunning.set(false)
            app.container.stopForegroundObserver()
            app.container.detectionDiagnostics.record(
                type = DetectionEventType.HOST_UNAVAILABLE,
                detail = "ScreenshotMonitoringService stopped explicitly by user action"
            )
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        explicitStopRequested.set(false)
        val notification = app.container.notificationManager.buildMonitoringNotification()
        val foregroundResult = runCatching {
            ServiceCompat.startForeground(
                this,
                ShotBinNotificationManager.MONITORING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        }
        if (foregroundResult.isFailure) {
            isRunning.set(false)
            val err = foregroundResult.exceptionOrNull()
            app.container.detectionDiagnostics.record(
                type = DetectionEventType.HOST_UNAVAILABLE,
                detail = "ScreenshotMonitoringService startForeground failed (${err?.javaClass?.simpleName})",
                isError = true
            )
            stopSelf()
            return START_NOT_STICKY
        }

        isRunning.set(true)
        app.container.startForegroundObserver()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Intentionally keep foreground monitoring and ContentObserver active when the user
        // swipes ShotBin away from Recents.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        val wasExplicitStop = explicitStopRequested.getAndSet(false)
        isRunning.set(false)
        val app = application as? ShotBinApplication
        app?.container?.stopForegroundObserver()
        if (!wasExplicitStop) {
            app?.container?.detectionDiagnostics?.record(
                type = DetectionEventType.HOST_UNAVAILABLE,
                detail = "ScreenshotMonitoringService destroyed unexpectedly; WorkManager fallback active until START_STICKY restart"
            )
        }
        super.onDestroy()
    }
}
