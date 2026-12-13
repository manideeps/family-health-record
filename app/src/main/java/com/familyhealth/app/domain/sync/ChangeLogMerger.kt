package com.familyhealth.app.domain.sync

import com.familyhealth.app.domain.model.AuditStamp

/** Spec §6.17 merge rules for offline changelog bundles (lamport LWW, append-only tables, soft-delete wins). */
object ChangeLogMerger {
    private val appendOnlyTypes = setOf("DoseEvent", "InventoryEvent")
    private const val UNDONE_DOSE_TYPE = "DoseEvent"

    /**
     * The changes of [bundle] this device still has to process, in `(lamport, deviceId, sequence)` order.
     * A bundle carries its sender's own rows only, so a row whose `deviceId` is not the bundle's is a relay written by an
     * older build: its `sequence` is the sender's local number, not the origin's, so it is dropped (the origin's own
     * bundle carries the real row). A row of [selfDeviceId] is this device's own change coming back and is dropped.
     * The rest are filtered by the per-origin cursor.
     */
    fun pendingChanges(
        bundle: SyncBundle,
        lastAppliedSeqByDevice: Map<String, Long>,
        selfDeviceId: String? = null,
    ): List<SyncChangeRecord> =
        bundle.changes
            .filter { change ->
                change.deviceId == bundle.deviceId &&
                    change.deviceId != selfDeviceId &&
                    change.sequence > (lastAppliedSeqByDevice[change.deviceId] ?: 0L)
            }
            .sortedWith(compareBy({ it.lamport }, { it.deviceId }, { it.sequence }))

    /**
     * The per-origin cursor after [processed] changes were each applied, ignored on purpose or parked: the highest
     * origin sequence seen for each origin. Only call it once every change in [processed] is safely stored somewhere.
     */
    fun processedThrough(processed: List<SyncChangeRecord>): Map<String, Long> =
        processed.groupBy { it.deviceId }.mapValues { (_, changes) -> changes.maxOf { it.sequence } }

    fun shouldApply(
        change: SyncChangeRecord,
        localAudit: AuditStamp?,
        localHasRecord: Boolean,
        localHasDoseTombstone: Boolean = false,
    ): MergeDecision {
        if (change.entityType == UNDONE_DOSE_TYPE && change.operation == "DELETE") {
            // An undone dose (R-1) is the one append-only record that is removed. The DELETE is applied even where
            // the dose is absent, so the importer records it in its change log as a tombstone: a DELETE that arrives
            // before its UPSERT, or a bundle that echoes the UPSERT back, must not bring the dose back.
            // A DELETE already in the change log (this device's own undo, or a bundle seen twice) is a no-op.
            return if (localHasRecord || !localHasDoseTombstone) MergeDecision.Apply else MergeDecision.SkipAlreadyPresent
        }
        if (appendOnlyTypes.contains(change.entityType)) {
            // Event ids are unique per log, so a genuine re-log after an undo has a new id and is not blocked here.
            if (change.entityType == UNDONE_DOSE_TYPE && localHasDoseTombstone) return MergeDecision.SkipAlreadyPresent
            return if (localHasRecord) MergeDecision.SkipAlreadyPresent else MergeDecision.Apply
        }
        return when (change.operation) {
            "DELETE" -> decideDelete(change, localAudit)
            "UPSERT" -> decideUpsert(change, localAudit, localHasRecord)
            else -> MergeDecision.SkipUnsupported
        }
    }

    /**
     * Whether [incoming] is a newer version of the row than the one held locally. Versions are `(lamport, deviceId)` of
     * the change against `(hlc, hlcDevice)` of the row, compared lexicographically: the clock first, the device id only
     * to break an exact tie so every phone picks the same winner. A soft delete is an ordinary versioned write, so
     * deletes and upserts are ordered by the same rule.
     */
    fun incomingWins(incoming: SyncChangeRecord, localAudit: AuditStamp?): Boolean {
        if (localAudit == null) return true
        return when {
            incoming.lamport > localAudit.hlc -> true
            incoming.lamport < localAudit.hlc -> false
            else -> incoming.deviceId > localAudit.hlcDevice
        }
    }

    /** True where the local row already holds exactly the version [incoming] carries (a repeat or an echo). */
    fun sameVersion(incoming: SyncChangeRecord, localAudit: AuditStamp?): Boolean =
        localAudit != null && incoming.lamport == localAudit.hlc && incoming.deviceId == localAudit.hlcDevice

    fun dualEditNotice(incoming: SyncChangeRecord, localAudit: AuditStamp?): Boolean {
        if (localAudit == null) return false
        val sameMinute = kotlin.math.abs(incoming.at - localAudit.updatedAt) <= 60_000
        return sameMinute &&
            incoming.deviceId != localAudit.updatedBy &&
            incoming.lamport != localAudit.hlc
    }

    private fun decideDelete(change: SyncChangeRecord, localAudit: AuditStamp?): MergeDecision {
        if (localAudit == null || incomingWins(change, localAudit)) return MergeDecision.Apply
        // The same version again, or a delete older than a delete already held, is what this device already has. Against a
        // live row a delete that is not newer lost to a newer edit, which is a kept-local conflict.
        return if (sameVersion(change, localAudit) || localAudit.deletedAt != null) MergeDecision.SkipAlreadyPresent else MergeDecision.SkipConflict
    }

    private fun decideUpsert(change: SyncChangeRecord, localAudit: AuditStamp?, localHasRecord: Boolean): MergeDecision {
        if (!localHasRecord || incomingWins(change, localAudit)) return MergeDecision.Apply
        return if (sameVersion(change, localAudit)) MergeDecision.SkipAlreadyPresent else MergeDecision.SkipConflict
    }
}

enum class MergeDecision {
    Apply,
    SkipAlreadyPresent,
    SkipConflict,
    SkipUnsupported,
}
