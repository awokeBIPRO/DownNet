package com.downnet.update

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.downnet.DownNetApplication
import java.util.concurrent.TimeUnit

/** The daily background check: finds a release, posts one notification per version. */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as DownNetApplication).container
        if (!container.settings.current.autoCheckUpdates) return Result.success()
        val updater = container.updater
        return when (val outcome = updater.repository.check()) {
            is CheckOutcome.UpdateAvailable -> {
                updater.notifyAvailable(outcome)
                Result.success()
            }
            // Backoff retries cover a flaky network; a persistent failure just waits for tomorrow.
            is CheckOutcome.Failed -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
            is CheckOutcome.UpToDate, CheckOutcome.NoReleases -> Result.success()
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}

object UpdateScheduler {

    private const val WORK_NAME = "update-check"

    /** Enqueues or cancels the periodic check to match the "check automatically" setting. */
    fun apply(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequest.Builder(
            UpdateCheckWorker::class.java,
            24, TimeUnit.HOURS,
            6, TimeUnit.HOURS,
        )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        // KEEP: re-applying on every launch must not push the next run out by another day.
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
