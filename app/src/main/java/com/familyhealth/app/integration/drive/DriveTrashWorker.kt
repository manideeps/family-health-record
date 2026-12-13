package com.familyhealth.app.integration.drive

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * Moves the Drive file of every deleted document into `Family Health/_Trash/` (spec 6.2 R8). A sweep, not a one-shot per
 * delete, so a phone that was offline or not connected when the delete happened, or that only received the delete by sync,
 * still catches up. See [DriveDocumentService.trashDeletedDocuments].
 */
class DriveTrashWorker(appContext: Context, parameters: WorkerParameters) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        // Drive is not connected on this phone: configureDrive enqueues a sweep when it is.
        val runtime = runCatching { DriveUploadRuntime.require() }.getOrElse { return Result.success() }
        return try {
            runtime.documents.get().trashDeletedDocuments()
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DriveFailure.AuthorizationRequired) {
            if (!runtime.authorizationRefresher.refreshWithoutUserInteraction()) return boundedRetry()
            try {
                runtime.documents.get().trashDeletedDocuments()
                Result.success()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                boundedRetry()
            }
        } catch (failure: DriveFailure.Api) {
            if (failure.status == 429 || failure.status in 500..599) boundedRetry() else Result.failure()
        } catch (_: DriveFailure.Network) {
            boundedRetry()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    private fun boundedRetry(): Result = if (runAttemptCount < MAX_ATTEMPTS - 1) Result.retry() else Result.failure()

    companion object {
        const val WORK_NAME = "drive-trash-sweep"
        private const val MAX_ATTEMPTS = 3

        fun request(): OneTimeWorkRequest = OneTimeWorkRequestBuilder<DriveTrashWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        /**
         * APPEND_OR_REPLACE, not KEEP: a delete made while a sweep is running must get its own sweep afterwards, because the
         * running one may already have read its list.
         */
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request())
        }
    }
}
