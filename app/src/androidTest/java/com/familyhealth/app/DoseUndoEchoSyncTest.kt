package com.familyhealth.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.LogDose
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
 * An undone dose is a durable tombstone. Each phone keeps its own sync cursors here, so a bundle can travel
 * A to B and back to A (B re-exports imported rows) the way it does between two real phones. Neither the echo of
 * the original dose, nor a bundle that delivers the dose after its undo, may bring an undone dose back.
 */
@RunWith(AndroidJUnit4::class)
class DoseUndoEchoSyncTest {
    private lateinit var context: Context
    private lateinit var databaseA: HealthDatabase
    private lateinit var databaseB: HealthDatabase
    private lateinit var a: RoomHealthRepository
    private lateinit var b: RoomHealthRepository
    private lateinit var slot: Instant
    private lateinit var clock: MutableClock
    private val passphrase = "family sync passphrase".toCharArray()
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val bundles = mutableListOf<File>()

    /** Gives each phone its own `sync_state` preferences; production has one phone per app install. */
    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("$phone-$name", mode)
    }

    @Before fun setup() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        clearSyncCursors()
        databaseA = TestDatabases.inMemory(context).build()
        databaseB = TestDatabases.inMemory(context).build()
        slot = LocalDateTime.of(2026, 11, 2, 20, 0).atZone(ZoneId.systemDefault()).toInstant()
        // 19:50 local leaves room to move time forward between steps while the dose stays inside the undo window.
        clock = MutableClock(slot.minus(Duration.ofMinutes(10)))
        a = RoomHealthRepository(context, databaseA, "device-a", "Device A", syncStateStore = SyncStateStore(PhoneContext(context, "a")), clock = clock)
        b = RoomHealthRepository(context, databaseB, "device-b", "Device B", syncStateStore = SyncStateStore(PhoneContext(context, "b")), clock = clock)
        a.initialize()
        val personId = a.healthState.first().people.first().id
        a.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        a.upsertMedicationPlan(
            MedicationPlan("plan", personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-10-01", audit = audit),
        )
        a.adjustMedicationStock("plan", 10.0)
        // B starts as a copy of A's setup, the way a second family phone would.
        b.importSyncBundle(export(a), passphrase.copyOf())
        assertEquals(10.0, stockOn(b), 0.0)
    }

    @After fun close() {
        databaseA.close()
        databaseB.close()
        bundles.forEach { it.delete() }
        clearSyncCursors()
    }

    private fun clearSyncCursors() {
        listOf("a", "b").forEach { phone ->
            context.getSharedPreferences("$phone-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun forgetCursorsOn(phone: String) {
        context.getSharedPreferences("$phone-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun export(from: RoomHealthRepository): File {
        val file = File(context.cacheDir, "undo-echo-${bundles.size}.fhsync").also { bundles += it }
        from.exportSyncBundle(passphrase.copyOf(), file)
        return file
    }

    private suspend fun import(into: RoomHealthRepository, file: File) = into.importSyncBundle(file, passphrase.copyOf())

    private fun tick() = clock.advance(Duration.ofSeconds(30))

    private suspend fun stockOn(repository: RoomHealthRepository) = repository.healthState.first().inventory.single().quantityOnHand
    private suspend fun dosesOn(repository: RoomHealthRepository) = repository.healthState.first().recentDoseEvents
    private suspend fun reminderOn(repository: RoomHealthRepository) =
        repository.healthState.first().reminders.single { it.refId == "plan" && it.originalFireAt == slot.toEpochMilli() }

    private suspend fun logOnA(): DoseEvent {
        tick()
        return a.logDose(LogDose("plan", slot.toEpochMilli(), clock.millis(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "dose:plan:${slot.toEpochMilli()}:TAKEN"))
    }

    @Test fun theEchoOfAnUndoneDoseFromTheOtherPhoneDoesNotBringItBack() = runBlocking {
        val event = logOnA()
        val logged = export(a)
        import(b, logged)
        assertEquals(listOf(event.id), dosesOn(b).map { it.id })

        tick()
        a.undoDoseEvent(event.id)
        assertEquals(ReminderState.SCHEDULED, reminderOn(a).state)

        // B exports only its own rows, so it cannot send A's dose back. If A's original bundle still reaches A (it was
        // relayed, or the file is imported on the wrong phone) A ignores it as its own.
        tick()
        assertTrue(import(a, logged).ownBundle)

        assertTrue(dosesOn(a).isEmpty())
        assertEquals(10.0, stockOn(a), 0.0)
        assertEquals(ReminderState.SCHEDULED, reminderOn(a).state)

        // The undo still reaches B afterwards.
        tick()
        import(b, export(a))
        assertTrue(dosesOn(b).isEmpty())
        assertEquals(10.0, stockOn(b), 0.0)
        val state = b.healthState.first()
        assertTrue(state.auditEntries.any { it.entityType == "DoseEvent" && it.entityId == event.id && it.operation == "DELETE" })
    }

    @Test fun anUndoThatArrivesBeforeTheDoseDoesNotLetTheDoseResurrect() = runBlocking {
        val event = logOnA()
        val logged = export(a)
        // The Drive push (stage S2) will move this cursor once a chunk is confirmed delivered; here it stands in for that.
        SyncStateStore(PhoneContext(context, "a")).acknowledgeExportedThrough(databaseA.healthDao().maxChangeSequence())
        tick()
        a.undoDoseEvent(event.id)
        val undone = export(a)

        import(b, undone)
        assertTrue(dosesOn(b).isEmpty())
        // The bundle with the dose turns up later (relayed by another phone, so the per-device cursor does not filter it).
        forgetCursorsOn("b")
        import(b, logged)

        assertTrue(dosesOn(b).isEmpty())
        assertEquals(10.0, stockOn(b), 0.0)
        val state = b.healthState.first()
        // The DELETE is recorded so B passes it on to a third phone.
        assertTrue(state.auditEntries.any { it.entityType == "DoseEvent" && it.entityId == event.id && it.operation == "DELETE" })
    }

    @Test fun aGenuineReLogOfTheSameSlotAfterAnUndoIsKeptAndSyncs() = runBlocking {
        val first = logOnA()
        import(b, export(a))
        tick()
        a.undoDoseEvent(first.id)
        tick()
        val second = logOnA()
        assertNotEquals(first.id, second.id)
        assertEquals(listOf(second.id), dosesOn(a).map { it.id })
        assertEquals(9.0, stockOn(a), 0.0)

        import(b, export(a))
        assertEquals(listOf(second.id), dosesOn(b).map { it.id })
        assertEquals(9.0, stockOn(b), 0.0)

        // And the echo of A's own bundle back to A neither duplicates nor drops anything.
        tick()
        assertTrue(import(a, export(a)).ownBundle)
        assertEquals(listOf(second.id), dosesOn(a).map { it.id })
        assertEquals(9.0, stockOn(a), 0.0)
        assertEquals(ReminderState.DONE, reminderOn(a).state)
    }
}
