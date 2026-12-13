package com.familyhealth.app.integration.sync.runtime

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters

/**
 * Runs one family sync (push then pull). All decisions live in [FamilySyncRunner]; this only wires it to WorkManager.
 *
 * - Not installed (no ledger yet): nothing to do, finish successfully. The next period tries again.
 * - Transient failure with attempts left: `Result.retry()` with WorkManager's exponential backoff.
 * - Reconnect needed, wrong account, update needed, paused: the status store records it and the run ends as a success.
 *   Retrying cannot help until the user acts, and it would only burn battery.
 * - Anything else that failed: `Result.failure()` for this run. The periodic schedule is unaffected.
 */
class FamilySyncWorker(appContext: Context, parameters: WorkerParameters) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val dependencies = FamilySyncRuntime.peek() ?: return Result.success()
        return when (val outcome = dependencies.newRunner().run(runAttemptCount)) {
            FamilySyncOutcome.Succeeded -> Result.success()
            FamilySyncOutcome.Retry -> Result.retry()
            is FamilySyncOutcome.Stopped -> if (outcome.reason == FamilySyncStop.FAILED) Result.failure() else Result.success()
        }
    }

    /** Only used for expedited work on API 29 and 30, where it runs as a foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(FamilySyncNotifications.FOREGROUND_ID, FamilySyncNotifications.foregroundNotification(applicationContext))
}
