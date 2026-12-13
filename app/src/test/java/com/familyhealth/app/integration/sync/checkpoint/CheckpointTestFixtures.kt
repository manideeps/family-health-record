package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.domain.sync.SyncChangeRecord

internal fun row(
    type: String = "Medicine",
    id: String = "m1",
    lamport: Long = 10,
    device: String = "phoneA",
    operation: String = "UPSERT",
    sequence: Long = 0,
    patch: String = """{"id":"$id"}""",
) = SyncChangeRecord(
    sequence = sequence,
    deviceId = device,
    deviceDisplayName = "Phone $device",
    entityType = type,
    entityId = id,
    operation = operation,
    fieldPatchJson = patch,
    at = 1_700_000_000_000L + lamport,
    lamport = lamport,
)

internal class FakeCheckpointSource(
    override val schemaVersion: Int = 23,
    override val deviceId: String = "phoneA",
    override val deviceDisplayName: String = "Phone A",
    var rows: List<SyncChangeRecord> = emptyList(),
    var events: List<SyncChangeRecord> = emptyList(),
    var tombstones: List<SyncChangeRecord> = emptyList(),
    var parkedChanges: List<SyncChangeRecord> = emptyList(),
    var vectorMap: Map<String, Long> = mapOf("phoneA" to 5L),
) : CheckpointSource {
    override fun syncedRows() = rows.asSequence()
    override fun appendOnlyEvents() = events.asSequence()
    override fun doseTombstones() = tombstones.asSequence()
    override fun parked() = parkedChanges.asSequence()
    override fun vector() = vectorMap
}

internal fun sampleCheckpoint(schemaVersion: Int = 23, deviceId: String = "phoneA") = SyncCheckpoint(
    schemaVersion = schemaVersion,
    deviceId = deviceId,
    deviceDisplayName = "Phone $deviceId",
    createdAt = 1_700_000_000_000L,
    vector = mapOf("phoneA" to 7L, "phoneB" to 3L),
    rows = listOf(row(id = "m1", lamport = 10), row("Person", "p1", lamport = 4, device = "phoneB")),
    events = listOf(
        row("DoseEvent", "d1", lamport = 11),
        row("InventoryEvent", "i1", lamport = 0),
        row("DoseEvent", "d2", lamport = 12, operation = "DELETE"),
    ),
    parked = listOf(row("Reminder", "r1", lamport = 9, device = "phoneB", sequence = 2)),
)
