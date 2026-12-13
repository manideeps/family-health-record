package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeHeader
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeKind
import com.familyhealth.app.integration.sync.transport.CheckpointRef

/**
 * What applying a checkpoint means, worked out without touching a database.
 *
 * [changes] is in apply order: rows by `(lamport, deviceId)`, then the append-only events, then the DoseEvent
 * tombstones, then the parked changes by `(lamport, deviceId, sequence)`. Ties beyond those keys are broken by
 * entity type and id, so the order never depends on how the source listed things.
 *
 * [cursorUpdates] holds `max(existing, vector[origin])` for every origin in the checkpoint's vector. Applied cursors
 * only ever move forward. A caller that must not touch its own origin's cursor filters that key out.
 */
data class CheckpointRestorePlan(
    val changes: List<SyncChangeRecord>,
    val cursorUpdates: Map<String, Long>,
) {
    companion object {
        private val byClock = compareBy<SyncChangeRecord>({ it.lamport }, { it.deviceId }, { it.entityType }, { it.entityId })
        private val parkedOrder = compareBy<SyncChangeRecord>({ it.lamport }, { it.deviceId }, { it.sequence }, { it.entityType }, { it.entityId })

        fun build(checkpoint: SyncCheckpoint, localCursors: Map<String, Long>): CheckpointRestorePlan {
            val (tombstones, events) = checkpoint.events.partition { it.operation == SyncCheckpoint.OP_DELETE }
            val changes = ArrayList<SyncChangeRecord>(checkpoint.rows.size + checkpoint.events.size + checkpoint.parked.size)
            changes += checkpoint.rows.sortedWith(byClock)
            changes += events.sortedWith(byClock)
            changes += tombstones.sortedWith(byClock)
            changes += checkpoint.parked.sortedWith(parkedOrder)
            val cursors = checkpoint.vector.mapValues { (origin, sequence) -> maxOf(localCursors[origin] ?: 0L, sequence) }
            return CheckpointRestorePlan(changes, cursors)
        }

        /**
         * The checkpoint to restore from: the newest by creation time (the name, `yyyyMMdd-HHmmss` in UTC) among
         * those whose schema is not newer than [localSchemaVersion]. A tie on time prefers the higher schema, then the
         * smaller device id, so every phone picks the same file. Null if none is usable.
         */
        fun pickCheckpoint(candidates: List<CheckpointCandidate>, localSchemaVersion: Int): CheckpointCandidate? =
            candidates
                .filter { it.header.kind == SyncEnvelopeKind.CHECKPOINT && it.header.schemaVersion <= localSchemaVersion }
                .filter { CheckpointNames.parse(it.ref.name) != null }
                .maxWithOrNull(
                    compareBy<CheckpointCandidate>({ CheckpointNames.parse(it.ref.name) }, { it.header.schemaVersion })
                        .thenByDescending { it.ref.deviceId },
                )

        /** True if some checkpoint exists that this build is too old to read. Use it to say "update the app". */
        fun hasNewerSchema(candidates: List<CheckpointCandidate>, localSchemaVersion: Int): Boolean =
            candidates.any { it.header.kind == SyncEnvelopeKind.CHECKPOINT && it.header.schemaVersion > localSchemaVersion }
    }
}

/** A listed checkpoint with its key-less envelope header (see `SyncChunkCodec.peekHeader`). */
data class CheckpointCandidate(val ref: CheckpointRef, val header: SyncEnvelopeHeader)
