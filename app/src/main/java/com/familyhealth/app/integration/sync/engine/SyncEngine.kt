package com.familyhealth.app.integration.sync.engine

import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncCompatibility
import com.familyhealth.app.domain.sync.SyncImportSummary
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeException
import com.familyhealth.app.integration.sync.transport.ChunkRef
import com.familyhealth.app.integration.sync.transport.SyncPaths
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.CancellationException

/**
 * What the engine needs from the local database. The Room repository implements this later (S2 follow-up); tests use
 * an in-memory fake. The engine never touches the database any other way.
 */
interface SyncLedger {
    val deviceId: String

    /** The Room/sync schema version of this build. Chunks from a newer schema are not applied. */
    val localSchemaVersion: Int

    /** This device's own rows with `sequence > seq`, ascending by sequence, at most [limit]. Never relayed rows. */
    suspend fun ownChangesAfter(seq: Long, limit: Int): List<SyncChangeRecord>

    /** The highest own sequence known to be safely on the transport. 0 when nothing has been pushed. */
    suspend fun acknowledgedSequence(): Long

    /** Records that every own row up to [seq] is on the transport. Never moves backwards. */
    suspend fun acknowledgeThrough(seq: Long)

    /** The highest sequence of [origin] that has been applied locally. 0 when nothing has. */
    suspend fun appliedCursor(origin: String): Long

    /**
     * Applies the bundle and advances the origin's cursor in one step. Must be idempotent for rows at or below the
     * cursor. Throws if it cannot apply; the cursor must then be unchanged.
     */
    suspend fun apply(bundle: SyncBundle): SyncImportSummary
}

/** Why a sync step stopped. */
sealed interface SyncFailure {
    /** The transport's account is not the pinned one. Nothing was written. */
    data class AccountMismatch(val expected: String, val actual: String) : SyncFailure

    data class Transport(val failure: SyncTransportFailure) : SyncFailure {
        val retryable: Boolean get() = failure.retryable
    }

    /** A chunk could not be decrypted, authenticated or read. It is never skipped. */
    data class CorruptChunk(val path: String, val reason: SyncEnvelopeException.Reason) : SyncFailure

    /** A chunk decrypted but disagrees with where it was found (origin or range). */
    data class UnexpectedChunkContent(val path: String) : SyncFailure

    /** The local ledger refused or failed. */
    data class Ledger(val message: String) : SyncFailure
}

data class PushResult(
    val chunksUploaded: Int,
    /** Chunks whose name already existed on the transport; they were not re-uploaded but are acknowledged. */
    val chunksAlreadyPresent: Int,
    val rowsAcknowledged: Int,
    val acknowledgedThrough: Long,
    val failure: SyncFailure?,
) {
    val ok: Boolean get() = failure == null
}

data class OriginPullResult(
    val origin: String,
    val chunksApplied: Int,
    val appliedThrough: Long,
    /** A chunk from a newer schema is waiting: show "Update the app to keep syncing". */
    val updateNeeded: Boolean,
    val failure: SyncFailure?,
    val summaries: List<SyncImportSummary>,
)

data class PullResult(
    val origins: List<OriginPullResult>,
    /** A failure that stopped the whole pull (wrong account, listing failed, authorization lost). */
    val failure: SyncFailure?,
) {
    val updateNeeded: Boolean get() = origins.any { it.updateNeeded }
    val chunksApplied: Int get() = origins.sumOf { it.chunksApplied }
    val ok: Boolean get() = failure == null && origins.all { it.failure == null && !it.updateNeeded }
}

data class SyncResult(val push: PushResult, val pull: PullResult?)

/**
 * Push and pull of immutable encrypted change chunks over a [SyncTransport]. Pure Kotlin, no Android types, no
 * scheduling: workers call [push] and [pull] and decide on retries from the results.
 *
 * Safety rules, each covered by tests:
 * - The account behind the transport must equal [expectedAccountEmail] before anything is written or applied.
 * - A push acknowledges a range only after `uploadChunk` returned success, and stops at the first failure.
 * - A pull applies each origin's chunks in order and stops that origin at the first problem; it never skips a chunk.
 * - A chunk from a newer schema is not applied.
 *
 * Not safe to run [push] and [pull] concurrently with themselves; serialise calls (one worker at a time).
 */
class SyncEngine(
    private val ledger: SyncLedger,
    private val transport: SyncTransport,
    private val codec: SyncChunkCodec,
    private val familyKey: ByteArray,
    private val expectedAccountEmail: String,
    private val maxRowsPerChunk: Int = DEFAULT_MAX_ROWS_PER_CHUNK,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    init {
        require(maxRowsPerChunk > 0) { "maxRowsPerChunk must be positive" }
    }

    suspend fun sync(): SyncResult {
        val push = push()
        if (push.failure is SyncFailure.AccountMismatch || (push.failure as? SyncFailure.Transport)?.failure is SyncTransportFailure.AuthRequired) {
            return SyncResult(push, null)
        }
        return SyncResult(push, pull())
    }

    suspend fun push(): PushResult {
        checkAccount()?.let { return PushResult(0, 0, 0, ledger.acknowledgedSequence(), it) }
        var uploaded = 0
        var alreadyPresent = 0
        var rows = 0
        var acknowledged = ledger.acknowledgedSequence()
        while (true) {
            val changes = try {
                ledger.ownChangesAfter(acknowledged, maxRowsPerChunk)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                return PushResult(uploaded, alreadyPresent, rows, acknowledged, SyncFailure.Ledger(error.message.orEmpty()))
            }
            if (changes.isEmpty()) break
            val problem = validateOwnRows(changes, acknowledged)
            if (problem != null) return PushResult(uploaded, alreadyPresent, rows, acknowledged, SyncFailure.Ledger(problem))
            val start = changes.first().sequence
            val end = changes.last().sequence
            val bundle = SyncBundle(
                schemaVersion = ledger.localSchemaVersion,
                deviceId = ledger.deviceId,
                deviceDisplayName = changes.first().deviceDisplayName,
                exportedAt = clock(),
                seqStart = start,
                seqEnd = end,
                changes = changes,
            )
            val created = try {
                val bytes = codec.encodeChunk(bundle, familyKey, SyncPaths.chunkPath(ledger.deviceId, start, end))
                transport.uploadChunk(ledger.deviceId, start, end, bytes)
            } catch (error: SyncTransportFailure) {
                return PushResult(uploaded, alreadyPresent, rows, acknowledged, SyncFailure.Transport(error))
            }
            // The upload call returned: only now is the range safe to acknowledge.
            try {
                ledger.acknowledgeThrough(end)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                return PushResult(uploaded, alreadyPresent, rows, acknowledged, SyncFailure.Ledger(error.message.orEmpty()))
            }
            if (created) uploaded++ else alreadyPresent++
            rows += changes.size
            acknowledged = end
        }
        return PushResult(uploaded, alreadyPresent, rows, acknowledged, null)
    }

    suspend fun pull(): PullResult {
        checkAccount()?.let { return PullResult(emptyList(), it) }
        val origins = try {
            transport.listOrigins().filter { it != ledger.deviceId }
        } catch (error: SyncTransportFailure) {
            return PullResult(emptyList(), SyncFailure.Transport(error))
        }
        val results = mutableListOf<OriginPullResult>()
        for (origin in origins) {
            val result = pullOrigin(origin)
            results += result
            val failure = result.failure
            if (failure is SyncFailure.Transport && failure.failure is SyncTransportFailure.AuthRequired) {
                return PullResult(results, failure)
            }
        }
        return PullResult(results, null)
    }

    private suspend fun pullOrigin(origin: String): OriginPullResult {
        var cursor = ledger.appliedCursor(origin)
        var applied = 0
        val summaries = mutableListOf<SyncImportSummary>()

        fun stopped(failure: SyncFailure?, updateNeeded: Boolean = false) =
            OriginPullResult(origin, applied, cursor, updateNeeded, failure, summaries)

        val chunks: List<ChunkRef> = try {
            transport.listChunks(origin)
                .filter { it.seqEnd > cursor }
                .sortedWith(compareBy({ it.seqStart }, { it.seqEnd }))
        } catch (error: SyncTransportFailure) {
            return stopped(SyncFailure.Transport(error))
        }
        for (chunk in chunks) {
            val envelope = try {
                transport.download(chunk)
            } catch (error: SyncTransportFailure) {
                return stopped(SyncFailure.Transport(error))
            }
            val bundle = try {
                val header = codec.peekHeader(envelope)
                if (!SyncCompatibility.canApply(header.schemaVersion, ledger.localSchemaVersion)) {
                    return stopped(null, updateNeeded = true)
                }
                codec.decodeChunk(envelope, familyKey, chunk.path)
            } catch (error: SyncEnvelopeException) {
                return stopped(SyncFailure.CorruptChunk(chunk.path, error.reason))
            }
            if (bundle.deviceId != origin || bundle.seqStart != chunk.seqStart || bundle.seqEnd != chunk.seqEnd) {
                return stopped(SyncFailure.UnexpectedChunkContent(chunk.path))
            }
            if (!SyncCompatibility.canApply(bundle.schemaVersion, ledger.localSchemaVersion)) {
                return stopped(null, updateNeeded = true)
            }
            val summary = try {
                ledger.apply(bundle)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                return stopped(SyncFailure.Ledger(error.message.orEmpty()))
            }
            if (summary.rejectedNewerSchema) return stopped(null, updateNeeded = true)
            summaries += summary
            applied++
            cursor = maxOf(cursor, ledger.appliedCursor(origin))
        }
        return stopped(null)
    }

    /** Null when the transport's account is the pinned one; otherwise the reason to refuse. */
    private suspend fun checkAccount(): SyncFailure? {
        val actual = try {
            transport.accountEmail()
        } catch (error: SyncTransportFailure) {
            return SyncFailure.Transport(error)
        }
        return if (actual.trim().equals(expectedAccountEmail.trim(), ignoreCase = true)) {
            null
        } else {
            SyncFailure.AccountMismatch(expectedAccountEmail, actual)
        }
    }

    /** A push must only carry this device's rows, strictly after the acknowledged sequence and ascending. */
    private fun validateOwnRows(changes: List<SyncChangeRecord>, after: Long): String? {
        var previous = after
        for (change in changes) {
            if (change.deviceId != ledger.deviceId) return "Ledger returned a row from another device"
            if (change.sequence <= previous) return "Ledger returned rows out of order or at or below the acknowledged sequence"
            previous = change.sequence
        }
        return null
    }

    companion object {
        const val DEFAULT_MAX_ROWS_PER_CHUNK = 500
    }
}
