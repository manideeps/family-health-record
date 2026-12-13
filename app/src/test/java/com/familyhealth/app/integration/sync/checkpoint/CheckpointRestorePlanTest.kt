package com.familyhealth.app.integration.sync.checkpoint

import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeHeader
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeKind
import com.familyhealth.app.integration.sync.transport.CheckpointRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckpointRestorePlanTest {
    @Test fun `changes are ordered rows then events then tombstones then parked`() {
        val checkpoint = sampleCheckpoint().copy(
            rows = listOf(
                row(id = "m3", lamport = 30, device = "phoneA"),
                row(id = "m1", lamport = 10, device = "phoneB"),
                row(id = "m2", lamport = 10, device = "phoneA"),
            ),
            events = listOf(
                row("DoseEvent", "dDel", lamport = 1, operation = "DELETE"),
                row("DoseEvent", "d2", lamport = 12),
                row("InventoryEvent", "i1", lamport = 0),
                row("DoseEvent", "d1", lamport = 11),
            ),
            parked = listOf(
                row("Reminder", "rB", lamport = 5, device = "phoneB", sequence = 9),
                row("Reminder", "rA2", lamport = 5, device = "phoneA", sequence = 8),
                row("Reminder", "rA1", lamport = 5, device = "phoneA", sequence = 2),
                row("Reminder", "rLow", lamport = 1, device = "phoneC", sequence = 100),
            ),
        )

        val plan = CheckpointRestorePlan.build(checkpoint, emptyMap())

        assertEquals(
            listOf(
                "m2", "m1", "m3", // (lamport, deviceId): 10/phoneA, 10/phoneB, 30/phoneA
                "i1", "d1", "d2", // events by lamport
                "dDel", // tombstones after events, whatever their lamport
                "rLow", "rA1", "rA2", "rB", // parked: lamport, device, sequence
            ),
            plan.changes.map { it.entityId },
        )
    }

    @Test fun `order does not depend on how the source listed the rows`() {
        val rows = (1..20).map { row(id = "m$it", lamport = (it % 4).toLong() + 1, device = if (it % 2 == 0) "a" else "b") }
        val a = CheckpointRestorePlan.build(sampleCheckpoint().copy(rows = rows), emptyMap())
        val b = CheckpointRestorePlan.build(sampleCheckpoint().copy(rows = rows.reversed()), emptyMap())

        assertEquals(a.changes.filter { it.entityType == "Medicine" }, b.changes.filter { it.entityType == "Medicine" })
    }

    @Test fun `cursor updates take the larger of local and vector for every origin`() {
        val checkpoint = sampleCheckpoint().copy(vector = mapOf("phoneA" to 7L, "phoneB" to 3L, "phoneC" to 11L))

        val plan = CheckpointRestorePlan.build(checkpoint, mapOf("phoneA" to 9L, "phoneB" to 1L, "phoneZ" to 50L))

        assertEquals(mapOf("phoneA" to 9L, "phoneB" to 3L, "phoneC" to 11L), plan.cursorUpdates)
    }

    @Test fun `an empty checkpoint changes nothing`() {
        val plan = CheckpointRestorePlan.build(
            sampleCheckpoint().copy(rows = emptyList(), events = emptyList(), parked = emptyList(), vector = emptyMap()),
            mapOf("phoneA" to 4L),
        )

        assertEquals(emptyList<Any>(), plan.changes)
        assertEquals(emptyMap<String, Long>(), plan.cursorUpdates)
    }

    // --- pickCheckpoint

    private fun candidate(device: String, name: String, schema: Int = 23, kind: SyncEnvelopeKind = SyncEnvelopeKind.CHECKPOINT) =
        CheckpointCandidate(CheckpointRef("id-$device-$name", device, name), SyncEnvelopeHeader(kind, 1, schema))

    @Test fun `picks the newest by name across devices`() {
        val newest = candidate("phoneB", "20261205-101500")
        val picked = CheckpointRestorePlan.pickCheckpoint(
            listOf(candidate("phoneA", "20261204-235959"), newest, candidate("phoneA", "20261205-101459")),
            23,
        )

        assertSame(newest, picked)
    }

    @Test fun `skips checkpoints from a newer schema even when they are newest`() {
        val usable = candidate("phoneA", "20261204-100000", schema = 23)
        val candidates = listOf(usable, candidate("phoneB", "20261205-100000", schema = 24))

        assertSame(usable, CheckpointRestorePlan.pickCheckpoint(candidates, 23))
        assertTrue(CheckpointRestorePlan.hasNewerSchema(candidates, 23))
    }

    @Test fun `an older schema checkpoint is usable`() {
        val old = candidate("phoneA", "20261204-100000", schema = 21)

        assertSame(old, CheckpointRestorePlan.pickCheckpoint(listOf(old), 23))
        assertFalse(CheckpointRestorePlan.hasNewerSchema(listOf(old), 23))
    }

    @Test fun `returns null when nothing is usable`() {
        assertNull(CheckpointRestorePlan.pickCheckpoint(emptyList(), 23))
        assertNull(CheckpointRestorePlan.pickCheckpoint(listOf(candidate("phoneA", "20261205-100000", schema = 24)), 23))
        assertNull(CheckpointRestorePlan.pickCheckpoint(listOf(candidate("phoneA", "20261205-100000", kind = SyncEnvelopeKind.CHUNK)), 23))
    }

    @Test fun `ignores names that are not real dates`() {
        val real = candidate("phoneA", "20261204-100000")

        assertSame(real, CheckpointRestorePlan.pickCheckpoint(listOf(candidate("phoneB", "99999999-999999"), real), 23))
    }

    @Test fun `a tie on time prefers the higher schema then the smaller device id`() {
        val low = candidate("phoneA", "20261205-100000", schema = 21)
        val high = candidate("phoneB", "20261205-100000", schema = 23)
        val highOtherDevice = candidate("phoneC", "20261205-100000", schema = 23)

        assertSame(high, CheckpointRestorePlan.pickCheckpoint(listOf(low, highOtherDevice, high), 23))
        assertSame(high, CheckpointRestorePlan.pickCheckpoint(listOf(high, highOtherDevice, low), 23))
    }
}
