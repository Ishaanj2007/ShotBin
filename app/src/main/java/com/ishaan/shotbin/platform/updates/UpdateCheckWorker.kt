package com.ishaan.shotbin.platform.updates

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ishaan.shotbin.ShotBinApplication
import com.ishaan.shotbin.data.updates.UpdateCheckResult
import com.ishaan.shotbin.domain.updates.UpdateCheckTrigger
import java.util.concurrent.TimeUnit

/**
 * Schedules a dedicated, unique 24-hour periodic WorkManager job for GitHub stable release
 * checks. Isolated from screenshot expiry and MediaStore reconciliation jobs.
 */
class UpdateWorkScheduler(private val context: Context) {

    companion object {
        const val UNIQUE_UPDATE_CHECK_WORK_NAME = "shotbin_periodic_update_check"
    }

    fun schedulePeriodicUpdateCheck() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()

        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_UPDATE_CHECK_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ShotBinApplication ?: return Result.success()
        val container = app.container

        if (!container.updateRepository.config.isRepositoryConfigured) {
            return Result.success()
        }

        return when (val result = container.checkForUpdateUseCase(UpdateCheckTrigger.BACKGROUND_WORKER)) {
            is UpdateCheckResult.UpdateAvailable -> {
                if (result.shouldPostNotification) {
                    val posted = container.updateNotificationManager.showUpdateAvailableNotification(result.update)
                    if (posted) {
                        container.updateRepository.markNotified(result.update.tagName)
                    }
                }
                Result.success()
            }
            is UpdateCheckResult.UpToDate,
            is UpdateCheckResult.NoReleasePublished -> {
                container.updateNotificationManager.cancelUpdateNotification()
                Result.success()
            }
            is UpdateCheckResult.NetworkError -> {
                // Best-effort retry with exponential backoff up to 2 attempts; never tight-loop
                if (runAttemptCount < 2) Result.retry() else Result.success()
            }
            else -> Result.success()
        }
    }
}
