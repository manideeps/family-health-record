package com.familyhealth.app.integration.sync.runtime

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Schedules [FamilySyncWorker]. Nothing is scheduled unless [FamilySyncRuntime.isReady] (a ledger is installed and a
 * family key exists), so installs that have not set up family sync never run it. "Pause sync" is not checked here:
 * the runner honours it on every run, so the schedule survives a pause.
 */
object FamilySyncScheduler {
    const val PERIODIC_WORK_NAME = "family-sync-periodic"
    const val SOON_WORK_NAME = "family-sync-soon"
    const val PERIOD_MINUTES = 15L

    private val CONNECTED = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Unique periodic sync every 15 minutes (WorkManager's minimum) on any network. Returns false if not ready. */
    fun ensurePeriodic(context: Context): Boolean {
        if (!FamilySyncRuntime.isReady()) return false
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            // KEEP: calling this on every app start must not push the next run further away each time.
            ExistingPeriodicWorkPolicy.KEEP,
            periodicRequest(),
        )
        return true
    }

    /**
     * One expedited sync as soon as possible, for after a dose log or a confirm so the other phone sees it without
     * waiting for the period. Returns false if not ready.
     *
     * The work is unique and uses **KEEP**. REPLACE would cancel a run in the middle of an import whenever a write arrives
     * (and reset its backoff), so under a stream of writes nothing would ever finish. KEEP alone would drop a request made
     * while a run is in progress, so [SyncRunGate] remembers it: the request returns true without enqueueing anything, and
     * the run that is in progress enqueues exactly one follow-up when it ends ([followUp]). A request that arrives while
     * the work is merely waiting (for the network, say) is covered by the work itself, which reads the ledger when it
     * runs. Expedited when WorkManager's quota allows, otherwise normal work.
     */
    fun syncSoon(context: Context): Boolean {
        if (!FamilySyncRuntime.isReady()) return false
        if (!FamilySyncRuntime.gate.requestSoon()) return true
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            SOON_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            soonRequest(),
        )
        return true
    }

    /**
     * The one run after a run that was asked to sync while it was in progress. It alternates between two unique names
     * ([slot] 0 and 1) because the run that enqueues it is still a RUNNING unique work, and KEEP would drop a request under
     * that same name. Returns false if not ready (for example the family key was cleared meanwhile).
     */
    fun followUp(context: Context, slot: Int): Boolean {
        if (!FamilySyncRuntime.isReady()) return false
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            followUpName(slot),
            ExistingWorkPolicy.KEEP,
            soonRequest(),
        )
        return true
    }

    internal fun followUpName(slot: Int): String = "$SOON_WORK_NAME-followup-${slot.mod(SyncRunGate.FOLLOW_UP_SLOTS)}"

    /** Stops all family sync work, e.g. when the family key is cleared. */
    fun cancelAll(context: Context) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(SOON_WORK_NAME)
        repeat(SyncRunGate.FOLLOW_UP_SLOTS) { workManager.cancelUniqueWork(followUpName(it)) }
    }

    internal fun periodicRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<FamilySyncWorker>(PERIOD_MINUTES, TimeUnit.MINUTES)
            .setConstraints(CONNECTED)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

    internal fun soonRequest(): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<FamilySyncWorker>()
            .setConstraints(CONNECTED)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
}
