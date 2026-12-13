package com.familyhealth.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.ChangeLogEntity
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.asJson
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.RepositorySyncLedger
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.engine.SyncEngine
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sync stage S2c (W1a): the Drive sync engine over real repositories. Two phones, each with its own in-memory database and
 * its own `sync_state` preferences, share one in-memory transport, the way two real phones share a Drive folder.
 */
@RunWith(AndroidJUnit4::class)
class FamilySyncEngineTest {
    private lateinit var context: Context
    private lateinit var clock: MutableClock
    private lateinit var slot: Instant
    private lateinit var transport: InMemorySyncTransport
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val email = "family@example.test"
    private val familyKey = ByteArray(32) { (it + 11).toByte() }
    private val codec = SyncChunkCodec()
    private val phones = mutableListOf<Phone>()

    /** Gives each phone its own `sync_state` preferences; production has one phone per app install. */
    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("engine-$phone-$name", mode)
    }

    private inner class Phone(val id: String) {
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        val stateStore = SyncStateStore(PhoneContext(context, id))
        val repository = RoomHealthRepository(context, database, "device-$id", "Device $id", syncStateStore = stateStore, clock = clock)
        val ledger = RepositorySyncLedger(repository)
        val engine = SyncEngine(ledger, transport, codec, familyKey, email)
        val dao get() = database.healthDao()

        fun scalar(sql: String): Int = database.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
        fun logSize() = scalar("SELECT COUNT(*) FROM change_log")

        /** The synced rows a person can see, in a form that is the same on every phone once they agree. */
        suspend fun snapshot(): List<String> {
            val state = repository.healthState.first()
            return state.people.map { "person:${it.id}" }.sorted() +
                state.medicines.map { "medicine:${it.id}:${it.salt}" }.sorted() +
                state.allPlans.map { "plan:${it.id}:${it.label}" }.sorted() +
                state.recentDoseEvents.map { "dose:${it.id}:${it.action}" }.sorted() +
                state.inventory.map { "inventory:${it.id}:${it.quantityOnHand}" }.sorted() +
                state.allergies.map { "allergy:${it.id}:${it.substance}" }.sorted()
        }

        suspend fun slotReminder() = repository.healthState.first().reminders.single { it.refId == "plan" && it.originalFireAt == slot.toEpochMilli() }
    }

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        slot = LocalDateTime.of(2026, 11, 2, 20, 0).atZone(ZoneId.systemDefault()).toInstant()
        // 19:50 local leaves room to move time forward while a dose stays inside the undo window.
        clock = MutableClock(slot.minus(Duration.ofMinutes(10)))
        transport = InMemorySyncTransport(accountEmail = email)
        clearPrefs()
    }

    @After fun close() {
        phones.forEach { it.database.close() }
        clearPrefs()
    }

    private fun clearPrefs() = listOf("a", "b").forEach { forgetCursors(it) }

    private fun forgetCursors(phone: String) {
        context.getSharedPreferences("engine-$phone-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun phone(id: String) = Phone(id).also { phones += it }

    private fun tick() = clock.advance(Duration.ofSeconds(30))

    /** Phone A with a person, a medicine, a plan with stock; it is the family's first phone. B never initializes, it only joins. */
    private suspend fun seededA(): Phone {
        val a = phone("a")
        a.repository.initialize()
        val personId = a.repository.healthState.first().people.first().id
        a.repository.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        a.repository.upsertMedicationPlan(
            MedicationPlan("plan", personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-10-01", audit = audit),
        )
        a.repository.adjustMedicationStock("plan", 10.0)
        return a
    }

    private suspend fun logOn(phone: Phone): DoseEvent {
        tick()
        return phone.repository.logDose(LogDose("plan", slot.toEpochMilli(), clock.millis(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "dose:plan:${slot.toEpochMilli()}:TAKEN"))
    }

    private suspend fun pushThenPull(from: Phone, to: Phone) {
        val push = from.engine.push()
        assertTrue("push failed: ${push.failure}", push.ok)
        val pull = to.engine.pull()
        assertTrue("pull failed: ${pull.failure} ${pull.origins}", pull.ok)
    }

    /** Writes a row into [phone]'s change log as an older build would have: an own Reminder UPSERT below the build's marker. */
    private suspend fun legacyReminderRow(phone: Phone, id: String, kind: ReminderKind, state: ReminderState, lamportBelowMarker: Long = 5): Long {
        val marker = checkNotNull(phone.dao.meta("derived_reminder_log_since")).toLong()
        val personId = phone.repository.healthState.first().people.first().id
        val reminder = Reminder(id, personId, kind, "plan", slot.toEpochMilli(), state = state, message = "legacy", audit = audit)
        val sequence = phone.dao.appendChange(
            ChangeLogEntity(
                deviceId = "device-${phone.id}", deviceDisplayName = "Device ${phone.id}", entityType = "Reminder", entityId = id,
                operation = "UPSERT", fieldPatchJson = reminder.asJson(), at = clock.millis(), lamport = marker - lamportBelowMarker,
            ),
        )
        phone.dao.markOwnOrigin(sequence)
        return sequence
    }

    @Test fun aPersonPlanAndLoggedDoseReachTheOtherPhoneThroughTheEngine() = runBlocking {
        val a = seededA()
        val b = phone("b")
        val event = logOn(a)

        pushThenPull(a, b)

        assertEquals(a.snapshot(), b.snapshot())
        assertTrue(b.snapshot().contains("dose:${event.id}:TAKEN"))
        assertTrue(b.snapshot().contains("inventory:${a.repository.healthState.first().inventory.single().id}:9.0"))
        assertEquals(ReminderState.DONE, b.slotReminder().state)
        assertTrue(b.dao.parkedChanges().isEmpty())
        assertEquals(0, b.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-b'"))
        // B holds every one of A's rows under A's own numbers.
        assertEquals(a.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-a'"), b.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-a'"))
        assertEquals(a.dao.maxChangeSequence(), b.stateStore.lastAppliedSequence("device-a"))
    }

    @Test fun aChangeMadeOnTheSecondPhoneComesBackToTheFirst() = runBlocking {
        val a = seededA()
        val b = phone("b")
        pushThenPull(a, b)
        val personId = a.repository.healthState.first().people.first().id

        tick()
        b.repository.upsertAllergy(Allergy("allergy-b", personId, "Substance B", audit = audit))
        pushThenPull(b, a)
        assertTrue(a.snapshot().contains("allergy:allergy-b:Substance B"))
        assertEquals(a.snapshot(), b.snapshot())

        // And an edit of the same record on A goes the other way.
        tick()
        a.repository.upsertAllergy(Allergy("allergy-b", personId, "Substance B, edited on A", audit = audit))
        pushThenPull(a, b)
        assertEquals(listOf("allergy:allergy-b:Substance B, edited on A"), b.snapshot().filter { it.startsWith("allergy:") })
        assertEquals(a.snapshot(), b.snapshot())
        assertTrue(a.dao.parkedChanges().isEmpty() && b.dao.parkedChanges().isEmpty())
    }

    @Test fun pullingAgainIsANoOp() = runBlocking {
        val a = seededA()
        val b = phone("b")
        logOn(a)
        pushThenPull(a, b)
        val log = b.logSize()
        val snapshot = b.snapshot()

        val again = b.engine.pull()

        assertTrue(again.ok)
        assertEquals(0, again.chunksApplied)
        assertEquals(log, b.logSize())
        assertEquals(snapshot, b.snapshot())
        // A second push has nothing to send either.
        val push = a.engine.push()
        assertTrue(push.ok)
        assertEquals(0, push.rowsAcknowledged)
    }

    @Test fun aChunkWithRowsAtOrBelowTheCursorAppliesOnlyTheNewRows() = runBlocking {
        val a = seededA()
        val b = phone("b")
        pushThenPull(a, b)
        val personId = a.repository.healthState.first().people.first().id
        val log = b.logSize()
        val snapshot = b.snapshot()

        // A chunk that repeats everything already applied.
        val everything = a.repository.syncOwnChangesAfter(0, 10_000)
        val replay = b.ledger.apply(bundleOf(everything))
        assertEquals(0, replay.applied)
        assertEquals(log, b.logSize())
        assertEquals(snapshot, b.snapshot())

        // A chunk that overlaps the last two applied rows and adds one new one.
        tick()
        a.repository.upsertAllergy(Allergy("allergy-new", personId, "New allergy", audit = audit))
        val overlapping = a.repository.syncOwnChangesAfter(everything[everything.size - 3].sequence, 10_000)
        assertEquals(3, overlapping.size)
        val partial = b.ledger.apply(bundleOf(overlapping))
        assertEquals(1, partial.applied)
        assertEquals(log + 1, b.logSize())
        assertTrue(b.snapshot().contains("allergy:allergy-new:New allergy"))

        // Even with B's cursors forgotten, the log itself says the rows are already here.
        forgetCursors("b")
        val forgotten = b.ledger.apply(bundleOf(a.repository.syncOwnChangesAfter(0, 10_000)))
        assertEquals(0, forgotten.applied)
        assertEquals(log + 1, b.logSize())
        assertTrue(b.dao.parkedChanges().isEmpty())
    }

    private fun bundleOf(rows: List<SyncChangeRecord>) = SyncBundle(
        schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION, deviceId = "device-a", deviceDisplayName = "Device a", exportedAt = clock.millis(),
        seqStart = rows.first().sequence, seqEnd = rows.last().sequence, changes = rows,
    )

    @Test fun aPreV24DerivedScheduledReminderOfTheOwnLogIsNotUploaded() = runBlocking {
        val a = seededA()
        val b = phone("b")
        pushThenPull(a, b)
        val ghost = legacyReminderRow(a, "ghost-reminder", ReminderKind.DOSE, ReminderState.SCHEDULED)
        val finished = legacyReminderRow(a, "finished-reminder", ReminderKind.DOSE, ReminderState.DONE)
        val appointment = legacyReminderRow(a, "appointment-reminder", ReminderKind.VISIT_TOMORROW, ReminderState.SCHEDULED)

        val rows = a.ledger.ownChangesAfter(a.ledger.acknowledgedSequence(), 500)
        // The derived SCHEDULED row stays home; a derived row in a later state and a record the user created are sent.
        assertEquals(listOf(finished, appointment), rows.map { it.sequence })
        assertFalse(rows.any { it.entityId == "ghost-reminder" })

        pushThenPull(a, b)
        assertEquals(0, b.scalar("SELECT COUNT(*) FROM reminders WHERE id = 'ghost-reminder'"))
        assertEquals(1, b.scalar("SELECT COUNT(*) FROM reminders WHERE id = 'finished-reminder'"))
        assertTrue(a.ledger.acknowledgedSequence() >= appointment)
        assertTrue(ghost < finished)
    }

    @Test fun skippedRowsNeverStallAPushAndTheAcknowledgedSequencePassesThem() = runBlocking {
        val a = seededA()
        a.engine.push()
        val acknowledged = a.ledger.acknowledgedSequence()
        val personId = a.repository.healthState.first().people.first().id
        val legacy = (1..4).map { legacyReminderRow(a, "ghost-$it", ReminderKind.DOSE, ReminderState.SCHEDULED) }
        tick()
        a.repository.upsertAllergy(Allergy("allergy-1", personId, "Substance one", audit = audit))

        // Two whole batches (limit 2) are filtered away; the row after them is still found, in ascending order.
        val rows = a.ledger.ownChangesAfter(acknowledged, 2)
        assertEquals(listOf("allergy-1"), rows.filter { it.entityType == "Allergy" }.map { it.entityId })
        assertTrue(rows.all { it.sequence > legacy.last() })
        assertEquals(rows.map { it.sequence }.sorted(), rows.map { it.sequence })
        // Nothing was acknowledged by looking.
        assertEquals(acknowledged, a.ledger.acknowledgedSequence())

        // A push over the same log goes through with a small chunk size too.
        val small = SyncEngine(a.ledger, transport, codec, familyKey, email, maxRowsPerChunk = 2)
        val push = small.push()
        assertTrue(push.ok)
        assertEquals(a.dao.maxChangeSequence(), a.ledger.acknowledgedSequence())

        // Skipped rows at the very end: nothing to send, and the acknowledged sequence still moves past them.
        val trailing = legacyReminderRow(a, "ghost-5", ReminderKind.DOSE, ReminderState.SCHEDULED)
        assertTrue(a.ledger.ownChangesAfter(a.ledger.acknowledgedSequence(), 500).isEmpty())
        assertEquals(trailing, a.ledger.acknowledgedSequence())
        val idle = a.engine.push()
        assertTrue(idle.ok)
        assertEquals(0, idle.rowsAcknowledged)
    }

    @Test fun theManualExportSkipsLegacyDerivedScheduledRowsToo() = runBlocking {
        val a = seededA()
        a.engine.push()
        legacyReminderRow(a, "ghost-1", ReminderKind.DOSE, ReminderState.SCHEDULED)
        val file = File(context.cacheDir, "engine-export.fhsync")
        try {
            val failure = runCatching { a.repository.exportSyncBundle("family sync passphrase".toCharArray(), file) }.exceptionOrNull()
            assertEquals("No new changes to export", failure?.message)
        } finally {
            file.delete()
        }
    }

    @Test fun anUndoThatReopensAReminderIsUploaded() = runBlocking {
        val a = seededA()
        val b = phone("b")
        val event = logOn(a)
        pushThenPull(a, b)
        assertEquals(ReminderState.DONE, b.slotReminder().state)

        tick()
        a.repository.undoDoseEvent(event.id)
        assertEquals(ReminderState.SCHEDULED, a.slotReminder().state)
        val reopen = a.ledger.ownChangesAfter(a.ledger.acknowledgedSequence(), 500)
            .single { it.entityType == "Reminder" && it.fieldPatchJson.contains("\"SCHEDULED\"") }
        assertEquals("UPSERT", reopen.operation)
        assertTrue(reopen.entityId == a.slotReminder().id)

        pushThenPull(a, b)
        assertEquals(ReminderState.SCHEDULED, b.slotReminder().state)
        assertTrue(b.repository.healthState.first().recentDoseEvents.isEmpty())
        assertEquals(10.0, b.repository.healthState.first().inventory.single().quantityOnHand, 0.0)
        assertEquals(a.snapshot(), b.snapshot())
    }

    @Test fun theAcknowledgedSequenceAndAppliedCursorsOnlyMoveForward() = runBlocking {
        val a = phone("a")
        a.ledger.acknowledgeThrough(10)
        a.ledger.acknowledgeThrough(4)
        assertEquals(10L, a.ledger.acknowledgedSequence())

        a.stateStore.markAppliedThrough("x", 5)
        a.stateStore.advanceAppliedCursors(mapOf("x" to 2L, "y" to 9L, "z" to 1L))
        assertEquals(5L, a.ledger.appliedCursor("x"))
        assertEquals(9L, a.ledger.appliedCursor("y"))
        assertEquals(1L, a.ledger.appliedCursor("z"))

        a.stateStore.advanceAppliedCursors(mapOf("x" to 8L, "y" to 9L, "z" to 0L))
        assertEquals(mapOf("x" to 8L, "y" to 9L, "z" to 1L), a.stateStore.lastAppliedByDevice())
        a.stateStore.advanceAppliedCursors(emptyMap())
        assertEquals(mapOf("x" to 8L, "y" to 9L, "z" to 1L), a.stateStore.lastAppliedByDevice())
    }

    @Test fun anExternalDataChangeMakesTheHealthStateEmitWithoutAChangeLogRow() = runBlocking {
        val a = phone("a")
        a.repository.initialize()
        val emissions = AtomicInteger(0)
        val collector = launch(Dispatchers.IO) { a.repository.healthState.collect { emissions.incrementAndGet() } }
        try {
            withTimeout(10_000) { while (emissions.get() < 1) delay(20) }
            val before = emissions.get()
            val logBefore = a.logSize()

            a.repository.notifyExternalDataChange()

            withTimeout(10_000) { while (emissions.get() <= before) delay(20) }
            assertEquals(logBefore, a.logSize())
        } finally {
            collector.cancel()
        }
    }

    @Test fun oneSyncOperationRunsAtATimePerDatabaseAcrossRepositoryInstances() = runBlocking {
        val a = phone("a")
        a.repository.initialize()
        // A second repository over the same database, like the worker's next to the UI's.
        val other = RoomHealthRepository(context, a.database, "device-a", "Device a", syncStateStore = a.stateStore, clock = clock)
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch(Dispatchers.IO) { a.repository.withSyncLock { holding.complete(Unit); release.await() } }
        holding.await()

        val importing = async(Dispatchers.IO) { other.importSyncBundle(bundleOfOwnDevice()) }
        val retrying = async(Dispatchers.IO) { other.retryParkedChanges() }
        delay(400)
        assertFalse("an import must wait for the sync lock", importing.isCompleted)
        assertFalse("a parked retry must wait for the sync lock", retrying.isCompleted)

        release.complete(Unit)
        assertTrue(withTimeout(10_000) { importing.await() }.ownBundle)
        withTimeout(10_000) { retrying.await() }
        holder.join()

        // Two blocks never overlap, whichever instance asks.
        val inside = AtomicInteger(0)
        val overlapped = AtomicInteger(0)
        val blocks = listOf(a.repository, other, a.repository, other).map { repository ->
            async(Dispatchers.IO) {
                repository.withSyncLock {
                    if (inside.incrementAndGet() > 1) overlapped.incrementAndGet()
                    delay(50)
                    inside.decrementAndGet()
                }
            }
        }
        withTimeout(10_000) { blocks.forEach { it.await() } }
        assertEquals(0, overlapped.get())
    }

    private fun bundleOfOwnDevice() = SyncBundle(
        schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION, deviceId = "device-a", deviceDisplayName = "Device a", exportedAt = clock.millis(),
        seqStart = 1, seqEnd = 1, changes = emptyList(),
    )
}
