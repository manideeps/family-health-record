package com.familyhealth.app.integration.sync.engine

import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.checkpoint.CheckpointCandidate
import com.familyhealth.app.integration.sync.checkpoint.CheckpointNames
import com.familyhealth.app.integration.sync.checkpoint.CheckpointRestorePlan
import com.familyhealth.app.integration.sync.checkpoint.CheckpointRetention
import com.familyhealth.app.integration.sync.checkpoint.CheckpointStore
import com.familyhealth.app.integration.sync.crypto.SyncCheckpointCodec
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeException
import com.familyhealth.app.integration.sync.transport.CheckpointRef
import com.familyhealth.app.integration.sync.transport.SyncPaths
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What a checkpoint write did. It never throws: a failure is a value, so a good sync stays a good sync. */
sealed interface CheckpointWriteResult {
    /** This device's newest checkpoint is younger than 24 hours. Nothing was built or uploaded. */
    data object NotDue : CheckpointWriteResult

    /** [ref] is on the transport; [trashed] of this device's older checkpoints were moved to the trash. */
    data class Written(val ref: CheckpointRef, val trashed: Int) : CheckpointWriteResult

    /** Building, encoding, listing or uploading failed. The next run finds the checkpoint still due and tries again. */
    data class Failed(val cause: Throwable) : CheckpointWriteResult
}

/**
 * Writes this device's checkpoint (docs/SYNC-PLAN.md, "Checkpoint"): builds it from the [store], seals it with the family key
 * under its own path, uploads it, then trims this device's surplus beyond [CheckpointRetention.KEEP]. Only this device's own
 * checkpoints are ever trashed.
 */
class CheckpointWriter(
    private val store: CheckpointStore,
    private val transport: SyncTransport,
    private val familyKey: ByteArray,
    private val deviceId: String,
    private val codec: SyncCheckpointCodec = SyncCheckpointCodec(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val keep: Int = CheckpointRetention.KEEP,
) {
    /** Writes one if this device has none, or its newest is more than 24 hours old. */
    suspend fun writeIfDue(): CheckpointWriteResult = guarded {
        val own = transport.listCheckpoints(deviceId)
        if (CheckpointRetention.isDue(own, deviceId, clock())) writeNow() else CheckpointWriteResult.NotDue
    }

    /** Writes one regardless of the age of the last (right after the family is created). */
    suspend fun write(): CheckpointWriteResult = guarded { writeNow() }

    private suspend fun writeNow(): CheckpointWriteResult {
        val createdAt = clock()
        val name = CheckpointNames.format(createdAt)
        val path = SyncPaths.checkpointPath(deviceId, name)
        val checkpoint = store.buildCheckpoint(createdAt)
        val bytes = codec.encode(checkpoint, familyKey, path)
        val ref = try {
            transport.uploadCheckpoint(deviceId, name, bytes)
        } finally {
            bytes.fill(0)
        }
        return CheckpointWriteResult.Written(ref, trimSurplus(ref))
    }

    /** Housekeeping: a failure here must not undo the upload, and the next write trims again. Returns how many were trashed. */
    private suspend fun trimSurplus(uploaded: CheckpointRef): Int {
        return try {
            // The listing may not show the file just uploaded yet (Drive is eventually consistent), so add it exactly once.
            val known = transport.listCheckpoints(deviceId).filter { it.id != uploaded.id } + uploaded
            val surplus = CheckpointRetention.toTrash(known, deviceId, keep).filter { it.id != uploaded.id }
            var count = 0
            for (old in surplus) {
                try {
                    transport.trash(old)
                    count++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Left for the next write.
                }
            }
            count
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            0
        }
    }

    private suspend fun guarded(block: suspend () -> CheckpointWriteResult): CheckpointWriteResult = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        CheckpointWriteResult.Failed(error)
    }
}

/** Why a restore did not finish. The screen words each one in plain language. */
enum class RestoreFailure {
    /** Offline, rate limited or a Drive server error. */
    NETWORK,

    /** Drive needs to be authorized again. */
    RECONNECT,

    /** Every candidate checkpoint was unreadable (damaged, or sealed with another key). */
    UNREADABLE,
    OTHER,
}

/** Where a join or reinstall restore stands. [Done], [NoCheckpoint], [UpdateNeeded] and [Failed] are the end of one attempt. */
sealed interface RestoreState {
    /** No attempt has been made in this process (or the phone left the family). */
    data object Idle : RestoreState

    data object Running : RestoreState

    /** The checkpoint was applied. [applied] is `CheckpointRestoreSummary.applied`. */
    data class Done(val applied: Int) : RestoreState

    /** The first phone has not written a checkpoint yet: open Family sync there and tap Sync now. */
    data object NoCheckpoint : RestoreState

    /** Checkpoints exist but all are from a newer app version than this one. */
    data object UpdateNeeded : RestoreState

    data class Failed(val failure: RestoreFailure) : RestoreState
}

/**
 * One restore attempt: lists every device's checkpoints, picks the newest this build can read
 * ([CheckpointRestorePlan.pickCheckpoint]), downloads, decrypts and hands it to the [store]. It has no side effects on flags
 * or scheduling; [RestoreController] adds those. Checkpoints are fetched newest name first and only until a usable one
 * is applied, so the older ones are not downloaded. An unreadable file is skipped in favour of the next newest.
 */
class CheckpointRestorer(
    private val store: CheckpointStore,
    private val transport: SyncTransport,
    private val familyKey: ByteArray,
    private val codec: SyncCheckpointCodec = SyncCheckpointCodec(),
    private val localSchemaVersion: Int = SyncFormat.CURRENT_SCHEMA_VERSION,
) {
    suspend fun restore(): RestoreState = try {
        attempt()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: SyncTransportFailure) {
        RestoreState.Failed(
            when (failure) {
                is SyncTransportFailure.AuthRequired -> RestoreFailure.RECONNECT
                is SyncTransportFailure.Transient -> RestoreFailure.NETWORK
                is SyncTransportFailure.NotFound, is SyncTransportFailure.Other -> RestoreFailure.OTHER
            },
        )
    } catch (_: Exception) {
        RestoreState.Failed(RestoreFailure.OTHER)
    }

    private suspend fun attempt(): RestoreState {
        val byName = transport.listCheckpoints(null)
            .filter { CheckpointNames.parse(it.name) != null }
            .groupBy { it.name }
            .toSortedMap(reverseOrder())
        var newerSchema = false
        var unreadable = false
        for (group in byName.values) {
            val envelopes = HashMap<String, ByteArray>()
            val candidates = ArrayList<CheckpointCandidate>()
            for (ref in group.sortedBy { it.deviceId }) {
                val envelope = transport.download(ref)
                val header = try {
                    codec.peekHeader(envelope)
                } catch (_: SyncEnvelopeException) {
                    unreadable = true
                    continue
                }
                candidates += CheckpointCandidate(ref, header)
                envelopes[ref.id] = envelope
            }
            if (CheckpointRestorePlan.hasNewerSchema(candidates, localSchemaVersion)) newerSchema = true
            while (true) {
                val pick = CheckpointRestorePlan.pickCheckpoint(candidates, localSchemaVersion) ?: break
                candidates.remove(pick)
                val checkpoint = try {
                    codec.decode(envelopes.getValue(pick.ref.id), familyKey, pick.ref.path)
                } catch (_: SyncEnvelopeException) {
                    unreadable = true
                    continue
                }
                val summary = store.restoreFromCheckpoint(checkpoint)
                if (summary.rejectedNewerSchema) {
                    newerSchema = true
                    continue
                }
                return RestoreState.Done(summary.applied)
            }
        }
        return when {
            newerSchema -> RestoreState.UpdateNeeded
            unreadable -> RestoreState.Failed(RestoreFailure.UNREADABLE)
            else -> RestoreState.NoCheckpoint
        }
    }
}

/**
 * The restore a joined or reinstalled phone must finish before it syncs (docs/SYNC-PLAN.md, "Join and restore are the same
 * path"). Pure Kotlin: the flag, the key, the transport and the "sync now" request are passed in.
 *
 * - [resume] does nothing unless the restore-pending flag is set. While the flag is set the worker refuses to run.
 * - One attempt per call, never a loop. [resume] with `auto = true` (app start, opening Family sync) is skipped once an
 *   attempt has already been made in this process, so a screen rotation cannot retry; the "Try again" button passes false.
 * - Only [RestoreState.Done] clears the flag, and only then a normal sync is requested to pull the chunks above the
 *   checkpoint's vector. Anything else, including a process kill mid-restore, leaves the flag set so a later attempt resumes.
 *   Restoring the same checkpoint twice is harmless.
 * - A restore that needs Drive authorization tries the silent [refresh] once.
 */
class RestoreController(
    private val isPending: () -> Boolean,
    private val clearPending: () -> Unit,
    private val store: () -> CheckpointStore?,
    /** A fresh copy of the family key on every call; wiped after the attempt. */
    private val familyKey: () -> ByteArray?,
    private val transport: () -> SyncTransport,
    private val requestSync: () -> Unit,
    private val refresh: suspend () -> Boolean = { false },
    private val codec: SyncCheckpointCodec = SyncCheckpointCodec(),
    private val localSchemaVersion: Int = SyncFormat.CURRENT_SCHEMA_VERSION,
) {
    private val mutableState = MutableStateFlow<RestoreState>(RestoreState.Idle)
    private val running = AtomicBoolean(false)

    val state: StateFlow<RestoreState> get() = mutableState

    suspend fun resume(auto: Boolean): RestoreState {
        if (!isPending()) return mutableState.value
        if (auto && mutableState.value != RestoreState.Idle) return mutableState.value
        if (!running.compareAndSet(false, true)) return mutableState.value
        try {
            mutableState.value = RestoreState.Running
            var result = attemptOnce()
            if (result == RestoreState.Failed(RestoreFailure.RECONNECT) && refresh()) result = attemptOnce()
            if (result is RestoreState.Done) {
                clearPending()
                runCatching(requestSync)
            }
            mutableState.value = result
            return result
        } catch (cancelled: CancellationException) {
            mutableState.value = RestoreState.Idle
            throw cancelled
        } finally {
            running.set(false)
        }
    }

    /** Forgets the last attempt, for when the phone leaves the family. */
    fun reset() {
        if (!running.get()) mutableState.value = RestoreState.Idle
    }

    private suspend fun attemptOnce(): RestoreState {
        val checkpoints = store() ?: return RestoreState.Failed(RestoreFailure.OTHER)
        val key = familyKey() ?: return RestoreState.Failed(RestoreFailure.OTHER)
        return try {
            CheckpointRestorer(checkpoints, transport(), key, codec, localSchemaVersion).restore()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            RestoreState.Failed(RestoreFailure.OTHER)
        } finally {
            key.fill(0)
        }
    }
}
