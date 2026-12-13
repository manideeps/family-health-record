package com.familyhealth.app.data.sync

import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.domain.sync.SyncImportSummary
import com.familyhealth.app.integration.sync.checkpoint.CheckpointRestoreSummary
import com.familyhealth.app.integration.sync.checkpoint.CheckpointStore
import com.familyhealth.app.integration.sync.checkpoint.SyncCheckpoint
import com.familyhealth.app.integration.sync.engine.SyncLedger

/**
 * The [SyncLedger] the Drive sync engine runs over: this device's change log and sync cursors, reached through the Room
 * repository. The repository owns every rule (what is sent, how a bundle merges, the process-wide sync lock); this class
 * only adapts it to the engine's interface.
 *
 * - Pushed rows are the device's own rows, one chunk at a time, minus legacy derived SCHEDULED reminders
 *   ([RoomHealthRepository.syncOwnChangesAfter]).
 * - The acknowledged sequence and the per-origin applied cursors live in [SyncStateStore], and only move forward.
 * - [apply] is the repository's bundle import: idempotent for rows at or below the cursor or already in the log.
 */
class RepositorySyncLedger(private val repository: RoomHealthRepository) : SyncLedger, CheckpointStore {
    override val deviceId: String get() = repository.syncDeviceId

    override val localSchemaVersion: Int = SyncFormat.CURRENT_SCHEMA_VERSION

    override suspend fun ownChangesAfter(seq: Long, limit: Int): List<SyncChangeRecord> = repository.syncOwnChangesAfter(seq, limit)

    override suspend fun acknowledgedSequence(): Long = repository.syncState.acknowledgedExportSequence()

    override suspend fun acknowledgeThrough(seq: Long) = repository.syncState.acknowledgeExportedThrough(seq)

    override suspend fun appliedCursor(origin: String): Long = repository.syncState.lastAppliedSequence(origin)

    override suspend fun apply(bundle: SyncBundle): SyncImportSummary = repository.importSyncBundle(bundle)

    override suspend fun buildCheckpoint(createdAt: Long): SyncCheckpoint = repository.buildCheckpoint(createdAt)

    override suspend fun restoreFromCheckpoint(checkpoint: SyncCheckpoint): CheckpointRestoreSummary =
        repository.restoreFromCheckpoint(checkpoint)
}
