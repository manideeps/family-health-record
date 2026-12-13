package com.familyhealth.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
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
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * DESIGN-V3 R-1 follow-up: an undone dose must leave the family's other devices too. Device A logs and undoes,
 * device B imports A's bundles, and B must end with no dose and the same stock as A.
 */
@RunWith(AndroidJUnit4::class)
class DoseUndoSyncTest {
    private lateinit var context: Context
    private lateinit var databaseA: HealthDatabase
    private lateinit var databaseB: HealthDatabase
    private lateinit var a: RoomHealthRepository
    private lateinit var b: RoomHealthRepository
    private lateinit var slot: Instant
    private lateinit var clock: Clock
    private val passphrase = "family sync passphrase".toCharArray()
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val bundles = mutableListOf<File>()

    @Before fun setup() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        clearSyncCursors()
        databaseA = TestDatabases.inMemory(context).build()
        databaseB = TestDatabases.inMemory(context).build()
        slot = LocalDateTime.of(2026, 11, 2, 20, 0).atZone(ZoneId.systemDefault()).toInstant()
        clock = MutableClock(slot.minus(Duration.ofMinutes(5)))
        a = RoomHealthRepository(context, databaseA, "device-a", "Device A", clock = clock)
        b = RoomHealthRepository(context, databaseB, "device-b", "Device B", clock = clock)
        a.initialize()
        val personId = a.healthState.first().people.first().id
        a.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        a.upsertMedicationPlan(
            MedicationPlan("plan", personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-10-01", audit = audit),
        )
        a.adjustMedicationStock("plan", 10.0)
        // B starts as a copy of A's setup, the way a second family phone would.
        importOnB(exportFromA())
        assertEquals(10.0, stockOn(b), 0.0)
    }

    @After fun close() {
        databaseA.close()
        databaseB.close()
        bundles.forEach { it.delete() }
        clearSyncCursors()
    }

    private fun clearSyncCursors() {
        context.getSharedPreferences("sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun exportFromA(): File {
        val file = File(context.cacheDir, "undo-sync-${bundles.size}.fhsync").also { bundles += it }
        a.exportSyncBundle(passphrase.copyOf(), file)
        return file
    }

    private suspend fun importOnB(file: File) = b.importSyncBundle(file, passphrase.copyOf())

    private suspend fun stockOn(repository: RoomHealthRepository) = repository.healthState.first().inventory.single().quantityOnHand
    private suspend fun dosesOn(repository: RoomHealthRepository) = repository.healthState.first().recentDoseEvents
    private suspend fun stockDeltasOn(repository: RoomHealthRepository) = repository.healthState.first().inventoryEvents.map { it.delta }.sorted()

    private suspend fun logOnA() = a.logDose(
        LogDose("plan", slot.toEpochMilli(), clock.millis(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "dose:plan:${slot.toEpochMilli()}"),
    )

    @Test fun anUndoneDoseLeavesTheOtherDeviceAndTheStockMatches() = runBlocking {
        val event = logOnA()
        importOnB(exportFromA())
        assertEquals(listOf(event.id), dosesOn(b).map { it.id })
        assertEquals(9.0, stockOn(b), 0.0)

        a.undoDoseEvent(event.id)
        val summary = importOnB(exportFromA())

        assertTrue(summary.applied > 0)
        assertTrue(dosesOn(b).isEmpty())
        assertTrue(dosesOn(a).isEmpty())
        assertEquals(10.0, stockOn(a), 0.0)
        assertEquals(stockOn(a), stockOn(b), 0.0)
        // The stock history on both devices keeps the dose and its reversal, so the net is unchanged.
        assertEquals(listOf(-1.0, 1.0, 10.0), stockDeltasOn(a))
        assertEquals(stockDeltasOn(a), stockDeltasOn(b))
    }

    @Test fun aLogAndItsUndoInOneBundleLeaveNoDoseOnTheOtherDevice() = runBlocking {
        val event = logOnA()
        a.undoDoseEvent(event.id)

        importOnB(exportFromA())

        assertTrue(dosesOn(b).isEmpty())
        assertEquals(10.0, stockOn(b), 0.0)
        assertEquals(stockDeltasOn(a), stockDeltasOn(b))
    }

    @Test fun importingTheSameBundlesAgainChangesNothing() = runBlocking {
        val event = logOnA()
        val logged = exportFromA()
        importOnB(logged)
        a.undoDoseEvent(event.id)
        val undone = exportFromA()
        importOnB(undone)

        val again = importOnB(undone)
        assertEquals(0, again.applied)
        assertTrue(again.skippedAlreadyApplied > 0)
        assertTrue(dosesOn(b).isEmpty())
        assertEquals(10.0, stockOn(b), 0.0)

        // Even with the cursors forgotten, replaying the whole history in order lands on the same state.
        clearSyncCursors()
        importOnB(logged)
        importOnB(undone)
        assertTrue(dosesOn(b).isEmpty())
        assertEquals(10.0, stockOn(b), 0.0)
        assertEquals(stockDeltasOn(a), stockDeltasOn(b))
    }

    @Test fun anUndoForADoseTheDeviceNeverReceivedIsIgnored() = runBlocking {
        val event = logOnA()
        exportFromA() // the "logged" bundle never reaches B
        a.undoDoseEvent(event.id)

        importOnB(exportFromA())

        assertTrue(dosesOn(b).isEmpty())
        assertEquals(10.0, stockOn(b), 0.0)
    }

    @Test fun aDoseThatWasNotUndoneStaysOnTheOtherDevice() = runBlocking {
        val kept = logOnA()
        importOnB(exportFromA())
        // Logging and undoing a different dose later must not touch the first one.
        val other = a.logDose(LogDose("plan", null, clock.millis(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "dose:extra"))
        a.undoDoseEvent(other.id)
        importOnB(exportFromA())

        assertEquals(listOf(kept.id), dosesOn(b).map { it.id })
        assertEquals(9.0, stockOn(b), 0.0)
        assertEquals(stockOn(a), stockOn(b), 0.0)
    }
}
