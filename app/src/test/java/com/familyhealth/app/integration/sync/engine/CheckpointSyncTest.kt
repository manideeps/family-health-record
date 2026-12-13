package com.familyhealth.app.integration.sync.engine

import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.FakeCheckpointStore
import com.familyhealth.app.integration.sync.checkpoint.CheckpointNames
import com.familyhealth.app.integration.sync.crypto.SyncCheckpointCodec
import com.familyhealth.app.integration.sync.putCheckpoint
import com.familyhealth.app.integration.sync.testCheckpoint
import com.familyhealth.app.integration.sync.testKey
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncPaths
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckpointSyncTest {
    private val key = testKey()
    private val hour = 60L * 60 * 1000
    private val now = 1_800_000_000_000L
    private val transport = InMemorySyncTransport()
    private val store = FakeCheckpointStore("phoneA")

    private fun writer(
        over: SyncTransport = transport,
        keep: Int = 14,
    ) = CheckpointWriter(store, over, key, "phoneA", clock = { now }, keep = keep)

    private fun names(deviceId: String): List<String> = runBlocking { transport.listCheckpoints(deviceId).map { it.name } }

    private suspend fun putOwn(hoursAgo: Long, deviceId: String = "phoneA") =
        transport.putCheckpoint(testCheckpoint(deviceId, now - hoursAgo * hour), key)

    // ---------- writer ----------

    @Test fun `a device with no checkpoint writes one under its own path and name`() = runBlocking {
        val result = writer().writeIfDue()

        val written = result as CheckpointWriteResult.Written
        val name = CheckpointNames.format(now)
        assertEquals(SyncPaths.checkpointPath("phoneA", name), written.ref.path)
        assertEquals("phoneA", written.ref.deviceId)
        assertEquals(name, written.ref.name)
        assertEquals(0, written.trashed)
        assertEquals(1, store.builds)
        // What was uploaded opens with the family key at that path and is the store's checkpoint.
        val bytes = transport.download(written.ref)
        val decoded = SyncCheckpointCodec().decode(bytes, key, written.ref.path)
        assertEquals(now, decoded.createdAt)
        assertEquals("phoneA", decoded.deviceId)
    }

    @Test fun `a checkpoint younger than a day is not due and nothing is built or uploaded`() = runBlocking {
        putOwn(hoursAgo = 23)

        val result = writer().writeIfDue()

        assertEquals(CheckpointWriteResult.NotDue, result)
        assertEquals(0, store.builds)
        assertEquals(1, transport.listCheckpoints("phoneA").size)
    }

    @Test fun `a checkpoint older than a day is due`() = runBlocking {
        putOwn(hoursAgo = 25)

        val result = writer().writeIfDue()

        assertTrue(result is CheckpointWriteResult.Written)
        assertEquals(2, transport.listCheckpoints("phoneA").size)
    }

    @Test fun `another phone's recent checkpoint does not make this one not due`() = runBlocking {
        putOwn(hoursAgo = 1, deviceId = "phoneB")

        assertTrue(writer().writeIfDue() is CheckpointWriteResult.Written)
    }

    @Test fun `write ignores the age of the last checkpoint`() = runBlocking {
        putOwn(hoursAgo = 1)

        val result = writer().write()

        assertTrue(result is CheckpointWriteResult.Written)
        assertEquals(1, store.builds)
    }

    @Test fun `only this device's surplus beyond fourteen is trashed, oldest first`() = runBlocking {
        // 16 own (days 2..17 ago) and 20 of another phone's, all older than the new one.
        val own = (2L..17L).map { putOwn(hoursAgo = it * 24) }
        repeat(20) { putOwn(hoursAgo = (it + 2L) * 24, deviceId = "phoneB") }

        val result = writer().writeIfDue() as CheckpointWriteResult.Written

        // 16 existing + 1 new = 17, keep 14: the 3 oldest own ones go.
        assertEquals(3, result.trashed)
        assertEquals(own.sortedBy { it.name }.take(3).map { it.id }, transport.trashedIds)
        assertTrue(transport.trashedIds.all { it.startsWith("checkpoints/phoneA/") })
        assertEquals(14, transport.listCheckpoints("phoneA").size)
        assertEquals(20, transport.listCheckpoints("phoneB").size)
    }

    @Test fun `fourteen or fewer are all kept`() = runBlocking {
        (2L..14L).forEach { putOwn(hoursAgo = it * 24) }

        val result = writer().writeIfDue() as CheckpointWriteResult.Written

        assertEquals(0, result.trashed)
        assertTrue(transport.trashedIds.isEmpty())
    }

    @Test fun `a trash failure leaves the upload standing`() = runBlocking {
        (2L..17L).forEach { putOwn(hoursAgo = it * 24) }
        val failingTrash = object : SyncTransport by transport {
            override suspend fun trash(ref: com.familyhealth.app.integration.sync.transport.RemoteRef) =
                throw SyncTransportFailure.Transient("offline")
        }

        val result = writer(failingTrash).writeIfDue()

        assertEquals(0, (result as CheckpointWriteResult.Written).trashed)
        assertTrue(CheckpointNames.format(now) in names("phoneA"))
    }

    @Test fun `failures in listing, building or uploading come back as values`() = runBlocking {
        transport.failNextList()
        assertTrue(writer().writeIfDue() is CheckpointWriteResult.Failed)

        store.buildFailure = IllegalStateException("db")
        assertTrue(writer().writeIfDue() is CheckpointWriteResult.Failed)
        store.buildFailure = null

        transport.failNextUpload()
        assertTrue(writer().writeIfDue() is CheckpointWriteResult.Failed)
        assertTrue(names("phoneA").isEmpty())

        // The next attempt finds it still due and succeeds.
        assertTrue(writer().writeIfDue() is CheckpointWriteResult.Written)
    }

    // ---------- restorer ----------

    private fun restorer(localSchema: Int = SyncFormat.CURRENT_SCHEMA_VERSION, with: FakeCheckpointStore = store) =
        CheckpointRestorer(with, transport, key, localSchemaVersion = localSchema)

    @Test fun `restore picks the newest compatible checkpoint and skips a newer schema one`() = runBlocking {
        transport.putCheckpoint(testCheckpoint("phoneA", now - 3 * hour), key)
        transport.putCheckpoint(testCheckpoint("phoneB", now - 2 * hour), key)
        transport.putCheckpoint(testCheckpoint("phoneC", now - 1 * hour, schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION + 1), key)

        val result = restorer().restore()

        assertEquals(RestoreState.Done(applied = 5), result)
        assertEquals(listOf("phoneB"), store.restored.map { it.deviceId })
    }

    @Test fun `only newer schema checkpoints means update the app`() = runBlocking {
        transport.putCheckpoint(testCheckpoint("phoneA", now, schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION + 1), key)

        assertEquals(RestoreState.UpdateNeeded, restorer().restore())
        assertTrue(store.restored.isEmpty())
    }

    @Test fun `no checkpoint at all is reported as such and changes nothing`() = runBlocking {
        assertEquals(RestoreState.NoCheckpoint, restorer().restore())
        assertEquals(0, store.restoreAttempts)
    }

    @Test fun `a damaged newest checkpoint falls back to the next one`() = runBlocking {
        transport.putCheckpoint(testCheckpoint("phoneA", now - 2 * hour), key)
        // Sealed with another key: it peeks fine and then fails to open.
        transport.putCheckpoint(testCheckpoint("phoneB", now - 1 * hour), testKey(fill = 99))

        val result = restorer().restore()

        assertEquals(RestoreState.Done(5), result)
        assertEquals(listOf("phoneA"), store.restored.map { it.deviceId })
    }

    @Test fun `when every checkpoint is unreadable the restore says so and applies nothing`() = runBlocking {
        transport.putCheckpoint(testCheckpoint("phoneA", now), testKey(fill = 99))

        assertEquals(RestoreState.Failed(RestoreFailure.UNREADABLE), restorer().restore())
        assertEquals(0, store.restoreAttempts)
    }

    @Test fun `transport failures map to network and reconnect`() = runBlocking {
        transport.putCheckpoint(testCheckpoint("phoneA", now), key)

        transport.failNextList()
        assertEquals(RestoreState.Failed(RestoreFailure.NETWORK), restorer().restore())
        transport.failNextDownload(SyncTransportFailure.AuthRequired())
        assertEquals(RestoreState.Failed(RestoreFailure.RECONNECT), restorer().restore())
        assertEquals(0, store.restoreAttempts)
    }

    @Test fun `older checkpoints are not downloaded once the newest is applied`() = runBlocking {
        repeat(5) { transport.putCheckpoint(testCheckpoint("phoneA", now - (it + 1) * hour), key) }

        restorer().restore()

        assertEquals(1, transport.downloadCalls)
    }

    // ---------- controller ----------

    private class Harness(val transport: InMemorySyncTransport, val store: FakeCheckpointStore, key: ByteArray) {
        var pending = true
        var syncRequests = 0
        var refreshes = 0
        var refreshResult = false
        var storeAvailable = true
        val handedOutKeys = mutableListOf<ByteArray>()
        private val keyBytes = key

        val controller = RestoreController(
            isPending = { pending },
            clearPending = { pending = false },
            store = { if (storeAvailable) store else null },
            familyKey = { keyBytes.copyOf().also { handedOutKeys += it } },
            transport = { transport },
            requestSync = { syncRequests++ },
            refresh = { refreshes++; refreshResult },
        )
    }

    private fun harness() = Harness(transport, store, key)

    @Test fun `a successful restore clears the flag and requests exactly one sync`() = runBlocking {
        val harness = harness()
        transport.putCheckpoint(testCheckpoint("phoneB", now), key)

        val result = harness.controller.resume(auto = false)

        assertEquals(RestoreState.Done(5), result)
        assertEquals(RestoreState.Done(5), harness.controller.state.value)
        assertFalse(harness.pending)
        assertEquals(1, harness.syncRequests)
        assertTrue("The key copy must be wiped", harness.handedOutKeys.all { copy -> copy.all { it == 0.toByte() } })
    }

    @Test fun `no checkpoint keeps the restore pending so a later try resumes`() = runBlocking {
        val harness = harness()

        assertEquals(RestoreState.NoCheckpoint, harness.controller.resume(auto = false))
        assertTrue(harness.pending)
        assertEquals(0, harness.syncRequests)

        // The first phone writes its checkpoint; Try again picks it up.
        transport.putCheckpoint(testCheckpoint("phoneB", now), key)
        assertEquals(RestoreState.Done(5), harness.controller.resume(auto = false))
        assertFalse(harness.pending)
        assertEquals(1, harness.syncRequests)
    }

    @Test fun `only newer schema checkpoints keep it pending with the update message`() = runBlocking {
        val harness = harness()
        transport.putCheckpoint(testCheckpoint("phoneB", now, schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION + 1), key)

        assertEquals(RestoreState.UpdateNeeded, harness.controller.resume(auto = false))
        assertTrue(harness.pending)
        assertEquals(0, harness.syncRequests)
    }

    @Test fun `a failure mid restore keeps it pending and a second attempt succeeds`() = runBlocking {
        val harness = harness()
        transport.putCheckpoint(testCheckpoint("phoneB", now), key)
        store.restoreFailuresLeft = 1

        assertEquals(RestoreState.Failed(RestoreFailure.OTHER), harness.controller.resume(auto = false))
        assertTrue(harness.pending)
        assertEquals(0, harness.syncRequests)

        assertEquals(RestoreState.Done(5), harness.controller.resume(auto = false))
        assertFalse(harness.pending)
        assertEquals(1, harness.syncRequests)
        assertEquals(2, store.restoreAttempts)
    }

    @Test fun `an automatic attempt is made once per process but the button always tries`() = runBlocking {
        val harness = harness()
        transport.failNextList()

        assertEquals(RestoreState.Failed(RestoreFailure.NETWORK), harness.controller.resume(auto = true))
        val downloads = transport.downloadCalls
        transport.putCheckpoint(testCheckpoint("phoneB", now), key)

        // Opening Family sync again (or a rotation) must not loop on a failure.
        assertEquals(RestoreState.Failed(RestoreFailure.NETWORK), harness.controller.resume(auto = true))
        assertEquals(downloads, transport.downloadCalls)
        assertTrue(harness.pending)

        assertEquals(RestoreState.Done(5), harness.controller.resume(auto = false))
    }

    @Test fun `nothing happens when no restore is pending`() = runBlocking {
        val harness = harness()
        harness.pending = false
        transport.putCheckpoint(testCheckpoint("phoneB", now), key)

        assertEquals(RestoreState.Idle, harness.controller.resume(auto = false))

        assertEquals(0, transport.downloadCalls)
        assertEquals(0, harness.syncRequests)
        assertEquals(0, store.restoreAttempts)
    }

    @Test fun `a restore that needs authorization tries the silent refresh once`() = runBlocking {
        val harness = harness()
        harness.refreshResult = true
        transport.putCheckpoint(testCheckpoint("phoneB", now), key)
        transport.failNextList(SyncTransportFailure.AuthRequired())

        assertEquals(RestoreState.Done(5), harness.controller.resume(auto = false))
        assertEquals(1, harness.refreshes)

        val second = harness()
        transport.failNextList(SyncTransportFailure.AuthRequired())
        assertEquals(RestoreState.Failed(RestoreFailure.RECONNECT), second.controller.resume(auto = false))
        assertEquals(1, second.refreshes)
        assertTrue(second.pending)
    }

    @Test fun `a restore with no repository yet fails softly and stays pending`() = runBlocking {
        val harness = harness()
        harness.storeAvailable = false

        assertEquals(RestoreState.Failed(RestoreFailure.OTHER), harness.controller.resume(auto = false))
        assertTrue(harness.pending)
        assertNotNull(harness.controller.state.value)
    }

    @Test fun `reset forgets the last attempt`() = runBlocking {
        val harness = harness()
        harness.controller.resume(auto = false)
        assertEquals(RestoreState.NoCheckpoint, harness.controller.state.value)

        harness.controller.reset()

        assertEquals(RestoreState.Idle, harness.controller.state.value)
    }
}
