package com.familyhealth.app.integration.sync.runtime

import com.familyhealth.app.integration.drive.AccountPinning
import com.familyhealth.app.integration.drive.DriveAuthorizationRefresher
import com.familyhealth.app.integration.drive.PinOutcome
import com.familyhealth.app.integration.drive.PinnedAccountStore
import com.familyhealth.app.integration.sync.checkpoint.CheckpointStore
import com.familyhealth.app.integration.sync.crypto.SyncCheckpointCodec
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.engine.CheckpointWriteResult
import com.familyhealth.app.integration.sync.engine.CheckpointWriter
import com.familyhealth.app.integration.sync.engine.SyncEngine
import com.familyhealth.app.integration.sync.engine.SyncFailure
import com.familyhealth.app.integration.sync.engine.SyncLedger
import com.familyhealth.app.integration.sync.engine.SyncResult
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.CancellationException

/** Shows and clears the "Reconnect Google Drive" prompt. The Android implementation is [FamilySyncNotifications]. */
interface ReconnectNotifier {
    fun show()
    fun clear()
}

/** Why a run stopped without finishing a sync. */
enum class FamilySyncStop {
    /** "Pause sync" is on. Nothing was read, written or contacted. */
    PAUSED,

    /** No ledger is installed or there is no family key yet. Nothing was contacted. */
    NOT_CONFIGURED,

    /** Silent authorization failed. The user must reconnect Drive. */
    RECONNECT_NEEDED,

    /** The signed-in account is not the pinned one. Nothing was written. */
    WRONG_ACCOUNT,

    /** A peer on a newer schema wrote chunks this build cannot apply. Everything else synced. */
    UPDATE_NEEDED,

    /**
     * Another run is in progress in this process. Nothing was done; the run in progress enqueues one follow-up because this
     * request was remembered as dirty.
     */
    ALREADY_RUNNING,

    /** A failure that retrying will not fix, or transient failures that used up their attempts. */
    FAILED,
}

sealed interface FamilySyncOutcome {
    data object Succeeded : FamilySyncOutcome

    /** A transient failure with attempts left: the worker returns `Result.retry()`. */
    data object Retry : FamilySyncOutcome

    data class Stopped(val reason: FamilySyncStop) : FamilySyncOutcome
}

/**
 * One sync run's decisions, with no Android types so it is JVM-testable: it builds a [SyncEngine] over the transport,
 * runs [SyncEngine.sync], and maps the result to [FamilySyncStatus] updates and a [FamilySyncOutcome] for the worker.
 *
 * - Paused, or a checkpoint restore still pending: returns at once, touching nothing (not even the status).
 * - One run at a time per process ([SyncRunGate]): a second one returns [FamilySyncStop.ALREADY_RUNNING], and a sync
 *   requested during a run makes this run enqueue exactly one follow-up when it ends.
 * - No pinned account yet: pins the account behind the current token before the first write and records that it was
 *   pinned automatically, so Settings can ask the owner to confirm it.
 * - Authorization required: the silent [refresher] is tried **once** and the run repeated once; if it is still
 *   required the status says "reconnect needed" and a quiet notification is shown at most once a day.
 * - Wrong account: stops, writes nothing, and records it. Not retried.
 * - Transient failures ask for a retry until [maxAttempts] runs have been used.
 * - After a run that synced everything (including "update needed", which still synced what this build understands), a
 *   checkpoint is written when this device's newest one on the transport is more than 24 hours old. A checkpoint failure is
 *   reported to [onCheckpointFailure] only: it never changes the outcome, and the next run tries again.
 *
 * Nothing in here logs, and no message from a transport or ledger is stored.
 */
class FamilySyncRunner(
    private val ledger: () -> SyncLedger?,
    /** A fresh copy of the family key on every call; the runner wipes it after the run. */
    private val familyKey: () -> ByteArray?,
    private val accounts: PinnedAccountStore,
    private val status: FamilySyncStatus,
    private val transport: () -> SyncTransport,
    private val refresher: DriveAuthorizationRefresher,
    private val notifier: ReconnectNotifier,
    private val codec: SyncChunkCodec = SyncChunkCodec(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    /** One run at a time, and the "sync requested during a run" memory. [FamilySyncRuntime] passes the process-wide one. */
    private val gate: SyncRunGate = SyncRunGate(),
    /** Called once, after the run, with the follow-up slot when a sync was requested while this run was in progress. */
    private val onFollowUp: (slot: Int) -> Unit = {},
    /** The repository side of checkpoints, or null when there is none (then no checkpoint is written). */
    private val checkpoints: () -> CheckpointStore? = { null },
    private val checkpointCodec: SyncCheckpointCodec = SyncCheckpointCodec(),
    /** Called with the cause when a due checkpoint could not be written. Callers must log nothing but the exception type. */
    private val onCheckpointFailure: (Throwable) -> Unit = {},
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be at least 1" }
    }

    /** [attempt] is WorkManager's zero-based `runAttemptCount`. */
    suspend fun run(attempt: Int = 0): FamilySyncOutcome {
        if (status.paused) return FamilySyncOutcome.Stopped(FamilySyncStop.PAUSED)
        // A joined phone is not usable until its checkpoint restore has finished: report it as not configured, contact nothing.
        if (status.restorePending) return FamilySyncOutcome.Stopped(FamilySyncStop.NOT_CONFIGURED)
        val ledger = ledger() ?: return FamilySyncOutcome.Stopped(FamilySyncStop.NOT_CONFIGURED)
        val key = familyKey() ?: return FamilySyncOutcome.Stopped(FamilySyncStop.NOT_CONFIGURED)
        if (!gate.tryBegin()) {
            key.fill(0)
            return FamilySyncOutcome.Stopped(FamilySyncStop.ALREADY_RUNNING)
        }
        try {
            status.recordAttempt(clock())
            var step = syncOnce(ledger, key)
            if (step.authRequired && refresher.refreshWithoutUserInteraction()) {
                step = syncOnce(ledger, key)
            }
            val outcome = finish(step, attempt)
            if (outcome == FamilySyncOutcome.Succeeded || outcome == FamilySyncOutcome.Stopped(FamilySyncStop.UPDATE_NEEDED)) {
                step.transport?.let { writeCheckpointIfDue(ledger, key, it) }
            }
            return outcome
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status.recordError(FamilySyncError.FAILED)
            return FamilySyncOutcome.Stopped(FamilySyncStop.FAILED)
        } finally {
            key.fill(0)
            gate.finish()?.let { slot -> runCatching { onFollowUp(slot) } }
        }
    }

    /** Never throws (cancellation excepted) and never changes the run's outcome. */
    private suspend fun writeCheckpointIfDue(ledger: SyncLedger, key: ByteArray, transport: SyncTransport) {
        val store = checkpoints() ?: return
        val result = CheckpointWriter(store, transport, key, ledger.deviceId, checkpointCodec, clock).writeIfDue()
        if (result is CheckpointWriteResult.Failed) runCatching { onCheckpointFailure(result.cause) }
    }

    private class Step(
        val failures: List<SyncFailure>,
        val pulled: Boolean,
        val updateNeeded: Boolean,
        val transport: SyncTransport? = null,
    ) {
        val accountMismatch: Boolean get() = failures.any { it is SyncFailure.AccountMismatch }
        val authRequired: Boolean get() = failures.any { it.transportFailure() is SyncTransportFailure.AuthRequired }
        val isTransient: Boolean get() = failures.any { (it as? SyncFailure.Transport)?.retryable == true }
    }

    private suspend fun syncOnce(ledger: SyncLedger, key: ByteArray): Step {
        val transport = transport()
        val email = try {
            pinnedEmail(transport)
        } catch (failure: SyncTransportFailure) {
            return Step(listOf(SyncFailure.Transport(failure)), pulled = false, updateNeeded = false)
        }
        val result = SyncEngine(ledger, transport, codec, key, email, clock = clock).sync()
        return result.toStep(transport)
    }

    /** The pinned email; pins the account behind the current token first if none is pinned. */
    private suspend fun pinnedEmail(transport: SyncTransport): String {
        val outcome = AccountPinning.pinIfAbsent(accounts) { transport.accountEmail() }
        if (outcome is PinOutcome.NewlyPinned) status.setPinnedAutomatically(true)
        return outcome.email
    }

    private fun SyncResult.toStep(transport: SyncTransport): Step {
        val failures = buildList {
            push.failure?.let(::add)
            pull?.failure?.let(::add)
            pull?.origins?.forEach { origin -> origin.failure?.let(::add) }
        }
        return Step(failures, pulled = pull != null, updateNeeded = pull?.updateNeeded == true, transport = transport)
    }

    private fun finish(step: Step, attempt: Int): FamilySyncOutcome {
        if (step.pulled) status.setUpdateNeeded(step.updateNeeded)
        return when {
            step.accountMismatch -> {
                status.recordError(FamilySyncError.WRONG_ACCOUNT)
                FamilySyncOutcome.Stopped(FamilySyncStop.WRONG_ACCOUNT)
            }
            step.authRequired -> {
                status.recordError(FamilySyncError.RECONNECT_NEEDED)
                noticeReconnect()
                FamilySyncOutcome.Stopped(FamilySyncStop.RECONNECT_NEEDED)
            }
            step.isTransient -> {
                if (attempt + 1 < maxAttempts) {
                    FamilySyncOutcome.Retry
                } else {
                    status.recordError(FamilySyncError.TRANSIENT)
                    FamilySyncOutcome.Stopped(FamilySyncStop.FAILED)
                }
            }
            step.failures.isNotEmpty() -> {
                status.recordError(FamilySyncError.FAILED)
                FamilySyncOutcome.Stopped(FamilySyncStop.FAILED)
            }
            else -> {
                status.recordSuccess(clock())
                notifier.clear()
                if (step.updateNeeded) {
                    status.setUpdateNeeded(true)
                    FamilySyncOutcome.Stopped(FamilySyncStop.UPDATE_NEEDED)
                } else {
                    FamilySyncOutcome.Succeeded
                }
            }
        }
    }

    private fun noticeReconnect() {
        val now = clock()
        if (now - status.lastReconnectNoticeAt < REPEAT_NOTICE_AFTER_MS) return
        notifier.show()
        status.recordReconnectNotice(now)
    }

    private companion object {
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val REPEAT_NOTICE_AFTER_MS = 24L * 60 * 60 * 1000
    }
}

private fun SyncFailure.transportFailure(): SyncTransportFailure? = (this as? SyncFailure.Transport)?.failure
