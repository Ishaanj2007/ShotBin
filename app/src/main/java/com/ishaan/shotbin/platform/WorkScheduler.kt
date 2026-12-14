package com.ishaan.shotbin.platform

import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ishaan.shotbin.ShotBinApplication
import com.ishaan.shotbin.domain.ExpiryScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class WorkManagerExpiryScheduler(
    private val context: Context,
    private val diagnostics: DetectionDiagnostics? = null
) : ExpiryScheduler {

    companion object {
        const val KEY_MEDIA_STORE_ID = "media_store_id"
        const val KEY_TRIGGER_SLOT = "trigger_slot"
        private const val PERIODIC_RECONCILE_NAME = "shotbin_periodic_reconcile"
        const val TAG_MEDIA_TRIGGER = "shotbin_mediastore_trigger"
        const val UNIQUE_MEDIA_TRIGGER_WORK_NAME = "shotbin_mediastore_content_trigger_0"

        fun mediaTriggerWorkName(slot: Int): String = "shotbin_mediastore_content_trigger_${slot.mod(2)}"
        fun expiryWorkName(mediaStoreId: Long) = "shotbin_expiry_$mediaStoreId"
        fun retryWorkName(mediaStoreId: Long) = "shotbin_retry_$mediaStoreId"
    }

    override fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long) {
        val delayMillis = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ExpiryWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putLong(KEY_MEDIA_STORE_ID, mediaStoreId).build())
            .build()

        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                expiryWorkName(mediaStoreId),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    override fun scheduleDeletionRetry(mediaStoreId: Long, delayMillis: Long) {
        // MediaStore deletion/trash consent is launched interactively from the Deleted tab.
    }

    override fun cancelForItem(mediaStoreId: Long) {
        runCatching {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(expiryWorkName(mediaStoreId))
            wm.cancelUniqueWork(retryWorkName(mediaStoreId))
        }
    }

    fun schedulePeriodicReconciliation() {
        val request = PeriodicWorkRequestBuilder<ReconciliationWorker>(6, TimeUnit.HOURS)
            .build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_RECONCILE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }.onFailure { err ->
            diagnostics?.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "Failed to schedule periodic reconciliation (${err.javaClass.simpleName})",
                isError = true
            )
        }
    }

    /**
     * Registers a battery-efficient WorkManager content-URI trigger across external MediaStore
     * volumes (plus [MediaStore.Images.Media.EXTERNAL_CONTENT_URI] fallback) using alternating
     * slots (0/1) so a running worker never cancels itself when re-arming.
     */
    fun scheduleMediaStoreTrigger(slot: Int? = null, replace: Boolean = false) {
        val wm = runCatching { WorkManager.getInstance(context) }
            .onFailure { err ->
                diagnostics?.record(
                    type = DetectionEventType.QUERY_FAILURE,
                    detail = "WorkManager unavailable for MediaStore trigger (${err.javaClass.simpleName})",
                    isError = true
                )
            }
            .getOrNull() ?: return

        if (slot == null && !replace) {
            val alreadyArmed = runCatching {
                wm.getWorkInfosByTag(TAG_MEDIA_TRIGGER).get()
                    .any { !it.state.isFinished }
            }.getOrDefault(false)
            if (alreadyArmed) return
        }

        val targetSlot = (slot ?: 0).mod(2)
        val triggerUris = linkedSetOf<android.net.Uri>()
        runCatching {
            MediaStore.getExternalVolumeNames(context).forEach { volume ->
                triggerUris.add(MediaStore.Images.Media.getContentUri(volume))
            }
        }
        triggerUris.add(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)

        val constraintsBuilder = Constraints.Builder()
            .setTriggerContentUpdateDelay(250L, TimeUnit.MILLISECONDS)
            .setTriggerContentMaxDelay(3L, TimeUnit.SECONDS)
        for (uri in triggerUris) {
            constraintsBuilder.addContentUriTrigger(uri, true)
        }

        val request = OneTimeWorkRequestBuilder<MediaStoreTriggerWorker>()
            .setConstraints(constraintsBuilder.build())
            .setInputData(Data.Builder().putInt(KEY_TRIGGER_SLOT, targetSlot).build())
            .addTag(TAG_MEDIA_TRIGGER)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10L, TimeUnit.SECONDS)
            .build()

        runCatching {
            wm.enqueueUniqueWork(
                mediaTriggerWorkName(targetSlot),
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }.onFailure { err ->
            diagnostics?.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "Failed to enqueue MediaStore content trigger (${err.javaClass.simpleName})",
                isError = true
            )
        }
    }
}

class ExpiryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val mediaId = inputData.getLong(WorkManagerExpiryScheduler.KEY_MEDIA_STORE_ID, -1L)
        if (mediaId == -1L) return Result.success()

        val app = applicationContext as? ShotBinApplication ?: return Result.success()
        // Moving TIMED -> IN_APP_TRASH cleanly stages expired items into Deleted
        // without launching per-item Android confirmation or touching Gallery files.
        app.container.lifecycleEngine.evaluateExpiry(mediaId)
        return Result.success()
    }
}

class ReconciliationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ShotBinApplication ?: return Result.success()
        app.container.reconcileAll(com.ishaan.shotbin.ReconciliationTrigger.WORK_MANAGER)
        return Result.success()
    }
}

/**
 * Woken by WorkManager/JobScheduler when MediaStore images change while ShotBin's process was
 * killed, extracts any triggered item IDs into a [CaptureEventContext], reconciles via the
 * shared [ScreenshotDetectionCoordinator], and re-arms the content-URI trigger.
 */
class MediaStoreTriggerWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ShotBinApplication ?: return Result.success()
        val container = app.container
        val currentSlot = inputData.getInt(WorkManagerExpiryScheduler.KEY_TRIGGER_SLOT, 0)
        val nextSlot = (currentSlot + 1).mod(2)
        val correlationId = "wm-trig-${id.toString().take(8)}"
        val now = System.currentTimeMillis()
        val triggeredIds = triggeredContentUris
            .mapNotNull { uri -> runCatching { ContentUris.parseId(uri) }.getOrNull()?.takeIf { it > 0L } }
            .toSet()

        container.detectionDiagnostics.record(
            type = DetectionEventType.OBSERVER_EVENT_RECEIVED,
            detail = "WorkManager MediaStore trigger fired (slot=$currentSlot, uris=${triggeredContentUris.size}, ids=${triggeredIds.size}, attempt=${runAttemptCount + 1})",
            correlationId = correlationId
        )

        var willRetry = false
        return try {
            val captureContext = CaptureEventContext(
                correlationId = correlationId,
                firstEventTimeMillis = now,
                latestEventTimeMillis = now,
                targetMediaStoreIds = triggeredIds,
                hasCollectionEvent = triggeredIds.isEmpty(),
                attemptNumber = runAttemptCount + 1,
                isRetry = runAttemptCount > 0
            )

            val outcome = container.reconcileAll(
                trigger = com.ishaan.shotbin.ReconciliationTrigger.WORK_MANAGER,
                captureContext = captureContext
            )

            if (outcome.hasPendingRecords && runAttemptCount < 2) {
                willRetry = true
                container.detectionDiagnostics.record(
                    type = DetectionEventType.CAPTURE_RETRY_SCHEDULED,
                    detail = "WorkManager trigger scheduling retry (slot=$currentSlot, attempt=${runAttemptCount + 1}, pending=${outcome.pendingMediaIds.size}, backoff=EXPONENTIAL_10S, wallMs=${System.currentTimeMillis()})",
                    correlationId = correlationId
                )
                Result.retry()
            } else {
                Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            container.detectionDiagnostics.record(
                type = DetectionEventType.QUERY_FAILURE,
                detail = "MediaStoreTriggerWorker failed (${t.javaClass.simpleName})",
                isError = true,
                correlationId = correlationId
            )
            Result.failure()
        } finally {
            if (!willRetry) {
                container.workScheduler.scheduleMediaStoreTrigger(slot = nextSlot, replace = true)
            }
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val app = context.applicationContext as? ShotBinApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.workScheduler.schedulePeriodicReconciliation()
                app.container.workScheduler.scheduleMediaStoreTrigger()
                ScreenshotMonitoringService.start(context, fromBoot = true)
                app.container.reconcileAll(com.ishaan.shotbin.ReconciliationTrigger.WORK_MANAGER)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
