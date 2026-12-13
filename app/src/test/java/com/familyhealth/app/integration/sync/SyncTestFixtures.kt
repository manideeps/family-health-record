package com.familyhealth.app.integration.sync

import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.checkpoint.CheckpointNames
import com.familyhealth.app.integration.sync.checkpoint.CheckpointRestoreSummary
import com.familyhealth.app.integration.sync.checkpoint.CheckpointStore
import com.familyhealth.app.integration.sync.checkpoint.SyncCheckpoint
import com.familyhealth.app.integration.sync.crypto.SyncCheckpointCodec
import com.familyhealth.app.integration.sync.transport.CheckpointRef
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncPaths

internal fun testKey(fill: Int = 7): ByteArray = ByteArray(32) { (it + fill).toByte() }

/** A [CheckpointStore] over nothing: builds a small checkpoint for [deviceId] and records what it is asked to restore. */
internal class FakeCheckpointStore(private val deviceId: String = "phoneA") : CheckpointStore {
    var builds = 0
    var buildFailure: Exception? = null
    val restored = mutableListOf<SyncCheckpoint>()
    var restoreAttempts = 0

    /** The next this-many restores throw before applying anything, like a database error mid-way. */
    var restoreFailuresLeft = 0
    var summary = CheckpointRestoreSummary(applied = 5)

    override suspend fun buildCheckpoint(createdAt: Long): SyncCheckpoint {
        builds++
        buildFailure?.let { throw it }
        return testCheckpoint(deviceId, createdAt)
    }

    override suspend fun restoreFromCheckpoint(checkpoint: SyncCheckpoint): CheckpointRestoreSummary {
        restoreAttempts++
        if (restoreFailuresLeft > 0) {
            restoreFailuresLeft--
            throw IllegalStateException("simulated database error")
        }
        restored += checkpoint
        return summary
    }
}

internal fun testCheckpoint(deviceId: String, createdAt: Long, schemaVersion: Int = SyncFormat.CURRENT_SCHEMA_VERSION) = SyncCheckpoint(
    schemaVersion = schemaVersion,
    deviceId = deviceId,
    deviceDisplayName = "Phone $deviceId",
    createdAt = createdAt,
    vector = mapOf(deviceId to 3L),
    rows = listOf(testChange(deviceId, 1)),
    events = emptyList(),
    parked = emptyList(),
)

/** Seals [checkpoint] under [key] and stores it for its device at the name of its creation time. */
internal suspend fun InMemorySyncTransport.putCheckpoint(checkpoint: SyncCheckpoint, key: ByteArray = testKey()): CheckpointRef {
    val name = CheckpointNames.format(checkpoint.createdAt)
    val bytes = SyncCheckpointCodec().encode(checkpoint, key, SyncPaths.checkpointPath(checkpoint.deviceId, name))
    return uploadCheckpoint(checkpoint.deviceId, name, bytes)
}

internal fun testChange(deviceId: String, sequence: Long, entityId: String = "e$sequence", name: String = "Phone $deviceId") =
    SyncChangeRecord(
        sequence = sequence,
        deviceId = deviceId,
        deviceDisplayName = name,
        entityType = "Person",
        entityId = entityId,
        operation = "UPSERT",
        fieldPatchJson = """{"name":"Person $sequence"}""",
        at = 1_700_000_000_000L + sequence,
        lamport = sequence,
    )

internal fun testBundle(
    deviceId: String = "phoneA",
    start: Long = 1,
    end: Long = 3,
    schemaVersion: Int = 21,
): SyncBundle = SyncBundle(
    schemaVersion = schemaVersion,
    deviceId = deviceId,
    deviceDisplayName = "Phone $deviceId",
    exportedAt = 1_700_000_100_000L,
    seqStart = start,
    seqEnd = end,
    changes = (start..end).map { testChange(deviceId, it) },
)
