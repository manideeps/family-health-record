package com.familyhealth.app.integration.sync.checkpoint

/**
 * What the checkpoint writer and the restore need from the local database, without any Room type. The repository-backed
 * implementation is `RepositorySyncLedger`; tests use an in-memory fake.
 */
interface CheckpointStore {
    /** A full logical snapshot of the synced vault as this phone holds it. */
    suspend fun buildCheckpoint(createdAt: Long): SyncCheckpoint

    /**
     * Applies [checkpoint] to this phone. Idempotent: applying the same checkpoint again changes nothing, which is what lets a
     * restore that was cut short be run again.
     */
    suspend fun restoreFromCheckpoint(checkpoint: SyncCheckpoint): CheckpointRestoreSummary
}
