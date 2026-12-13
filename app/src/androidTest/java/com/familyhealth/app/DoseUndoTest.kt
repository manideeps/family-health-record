package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** A clock the test can move forward, to step past the undo window. */
internal class MutableClock(private var now: Instant) : Clock() {
    fun advance(by: Duration) { now = now.plus(by) }
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = now
}

/** DESIGN-V3 R-1: a one-tap Taken or Skip can be undone once, on the logging device, within 10 minutes. */
@RunWith(AndroidJUnit4::class)
class DoseUndoTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var clock: MutableClock
    private lateinit var personId: String
    private lateinit var slot: Instant
    private val audit = AuditStamp(1L, 1L, "test", "Test")

    @Before fun setup() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        // 19:55 local: today's 20:00 slot is still ahead, so its dose reminder is materialized.
        val zone = ZoneId.systemDefault()
        slot = LocalDateTime.of(2026, 11, 2, 20, 0).atZone(zone).toInstant()
        clock = MutableClock(slot.minus(Duration.ofMinutes(5)))
        repository = RoomHealthRepository(context, database, "device-a", "Device A", clock = clock)
        repository.initialize()
        personId = repository.healthState.first().people.first().id
        repository.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        repository.upsertMedicationPlan(
            MedicationPlan("plan", personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-10-01", audit = audit),
        )
        repository.adjustMedicationStock("plan", 10.0)
    }

    @After fun close() = database.close()

    private fun command(action: DoseAction = DoseAction.TAKEN) = LogDose(
        "plan", slot.toEpochMilli(), clock.millis(), action, 1.0, "Test", idempotencyKey = "dose:plan:${slot.toEpochMilli()}:$action",
    )

    private suspend fun stock() = repository.healthState.first().inventory.single().quantityOnHand
    private suspend fun reminder() = repository.healthState.first().reminders.single { it.refId == "plan" && it.originalFireAt == slot.toEpochMilli() }

    @Test fun undoGivesTheStockBackReopensTheReminderAndRemovesTheDose() = runBlocking {
        val event = repository.logDose(command())
        assertEquals(9.0, stock(), 0.0)
        assertEquals(ReminderState.DONE, reminder().state)

        repository.undoDoseEvent(event.id)

        assertEquals(10.0, stock(), 0.0)
        assertEquals(ReminderState.SCHEDULED, reminder().state)
        val state = repository.healthState.first()
        assertTrue(state.recentDoseEvents.none { it.id == event.id })
        // The stock history keeps the dose and its reversal; the change log records the removal.
        val stockDeltas = state.inventoryEvents.map { it.delta }.sorted()
        assertEquals(listOf(-1.0, 1.0, 10.0), stockDeltas)
        assertTrue(state.auditEntries.any { it.entityType == "DoseEvent" && it.entityId == event.id && it.operation == "DELETE" })
        assertTrue(state.auditEntries.any { it.entityType == "Reminder" && it.entityId == reminder().id && it.fieldPatchJson.contains("SCHEDULED") })
    }

    @Test fun aSecondUndoIsRejectedAndChangesNothing() = runBlocking {
        val event = repository.logDose(command())
        repository.undoDoseEvent(event.id)
        val failure = runCatching { repository.undoDoseEvent(event.id) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure!!.message!!.contains("already undone"))
        assertEquals(10.0, stock(), 0.0)
    }

    @Test fun anEventOlderThanTenMinutesCannotBeUndone() = runBlocking {
        val event = repository.logDose(command())
        clock.advance(Duration.ofMinutes(10))
        repository.undoDoseEvent(event.id) // exactly at the limit is still allowed
        val again = repository.logDose(command())
        clock.advance(Duration.ofMinutes(10).plusSeconds(1))
        val failure = runCatching { repository.undoDoseEvent(again.id) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure!!.message!!.contains("10 minutes"))
        assertEquals(9.0, stock(), 0.0)
        assertTrue(repository.healthState.first().recentDoseEvents.any { it.id == again.id })
        assertEquals(ReminderState.DONE, reminder().state)
    }

    @Test fun theWindowRunsFromWhenTheDoseWasLoggedNotFromTheTimeThatWasChosen() = runBlocking {
        val twoHoursAgo = clock.millis() - Duration.ofHours(2).toMillis()
        val event = repository.logDose(command().copy(loggedAt = twoHoursAgo))
        assertEquals(twoHoursAgo, event.loggedAt)
        clock.advance(Duration.ofMinutes(9))
        repository.undoDoseEvent(event.id) // a "taken at a different time" dose is still undoable right after the tap
        assertEquals(10.0, stock(), 0.0)

        val again = repository.logDose(command().copy(loggedAt = twoHoursAgo))
        clock.advance(Duration.ofMinutes(10).plusSeconds(1))
        val failure = runCatching { repository.undoDoseEvent(again.id) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure!!.message!!.contains("10 minutes"))
    }

    @Test fun aDoseLoggedOnAnotherDeviceCannotBeUndone() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val other = RoomHealthRepository(context, database, "device-b", "Device B", clock = clock)
        val event = other.logDose(command())
        val failure = runCatching { repository.undoDoseEvent(event.id) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure!!.message!!.contains("device"))
        assertEquals(9.0, stock(), 0.0)
    }

    @Test fun anUnknownEventIsRejected() = runBlocking {
        assertTrue(runCatching { repository.undoDoseEvent("no-such-event") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun undoingASkipReopensTheReminderWithoutTouchingStock() = runBlocking {
        val event = repository.logDose(command(DoseAction.SKIPPED))
        assertEquals(10.0, stock(), 0.0)
        assertEquals(ReminderState.DONE, reminder().state)
        repository.undoDoseEvent(event.id)
        assertEquals(10.0, stock(), 0.0)
        assertEquals(ReminderState.SCHEDULED, reminder().state)
    }

    @Test fun aReminderThatWasSnoozedBeforeTheLogComesBackSnoozed() = runBlocking {
        val original = reminder()
        repository.snoozeReminder(original.id, clock.millis() + 30 * 60_000L)
        val event = repository.logDose(command())
        assertEquals(ReminderState.DONE, reminder().state)
        repository.undoDoseEvent(event.id)
        assertEquals(ReminderState.SNOOZED, reminder().state)
    }

    @Test fun theDoseCanBeLoggedAgainAfterUndo() = runBlocking {
        val first = repository.logDose(command())
        repository.undoDoseEvent(first.id)
        val second = repository.logDose(command())
        assertNotEquals(first.id, second.id)
        assertEquals(9.0, stock(), 0.0)
    }
}
