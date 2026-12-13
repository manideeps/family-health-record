package com.familyhealth.app.integration.sync.checkpoint

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class CheckpointBuilderTest {
    private fun assertRejected(source: CheckpointSource, containing: String) {
        try {
            CheckpointBuilder.build(source, 1L)
        } catch (error: InvalidCheckpointException) {
            assertEquals(true, error.message!!.contains(containing))
            return
        }
        fail("Expected InvalidCheckpointException containing '$containing'")
    }

    @Test fun `builds a checkpoint from the source and appends tombstones to events`() {
        val source = FakeCheckpointSource(
            rows = listOf(row(id = "m1"), row("Person", "p1", lamport = 3)),
            events = listOf(row("DoseEvent", "d1", lamport = 11), row("InventoryEvent", "i1", lamport = 0)),
            tombstones = listOf(row("DoseEvent", "d2", lamport = 12, operation = "DELETE")),
            parkedChanges = listOf(row("Reminder", "r1", device = "phoneB", sequence = 4)),
            vectorMap = mapOf("phoneA" to 9L, "phoneB" to 4L),
        )

        val checkpoint = CheckpointBuilder.build(source, createdAt = 1_700_000_000_000L)

        assertEquals(SyncCheckpoint.CURRENT_FORMAT_VERSION, checkpoint.formatVersion)
        assertEquals(23, checkpoint.schemaVersion)
        assertEquals("phoneA", checkpoint.deviceId)
        assertEquals(1_700_000_000_000L, checkpoint.createdAt)
        assertEquals(listOf("m1", "p1"), checkpoint.rows.map { it.entityId })
        assertEquals(listOf("d1", "i1", "d2"), checkpoint.events.map { it.entityId })
        assertEquals(listOf("r1"), checkpoint.parked.map { it.entityId })
        assertEquals(mapOf("phoneA" to 9L, "phoneB" to 4L), checkpoint.vector)
    }

    @Test fun `an empty source gives an empty checkpoint`() {
        val checkpoint = CheckpointBuilder.build(FakeCheckpointSource(vectorMap = emptyMap()), 5L)

        assertEquals(emptyList<Any>(), checkpoint.rows + checkpoint.events + checkpoint.parked)
    }

    @Test fun `row without a device id is rejected`() {
        assertRejected(FakeCheckpointSource(rows = listOf(row(device = ""))), "no device id")
    }

    @Test fun `row with lamport zero is rejected`() {
        assertRejected(FakeCheckpointSource(rows = listOf(row(lamport = 0))), "no clock")
    }

    @Test fun `append only events may have lamport zero`() {
        val source = FakeCheckpointSource(events = listOf(row("InventoryEvent", "i1", lamport = 0), row("DoseEvent", "d1", lamport = 0)))

        assertEquals(2, CheckpointBuilder.build(source, 1L).events.size)
    }

    @Test fun `append only events still need a device id`() {
        assertRejected(FakeCheckpointSource(events = listOf(row("DoseEvent", "d1", lamport = 0, device = " "))), "no device id")
    }

    @Test fun `duplicate entity rows are rejected`() {
        assertRejected(FakeCheckpointSource(rows = listOf(row(id = "m1"), row(id = "m1", lamport = 11))), "Duplicate")
    }

    @Test fun `the same id under different types is not a duplicate`() {
        val source = FakeCheckpointSource(rows = listOf(row("Medicine", "x"), row("Person", "x")))

        assertEquals(2, CheckpointBuilder.build(source, 1L).rows.size)
    }

    @Test fun `a dose that is both present and tombstoned is rejected`() {
        val source = FakeCheckpointSource(
            events = listOf(row("DoseEvent", "d1")),
            tombstones = listOf(row("DoseEvent", "d1", operation = "DELETE")),
        )

        assertRejected(source, "Duplicate")
    }

    @Test fun `a tombstone must be a DoseEvent delete`() {
        assertRejected(FakeCheckpointSource(tombstones = listOf(row("DoseEvent", "d1"))), "DELETE")
        assertRejected(FakeCheckpointSource(tombstones = listOf(row("Medicine", "m1", operation = "DELETE"))), "DELETE")
    }

    @Test fun `rows must be upserts`() {
        assertRejected(FakeCheckpointSource(rows = listOf(row(operation = "DELETE"))), "UPSERT")
    }

    @Test fun `parked changes need an origin sequence`() {
        assertRejected(FakeCheckpointSource(parkedChanges = listOf(row(sequence = 0))), "origin sequence")
    }

    @Test fun `negative vector entries are rejected`() {
        assertRejected(FakeCheckpointSource(vectorMap = mapOf("phoneA" to -1L)), "vector")
    }
}
