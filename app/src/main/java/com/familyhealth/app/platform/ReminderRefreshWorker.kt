package com.familyhealth.app.platform

import android.content.Context
import androidx.work.*
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.integration.reminder.ReminderAlarmScheduler
import java.util.concurrent.TimeUnit

class ReminderRefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val repository = (applicationContext as HealthApplication).repository
        val now = System.currentTimeMillis()
        val scheduler = ReminderAlarmScheduler(applicationContext)
        repository.remindersToSchedule(now, now + TimeUnit.HOURS.toMillis(49)).forEach(scheduler::schedule)
        return Result.success()
    }
    companion object {
        fun install(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("refresh-local-reminders", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderRefreshWorker>(12, TimeUnit.HOURS).build())
        }
    }
}
