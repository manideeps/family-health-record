package com.familyhealth.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.AppMetaEntity
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.logic.MedicineStock
import com.familyhealth.app.domain.logic.StockState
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * B2: stock is `openingBalance + sum(events)`. Two phones that each change the count offline must both end on the
 * same number, whatever the order the bundles arrive in. Phone A sets the family up with 10 tablets, B imports that,
 * then each acts offline and they exchange one bundle each way.
 */
@RunWith(AndroidJUnit4::class)
class InventorySyncTest {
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
        send(a, b)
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

    private suspend fun send(from: RoomHealthRepository, to: RoomHealthRepository) {
        val file = File(context.cacheDir, "inventory-sync-${bundles.size}.fhsync").also { bundles += it }
        from.exportSyncBundle(passphrase.copyOf(), file)
        to.importSyncBundle(file, passphrase.copyOf())
    }

    /** One bundle each way, as two phones that were offline meet. */
    private suspend fun exchange() {
        send(a, b)
        send(b, a)
    }

    private suspend fun stockOn(repository: RoomHealthRepository) = repository.healthState.first().inventory.single().quantityOnHand
    private suspend fun shownOn(repository: RoomHealthRepository) = repository.healthState.first().inventory.single().displayQuantity

    private suspend fun stockItem(repository: RoomHealthRepository) = repository.healthState.first().inventory.single()

    /** The invariant on one phone: the stored count is the opening balance plus every event it holds. */
    private suspend fun assertInvariant(database: HealthDatabase) {
        val item = database.healthDao().inventory().single()
        val events = database.healthDao().inventoryEvents().filter { it.inventoryItemId == item.id }.sumOf { it.delta }
        assertEquals(item.openingBalance + events, item.quantityOnHand, 1e-9)
    }

    private suspend fun assertBothMatch(expected: Double) {
        assertEquals(expected, stockOn(a), 1e-9)
        assertEquals(expected, stockOn(b), 1e-9)
        assertInvariant(databaseA)
        assertInvariant(databaseB)
    }

    private suspend fun log(repository: RoomHealthRepository, key: String, scheduled: Boolean = false) = repository.logDose(
        LogDose("plan", if (scheduled) slot.toEpochMilli() else null, clock.millis(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = key),
    )

    @Test fun twoPhonesLoggingADoseOfflineBothKeepTheirDecrement() = runBlocking {
        log(a, "dose:a", scheduled = true)
        log(b, "dose:b")
        assertEquals(9.0, stockOn(a), 0.0)
        assertEquals(9.0, stockOn(b), 0.0)

        exchange()

        assertBothMatch(8.0)
        assertEquals(listOf(-1.0, -1.0, 10.0), databaseA.healthDao().inventoryEvents().map { it.delta }.sorted())
        assertEquals(databaseA.healthDao().inventoryEvents().map { it.id }.toSet(), databaseB.healthDao().inventoryEvents().map { it.id }.toSet())
        // Every dose event carries its dose id across, so the unique index sees one stock event per dose on both phones.
        assertEquals(2, databaseB.healthDao().inventoryEvents().count { it.doseEventId != null })
    }

    @Test fun anAbsoluteSetOnOnePhoneAndADoseOnTheOtherBothLand() = runBlocking {
        a.upsertInventoryItem(stockItem(a).copy(quantityOnHand = 30.0))
        log(b, "dose:b")
        assertEquals(30.0, stockOn(a), 0.0)
        assertEquals(9.0, stockOn(b), 0.0)

        exchange()

        assertBothMatch(29.0)
        // The set wrote no stock-counting event: the opening balance carries it.
        assertEquals(listOf(-1.0, 10.0), databaseA.healthDao().inventoryEvents().map { it.delta }.sorted())
        assertEquals(20.0, databaseB.healthDao().inventory().single().openingBalance, 0.0)
    }

    @Test fun theSameSetsInEitherDeliveryOrderGiveTheSameCount() = runBlocking {
        a.upsertInventoryItem(stockItem(a).copy(quantityOnHand = 30.0))
        log(b, "dose:b")
        // B's bundle reaches A first, then A's reaches B.
        send(b, a)
        send(a, b)

        assertBothMatch(29.0)
    }

    @Test fun twoConcurrentAbsoluteSetsEndOnTheLaterSettersTarget() = runBlocking {
        a.upsertInventoryItem(stockItem(a).copy(quantityOnHand = 30.0))
        clock.advance(Duration.ofMinutes(1))
        b.upsertInventoryItem(stockItem(b).copy(quantityOnHand = 5.0))
        // A takes a dose after its own set, still offline.
        log(a, "dose:a", scheduled = true)

        exchange()

        // B's target 5 wins as the opening balance (-5 over the refill); A's dose still counts on top of it.
        assertBothMatch(4.0)
        assertEquals(-5.0, databaseA.healthDao().inventory().single().openingBalance, 0.0)
    }

    @Test fun anAbsoluteSetBeatsAnEarlierSetWhicheverBundleArrivesFirst() = runBlocking {
        a.upsertInventoryItem(stockItem(a).copy(quantityOnHand = 30.0))
        clock.advance(Duration.ofMinutes(1))
        b.upsertInventoryItem(stockItem(b).copy(quantityOnHand = 5.0))

        send(b, a)
        send(a, b)

        assertBothMatch(5.0)
    }

    @Test fun anUndoOnTheLoggingPhoneRestoresTheStockOnBoth() = runBlocking {
        val dose = log(a, "dose:a", scheduled = true)
        log(b, "dose:b")
        exchange()
        assertBothMatch(8.0)

        clock.advance(Duration.ofMinutes(2))
        a.undoDoseEvent(dose.id)
        exchange()

        assertBothMatch(9.0)
        assertEquals(listOf(-1.0, -1.0, 1.0, 10.0), databaseB.healthDao().inventoryEvents().map { it.delta }.sorted())
    }

    @Test fun onlyTheEventsTravelForADoseSoItNeverOverwritesAnotherPhonesSet() = runBlocking {
        val before = databaseA.healthDao().inventory().single().audit
        log(a, "dose:a", scheduled = true)
        val after = databaseA.healthDao().inventory().single().audit

        // A dose changes the derived count only; the row's version and editor stay as the last real edit left them.
        assertEquals(before, after)
        assertInvariant(databaseA)
    }

    @Test fun theUpgradeConvergenceMakesDivergedPhonesEndIdentical() = runBlocking {
        // Before the upgrade each phone had lost a different decrement: A counts 7, B counts 9, both over the same events.
        val flag = AppMetaEntity("inventory_opening_v1", "0")
        listOf(databaseA to 7.0, databaseB to 9.0).forEach { (database, quantity) ->
            val row = database.healthDao().inventory().single()
            database.healthDao().putInventory(row.copy(quantityOnHand = quantity, openingBalance = quantity - 10.0))
            database.healthDao().putMeta(flag)
        }
        assertEquals(7.0, stockOn(a), 0.0)
        assertEquals(9.0, stockOn(b), 0.0)

        a.initialize()
        clock.advance(Duration.ofMinutes(1))
        b.initialize() // the later upgrader
        exchange()

        assertBothMatch(9.0)

        // The flag keeps a restart from logging the items again.
        val logged = inventoryUpserts(databaseA)
        a.initialize()
        a.initialize()
        assertEquals(logged, inventoryUpserts(databaseA))
    }

    @Test fun theConvergenceDoesNothingForAVaultWithoutItems() = runBlocking {
        val fresh = TestDatabases.inMemory(context).build()
        try {
            val phone = RoomHealthRepository(context, fresh, "device-c", "Device C", clock = clock)
            phone.initialize()
            assertEquals(0, inventoryUpserts(fresh))
            assertEquals("1", fresh.healthDao().meta("inventory_opening_v1"))
        } finally {
            fresh.close()
        }
    }

    @Test fun aNegativeRawSumShowsAsZero() = runBlocking {
        // Down to one tablet, then each phone spends it offline.
        a.adjustMedicationStock("plan", -9.0)
        send(a, b)
        assertBothMatch(1.0)
        log(a, "dose:a", scheduled = true)
        log(b, "dose:b")
        assertEquals(0.0, stockOn(a), 0.0)
        assertEquals(0.0, stockOn(b), 0.0)

        exchange()

        assertBothMatch(-1.0)
        listOf(a, b).forEach { phone ->
            assertEquals(0.0, shownOn(phone), 0.0)
            val state = phone.healthState.first()
            assertEquals(StockState.EMPTY, MedicineStock.status(state.inventory.single(), state.activePlans,LocalDate.of(2026, 11, 2)).state)
        }

        // A dose cannot push it further down: the event records only what the visible stock could give.
        val extra = log(b, "dose:extra")
        assertNotNull(extra)
        assertEquals(-1.0, stockOn(b), 0.0)
        assertEquals(0.0, databaseB.healthDao().inventoryEventForDose(extra.id)!!.delta, 0.0)

        // A refill lands on the raw sum.
        b.adjustMedicationStock("plan", 5.0)
        exchange()
        assertBothMatch(4.0)
        assertEquals(4.0, shownOn(a), 0.0)
    }

    @Test fun savingOtherFieldsAtTheShownCountKeepsTheStoredBalance() = runBlocking {
        a.adjustMedicationStock("plan", -9.0)
        send(a, b)
        log(a, "dose:a", scheduled = true)
        log(b, "dose:b")
        exchange()
        assertBothMatch(-1.0)
        val openingBefore = databaseA.healthDao().inventory().single().openingBalance

        // The edit form shows 0; saving a new expiry at that count is not a stock set.
        val shown = stockItem(a)
        a.upsertInventoryItem(shown.copy(quantityOnHand = shown.displayQuantity, expiryDate = "2027-06-01"))

        assertEquals(openingBefore, databaseA.healthDao().inventory().single().openingBalance, 0.0)
        assertEquals(-1.0, stockOn(a), 0.0)
        assertInvariant(databaseA)

        // A different count is an absolute set.
        a.upsertInventoryItem(stockItem(a).copy(quantityOnHand = 12.0))
        assertEquals(12.0, stockOn(a), 1e-9)
        assertInvariant(databaseA)
    }

    @Test fun anInhalerCounterSyncIsAnAbsoluteSetThatTravels() = runBlocking {
        val personId = a.healthState.first().people.first().id
        a.upsertMedicine(Medicine("inhaler-medicine", salt = "Recorded inhaler", strength = "100 mcg", form = MedicineForm.INHALER, unitPerDose = "puff", audit = audit))
        a.upsertMedicationPlan(
            MedicationPlan("inhaler-plan", personId, medicineId = "inhaler-medicine", label = "Recorded inhaler", doseAmount = 2.0, doseUnit = "puff",
                scheduleType = ScheduleType.AS_NEEDED, startDate = "2026-10-01", audit = audit),
        )
        a.adjustMedicationStock("inhaler-plan", 100.0)
        send(a, b)
        a.logDose(LogDose("inhaler-plan", null, clock.millis(), DoseAction.TAKEN, 2.0, "Test", idempotencyKey = "puff:a"))

        a.reconcileInhaler("inhaler-plan", 60.0, syncAppStock = true)
        // B logs puffs offline meanwhile.
        b.logDose(LogDose("inhaler-plan", null, clock.millis(), DoseAction.TAKEN, 2.0, "Test", idempotencyKey = "puff:b"))
        exchange()

        listOf(databaseA, databaseB).forEach { database ->
            val item = database.healthDao().inventory().single { it.planId == "inhaler-plan" }
            val events = database.healthDao().inventoryEvents().filter { it.inventoryItemId == item.id }
            assertEquals(item.openingBalance + events.sumOf { it.delta }, item.quantityOnHand, 1e-9)
            // The set at A (60 over its own events) plus B's later dose of 2.
            assertEquals(58.0, item.quantityOnHand, 1e-9)
            // The reconciliation left a history entry that counts nothing.
            assertTrue(events.any { it.delta == 0.0 && it.note?.contains("60") == true })
        }
    }

    private suspend fun inventoryUpserts(database: HealthDatabase): Int =
        database.query("SELECT COUNT(*) FROM change_log WHERE entityType = 'InventoryItem' AND operation = 'UPSERT'", null).use {
            it.moveToFirst()
            it.getInt(0)
        }
}
