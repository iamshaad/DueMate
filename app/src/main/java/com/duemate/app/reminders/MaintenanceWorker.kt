package com.duemate.app.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.duemate.app.DueMateApp
import java.util.concurrent.TimeUnit

/**
 * Safety net that runs roughly every 12 hours: marks overdue tasks and re-arms any alarm the OS (or an
 * aggressive battery manager) may have dropped. It is deferrable by design and is NOT the delivery mechanism.
 */
class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as DueMateApp
        app.coordinator.rescheduleAll()
        return Result.success()
    }

    companion object {
        private const val NAME = "duemate_maintenance"

        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(12, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
