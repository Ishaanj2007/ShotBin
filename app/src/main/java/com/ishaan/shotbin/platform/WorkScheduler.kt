package com.ishaan.shotbin.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class WorkManagerExpiryScheduler(private val context: Context) : ExpiryScheduler {

    companion object {
        const val KEY_MEDIA_STORE_ID = "media_store_id"
        private const val PERIODIC_RECONCILE_NAME = "shotbin_periodic_reconcile"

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
                app.container.reconcileAll(com.ishaan.shotbin.ReconciliationTrigger.WORK_MANAGER)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
