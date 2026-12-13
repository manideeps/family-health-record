package com.familyhealth.app.domain.sync

import com.familyhealth.app.domain.model.AuditStamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangeLogMergerTest {
    private val phoneA = "device-a"
    private val phoneB = "device-b"

    @Test
    fun pendingChangesSkipsAlreadyAppliedSequences() {
        val bundle = bundle(
            change(1, phoneA, lamport = 100),
            change(2, phoneA, lamport = 101),
            change(3, phoneA, lamport = 200),
        )
        val pending = ChangeLogMerger.pendingChanges(bundle, mapOf(phoneA to 2L))
        assertEquals(listOf(3L), pending.map { it.sequence })
    }

    @Test
    fun pendingChangesDropsRowsRelayedFromAnotherDevice() {
        // An older build relayed other devices' rows under its own local sequence numbers; they cannot be trusted.
        val bundle = bundle(
            change(1, phoneA, lamport = 100),
            change(2, phoneB, lamport = 101),
        )
        assertEquals(listOf(1L), ChangeLogMerger.pendingChanges(bundle, emptyMap()).map { it.sequence })
    }

    @Test
    fun pendingChangesDropsThisDevicesOwnRows() {
        val bundle = bundle(change(1, phoneA, lamport = 100), change(2, phoneA, lamport = 101))
        assertTrue(ChangeLogMerger.pendingChanges(bundle, emptyMap(), selfDeviceId = phoneA).isEmpty())
        assertEquals(2, ChangeLogMerger.pendingChanges(bundle, emptyMap(), selfDeviceId = phoneB).size)
    }

    @Test
    fun pendingChangesAreOrderedByLamportThenDeviceThenSequence() {
        val bundle = bundle(
            change(3, phoneA, lamport = 200),
            change(2, phoneA, lamport = 100),
            change(1, phoneA, lamport = 100),
        )
        assertEquals(listOf(1L, 2L, 3L), ChangeLogMerger.pendingChanges(bundle, emptyMap()).map { it.sequence })
    }

    @Test
    fun processedThroughIsTheHighestSequencePerOrigin() {
        val processed = listOf(
            change(4, phoneA, lamport = 1),
            change(9, phoneA, lamport = 2),
            change(2, phoneB, lamport = 3),
        )
        assertEquals(mapOf(phoneA to 9L, phoneB to 2L), ChangeLogMerger.processedThrough(processed))
        assertTrue(ChangeLogMerger.processedThrough(emptyList()).isEmpty())
    }

    private fun rowAt(hlc: Long, hlcDevice: String, updatedAt: Long = hlc, deletedAt: Long? = null) =
        AuditStamp(1, updatedAt, hlcDevice, hlcDevice, deletedAt = deletedAt, hlc = hlc, hlcDevice = hlcDevice)

    @Test
    fun incomingWinsUsesLamportThenDeviceId() {
        val local = rowAt(hlc = 100, hlcDevice = phoneA)
        assertTrue(ChangeLogMerger.incomingWins(change(5, phoneB, lamport = 200), local))
        assertFalse(ChangeLogMerger.incomingWins(change(5, phoneB, lamport = 50), local))
        // An exact lamport tie goes to the higher device id, on every phone alike.
        assertTrue(ChangeLogMerger.incomingWins(change(5, phoneB, lamport = 100), local))
        assertFalse(ChangeLogMerger.incomingWins(change(5, phoneA, lamport = 100), local))
        assertFalse(ChangeLogMerger.incomingWins(change(5, phoneA, lamport = 100), rowAt(hlc = 100, hlcDevice = phoneB)))
        assertTrue(ChangeLogMerger.incomingWins(change(5, phoneA, lamport = 1), null))
    }

    @Test
    fun theVersionIsTheRowsHlcNotItsUpdatedAtWallClock() {
        // The row was written by a clock that ran far ahead of its wall time: updatedAt is small, hlc is large.
        val ahead = rowAt(hlc = 5_000, hlcDevice = phoneA, updatedAt = 100)
        assertFalse(ChangeLogMerger.incomingWins(change(5, phoneB, lamport = 4_000), ahead))
        assertTrue(ChangeLogMerger.incomingWins(change(5, phoneB, lamport = 5_001), ahead))
    }

    @Test
    fun softDeleteBlocksOlderUpsert() {
        val deleted = rowAt(hlc = 500, hlcDevice = phoneA, deletedAt = 500)
        val upsert = change(6, phoneB, lamport = 400, operation = "UPSERT")
        assertEquals(MergeDecision.SkipConflict, ChangeLogMerger.shouldApply(upsert, deleted, localHasRecord = true))
    }

    @Test
    fun anUpsertNewerThanALocalDeleteRestoresTheRecord() {
        val deleted = rowAt(hlc = 500, hlcDevice = phoneA, deletedAt = 500)
        val upsert = change(6, phoneB, lamport = 900, operation = "UPSERT")
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(upsert, deleted, localHasRecord = true))
    }

    @Test
    fun aDeleteIsAnOrdinaryVersionedWriteAgainstALiveRecord() {
        val live = rowAt(hlc = 500, hlcDevice = phoneA)
        // Greater lamport wins, lesser loses to the newer edit (kept local), the tie goes to the higher device id.
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(change(6, phoneB, lamport = 501, operation = "DELETE"), live, localHasRecord = true))
        assertEquals(MergeDecision.SkipConflict, ChangeLogMerger.shouldApply(change(6, phoneB, lamport = 499, operation = "DELETE"), live, localHasRecord = true))
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(change(6, phoneB, lamport = 500, operation = "DELETE"), live, localHasRecord = true))
        // The very same version again is already held.
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(change(6, phoneA, lamport = 500, operation = "DELETE"), live, localHasRecord = true))
    }

    @Test
    fun aDeleteNewerThanALiveRecordApplies() {
        val live = rowAt(hlc = 100, hlcDevice = phoneA)
        val delete = change(6, phoneB, lamport = 400, operation = "DELETE")
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(delete, live, localHasRecord = true))
    }

    @Test
    fun aDeleteOlderThanALiveEditIsKeptLocal() {
        val live = rowAt(hlc = 900, hlcDevice = phoneA, updatedAt = 900)
        val delete = change(6, phoneB, lamport = 400, operation = "DELETE")
        assertEquals(MergeDecision.SkipConflict, ChangeLogMerger.shouldApply(delete, live, localHasRecord = true))
    }

    @Test
    fun aDeleteThatLosesToOrTiesAnAlreadyDeletedRecordIsAlreadyPresent() {
        val deleted = rowAt(hlc = 500, hlcDevice = phoneB, deletedAt = 500)
        val older = change(6, phoneA, lamport = 400, operation = "DELETE")
        val tie = change(7, phoneB, lamport = 500, operation = "DELETE")
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(older, deleted, localHasRecord = true))
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(tie, deleted, localHasRecord = true))
    }

    @Test
    fun aDeleteNewerThanAnAlreadyDeletedRecordReplacesTheStamp() {
        val deleted = rowAt(hlc = 500, hlcDevice = phoneA, deletedAt = 500)
        val newer = change(6, phoneB, lamport = 700, operation = "DELETE")
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(newer, deleted, localHasRecord = true))
    }

    @Test
    fun anIdenticalVersionIsAlreadyPresentForUpsertsAndDeletes() {
        val row = rowAt(hlc = 500, hlcDevice = phoneA)
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(change(6, phoneA, lamport = 500, operation = "UPSERT"), row, localHasRecord = true))
        val deleted = rowAt(hlc = 500, hlcDevice = phoneA, deletedAt = 500)
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(change(6, phoneA, lamport = 500, operation = "DELETE"), deleted, localHasRecord = true))
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(change(6, phoneA, lamport = 500, operation = "DELETE"), row, localHasRecord = true))
    }

    @Test
    fun anUpsertForARecordThisPhoneLacksAlwaysApplies() {
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(change(6, phoneA, lamport = 1), null, localHasRecord = false))
    }

    @Test
    fun appendOnlyDoseEventSkipsExistingRecord() {
        val dose = change(7, phoneB, lamport = 300, entityType = "DoseEvent", operation = "UPSERT")
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(dose, localAudit = null, localHasRecord = true))
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(dose, localAudit = null, localHasRecord = false))
    }

    @Test
    fun anUndoneDoseIsRemovedWhereItExists() {
        val undo = change(9, phoneA, lamport = 400, entityType = "DoseEvent", operation = "DELETE")
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(undo, localAudit = null, localHasRecord = true))
    }

    @Test
    fun anUndoForADoseNeverReceivedIsAppliedSoItIsRecordedAsATombstone() {
        val undo = change(9, phoneA, lamport = 400, entityType = "DoseEvent", operation = "DELETE")
        assertEquals(MergeDecision.Apply, ChangeLogMerger.shouldApply(undo, localAudit = null, localHasRecord = false))
    }

    @Test
    fun anUndoAlreadyInTheChangeLogIsANoOp() {
        val undo = change(9, phoneA, lamport = 400, entityType = "DoseEvent", operation = "DELETE")
        assertEquals(
            MergeDecision.SkipAlreadyPresent,
            ChangeLogMerger.shouldApply(undo, localAudit = null, localHasRecord = false, localHasDoseTombstone = true),
        )
    }

    @Test
    fun aDoseUpsertForAnUndoneDoseIsRejectedWhetherOrNotTheDoseIsStored() {
        val dose = change(7, phoneB, lamport = 300, entityType = "DoseEvent", operation = "UPSERT")
        assertEquals(
            MergeDecision.SkipAlreadyPresent,
            ChangeLogMerger.shouldApply(dose, localAudit = null, localHasRecord = false, localHasDoseTombstone = true),
        )
        assertEquals(
            MergeDecision.SkipAlreadyPresent,
            ChangeLogMerger.shouldApply(dose, localAudit = null, localHasRecord = true, localHasDoseTombstone = true),
        )
    }

    @Test
    fun aDoseUpsertForAnotherEventIsStillAppliedWhenOnlyTheUndoneOneHasATombstone() {
        // A re-log of the same slot is a new event id, so its lookup finds no tombstone.
        val relog = change(11, phoneA, lamport = 500, entityType = "DoseEvent", operation = "UPSERT")
        assertEquals(
            MergeDecision.Apply,
            ChangeLogMerger.shouldApply(relog, localAudit = null, localHasRecord = false, localHasDoseTombstone = false),
        )
    }

    @Test
    fun aTombstoneOnlyAffectsDoseEvents() {
        val stock = change(12, phoneA, lamport = 500, entityType = "InventoryEvent", operation = "UPSERT")
        assertEquals(
            MergeDecision.Apply,
            ChangeLogMerger.shouldApply(stock, localAudit = null, localHasRecord = false, localHasDoseTombstone = true),
        )
    }

    @Test
    fun otherAppendOnlyRecordsAreStillNeverDeleted() {
        val stock = change(10, phoneA, lamport = 400, entityType = "InventoryEvent", operation = "DELETE")
        assertEquals(MergeDecision.SkipAlreadyPresent, ChangeLogMerger.shouldApply(stock, localAudit = null, localHasRecord = true))
    }

    @Test
    fun dualEditNoticeWhenSameMinuteDifferentDevices() {
        val at = 1_000_000L
        val incoming = change(8, phoneB, lamport = 300, at = at)
        val local = rowAt(hlc = 250, hlcDevice = phoneA, updatedAt = at + 30_000)
        assertTrue(ChangeLogMerger.dualEditNotice(incoming, local))
    }

    @Test
    fun noDualEditNoticeForTheSameVersionTheSamePhoneOrADistantEdit() {
        val at = 1_000_000L
        val row = rowAt(hlc = 300, hlcDevice = phoneA, updatedAt = at)
        // The same lamport is the echo of a version already held, not a second edit.
        assertFalse(ChangeLogMerger.dualEditNotice(change(8, phoneB, lamport = 300, at = at), row))
        // The same device is not a second editor.
        assertFalse(ChangeLogMerger.dualEditNotice(change(8, phoneA, lamport = 301, at = at), row))
        // More than a minute apart is not a dual edit.
        assertFalse(ChangeLogMerger.dualEditNotice(change(8, phoneB, lamport = 301, at = at + 61_000), row))
        assertFalse(ChangeLogMerger.dualEditNotice(change(8, phoneB, lamport = 301, at = at), null))
    }

    private fun bundle(vararg changes: SyncChangeRecord) = SyncBundle(
        schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION,
        deviceId = phoneA,
        deviceDisplayName = "Phone A",
        exportedAt = 1,
        seqStart = changes.first().sequence,
        seqEnd = changes.last().sequence,
        changes = changes.toList(),
    )

    private fun change(
        sequence: Long,
        deviceId: String,
        lamport: Long,
        entityType: String = "Person",
        operation: String = "UPSERT",
        at: Long = lamport,
    ) = SyncChangeRecord(
        sequence = sequence,
        deviceId = deviceId,
        deviceDisplayName = deviceId,
        entityType = entityType,
        entityId = "person-1",
        operation = operation,
        fieldPatchJson = "{}",
        at = at,
        lamport = lamport,
    )
}
