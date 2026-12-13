package com.familyhealth.app.integration.sync.runtime

import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncImportSummary
import com.familyhealth.app.integration.drive.DriveAuthorizationRefresher
import com.familyhealth.app.integration.drive.PinnedAccountStore
import com.familyhealth.app.integration.sync.FakeCheckpointStore
import com.familyhealth.app.integration.sync.checkpoint.CheckpointNames
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.engine.SyncLedger
import com.familyhealth.app.integration.sync.testBundle
import com.familyhealth.app.integration.sync.testChange
import com.familyhealth.app.integration.sync.testKey
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncPaths
import com.familyhealth.app.integration.sync.transport.SyncTransport
import com.familyhealth.app.integration.sync.transport.SyncTransportFailure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeLedger(override val deviceId: String = "phoneA", override val localSchemaVersion: Int = 21) : SyncLedger {
    val ownRows = mutableListOf<SyncChangeRecord>()
    var acknowledged = 0L
    val cursors = mutableMapOf<String, Long>()

    fun addOwn(count: Int) {
        repeat(count) { ownRows += testChange(deviceId, (ownRows.size + 1).toLong()) }
    }

    override suspend fun ownChangesAfter(seq: Long, limit: Int) = ownRows.filter { it.sequence > seq }.take(limit)
    override suspend fun acknowledgedSequence() = acknowledged
    override suspend fun acknowledgeThrough(seq: Long) {
        acknowledged = maxOf(acknowledged, seq)
    }

    override suspend fun appliedCursor(origin: String) = cursors[origin] ?: 0L

    override suspend fun apply(bundle: SyncBundle): SyncImportSummary {
        cursors[bundle.deviceId] = maxOf(appliedCursor(bundle.deviceId), bundle.seqEnd)
        return SyncImportSummary(
            sourceDeviceId = bundle.deviceId,
            sourceDeviceName = bundle.deviceDisplayName,
            applied = bundle.changes.size,
            skippedAlreadyApplied = 0,
            skippedConflict = 0,
            skippedUnsupported = 0,
            dualEditNotices = 0,
            ownBundle = false,
            rejectedNewerSchema = false,
        )
    }
}

private class FakeStatus : FamilySyncStatus {
    override var paused = false
    override var lastReconnectNoticeAt = 0L
    val attempts = mutableListOf<Long>()
    var lastSuccessAt: Long? = null
    var error: FamilySyncError? = null
    var updateNeededFlag = false
    var pinnedAutomaticallyFlag = false

    override fun recordAttempt(at: Long) {
        attempts += at
    }

    override fun recordSuccess(at: Long) {
        lastSuccessAt = at
        error = null
        updateNeededFlag = false
    }

    override fun recordError(error: FamilySyncError) {
        this.error = error
    }

    override fun setUpdateNeeded(needed: Boolean) {
        updateNeededFlag = needed
    }

    override fun setPinnedAutomatically(value: Boolean) {
        pinnedAutomaticallyFlag = value
    }

    override fun recordReconnectNotice(at: Long) {
        lastReconnectNoticeAt = at
    }

    override var restorePending = false

    override fun setRestorePending() {
        restorePending = true
    }

    override fun clearRestorePending() {
        restorePending = false
    }
}

private class FakeAccounts(var pinned: String? = null) : PinnedAccountStore {
    override fun email() = pinned
    override fun pin(email: String) {
        pinned = email
    }
}

private class FakeNotifier : ReconnectNotifier {
    var shown = 0
    var cleared = 0
    override fun show() {
        shown++
    }

    override fun clear() {
        cleared++
    }
}

private class FakeRefresher(var succeeds: Boolean = false) : DriveAuthorizationRefresher {
    var calls = 0
    override suspend fun refreshWithoutUserInteraction(): Boolean {
        calls++
        return succeeds
    }
}

class FamilySyncRunnerTest {
    private val email = "family@example.test"
    private val key = testKey()
    private val day = 24L * 60 * 60 * 1000
    private var now = 1_700_000_000_000L

    private val ledger = FakeLedger()
    private val status = FakeStatus()
    private val accounts = FakeAccounts(email)
    private val notifier = FakeNotifier()
    private val refresher = FakeRefresher()
    private val transport = InMemorySyncTransport(accountEmail = email)
    private var transportsBuilt = 0
    private var hasLedger = true
    private var hasKey = true
    private var lastKeyHandedOut: ByteArray? = null
    private var activeTransport: SyncTransport = transport

    private val gate = SyncRunGate()
    private val followUps = mutableListOf<Int>()
    private var checkpointStore: FakeCheckpointStore? = null
    private val checkpointFailures = mutableListOf<Throwable>()

    private fun runner(maxAttempts: Int = 3) = FamilySyncRunner(
        ledger = { if (hasLedger) ledger else null },
        familyKey = { if (hasKey) key.copyOf().also { lastKeyHandedOut = it } else null },
        accounts = accounts,
        status = status,
        transport = {
            transportsBuilt++
            activeTransport
        },
        refresher = refresher,
        notifier = notifier,
        codec = SyncChunkCodec(),
        clock = { now },
        maxAttempts = maxAttempts,
        gate = gate,
        onFollowUp = { followUps += it },
        checkpoints = { checkpointStore },
        onCheckpointFailure = { checkpointFailures += it },
    )

    private fun stopped(outcome: FamilySyncOutcome) = (outcome as FamilySyncOutcome.Stopped).reason

    /** A transport whose listings (the first thing a pull does) always need the user to authorize again. */
    private fun alwaysAuthRequired(): SyncTransport = object : SyncTransport by transport {
        override suspend fun listOrigins(): List<String> = throw SyncTransportFailure.AuthRequired()
    }

    @Test fun `success pushes own rows records last synced and clears the error`() = runBlocking {
        ledger.addOwn(3)
        status.error = FamilySyncError.TRANSIENT
        status.updateNeededFlag = true

        val outcome = runner().run()

        assertEquals(FamilySyncOutcome.Succeeded, outcome)
        assertEquals(now, status.lastSuccessAt)
        assertEquals(listOf(now), status.attempts)
        assertNull(status.error)
        assertFalse(status.updateNeededFlag)
        assertEquals(3L, ledger.acknowledged)
        assertEquals(1, transport.chunksCreated)
        assertEquals(1, notifier.cleared)
        assertEquals(0, refresher.calls)
    }

    @Test fun `the family key handed to the run is wiped afterwards`() = runBlocking {
        runner().run()

        assertTrue(lastKeyHandedOut!!.all { it == 0.toByte() })
    }

    @Test fun `paused does nothing at all`() = runBlocking {
        ledger.addOwn(2)
        status.paused = true

        val outcome = runner().run()

        assertEquals(FamilySyncStop.PAUSED, stopped(outcome))
        assertEquals(0, transportsBuilt)
        assertEquals(0, transport.chunkUploadCalls)
        assertEquals(0, ledger.acknowledged)
        assertTrue(status.attempts.isEmpty())
        assertNull(status.lastSuccessAt)
        assertEquals(0, refresher.calls)
    }

    @Test fun `without a ledger or a family key nothing is contacted`() = runBlocking {
        hasLedger = false
        assertEquals(FamilySyncStop.NOT_CONFIGURED, stopped(runner().run()))
        hasLedger = true
        hasKey = false
        assertEquals(FamilySyncStop.NOT_CONFIGURED, stopped(runner().run()))

        assertEquals(0, transportsBuilt)
        assertTrue(status.attempts.isEmpty())
    }

    @Test fun `a pending restore reports not configured and contacts nothing`() = runBlocking {
        ledger.addOwn(2)
        status.setRestorePending()

        val outcome = runner().run()

        assertEquals(FamilySyncStop.NOT_CONFIGURED, stopped(outcome))
        assertEquals(0, transportsBuilt)
        assertEquals(0, transport.chunkUploadCalls)
        assertEquals(0, ledger.acknowledged)
        assertTrue(status.attempts.isEmpty())
        assertFalse("A refused run must not take the run slot", gate.isRunning())

        status.clearRestorePending()
        assertEquals(FamilySyncOutcome.Succeeded, runner().run())
        assertEquals(2L, ledger.acknowledged)
    }

    @Test fun `a request made during a run gives exactly one follow up after it`() = runBlocking {
        ledger.addOwn(1)
        // The transport asks for a sync while the run is in progress, as a local write would.
        val requestsDuringRun = object : SyncTransport by transport {
            override suspend fun listOrigins(): List<String> {
                assertFalse("A request while a run is in progress is remembered, not enqueued", gate.requestSoon())
                assertFalse(gate.requestSoon())
                return transport.listOrigins()
            }
        }
        activeTransport = requestsDuringRun

        assertEquals(FamilySyncOutcome.Succeeded, runner().run())

        assertEquals(listOf(0), followUps)
        assertFalse(gate.isRunning())
    }

    @Test fun `a run with no request during it enqueues no follow up`() = runBlocking {
        ledger.addOwn(1)

        runner().run()

        assertTrue(followUps.isEmpty())
    }

    @Test fun `a second run while one is in progress does nothing and is remembered`() = runBlocking {
        var inner: FamilySyncOutcome? = null
        val reentrant = object : SyncTransport by transport {
            override suspend fun listOrigins(): List<String> {
                inner = runner().run()
                return transport.listOrigins()
            }
        }
        activeTransport = reentrant

        runner().run()

        assertEquals(FamilySyncStop.ALREADY_RUNNING, stopped(inner!!))
        assertEquals("The refused run leaves one follow-up behind", listOf(0), followUps)
    }

    @Test fun `a failed run still releases the slot and enqueues the follow up`() = runBlocking {
        activeTransport = object : SyncTransport by transport {
            override suspend fun listOrigins(): List<String> {
                gate.requestSoon()
                throw IllegalStateException("boom")
            }
        }

        assertEquals(FamilySyncStop.FAILED, stopped(runner().run()))

        assertEquals(listOf(0), followUps)
        assertFalse(gate.isRunning())
    }

    @Test fun `auth required tries the silent refresher once then says reconnect needed`() = runBlocking {
        ledger.addOwn(1)
        activeTransport = alwaysAuthRequired()

        val outcome = runner().run()

        assertEquals(FamilySyncStop.RECONNECT_NEEDED, stopped(outcome))
        assertEquals(1, refresher.calls)
        assertEquals(FamilySyncError.RECONNECT_NEEDED, status.error)
        assertNull(status.lastSuccessAt)
        assertEquals(1, notifier.shown)
        assertEquals("The refresher said no, so the run is not repeated", 1, transportsBuilt)
    }

    @Test fun `a successful silent refresh repeats the run once and it succeeds`() = runBlocking {
        ledger.addOwn(2)
        refresher.succeeds = true
        transport.failNextUpload(SyncTransportFailure.AuthRequired())

        val outcome = runner().run()

        assertEquals(FamilySyncOutcome.Succeeded, outcome)
        assertEquals(1, refresher.calls)
        assertEquals(2, transportsBuilt)
        assertEquals(2L, ledger.acknowledged)
        assertEquals(now, status.lastSuccessAt)
        assertNull(status.error)
        assertEquals(0, notifier.shown)
    }

    @Test fun `auth still required after a successful refresh reconnects without refreshing again`() = runBlocking {
        refresher.succeeds = true
        activeTransport = alwaysAuthRequired()

        val outcome = runner().run()

        assertEquals(FamilySyncStop.RECONNECT_NEEDED, stopped(outcome))
        assertEquals(1, refresher.calls)
        assertEquals(2, transportsBuilt)
        assertEquals(FamilySyncError.RECONNECT_NEEDED, status.error)
    }

    @Test fun `the reconnect notification shows at most once a day`() = runBlocking {
        activeTransport = alwaysAuthRequired()

        runner().run()
        now += 60 * 60 * 1000
        runner().run()
        assertEquals(1, notifier.shown)

        now += day
        runner().run()
        assertEquals(2, notifier.shown)
    }

    @Test fun `a wrong account stops without writing anything and is not retried`() = runBlocking {
        ledger.addOwn(3)
        transport.accountEmail = "someone.else@example.test"

        val outcome = runner().run()

        assertEquals(FamilySyncStop.WRONG_ACCOUNT, stopped(outcome))
        assertEquals(FamilySyncError.WRONG_ACCOUNT, status.error)
        assertEquals(0, transport.chunkUploadCalls)
        assertEquals(0, transport.chunksCreated)
        assertEquals(0, ledger.acknowledged)
        assertNull(status.lastSuccessAt)
        assertEquals(0, refresher.calls)
        assertEquals(0, notifier.shown)
        assertEquals(email, accounts.pinned)
    }

    @Test fun `a chunk from a newer schema sets update needed and the rest still syncs`() = runBlocking {
        ledger.addOwn(2)
        val path = SyncPaths.chunkPath("phoneB", 1, 2)
        val bundle = testBundle("phoneB", 1, 2, schemaVersion = 22)
        transport.uploadChunk("phoneB", 1, 2, SyncChunkCodec().encodeChunk(bundle, key, path))

        val outcome = runner().run()

        assertEquals(FamilySyncStop.UPDATE_NEEDED, stopped(outcome))
        assertTrue(status.updateNeededFlag)
        assertEquals("Our own rows still went out", 2L, ledger.acknowledged)
        assertEquals(0L, ledger.appliedCursor("phoneB"))
        assertNull(status.error)
    }

    @Test fun `update needed clears once the peer's chunks can be applied`() = runBlocking {
        status.updateNeededFlag = true

        val outcome = runner().run()

        assertEquals(FamilySyncOutcome.Succeeded, outcome)
        assertFalse(status.updateNeededFlag)
    }

    @Test fun `a transient failure asks for a retry while attempts remain`() = runBlocking {
        ledger.addOwn(1)
        transport.failNextUpload()

        val outcome = runner().run(attempt = 0)

        assertEquals(FamilySyncOutcome.Retry, outcome)
        assertNull("Nothing is recorded as an error yet", status.error)
        assertNull(status.lastSuccessAt)
        assertEquals(0L, ledger.acknowledged)
        assertEquals(0, refresher.calls)
    }

    @Test fun `transient failures stop after the last attempt and record the error`() = runBlocking {
        ledger.addOwn(1)
        transport.failNextUpload()

        val outcome = runner(maxAttempts = 3).run(attempt = 2)

        assertEquals(FamilySyncStop.FAILED, stopped(outcome))
        assertEquals(FamilySyncError.TRANSIENT, status.error)
    }

    @Test fun `a retry after a transient failure then succeeds`() = runBlocking {
        ledger.addOwn(1)
        transport.failNextUpload()
        assertEquals(FamilySyncOutcome.Retry, runner().run(attempt = 0))

        val second = runner().run(attempt = 1)

        assertEquals(FamilySyncOutcome.Succeeded, second)
        assertEquals(1L, ledger.acknowledged)
    }

    @Test fun `the first sync pins the account behind the token and records that it did`() = runBlocking {
        accounts.pinned = null
        ledger.addOwn(1)

        val outcome = runner().run()

        assertEquals(FamilySyncOutcome.Succeeded, outcome)
        assertEquals(email, accounts.pinned)
        assertTrue(status.pinnedAutomaticallyFlag)
    }

    @Test fun `an already pinned account is not marked as pinned automatically`() = runBlocking {
        runner().run()

        assertFalse(status.pinnedAutomaticallyFlag)
    }

    @Test fun `authorization lost while pinning pins nothing and asks to reconnect`() = runBlocking {
        accounts.pinned = null
        activeTransport = object : SyncTransport by transport {
            override suspend fun accountEmail(): String = throw SyncTransportFailure.AuthRequired()
        }

        val outcome = runner().run()

        assertEquals(FamilySyncStop.RECONNECT_NEEDED, stopped(outcome))
        assertNull(accounts.pinned)
        assertFalse(status.pinnedAutomaticallyFlag)
        assertEquals(1, refresher.calls)
    }

    @Test fun `a corrupt chunk is a failure that is not retried`() = runBlocking {
        val path = SyncPaths.chunkPath("phoneB", 1, 2)
        transport.uploadChunk("phoneB", 1, 2, SyncChunkCodec().encodeChunk(testBundle("phoneB", 1, 2), key, path))
        transport.replaceChunkBytes("phoneB", 1, ByteArray(64) { 1 })

        val outcome = runner().run()

        assertEquals(FamilySyncStop.FAILED, stopped(outcome))
        assertEquals(FamilySyncError.FAILED, status.error)
        assertEquals(0L, ledger.appliedCursor("phoneB"))
    }

    // ---------- checkpoints after a sync ----------

    @Test fun `a successful sync writes this device's checkpoint when none exists`() = runBlocking {
        checkpointStore = FakeCheckpointStore("phoneA")
        ledger.addOwn(2)

        val outcome = runner().run()

        assertEquals(FamilySyncOutcome.Succeeded, outcome)
        val own = transport.listCheckpoints("phoneA")
        assertEquals(listOf(CheckpointNames.format(now)), own.map { it.name })
        assertEquals(1, checkpointStore!!.builds)
        assertTrue(checkpointFailures.isEmpty())
    }

    @Test fun `a second run the same day does not write another`() = runBlocking {
        checkpointStore = FakeCheckpointStore("phoneA")

        runner().run()
        now += 60 * 60 * 1000L
        runner().run()

        assertEquals(1, checkpointStore!!.builds)
        assertEquals(1, transport.listCheckpoints("phoneA").size)
    }

    @Test fun `a run more than a day later writes the next one`() = runBlocking {
        checkpointStore = FakeCheckpointStore("phoneA")

        runner().run()
        now += day + 1_000L
        runner().run()

        assertEquals(2, checkpointStore!!.builds)
        assertEquals(2, transport.listCheckpoints("phoneA").size)
    }

    @Test fun `a checkpoint failure leaves the sync successful and the next run retries`() = runBlocking {
        checkpointStore = FakeCheckpointStore("phoneA")
        // No own rows, so the checkpoint is the only upload and it is the one that fails.
        transport.failNextUpload()

        val outcome = runner().run()

        assertEquals(FamilySyncOutcome.Succeeded, outcome)
        assertEquals(now, status.lastSuccessAt)
        assertNull(status.error)
        assertEquals(1, checkpointFailures.size)
        assertTrue(transport.listCheckpoints("phoneA").isEmpty())

        assertEquals(FamilySyncOutcome.Succeeded, runner().run())
        assertEquals(1, transport.listCheckpoints("phoneA").size)
    }

    @Test fun `a failed sync writes no checkpoint`() = runBlocking {
        checkpointStore = FakeCheckpointStore("phoneA")
        val path = SyncPaths.chunkPath("phoneB", 1, 2)
        transport.uploadChunk("phoneB", 1, 2, SyncChunkCodec().encodeChunk(testBundle("phoneB", 1, 2), key, path))
        transport.replaceChunkBytes("phoneB", 1, ByteArray(64) { 1 })

        assertEquals(FamilySyncStop.FAILED, stopped(runner().run()))

        assertEquals(0, checkpointStore!!.builds)
        assertTrue(transport.listCheckpoints("phoneA").isEmpty())
    }

    @Test fun `without a checkpoint store nothing is written and the sync succeeds`() = runBlocking {
        checkpointStore = null

        assertEquals(FamilySyncOutcome.Succeeded, runner().run())

        assertTrue(transport.listCheckpoints("phoneA").isEmpty())
    }

    @Test fun `a run that refuses while a restore is pending writes no checkpoint`() = runBlocking {
        checkpointStore = FakeCheckpointStore("phoneA")
        status.setRestorePending()

        runner().run()

        assertEquals(0, checkpointStore!!.builds)
    }
}
