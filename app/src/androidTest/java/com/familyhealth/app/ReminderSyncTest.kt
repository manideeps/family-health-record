package com.familyhealth.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.ChangeLogEntity
import com.familyhealth.app.data.local.asJson
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.local.entity
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.ChangeLogSyncCodec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

/**
 * B3: reminder rows of derived kinds are local state. Each phone materializes and regenerates its own SCHEDULED rows (never
 * logged, version 0); only a state transition syncs, as a whole row, so a phone that never held the slot still gets it.
 * Phone A sets the family up with a daily 20:00 plan; B is a second phone with its own clock.
 */
@RunWith(AndroidJUnit4::class)
class ReminderSyncTest {
    private lateinit var context: Context
    private lateinit var databaseA: HealthDatabase
    private lateinit var databaseB: HealthDatabase
    private lateinit var a: RoomHealthRepository
    private lateinit var b: RoomHealthRepository
    private lateinit var slot: Instant
    private lateinit var clockA: MutableClock
    private lateinit var clockB: MutableClock
    private lateinit var personId: String
    private val passphrase = "family sync passphrase".toCharArray()
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val bundles = mutableListOf<File>()

    @Before fun setup() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        clearSyncCursors()
        databaseA = TestDatabases.inMemory(context).build()
        databaseB = TestDatabases.inMemory(context).build()
        slot = LocalDateTime.of(2026, 11, 2, 20, 0).atZone(ZoneId.systemDefault()).toInstant()
        // A writes at 19:55, B's wall clock runs three minutes ahead of it.
        clockA = MutableClock(slot.minus(Duration.ofMinutes(5)))
        clockB = MutableClock(slot.minus(Duration.ofMinutes(2)))
        a = RoomHealthRepository(context, databaseA, "device-a", "Device A", clock = clockA)
        b = RoomHealthRepository(context, databaseB, "device-b", "Device B", clock = clockB)
        a.initialize()
        personId = a.healthState.first().people.first().id
        a.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        a.upsertMedicationPlan(plan())
    }

    @After fun close() {
        databaseA.close()
        databaseB.close()
        bundles.forEach { it.delete() }
        clearSyncCursors()
    }

    private fun plan(times: List<String> = listOf("20:00")) = MedicationPlan(
        "plan", personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = ScheduleType.DAILY, times = times, startDate = "2026-10-01", audit = audit,
    )

    private fun clearSyncCursors() {
        context.getSharedPreferences("sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun export(from: RoomHealthRepository): File {
        val file = File(context.cacheDir, "reminder-sync-${bundles.size}.fhsync").also { bundles += it }
        from.exportSyncBundle(passphrase.copyOf(), file)
        return file
    }

    private suspend fun send(from: RoomHealthRepository, to: RoomHealthRepository) = to.importSyncBundle(export(from), passphrase.copyOf())

    /** A bundle written by another phone's build of the given schema, with the changes as that build logged them. */
    private fun bundleFromOtherPhone(schema: Int, vararg changes: SyncChangeRecord): File {
        val file = File(context.cacheDir, "reminder-sync-other-${bundles.size}.fhsync").also { bundles += it }
        val bundle = SyncBundle(
            schemaVersion = schema, deviceId = "device-z", deviceDisplayName = "Device Z", exportedAt = 1L,
            seqStart = changes.first().sequence, seqEnd = changes.last().sequence, changes = changes.toList(),
        )
        file.writeBytes(ChangeLogSyncCodec().encode(bundle, passphrase.copyOf()))
        return file
    }

    private fun change(sequence: Long, type: String, id: String, patch: String, lamport: Long) =
        SyncChangeRecord(sequence, "device-z", "Device Z", type, id, "UPSERT", patch, at = lamport, lamport = lamport)

    private fun doseReminder(id: String, state: ReminderState, fireAt: Long = slot.toEpochMilli(), kind: ReminderKind = ReminderKind.DOSE) = Reminder(
        id, personId, kind, "plan", fireAt, fireAt, state, "Recorded medicine: 1.0 tablet", AuditStamp(1L, 1L, "device-z", "Device Z"),
    )

    private suspend fun reminderOn(repository: RoomHealthRepository, fireAt: Long = slot.toEpochMilli()) =
        repository.healthState.first().reminders.single { it.refId == "plan" && it.originalFireAt == fireAt }

    private suspend fun reminderOrNull(repository: RoomHealthRepository, fireAt: Long) =
        repository.healthState.first().reminders.singleOrNull { it.refId == "plan" && it.originalFireAt == fireAt }

    private suspend fun scheduledTimes(repository: RoomHealthRepository) =
        repository.healthState.first().reminders.filter { it.refId == "plan" && it.state == ReminderState.SCHEDULED }.map { it.fireAt }.sorted()

    private suspend fun ownLogRows(database: HealthDatabase, deviceId: String) = database.healthDao().changesAfter(0).filter { it.deviceId == deviceId }

    private suspend fun logOnA() = a.logDose(
        LogDose("plan", slot.toEpochMilli(), clockA.millis(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "dose:plan:${slot.toEpochMilli()}"),
    )

    private fun at(hour: Int, minute: Int = 0, day: Int = 2): Long =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun aTransitionOnAMakesTheReminderThatBMaterializedLaterDone() = runBlocking {
        val setup = export(a)
        clockA.advance(Duration.ofMinutes(1))
        logOnA()
        val withDose = export(a)

        // B learns the plan three minutes (of wall time) after A's dose, so its own slot row is materialized after the transition.
        b.importSyncBundle(setup, passphrase.copyOf())
        assertEquals(ReminderState.SCHEDULED, reminderOn(b).state)
        assertEquals(0L, databaseB.healthDao().reminders().single { it.originalFireAt == slot.toEpochMilli() }.audit.hlc)

        b.importSyncBundle(withDose, passphrase.copyOf())

        val reminder = reminderOn(b)
        assertEquals(ReminderState.DONE, reminder.state)
        assertEquals("device-a", reminder.audit.hlcDevice)
        assertEquals(ReminderState.DONE, reminderOn(a).state)
        assertTrue(ownLogRows(databaseB, "device-b").isEmpty())
    }

    @Test fun anUndoOnAReopensTheReminderOnB() = runBlocking {
        send(a, b)
        clockA.advance(Duration.ofMinutes(1))
        val event = logOnA()
        send(a, b)
        assertEquals(ReminderState.DONE, reminderOn(b).state)

        clockA.advance(Duration.ofMinutes(1))
        a.undoDoseEvent(event.id)
        send(a, b)

        assertEquals(ReminderState.SCHEDULED, reminderOn(a).state)
        assertEquals(ReminderState.SCHEDULED, reminderOn(b).state)
        assertTrue(b.healthState.first().recentDoseEvents.isEmpty())
    }

    @Test fun aSnoozeOnAReachesBWithTheSameFireTime() = runBlocking {
        send(a, b)
        val reminder = reminderOn(a)
        val pushedTo = slot.plus(Duration.ofMinutes(30)).toEpochMilli()
        clockA.advance(Duration.ofMinutes(1))

        a.snoozeReminder(reminder.id, pushedTo)
        send(a, b)

        val onB = reminderOn(b)
        assertEquals(ReminderState.SNOOZED, onB.state)
        assertEquals(pushedTo, onB.fireAt)
        assertEquals(slot.toEpochMilli(), onB.originalFireAt)
        // A snoozed row is a transition: a regeneration on B keeps it.
        assertEquals(listOf(at(20, 0, day = 3)), scheduledTimes(b))
    }

    @Test fun aPlanEditOnAMakesBRegenerateItsOwnScheduledRowsWithoutLoggingThem() = runBlocking {
        send(a, b)
        assertEquals(listOf(at(20), at(20, 0, day = 3)), scheduledTimes(b))
        val rowsBefore = databaseB.healthDao().changesAfter(0).size

        // The plan's times change on A (a bypass of the screens, which replace a plan rather than edit its times).
        val daoA = databaseA.healthDao()
        val lamport = (daoA.maxChangeLogLamport() ?: 0L) + 1_000L
        val edited = checkNotNull(daoA.medicationPlan("plan")).domain().let { it.copy(times = listOf("21:00"), audit = it.audit.copy(hlc = lamport, hlcDevice = "device-a")) }
        daoA.putMedicationPlan(edited.entity())
        daoA.markOwnOrigin(daoA.appendChange(ChangeLogEntity(deviceId = "device-a", deviceDisplayName = "Device A", entityType = "MedicationPlan", entityId = "plan", operation = "UPSERT", fieldPatchJson = edited.asJson(), at = clockA.millis(), lamport = lamport)))

        val summary = send(a, b)

        assertEquals(1, summary.applied)
        assertEquals(listOf(at(21), at(21, 0, day = 3)), scheduledTimes(b))
        // The only new rows in B's log are the imported change itself: the regeneration logged nothing.
        assertEquals(rowsBefore + summary.applied, databaseB.healthDao().changesAfter(0).size)
        assertTrue(ownLogRows(databaseB, "device-b").isEmpty())
        assertTrue(databaseB.healthDao().reminders().filter { it.kind == "DOSE" }.all { it.audit.hlc == 0L })
    }

    @Test fun aReplacedPlanOnALeavesNoScheduledRowsAtTheOldTimesOnB() = runBlocking {
        send(a, b)
        a.replaceMedicationPlan("plan", plan(times = listOf("21:00")).copy(id = "plan-2", startDate = "2026-11-02"))

        send(a, b)

        assertTrue(scheduledTimes(b).none { it in listOf(at(20), at(20, 0, day = 3)) })
        val onB = b.healthState.first().reminders
        assertTrue(onB.filter { it.refId == "plan" }.all { it.state == ReminderState.DISMISSED })
        assertEquals(listOf(at(21), at(21, 0, day = 3)), onB.filter { it.refId == "plan-2" && it.state == ReminderState.SCHEDULED }.map { it.fireAt }.sorted())
    }

    @Test fun aSchemaTwentyThreeBundleDropsDerivedScheduledRowsAppliesTransitionsAndNeverParksAPatch() = runBlocking {
        send(a, b)
        val parkedBefore = databaseB.healthDao().parkedChanges().size
        val ghost = doseReminder("ghost-scheduled", ReminderState.SCHEDULED, at(20, 0, day = 9))
        val done = doseReminder("past-done", ReminderState.DONE, at(8, 0, day = 1))
        val existingId = reminderOn(b).id

        val summary = b.importSyncBundle(
            bundleFromOtherPhone(
                23,
                change(1, "Reminder", ghost.id, ghost.asJson(), lamport = 4_000_000_000_001L),
                change(2, "Reminder", done.id, done.asJson(), lamport = 4_000_000_000_002L),
                change(3, "Reminder", "never-materialized", "{\"state\":\"DONE\"}", lamport = 4_000_000_000_003L),
                change(4, "Reminder", existingId, "{\"state\":\"DONE\"}", lamport = 4_000_000_000_004L),
            ),
            passphrase.copyOf(),
        )

        val dao = databaseB.healthDao()
        // The SCHEDULED creation and the patch for a missing row are dropped and counted like device-local skips.
        assertEquals(2, summary.skippedUnsupported)
        assertEquals(2, summary.applied)
        assertEquals(0, summary.parked)
        assertEquals(parkedBefore, dao.parkedChanges().size)
        assertNull(dao.reminder(ghost.id))
        assertNull(dao.reminder("never-materialized"))
        assertEquals("DONE", dao.reminder(done.id)?.state)
        // A patch moves a row that is here.
        assertEquals("DONE", dao.reminder(existingId)?.state)
    }

    @Test fun aCurrentSchemaScheduledRowIsAnUndoReopenAndIsInserted() = runBlocking {
        send(a, b)
        val reopened = doseReminder("reopened-elsewhere", ReminderState.SCHEDULED, at(8, 0, day = 1))

        val summary = b.importSyncBundle(
            bundleFromOtherPhone(SyncFormat.CURRENT_SCHEMA_VERSION, change(1, "Reminder", reopened.id, reopened.asJson(), lamport = 4_000_000_000_001L)),
            passphrase.copyOf(),
        )

        assertEquals(1, summary.applied)
        val row = checkNotNull(databaseB.healthDao().reminder(reopened.id))
        assertEquals("SCHEDULED", row.state)
        assertEquals(4_000_000_000_001L to "device-z", row.audit.hlc to row.audit.hlcDevice)
    }

    @Test fun anAppointmentReminderIsARecordAndStillSyncs() = runBlocking {
        a.upsertAppointment(Appointment("target", personId, date = "2026-11-10", audit = audit))
        val onA = a.healthState.first().reminders.filter { it.refId == "target" }
        assertTrue(onA.isNotEmpty())
        assertTrue(onA.all { it.audit.hlc > 0 })

        send(a, b)

        val onB = b.healthState.first().reminders.filter { it.refId == "target" }
        assertEquals(onA.map { it.id }.toSet(), onB.map { it.id }.toSet())
        assertTrue(onB.all { it.state == ReminderState.SCHEDULED })

        // Its state changes are whole rows too.
        a.upsertAppointment(Appointment("target", personId, date = "2026-11-12", audit = audit))
        send(a, b)
        assertTrue(b.healthState.first().reminders.filter { it.refId == "target" && it.state == ReminderState.DISMISSED }.map { it.id }.toSet().containsAll(onA.map { it.id }))
        val patches = databaseA.healthDao().changesAfter(0).filter { it.entityType == "Reminder" }.map { it.fieldPatchJson }
        assertTrue(patches.all { it.contains("\"personId\"") })
    }

    @Test fun localMaterializationWritesNoLogRowAndStampsVersionZero() = runBlocking {
        val dao = databaseA.healthDao()
        assertTrue(dao.reminders().isNotEmpty())
        assertTrue(dao.changesAfter(0).none { it.entityType == "Reminder" })
        assertTrue(dao.reminders().all { it.audit.hlc == 0L && it.audit.hlcDevice == "" })

        // The refresh that tops up the next 48 hours does the same.
        clockA.advance(Duration.ofHours(30))
        val now = clockA.millis()
        val rows = a.remindersToSchedule(now, now + Duration.ofHours(49).toMillis())
        assertTrue(rows.isNotEmpty())
        assertTrue(dao.changesAfter(0).none { it.entityType == "Reminder" })
        assertTrue(dao.reminders().all { it.audit.hlc == 0L && it.audit.hlcDevice == "" })
    }

    @Test fun aDoneForAPastSlotThatBNeverMaterializedIsInsertedNotParked() = runBlocking {
        clockA.advance(Duration.ofMinutes(6))
        logOnA()
        clockB.advance(Duration.ofMinutes(40))

        val summary = send(a, b)

        assertEquals(0, summary.parked)
        assertTrue(databaseB.healthDao().parkedChanges().isEmpty())
        val reminder = reminderOn(b)
        assertEquals(ReminderState.DONE, reminder.state)
        assertEquals("device-a", reminder.audit.hlcDevice)
        // Only the slots ahead of B's clock (the next 48 hours from 20:40) are materialized by B itself.
        assertEquals(listOf(at(20, 0, day = 3), at(20, 0, day = 4)), scheduledTimes(b))
    }

    @Test fun anImportedDoseStampsTheReminderWithTheDoseChangesVersionAndLogsNothing() = runBlocking {
        send(a, b)
        val dose = DoseEvent("dose-from-z", "plan", personId, slot.toEpochMilli(), clockB.millis(), DoseAction.TAKEN, 1.0, "device-z", "Test", null, "dose:plan:z")

        b.importSyncBundle(
            bundleFromOtherPhone(SyncFormat.CURRENT_SCHEMA_VERSION, change(1, "DoseEvent", dose.id, dose.asJson(), lamport = 4_000_000_000_005L)),
            passphrase.copyOf(),
        )

        val row = checkNotNull(databaseB.healthDao().reminder(DoseReminderIdForTest.of("plan", slot.toEpochMilli())))
        assertEquals("DONE", row.state)
        assertEquals(4_000_000_000_005L to "device-z", row.audit.hlc to row.audit.hlcDevice)
        assertTrue(databaseB.healthDao().changesAfter(0).none { it.entityType == "Reminder" })
    }

    @Test fun aRegenerationKeepsTheVersionOfAReopenedReminder() = runBlocking {
        clockA.advance(Duration.ofMinutes(1))
        val event = logOnA()
        clockA.advance(Duration.ofMinutes(1))
        a.undoDoseEvent(event.id)
        val reopenedVersion = databaseA.healthDao().reminders().single { it.originalFireAt == slot.toEpochMilli() }.audit.hlc
        assertTrue(reopenedVersion > 0L)

        // Saving the plan again regenerates its SCHEDULED rows.
        a.upsertMedicationPlan(plan())

        val after = databaseA.healthDao().reminders().single { it.originalFireAt == slot.toEpochMilli() }
        assertEquals("SCHEDULED", after.state)
        assertEquals(reopenedVersion, after.audit.hlc)
        assertEquals("device-a", after.audit.hlcDevice)
        // The slot that was never touched stays at version 0.
        assertEquals(0L, databaseA.healthDao().reminders().single { it.originalFireAt == at(20, 0, day = 3) }.audit.hlc)
    }
}

/** The reminder id of a dose slot, as the app derives it (the app's own helper is internal to the main module). */
private object DoseReminderIdForTest {
    fun of(planId: String, scheduledAt: Long): String = java.util.UUID.nameUUIDFromBytes("dose:$planId:$scheduledAt".toByteArray()).toString()
}
