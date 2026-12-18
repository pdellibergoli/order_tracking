package com.paccotrack.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.paccotrack.app.PaccoTrackApplication
import com.paccotrack.app.notifications.NotificationHelper
import java.util.concurrent.TimeUnit

class SyncParcelsWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PaccoTrackApplication ?: return Result.failure()
        val container = app.container

        return try {
            val settings = container.settingsRepository.getCurrentSettings()
            val updates = container.parcelRepository.refreshAllActiveParcels()
            if (settings.notificationsEnabled && updates.isNotEmpty()) {
                NotificationHelper.notifyParcelUpdates(applicationContext, updates)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "paccotrack_periodic_sync"
    }
}

object SyncScheduler {

    fun schedule(context: Context, intervalMinutes: Int) {
        val workManager = WorkManager.getInstance(context)
        if (intervalMinutes <= 0) {
            workManager.cancelUniqueWork(SyncParcelsWorker.UNIQUE_WORK_NAME)
            return
        }

        val clampedMinutes = intervalMinutes.coerceAtLeast(15).toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<SyncParcelsWorker>(
            clampedMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            SyncParcelsWorker.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
