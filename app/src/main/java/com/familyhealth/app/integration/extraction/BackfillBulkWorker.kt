package com.familyhealth.app.integration.extraction

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.platform.BackfillPreferencesStore

/** Enqueues backfill extractions newest documentDate first, one at a time. */
class BackfillBulkWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
) : CoroutineWorker(appContext, workerParameters) {
    override suspend fun doWork(): Result {
        val repository = runCatching { ExtractionRuntime.require().repository }.getOrElse {
            return Result.failure()
        }
        val pending = repository.backfillCapturedDocumentIdsNewestFirst()
        val next = pending.firstOrNull() ?: return Result.success()
        ExtractionWorker.enqueue(applicationContext, next, isBackfill = true)
        if (pending.size > 1) enqueue(applicationContext)
        return Result.success()
    }

    companion object {
        private const val UNIQUE = "backfill-bulk-scheduler"

        fun enqueue(context: Context) {
            val prefs = BackfillPreferencesStore(context)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (prefs.wifiOnly()) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresCharging(prefs.requiresCharging())
                .build()
            val request = OneTimeWorkRequestBuilder<BackfillBulkWorker>()
                .setConstraints(constraints)
                .addTag(UNIQUE)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.KEEP, request)
        }
    }
}
