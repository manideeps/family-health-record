package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.domain.sync.SyncChangeRecord
import kotlinx.serialization.Serializable

/**
 * A full, logical snapshot of the family vault as one device sees it. A joining or reinstalled phone applies the
 * newest compatible checkpoint instead of replaying every chunk from the start.
 *
 * Records reuse [SyncChangeRecord] so that applying a checkpoint goes through the same applier as a chunk:
 *
 * - [rows]: one synthetic versioned UPSERT per synced row, soft-deleted rows included. `lamport` is the row's hlc,
 *   `deviceId` its hlcDevice and `fieldPatchJson` the full row JSON. `sequence` is 0 (a row has no single origin sequence).
 * - [events]: the append-only DoseEvent and InventoryEvent rows (UPSERT), plus the DoseEvent DELETE tombstones, so
 *   that an undone dose cannot come back on a restored phone. Tombstones are told apart by `operation == "DELETE"`.
 * - [parked]: changes this device could not apply yet, as originally received, with their origin sequence.
 * - [vector]: for each origin, the highest origin sequence this checkpoint covers. A restore moves the applied
 *   cursors up to it.
 */
@Serializable
data class SyncCheckpoint(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val schemaVersion: Int,
    val deviceId: String,
    val deviceDisplayName: String,
    val createdAt: Long,
    val vector: Map<String, Long>,
    val rows: List<SyncChangeRecord>,
    val events: List<SyncChangeRecord>,
    val parked: List<SyncChangeRecord>,
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1

        /** Entity types that are append-only: they have no row version, so a lamport of 0 is acceptable. */
        val APPEND_ONLY_TYPES: Set<String> = setOf("DoseEvent", "InventoryEvent")

        const val OP_UPSERT = "UPSERT"
        const val OP_DELETE = "DELETE"
    }
}
