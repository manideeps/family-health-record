package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.domain.sync.SyncChangeRecord

/**
 * Where a checkpoint's content comes from. The implementation (over the repository) decides what to include; the
 * builder only checks that what it got is well formed. Sequences are read once, in order.
 */
interface CheckpointSource {
    val schemaVersion: Int
    val deviceId: String
    val deviceDisplayName: String

    /** One synthetic UPSERT per synced row (hlc as lamport, hlcDevice as deviceId, full row JSON), soft-deleted rows included. */
    fun syncedRows(): Sequence<SyncChangeRecord>

    /** DoseEvent and InventoryEvent rows as UPSERTs. */
    fun appendOnlyEvents(): Sequence<SyncChangeRecord>

    /** DoseEvent DELETE changes, so an undone dose stays undone on a restored phone. */
    fun doseTombstones(): Sequence<SyncChangeRecord>

    /** Changes waiting in the parked table, with their origin sequence. */
    fun parked(): Sequence<SyncChangeRecord>

    /** For each origin, the highest origin sequence applied (own origin: own last sequence). */
    fun vector(): Map<String, Long>
}

class InvalidCheckpointException(message: String) : IllegalArgumentException(message)

/** Pure: assembles a [SyncCheckpoint] from a [CheckpointSource] and rejects malformed input. */
object CheckpointBuilder {
    fun build(source: CheckpointSource, createdAt: Long): SyncCheckpoint {
        val rows = source.syncedRows().toList()
        val events = source.appendOnlyEvents().toList()
        val tombstones = source.doseTombstones().toList()
        val parked = source.parked().toList()
        val vector = source.vector()

        rows.forEach { validate(it, "row") }
        events.forEach { validate(it, "event") }
        tombstones.forEach { validate(it, "tombstone") }
        parked.forEach { validate(it, "parked change") }

        tombstones.forEach {
            if (it.operation != SyncCheckpoint.OP_DELETE || it.entityType != "DoseEvent") {
                throw InvalidCheckpointException("Tombstone ${it.entityType}/${it.entityId} must be a DoseEvent DELETE")
            }
        }
        (rows + events).forEach {
            if (it.operation != SyncCheckpoint.OP_UPSERT) {
                throw InvalidCheckpointException("Checkpoint row ${it.entityType}/${it.entityId} must be an UPSERT")
            }
        }
        parked.forEach {
            if (it.sequence <= 0) {
                throw InvalidCheckpointException("Parked change ${it.entityType}/${it.entityId} has no origin sequence")
            }
        }
        vector.forEach { (origin, sequence) ->
            if (origin.isBlank() || sequence < 0) throw InvalidCheckpointException("Invalid vector entry for '$origin'")
        }

        // A key may appear once across rows, events and tombstones: a dose that is both present and deleted is ambiguous.
        val seen = HashSet<Pair<String, String>>(rows.size + events.size + tombstones.size)
        for (record in rows.asSequence() + events.asSequence() + tombstones.asSequence()) {
            if (!seen.add(record.entityType to record.entityId)) {
                throw InvalidCheckpointException("Duplicate checkpoint entry ${record.entityType}/${record.entityId}")
            }
        }

        return SyncCheckpoint(
            schemaVersion = source.schemaVersion,
            deviceId = source.deviceId,
            deviceDisplayName = source.deviceDisplayName,
            createdAt = createdAt,
            vector = vector,
            rows = rows,
            events = events + tombstones,
            parked = parked,
        )
    }

    private fun validate(record: SyncChangeRecord, what: String) {
        if (record.entityType.isBlank() || record.entityId.isBlank()) {
            throw InvalidCheckpointException("A $what has no entity type or id")
        }
        if (record.deviceId.isBlank()) {
            throw InvalidCheckpointException("The $what ${record.entityType}/${record.entityId} has no device id")
        }
        if (record.lamport <= 0 && record.entityType !in SyncCheckpoint.APPEND_ONLY_TYPES) {
            throw InvalidCheckpointException("The $what ${record.entityType}/${record.entityId} has no clock (lamport ${record.lamport})")
        }
    }
}
