package com.familyhealth.app.integration.sync.engine

import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncImportSummary
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.crypto.SyncEnvelopeException
import com.familyhealth.app.integration.sync.testBundle
import com.familyhealth.app.integration.sync.testChange
import com.familyhealth.app.integration.sync.testKey
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncPaths
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An in-memory stand-in for the Room repository. Remote rows are only recorded, not merged. */
private class FakeLedger(
    override val deviceId: String,
    override val localSchemaVersion: Int = 21,
) : SyncLedger {
    val ownRows = mutableListOf<SyncChangeRecord>()
    var acknowledged = 0L
    val cursors = mutableMapOf<String, Long>()
    val appliedRows = mutableListOf<SyncChangeRecord>()
    var applyCalls = 0

    /** The 1-based number of the apply() call that should throw once, or null. */
    var failApplyCall: Int? = null

    fun addOwn(count: Int) {
        repeat(count) { ownRows += testChange(deviceId, (ownRows.size + 1).toLong()) }
    }

    override suspend fun ownChangesAfter(seq: Long, limit: Int): List<SyncChangeRecord> =
        ownRows.filter { it.sequence > seq }.take(limit)

    override suspend fun acknowledgedSequence(): Long = acknowledged

    override suspend fun acknowledgeThrough(seq: Long) {
        acknowledged = maxOf(acknowledged, seq)
    }

    override suspend fun appliedCursor(origin: String): Long = cursors[origin] ?: 0L

    override suspend fun apply(bundle: SyncBundle): SyncImportSummary {
        applyCalls++
        if (failApplyCall == applyCalls) {
            failApplyCall = null
            throw IllegalStateException("apply failed")
        }
        if (bundle.deviceId == deviceId) return summary(bundle, ownBundle = true)
        if (bundle.schemaVersion > localSchemaVersion) return summary(bundle, rejectedNewerSchema = true)
        val cursor = appliedCursor(bundle.deviceId)
        val fresh = bundle.changes.filter { it.sequence > cursor }
        appliedRows += fresh
        cursors[bundle.deviceId] = maxOf(cursor, bundle.seqEnd)
        return summary(bundle, applied = fresh.size, skipped = bundle.changes.size - fresh.size)
    }

    private fun summary(
        bundle: SyncBundle,
        applied: Int = 0,
        skipped: Int = 0,
        ownBundle: Boolean = false,
        rejectedNewerSchema: Boolean = false,
    ) = SyncImportSummary(
        sourceDeviceId = bundle.deviceId,
        sourceDeviceName = bundle.deviceDisplayName,
        applied = applied,
        skippedAlreadyApplied = skipped,
        skippedConflict = 0,
        skippedUnsupported = 0,
        dualEditNotices = 0,
        ownBundle = ownBundle,
        rejectedNewerSchema = rejectedNewerSchema,
    )

    fun appliedFrom(origin: String): List<Long> = appliedRows.filter { it.deviceId == origin }.map { it.sequence }
}

class SyncEngineTest {
    private val email = "family@example.test"
    private val key = testKey()
    private val codec = SyncChunkCodec()
    private val transport = InMemorySyncTransport(accountEmail = email)

    private fun engine(
        ledger: SyncLedger,
        transport: InMemorySyncTransport = this.transport,
        key: ByteArray = this.key,
        pinned: String = email,
        maxRows: Int = 500,
    ) = SyncEngine(ledger, transport, codec, key, pinned, maxRows, clock = { 1_700_000_000_000L })

    private fun transportFailureOf(failure: SyncFailure?) = (failure as SyncFailure.Transport).failure

    @Test fun `two engines exchange changes through one transport`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(3) }
        val b = FakeLedger("phoneB").apply { addOwn(2) }
        val engineA = engine(a)
        val engineB = engine(b)

        val firstA = engineA.sync()
        val firstB = engineB.sync()
        val secondA = engineA.sync()

        assertTrue(firstA.push.ok)
        assertEquals(3, a.acknowledged)
        assertEquals(2, b.acknowledged)
        assertEquals(listOf(1L, 2L, 3L), b.appliedFrom("phoneA"))
        assertEquals(listOf(1L, 2L), a.appliedFrom("phoneB"))
        assertEquals(1, firstB.pull!!.chunksApplied)
        assertEquals(1, secondA.pull!!.chunksApplied)
        assertTrue(secondA.pull.ok)
        // Nothing of its own comes back.
        assertTrue(a.appliedFrom("phoneA").isEmpty())
    }

    @Test fun `a second sync with nothing new transfers nothing`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(2) }
        val b = FakeLedger("phoneB")
        engine(a).push()
        engine(b).pull()
        val downloads = transport.downloadCalls
        val uploads = transport.chunkUploadCalls

        val pushAgain = engine(a).push()
        val pullAgain = engine(b).pull()

        assertEquals(0, pushAgain.chunksUploaded)
        assertEquals(0, pullAgain.chunksApplied)
        assertEquals(uploads, transport.chunkUploadCalls)
        assertEquals(downloads, transport.downloadCalls)
    }

    @Test fun `a push splits rows into chunks of at most the limit`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(5) }

        val result = engine(a, maxRows = 2).push()

        assertTrue(result.ok)
        assertEquals(3, result.chunksUploaded)
        assertEquals(5, result.rowsAcknowledged)
        assertEquals(listOf(1L to 2L, 3L to 4L, 5L to 5L), transport.listChunks("phoneA").map { it.seqStart to it.seqEnd })
        assertEquals(5, a.acknowledged)
    }

    @Test fun `a failed upload acknowledges nothing and the next push resends`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(3) }
        transport.failNextUpload()

        val failed = engine(a).push()

        assertFalse(failed.ok)
        assertTrue(transportFailureOf(failed.failure).retryable)
        assertEquals(0, a.acknowledged)
        assertTrue(transport.listChunks("phoneA").isEmpty())

        val retried = engine(a).push()

        assertTrue(retried.ok)
        assertEquals(3, a.acknowledged)
        assertEquals(1, transport.chunksCreated)
    }

    @Test fun `a push stops at the first failure and keeps what was acknowledged`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(6) }
        // First chunk goes through, the second upload fails.
        val flaky = object : com.familyhealth.app.integration.sync.transport.SyncTransport by transport {
            var calls = 0
            override suspend fun uploadChunk(origin: String, seqStart: Long, seqEnd: Long, bytes: ByteArray): Boolean {
                if (++calls == 2) throw SyncTransportFailure.Transient("boom")
                return transport.uploadChunk(origin, seqStart, seqEnd, bytes)
            }
        }
        val engine = SyncEngine(a, flaky, codec, key, email, 2)

        val result = engine.push()

        assertFalse(result.ok)
        assertEquals(2, a.acknowledged)
        assertEquals(1, result.chunksUploaded)
        assertEquals(2, result.acknowledgedThrough)
        assertEquals(1, transport.listChunks("phoneA").size)
        // The third chunk was never attempted after the failure.
        assertEquals(2, flaky.calls)
    }

    @Test fun `a lost upload response is recovered by the idempotent re-upload`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(3) }
        transport.failNextUploadAfterStoring()

        val first = engine(a).push()
        assertFalse(first.ok)
        assertEquals("Not acknowledged: the call did not return success", 0L, a.acknowledged)

        val second = engine(a).push()

        assertTrue(second.ok)
        assertEquals(0, second.chunksUploaded)
        assertEquals(1, second.chunksAlreadyPresent)
        assertEquals(3, a.acknowledged)
        assertEquals(1, transport.chunksCreated)
    }

    @Test fun `a push refuses rows that belong to another device`() = runBlocking {
        val a = FakeLedger("phoneA")
        a.ownRows += testChange("phoneB", 1)

        val result = engine(a).push()

        assertTrue(result.failure is SyncFailure.Ledger)
        assertEquals(0, transport.chunkUploadCalls)
        assertEquals(0, a.acknowledged)
    }

    @Test fun `a tampered chunk stops only its origin`() = runBlocking {
        val b = FakeLedger("phoneB").apply { addOwn(2) }
        val c = FakeLedger("phoneC").apply { addOwn(2) }
        engine(b).push()
        engine(c).push()
        val good = transport.chunkBytes("phoneB", 1)!!
        transport.replaceChunkBytes("phoneB", 1, good.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() })
        val a = FakeLedger("phoneA")

        val result = engine(a).pull()

        val byOrigin = result.origins.associateBy { it.origin }
        val corrupt = byOrigin.getValue("phoneB").failure as SyncFailure.CorruptChunk
        assertEquals(SyncEnvelopeException.Reason.AUTHENTICATION_FAILED, corrupt.reason)
        assertEquals("changes/phoneB/000000000001-000000000002", corrupt.path)
        assertEquals(0, byOrigin.getValue("phoneB").chunksApplied)
        assertNull(byOrigin.getValue("phoneC").failure)
        assertEquals(listOf(1L, 2L), a.appliedFrom("phoneC"))
        assertTrue(a.appliedFrom("phoneB").isEmpty())
        assertEquals(0L, a.appliedCursor("phoneB"))
        assertFalse(result.ok)

        // Never skipped: once the real bytes are back, the origin continues from where it stopped.
        transport.replaceChunkBytes("phoneB", 1, good)
        val recovered = engine(a).pull()
        assertEquals(listOf(1L, 2L), a.appliedFrom("phoneB"))
        assertTrue(recovered.ok)
    }

    @Test fun `a corrupt early chunk blocks the later chunks of that origin`() = runBlocking {
        val b = FakeLedger("phoneB").apply { addOwn(4) }
        engine(b, maxRows = 2).push()
        transport.replaceChunkBytes("phoneB", 1, ByteArray(80))
        val a = FakeLedger("phoneA")

        val result = engine(a).pull()

        assertTrue(a.appliedFrom("phoneB").isEmpty())
        assertEquals(1, transport.downloadCalls)
        assertTrue(result.origins.single().failure is SyncFailure.CorruptChunk)
    }

    @Test fun `a chunk from a newer schema is not applied and reports update needed`() = runBlocking {
        val b = FakeLedger("phoneB", localSchemaVersion = 22).apply { addOwn(2) }
        val c = FakeLedger("phoneC").apply { addOwn(1) }
        engine(b).push()
        engine(c).push()
        val a = FakeLedger("phoneA", localSchemaVersion = 21)

        val result = engine(a).pull()

        assertTrue(result.updateNeeded)
        val newer = result.origins.single { it.origin == "phoneB" }
        assertTrue(newer.updateNeeded)
        assertNull(newer.failure)
        assertEquals(0, newer.chunksApplied)
        assertTrue(a.appliedFrom("phoneB").isEmpty())
        assertEquals(1, a.applyCalls) // only phoneC chunk reached apply
        assertEquals(listOf(1L), a.appliedFrom("phoneC"))
        assertFalse(result.ok)

        // After the app update the same chunk applies.
        val updated = FakeLedger("phoneA", localSchemaVersion = 22)
        assertTrue(engine(updated).pull().ok)
        assertEquals(listOf(1L, 2L), updated.appliedFrom("phoneB"))
    }

    @Test fun `the ledger can also report a newer schema`() = runBlocking {
        // A ledger that rejects what the header check let through still ends the origin without skipping.
        val b = FakeLedger("phoneB").apply { addOwn(1) }
        engine(b).push()
        val a = object : SyncLedger by FakeLedger("phoneA") {
            override suspend fun apply(bundle: SyncBundle) =
                SyncImportSummary("x", "x", 0, 0, 0, 0, 0, rejectedNewerSchema = true)
        }

        val result = engine(a).pull()

        assertTrue(result.origins.single().updateNeeded)
    }

    @Test fun `the wrong account writes and applies nothing`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(3) }
        val b = FakeLedger("phoneB").apply { addOwn(1) }
        engine(b).push()
        val before = transport.chunksCreated
        transport.accountEmail = "someone.else@example.test"

        val push = engine(a).push()
        val pull = engine(a).pull()

        val mismatch = push.failure as SyncFailure.AccountMismatch
        assertEquals(email, mismatch.expected)
        assertEquals("someone.else@example.test", mismatch.actual)
        assertTrue(pull.failure is SyncFailure.AccountMismatch)
        assertEquals(before, transport.chunksCreated)
        assertEquals(1, transport.chunkUploadCalls) // only phoneB's earlier push
        assertEquals(0, a.acknowledged)
        assertEquals(0, a.applyCalls)
        assertEquals(0, transport.downloadCalls)
        assertNull(engine(a).sync().pull)
    }

    @Test fun `the pinned email comparison ignores case and spaces`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(1) }

        assertTrue(engine(a, pinned = " Family@Example.TEST ").push().ok)
    }

    @Test fun `pull resumes after a partial failure without reapplying`() = runBlocking {
        val b = FakeLedger("phoneB").apply { addOwn(6) }
        engine(b, maxRows = 2).push()
        val a = FakeLedger("phoneA")
        a.failApplyCall = 2

        val first = engine(a).pull()

        val origin = first.origins.single()
        assertEquals(1, origin.chunksApplied)
        assertTrue(origin.failure is SyncFailure.Ledger)
        assertEquals(listOf(1L, 2L), a.appliedFrom("phoneB"))
        assertEquals(2L, a.appliedCursor("phoneB"))
        assertEquals(2, transport.downloadCalls)

        val second = engine(a).pull()

        assertTrue(second.ok)
        assertEquals(2, second.chunksApplied)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), a.appliedFrom("phoneB"))
        assertEquals(4, transport.downloadCalls) // chunk 1-2 was not downloaded again
    }

    @Test fun `a failed download stops the origin and is retryable`() = runBlocking {
        val b = FakeLedger("phoneB").apply { addOwn(4) }
        engine(b, maxRows = 2).push()
        val a = FakeLedger("phoneA")
        transport.failNextDownload()

        val result = engine(a).pull()

        val failure = result.origins.single().failure as SyncFailure.Transport
        assertTrue(failure.retryable)
        assertTrue(a.appliedFrom("phoneB").isEmpty())
        assertTrue(engine(a).pull().ok)
        assertEquals(listOf(1L, 2L, 3L, 4L), a.appliedFrom("phoneB"))
    }

    @Test fun `a failed listing stops the whole pull and authorization loss is not retryable`() = runBlocking {
        val a = FakeLedger("phoneA")
        transport.failNextList(SyncTransportFailure.AuthRequired())

        val result = engine(a).pull()

        assertTrue(transportFailureOf(result.failure) is SyncTransportFailure.AuthRequired)
        assertFalse((result.failure as SyncFailure.Transport).retryable)
        assertTrue(result.origins.isEmpty())
    }

    @Test fun `chunks at or below the applied cursor are not downloaded`() = runBlocking {
        val b = FakeLedger("phoneB").apply { addOwn(4) }
        engine(b, maxRows = 2).push()
        val a = FakeLedger("phoneA").apply { cursors["phoneB"] = 2L }

        val result = engine(a).pull()

        assertEquals(1, result.chunksApplied)
        assertEquals(1, transport.downloadCalls)
        assertEquals(listOf(3L, 4L), a.appliedFrom("phoneB"))
    }

    @Test fun `a pull never reads the engine's own origin`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(2) }
        engine(a).push()
        val downloads = transport.downloadCalls

        val result = engine(a).pull()

        assertTrue(result.origins.isEmpty())
        assertEquals(downloads, transport.downloadCalls)
    }

    @Test fun `a chunk sealed with another family key is refused`() = runBlocking {
        val b = FakeLedger("phoneB").apply { addOwn(1) }
        engine(b, key = testKey(99)).push()
        val a = FakeLedger("phoneA")

        val result = engine(a).pull()

        assertTrue(result.origins.single().failure is SyncFailure.CorruptChunk)
        assertEquals(0, a.applyCalls)
    }

    @Test fun `a chunk whose content disagrees with its name is refused`() = runBlocking {
        // phoneX's bundle, correctly sealed for the path it is stored under, but filed under phoneB's folder.
        val path = SyncPaths.chunkPath("phoneB", 1, 2)
        val envelope = codec.encodeChunk(testBundle(deviceId = "phoneX", start = 1, end = 2), key, path)
        transport.uploadChunk("phoneB", 1, 2, envelope)
        val a = FakeLedger("phoneA")

        val result = engine(a).pull()

        val failure = result.origins.single().failure
        assertNotNull(failure)
        assertTrue(failure is SyncFailure.UnexpectedChunkContent)
        assertEquals(0, a.applyCalls)
    }

    @Test fun `sync pushes then pulls`() = runBlocking {
        val a = FakeLedger("phoneA").apply { addOwn(1) }
        val b = FakeLedger("phoneB").apply { addOwn(1) }
        engine(b).push()

        val result = engine(a).sync()

        assertTrue(result.push.ok)
        assertEquals(1, result.pull!!.chunksApplied)
        assertEquals(listOf(1L), a.appliedFrom("phoneB"))
    }
}
