package com.familyhealth.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.asJson
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.DoseReminderCompletion
import com.familyhealth.app.data.sync.RepositorySyncLedger
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.checkpoint.CheckpointNames
import com.familyhealth.app.integration.sync.crypto.SyncCheckpointCodec
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.engine.SyncEngine
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncPaths
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * B4: three phones, each with its own database, `sync_state` preferences, device id and a skewed wall clock (A real, B +7 min,
 * C -11 min), make seeded random edits and sync in random, partial, repeated and overlapping ways. After a final full round
 * every phone must hold the same synced rows (version stamps included), nothing may be parked, and every inventory item must
 * satisfy `quantityOnHand == openingBalance + sum(event deltas)`.
 *
 * Two delivery paths are exercised:
 * - Engine: [RepositorySyncLedger] + [SyncEngine] over one shared [InMemorySyncTransport] with a small chunk size, so chunking,
 *   partial pushes and pulls, interleaving of origins and replays (a phone forgets its applied cursors and pulls everything
 *   again) all happen.
 * - Direct: bundles built from each phone's own rows and handed to `importSyncBundle`, with origins interleaved at random,
 *   chunks delivered again (duplicates) and bundles that overlap what the receiver already applied.
 *
 * Delivery within one origin is always in sequence order (as the engine guarantees); the per-origin cursor makes an
 * out-of-order chunk of the same origin unrecoverable by design, so that is not asserted here.
 *
 * Nothing is avoided or masked: several phones may log the same scheduled slot (with the same key or different ones) before
 * they sync, a phone may log a slot it holds no reminder row for, and the dumps compare removed rows, stock notes and the two
 * unique dose keys exactly. The targeted tests below pin each divergence B4 found, and the collision rules, one by one.
 */
@RunWith(AndroidJUnit4::class)
class SyncConvergenceTest {
    private lateinit var context: Context
    private lateinit var base: Instant
    private val worlds = mutableListOf<World>()
    private val email = "family@example.test"
    private val familyKey = ByteArray(32) { (it + 23).toByte() }
    private val chunkCodec = SyncChunkCodec()
    private val checkpointCodec = SyncCheckpointCodec()
    private val derivedKinds = "('DOSE', 'VACCINE_DUE', 'STOCK_LOW', 'EXPIRY', 'TEST_DUE_STANDING')"
    private val deviceLocalColumns = setOf("originalLocalPath", "searchablePdfPath", "localPath")
    private val audit = AuditStamp(1L, 1L, "test", "Test")

    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("conv-$phone-$name", mode)
    }

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        base = LocalDateTime.of(2026, 11, 2, 19, 50).atZone(ZoneId.systemDefault()).toInstant()
    }

    @After fun close() {
        worlds.forEach { it.close() }
        worlds.clear()
    }

    // ---- the tests -------------------------------------------------------------------------------------------------------

    @Test fun threePhonesConvergeThroughTheEngineWithPartialSyncsAndReplays() = runBlocking {
        val coverage = Coverage()
        val failures = ENGINE_SEEDS.mapNotNull { seed -> runSeed(seed, manual = false, coverage) }
        if (failures.isNotEmpty()) fail(failures.joinToString("\n\n"))
        coverage.assertNotVacuous()
    }

    @Test fun threePhonesConvergeWhenBundlesAreInterleavedDuplicatedAndOverlapped() = runBlocking {
        val coverage = Coverage()
        val failures = DIRECT_SEEDS.mapNotNull { seed -> runSeed(seed, manual = true, coverage) }
        if (failures.isNotEmpty()) fail(failures.joinToString("\n\n"))
        coverage.assertNotVacuous()
    }

    @Test fun aFreshPhoneRestoredFromACheckpointJoinsTheConvergedFamily() = runBlocking {
        val world = newWorld(CHECKPOINT_SEED, manual = false)
        world.bootstrap()
        world.randomRun(OPS_PER_SEED)
        world.settle()
        world.verify()?.let { fail("before the checkpoint: $it") }

        val d = world.addPhone("d", Duration.ofMinutes(3))
        val checkpoint = world.a.repo.buildCheckpoint(world.a.clock.millis())
        val path = SyncPaths.checkpointPath(checkpoint.deviceId, CheckpointNames.format(checkpoint.createdAt))
        val restored = checkpointCodec.decode(checkpointCodec.encode(checkpoint, familyKey, path), familyKey, path)
        d.repo.restoreFromCheckpoint(restored)
        val first = d.engine.sync()
        assertTrue("D push failed: ${first.push.failure}", first.push.ok)
        assertTrue("D pull failed: ${first.pull?.failure} ${first.pull?.origins}", first.pull?.ok == true)
        // The restore must not have brought anything with it that is still waiting for a pull.
        assertEquals("D pulled chunks the checkpoint should have covered", 0, first.pull?.chunksApplied)

        world.verify()?.let { fail("after D restored and synced: $it") }

        // D then writes, and everybody settles again.
        world.advance(Duration.ofSeconds(40))
        val person = d.dao.people().first().domain()
        d.repo.upsertAllergy(Allergy("allergy-from-d", person.id, "From D", audit = audit))
        world.settle()
        world.verify()?.let { fail("after D wrote: $it") }
        assertEquals("From D", world.a.dao.allergy("allergy-from-d")?.domain()?.substance)
    }

    // ---- divergences B4 found: one small, deterministic reproduction each, run strict (nothing masked) ----------------------

    /**
     * Was: two phones logging the same scheduled slot before they sync, with the same key, kept different dose_events rows
     * (each refused the other's event as already present). Now both events stay on both phones; the earlier `loggedAt` holds
     * the key and the slot, the other holds `key:<its id>` and no slot ([com.familyhealth.app.data.sync.DoseEventElection]).
     */
    @Test fun twoPhonesLoggingTheSameSlotBeforeSyncing() = runBlocking {
        val world = newWorld(31, manual = false)
        world.bootstrap()
        val plan = world.a.plans().first()
        val slot = world.slotMillis(0)
        val key = "dose:${plan.id}:$slot:TAKEN"
        world.advance(Duration.ofSeconds(30))
        world.a.repo.logDose(LogDose(plan.id, slot, world.a.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        world.b.repo.logDose(LogDose(plan.id, slot, world.b.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        world.settle()
        assertNull("two phones logged the same slot with the same key", world.verify(requireFilled = false))
        world.phones.forEach { assertEquals("both events stay on ${it.id}", 2, it.scalar("SELECT COUNT(*) FROM dose_events")) }
        world.assertSingleHolder(plan.id, slot, key)
    }

    /**
     * Was: an edit and a removal of the same row on two phones left the removed row with different content on different phones
     * (the removal was a bare `{"deletedAt"}` patch merged into whatever the phone held). Now the removal carries the whole row
     * and is applied like an upsert, so the winner by version decides the content everywhere.
     */
    @Test fun aRemovedRowKeepsTheContentItHadWhenTheRemovalApplied() = runBlocking {
        val world = newWorld(32, manual = false)
        world.bootstrap()
        val person = world.a.people().first()
        world.a.repo.upsertAllergy(Allergy("allergy-r", person.id, "Original", audit = audit))
        world.settle()
        world.advance(Duration.ofSeconds(30))
        world.c.repo.upsertAllergy(requireNotNull(world.c.dao.allergy("allergy-r")).domain().copy(substance = "Edited on C"))
        world.advance(Duration.ofSeconds(30))
        world.a.repo.softDeleteAllergy("allergy-r")
        world.settle()
        assertNull("a removed row differs between phones", world.verify(requireFilled = false))
    }

    /**
     * Was: undoing a dose logged its compensating stock event (note "Dose undone") as a bare patch without the note, so the
     * other phones stored it with note null. Now the change carries the whole InventoryEvent.
     */
    @Test fun theNoteOfAnUndoCompensationReachesTheOtherPhones() = runBlocking {
        val world = newWorld(33, manual = false)
        world.bootstrap()
        val plan = world.a.plans().first()
        world.advance(Duration.ofSeconds(30))
        val event = world.a.repo.logDose(LogDose(plan.id, null, world.a.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = "dose:undo-note"))
        world.advance(Duration.ofSeconds(30))
        world.a.repo.undoDoseEvent(event.id)
        world.settle()
        assertNull("the compensation event differs between phones", world.verify(requireFilled = false))
    }

    /**
     * Was: A logs a dose for a slot it holds no reminder row for (C created the plan while the 20:00 slot was ahead; A pulled
     * it after 20:00 and never materialized the slot), A kept no reminder row, but B and C held a DONE row. Now the logging
     * phone builds the row the way the materializer does, marks it DONE and logs it, so all three phones hold it.
     */
    @Test fun reminderRowOnlyOnThePhonesThatImportedTheDose() = runBlocking {
        val world = newWorld(34, manual = false)
        world.bootstrap()
        val person = world.c.people().first()
        world.c.repo.upsertMedicine(Medicine("medicine-z", salt = "Salt z", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        world.c.repo.upsertMedicationPlan(
            MedicationPlan("plan-z", person.id, medicineId = "medicine-z", label = "Plan z", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-10-01", audit = audit),
        )
        world.c.repo.adjustMedicationStock("plan-z", 10.0)
        assertTrue(world.c.engine.push().ok)
        world.advance(Duration.ofMinutes(20))
        assertTrue(world.a.engine.pull().ok)
        world.a.repo.logDose(LogDose("plan-z", world.slotMillis(0), world.a.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = "dose:past-slot"))
        world.settle()
        assertNull("a reminder row exists only on the phones that imported the dose", world.verify(requireFilled = false))
        val reminderId = DoseReminderCompletion.reminderId("plan-z", world.slotMillis(0))
        world.phones.forEach { assertEquals("the slot's reminder on ${it.id}", listOf("DONE"), it.query("SELECT state FROM reminders WHERE id = '$reminderId'")) }
        // The row the logger built reads like the one the other phones derive for a slot.
        world.phones.forEach { assertEquals("Plan z: 1.0 tablet", it.query("SELECT message FROM reminders WHERE id = '$reminderId'").single()) }
    }

    /**
     * The stock event of a dose carries the dose's own `loggedAt` (not the time of the write) and its note to the other phones.
     * The dose is logged five minutes after it happened, so a wrong `at` (the change's time) would differ.
     */
    @Test fun theStockEventOfADoseKeepsTheLogTimeAndNoteOnTheOtherPhones() = runBlocking {
        val world = newWorld(35, manual = false)
        world.bootstrap()
        val plan = world.a.plans().first()
        world.advance(Duration.ofMinutes(10))
        val loggedAt = world.a.clock.millis() - 5 * 60_000L
        val event = world.a.repo.logDose(LogDose(plan.id, null, loggedAt, DoseAction.TAKEN, null, "Test", note = "with breakfast", idempotencyKey = "dose:at-and-note"))
        world.settle()
        assertNull("the stock event differs between phones", world.verify(requireFilled = false))
        world.phones.forEach {
            assertEquals("at and note of the stock event on ${it.id}", listOf("$loggedAt|with breakfast"), it.query("SELECT at, note FROM inventory_events WHERE doseEventId = '${event.id}'"))
        }
    }

    /** Three phones log one slot with one key; every order the three events can reach a fourth phone in leaves all four identical. */
    @Test fun threePhonesLoggingOneSlotConvergeInEveryArrivalOrder() = runBlocking {
        val orders = listOf(listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0))
        orders.forEachIndexed { index, order ->
            val world = newWorld(50L + index, manual = true)
            world.bootstrap()
            val d = world.addPhone("d", Duration.ofMinutes(2))
            world.bundleOf(world.a)?.let { d.repo.importSyncBundle(it) }
            val plan = world.a.plans().first()
            val slot = world.slotMillis(0)
            val key = "dose:${plan.id}:$slot:TAKEN"
            world.advance(Duration.ofSeconds(30))
            val logging = listOf(world.a, world.b, world.c)
            logging.forEach { it.repo.logDose(LogDose(plan.id, slot, it.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key)) }
            val bundles = logging.map { world.bundleOf(it) }
            // D gets the three events in this order; the others get the other two in the same relative order.
            for (receiver in world.phones) for (i in order) {
                val origin = logging[i]
                if (receiver !== origin) bundles[i]?.let { receiver.repo.importSyncBundle(it) }
            }
            world.settle()
            assertNull("order $order: the phones differ", world.verify(requireFilled = false))
            world.phones.forEach { assertEquals("order $order: events on ${it.id}", 3, it.scalar("SELECT COUNT(*) FROM dose_events")) }
            world.assertSingleHolder(plan.id, slot, key)
            world.close()
            worlds.remove(world)
        }
    }

    /** One phone takes the slot, another skips it: the keys differ, so only the slot is contested, and both events stay. */
    @Test fun aTakenAndASkippedLogOfOneSlotKeepBothAndOneSlotHolder() = runBlocking {
        val world = newWorld(60, manual = false)
        world.bootstrap()
        val plan = world.a.plans().first()
        val slot = world.slotMillis(0)
        world.advance(Duration.ofSeconds(30))
        world.a.repo.logDose(LogDose(plan.id, slot, world.a.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = "dose:${plan.id}:$slot:TAKEN"))
        world.b.repo.logDose(LogDose(plan.id, slot, world.b.clock.millis(), DoseAction.SKIPPED, null, "Test", idempotencyKey = "dose:${plan.id}:$slot:SKIPPED"))
        world.settle()
        assertNull("taken and skipped differ between phones", world.verify(requireFilled = false))
        world.phones.forEach {
            assertEquals("both events on ${it.id}", 2, it.scalar("SELECT COUNT(*) FROM dose_events"))
            assertEquals("one slot holder on ${it.id}", 1, it.scalar("SELECT COUNT(*) FROM dose_events WHERE terminalSlotKey IS NOT NULL"))
            // Their keys differ, so neither is a loser by key.
            assertEquals(0, it.scalar("SELECT COUNT(*) FROM dose_events WHERE idempotencyKey LIKE '%:a-%' OR idempotencyKey LIKE '%:b-%'"))
        }
        // A (the real clock, earlier than B's +7 minutes) holds the slot.
        assertEquals(listOf(true), world.phones.map { it.query("SELECT loggedByDeviceId FROM dose_events WHERE terminalSlotKey IS NOT NULL").single() == "device-a" }.distinct())
        // Only the taken dose used stock: 1 tablet on every phone.
        world.phones.forEach { assertEquals("dose stock events on ${it.id}", 1, it.scalar("SELECT COUNT(*) FROM inventory_events WHERE reason = 'DOSE'")) }
    }

    /** A phone that restores a checkpoint of a converged collision pair holds the same keys as the phones that converged live. */
    @Test fun aCheckpointRestoreReproducesTheKeysOfAConvergedCollision() = runBlocking {
        val world = newWorld(61, manual = false)
        world.bootstrap()
        val plan = world.a.plans().first()
        val slot = world.slotMillis(0)
        val key = "dose:${plan.id}:$slot:TAKEN"
        world.advance(Duration.ofSeconds(30))
        world.a.repo.logDose(LogDose(plan.id, slot, world.a.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        world.c.repo.logDose(LogDose(plan.id, slot, world.c.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        world.settle()
        assertNull("before the checkpoint", world.verify(requireFilled = false))

        val d = world.addPhone("d", Duration.ofMinutes(3))
        // The checkpoint of the phone that holds the loser form (A: C's clock is 11 minutes behind, so C's event is the winner).
        val checkpoint = world.a.repo.buildCheckpoint(world.a.clock.millis())
        val path = SyncPaths.checkpointPath(checkpoint.deviceId, CheckpointNames.format(checkpoint.createdAt))
        d.repo.restoreFromCheckpoint(checkpointCodec.decode(checkpointCodec.encode(checkpoint, familyKey, path), familyKey, path))
        assertTrue(d.engine.sync().push.ok)
        assertNull("after D restored", world.verify(requireFilled = false))
        assertEquals(2, d.scalar("SELECT COUNT(*) FROM dose_events"))
        world.assertSingleHolder(plan.id, slot, key)
        // The loser form is what D holds, not the key it was logged under.
        assertEquals(1, d.scalar("SELECT COUNT(*) FROM dose_events WHERE idempotencyKey LIKE '$key:%'"))
    }

    /** The winner of a collision is undone after the phones converged: the loser takes over, and the slot stays done. */
    @Test fun undoingTheWinnerOfACollisionHandsTheKeysToTheLoserAndKeepsTheSlotDone() = runBlocking {
        val world = newWorld(62, manual = false)
        world.bootstrap()
        val plan = world.a.plans().first()
        val slot = world.slotMillis(0)
        val key = "dose:${plan.id}:$slot:TAKEN"
        world.advance(Duration.ofSeconds(30))
        val loser = world.a.repo.logDose(LogDose(plan.id, slot, world.a.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        val winner = world.c.repo.logDose(LogDose(plan.id, slot, world.c.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        world.settle()
        assertNull("before the undo", world.verify(requireFilled = false))
        assertEquals("C's event (the earlier loggedAt) holds the key", listOf(winner.id), world.a.query("SELECT id FROM dose_events WHERE terminalSlotKey IS NOT NULL"))

        world.advance(Duration.ofMinutes(1))
        world.c.repo.undoDoseEvent(winner.id)
        world.settle()
        assertNull("after the winner was undone", world.verify(requireFilled = false))
        val reminderId = DoseReminderCompletion.reminderId(plan.id, slot)
        world.phones.forEach {
            assertEquals("A's event remains on ${it.id}", listOf(loser.id), it.query("SELECT id FROM dose_events"))
            assertEquals("the heir holds the canonical keys on ${it.id}", listOf("${loser.id}|$key|${plan.id}:$slot"), it.query("SELECT id, idempotencyKey, terminalSlotKey FROM dose_events"))
            assertEquals("the slot stays done on ${it.id}", listOf("DONE"), it.query("SELECT state FROM reminders WHERE id = '$reminderId'"))
        }
        // logDose's short circuit sees the heir.
        assertEquals(loser.id, world.b.repo.logDose(LogDose(plan.id, slot, world.b.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = "dose:another-key")).id)

        // Undoing the last terminal dose reopens the slot everywhere.
        world.advance(Duration.ofMinutes(1))
        world.a.repo.undoDoseEvent(loser.id)
        world.settle()
        assertNull("after the last dose was undone", world.verify(requireFilled = false))
        world.phones.forEach {
            assertEquals("no dose left on ${it.id}", 0, it.scalar("SELECT COUNT(*) FROM dose_events"))
            assertEquals("the slot is open again on ${it.id}", listOf("SCHEDULED"), it.query("SELECT state FROM reminders WHERE id = '$reminderId'"))
        }
    }

    /** The loser of a collision is undone after the phones converged: the winner is untouched and the slot stays done. */
    @Test fun undoingTheLoserOfACollisionLeavesTheWinnerAndKeepsTheSlotDone() = runBlocking {
        val world = newWorld(63, manual = false)
        world.bootstrap()
        val plan = world.a.plans().first()
        val slot = world.slotMillis(0)
        val key = "dose:${plan.id}:$slot:TAKEN"
        world.advance(Duration.ofSeconds(30))
        val loser = world.a.repo.logDose(LogDose(plan.id, slot, world.a.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        val winner = world.c.repo.logDose(LogDose(plan.id, slot, world.c.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = key))
        world.settle()
        assertNull("before the undo", world.verify(requireFilled = false))

        world.advance(Duration.ofMinutes(1))
        world.a.repo.undoDoseEvent(loser.id)
        world.settle()
        assertNull("after the loser was undone", world.verify(requireFilled = false))
        val reminderId = DoseReminderCompletion.reminderId(plan.id, slot)
        world.phones.forEach {
            assertEquals("the winner remains on ${it.id}", listOf("${winner.id}|$key|${plan.id}:$slot"), it.query("SELECT id, idempotencyKey, terminalSlotKey FROM dose_events"))
            assertEquals("the slot stays done on ${it.id}", listOf("DONE"), it.query("SELECT state FROM reminders WHERE id = '$reminderId'"))
        }
    }

    /**
     * A schema 24 phone still logs a removal as a bare `{"deletedAt"}` patch and a stock event without a whole record. This build
     * applies both, and a full-row removal of a row it never saw stores it removed, so a create that was ordered before it loses.
     */
    @Test fun bundlesFromASchemaTwentyFourPhoneStillApply() = runBlocking {
        val world = newWorld(64, manual = false)
        world.bootstrap()
        val person = world.a.people().first()
        world.a.repo.upsertAllergy(Allergy("allergy-24", person.id, "Peanut", audit = audit))
        val item = world.a.dao.inventory().first().domain()
        val lamport = 4_000_000_000_000L
        fun change(sequence: Long, type: String, id: String, operation: String, patch: String) =
            SyncChangeRecord(sequence, "device-old", "Old phone", type, id, operation, patch, world.a.clock.millis(), lamport + sequence)
        val bundle = SyncBundle(
            schemaVersion = 24, deviceId = "device-old", deviceDisplayName = "Old phone", exportedAt = world.a.clock.millis(), seqStart = 1, seqEnd = 2,
            changes = listOf(
                change(1, "Allergy", "allergy-24", "DELETE", "{\"deletedAt\":123456}"),
                change(2, "InventoryEvent", "stock-24", "UPSERT", "{\"inventoryItemId\":\"${item.id}\",\"delta\":-1.0,\"reason\":\"ADJUST\",\"note\":\"old note\"}"),
            ),
        )
        val before = world.a.dao.inventoryItem(item.id)!!.quantityOnHand
        val summary = world.a.repo.importSyncBundle(bundle)
        assertEquals("both changes applied", 2, summary.applied)
        assertEquals("the bare removal removed the allergy", 123456L, world.a.query("SELECT deletedAt FROM allergies WHERE id = 'allergy-24'").single().toLong())
        assertEquals(listOf("-1|old note"), world.a.query("SELECT delta, note FROM inventory_events WHERE id = 'stock-24'"))
        assertEquals(before - 1.0, world.a.dao.inventoryItem(item.id)!!.quantityOnHand, 0.0)

        // A full-row removal for a row this phone never saw is stored removed; the create (older version) then loses.
        val ghost = Allergy("allergy-ghost", person.id, "Ghost", audit = AuditStamp(1L, 2L, "device-new", "New phone", deletedAt = 777L))
        val removal = SyncBundle(
            schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION, deviceId = "device-new", deviceDisplayName = "New phone", exportedAt = world.a.clock.millis(), seqStart = 1, seqEnd = 2,
            changes = listOf(SyncChangeRecord(1, "device-new", "New phone", "Allergy", "allergy-ghost", "DELETE", ghost.asJson(), world.a.clock.millis(), lamport + 10)),
        )
        assertEquals(1, world.a.repo.importSyncBundle(removal).applied)
        assertEquals(listOf("Ghost|777"), world.a.query("SELECT substance, deletedAt FROM allergies WHERE id = 'allergy-ghost'"))
        val create = SyncBundle(
            schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION, deviceId = "device-other", deviceDisplayName = "Other phone", exportedAt = world.a.clock.millis(), seqStart = 1, seqEnd = 1,
            changes = listOf(SyncChangeRecord(1, "device-other", "Other phone", "Allergy", "allergy-ghost", "UPSERT", ghost.copy(substance = "Created earlier", audit = AuditStamp(1L, 1L, "device-other", "Other phone")).asJson(), world.a.clock.millis(), lamport + 5)),
        )
        assertEquals(0, world.a.repo.importSyncBundle(create).applied)
        assertEquals(listOf("Ghost|777"), world.a.query("SELECT substance, deletedAt FROM allergies WHERE id = 'allergy-ghost'"))
    }
    /** What the seeds of one test did in total, so a test cannot pass by never exercising an operation or filling a table. */
    private inner class Coverage {
        val applied = HashMap<String, Int>()
        val rows = HashMap<String, Int>()

        fun add(world: World) {
            world.stats.forEach { (kind, counts) -> applied.merge(kind, counts[0], Int::plus) }
            world.lastCounts.forEach { (table, count) -> rows.merge(table, count, Int::plus) }
        }

        fun assertNotVacuous() {
            val missingOps = listOf("createAllergy", "editAllergy", "deleteAllergy", "createCondition", "createPlan", "logScheduled", "logUnscheduled", "undoDose", "reminderDose", "snooze", "refill", "adjustDown", "setStock", "concurrentEdit")
                .filter { (applied[it] ?: 0) == 0 }
            val missingRows = listOf("people", "allergies", "conditions", "medication_plans", "inventory_items", "inventory_events", "dose_events", "reminders")
                .filter { (rows[it] ?: 0) == 0 }
            assertTrue("operations never applied by any seed: $missingOps; tables never filled: $missingRows", missingOps.isEmpty() && missingRows.isEmpty())
        }
    }

    // ---- one seeded run --------------------------------------------------------------------------------------------------

    /** Returns null when the seed converged, otherwise a description of what went wrong. */
    private suspend fun runSeed(seed: Long, manual: Boolean, coverage: Coverage): String? {
        val world = newWorld(seed, manual)
        val label = "seed $seed (${if (manual) "direct" else "engine"})"
        val problem = try {
            world.bootstrap()
            world.randomRun(OPS_PER_SEED)
            world.settle()
            world.verify()
        } catch (error: Throwable) {
            "${error::class.java.simpleName}: ${error.message}"
        }
        world.report(problem)
        coverage.add(world)
        val text = problem?.let { "$label: $it\n${world.recentOps()}" }
        world.close()
        worlds.remove(world)
        return text
    }

    private fun newWorld(seed: Long, manual: Boolean) = World(seed, manual).also { worlds += it }

    // ---- the world: three phones, one transport, one random stream -------------------------------------------------------

    private inner class Phone(val id: String, skew: Duration, tag: String, chunkRows: Int, transport: InMemorySyncTransport) {
        val clock = MutableClock(base.plus(skew))
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        private val prefsName = "conv-$tag-$id-sync_state"
        val stateStore: SyncStateStore
        val repo: RoomHealthRepository
        val ledger: RepositorySyncLedger
        val engine: SyncEngine
        val dao get() = database.healthDao()
        /** Doses this phone logged: event id and the phone's clock when it did, so only recent ones are undone. */
        val recentDoses = mutableListOf<Pair<String, Long>>()

        init {
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
            stateStore = SyncStateStore(PhoneContext(context, "$tag-$id"))
            val ids = AtomicInteger()
            repo = RoomHealthRepository(
                context, database, "device-$id", "Device $id", syncStateStore = stateStore, clock = clock,
                idGenerator = { "$id-${ids.incrementAndGet()}" },
            )
            ledger = RepositorySyncLedger(repo)
            engine = SyncEngine(ledger, transport, chunkCodec, familyKey, email, maxRowsPerChunk = chunkRows)
        }

        fun forgetAppliedCursors() {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            prefs.all.keys.filter { it.startsWith("applied_origin_seq_") }.forEach { editor.remove(it) }
            editor.commit()
        }

        fun close() {
            database.close()
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        }

        fun query(sql: String): List<String> = database.openHelper.readableDatabase.query(sql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { if (cursor.isNull(it)) "null" else cursor.getString(it) })
            }
        }

        fun scalar(sql: String): Int = database.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

        private val columns = HashMap<String, List<String>>()

        private fun columnsOf(table: String): List<String> = columns.getOrPut(table) {
            database.openHelper.readableDatabase.query("PRAGMA table_info(`$table`)").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(1)) }
            }.filter { it !in deviceLocalColumns }
        }

        /**
         * Every synced table, soft-deleted rows included, without device-local columns and without derived SCHEDULED reminders.
         * Nothing else is masked: a removed row's content, an inventory event's note and a dose event's two unique keys must all
         * match across phones.
         */
        fun dump(): Map<String, List<String>> =
            (HealthDatabase.AUDITED_TABLES.map { it.first to it.second } + listOf("dose_events" to "id", "inventory_events" to "id")).associate { (table, key) ->
                val where = if (table == "reminders") "WHERE NOT (state = 'SCHEDULED' AND kind IN $derivedKinds)" else ""
                val select = columnsOf(table).joinToString(", ") { "`$it`" }
                table to query("SELECT $select FROM `$table` $where ORDER BY `$key`")
            }

        fun stockViolations(): List<String> = query(
            "SELECT i.id, i.quantityOnHand, i.openingBalance, COALESCE((SELECT SUM(e.delta) FROM inventory_events e WHERE e.inventoryItemId = i.id), 0) " +
                "FROM inventory_items i WHERE ABS(i.quantityOnHand - (i.openingBalance + " +
                "COALESCE((SELECT SUM(e.delta) FROM inventory_events e WHERE e.inventoryItemId = i.id), 0))) > 0.000001",
        )

        fun parkedCount() = scalar("SELECT COUNT(*) FROM sync_parked")

        suspend fun people() = dao.people().map { it.domain() }
        suspend fun plans() = dao.medicationPlans().map { it.domain() }
        suspend fun allergies() = dao.allergies().map { it.domain() }
        suspend fun conditions() = dao.conditions().map { it.domain() }
    }

    private inner class Origin {
        val chunks = mutableListOf<SyncBundle>()
        var producedThrough = 0L
    }

    private inner class World(val seed: Long, val manual: Boolean) {
        val rng = Random(seed)
        val transport = InMemorySyncTransport(accountEmail = email)
        private val tag = "s$seed${if (manual) "m" else "e"}"
        private val chunkRows = 3 + rng.nextInt(7)
        val phones = mutableListOf<Phone>()
        val a = phoneOf("a", Duration.ZERO)
        val b = phoneOf("b", Duration.ofMinutes(7))
        val c = phoneOf("c", Duration.ofMinutes(-11))
        private val ops = mutableListOf<String>()
        private var counter = 0
        private val origins = HashMap<String, Origin>()
        private val nextChunk = HashMap<Pair<String, String>, Int>()
        val stats = LinkedHashMap<String, IntArray>()
        var lastCounts: Map<String, Int> = emptyMap()
        private var syncSteps = 0

        private fun phoneOf(id: String, skew: Duration) = Phone(id, skew, tag, chunkRows, transport).also { phones += it }

        fun addPhone(id: String, skew: Duration) = phoneOf(id, skew)

        /** Everything [from] wrote itself, as one bundle; null when it wrote nothing. A receiver skips the part it has applied. */
        suspend fun bundleOf(from: Phone): SyncBundle? =
            from.repo.syncOwnChangesAfter(0L, 10_000).takeIf { it.isNotEmpty() }?.let { bundle(from, it) }

        /**
         * On every phone, of the dose events for one slot: the first by `(loggedAt, id)` holds the canonical idempotency key and
         * the slot key, and every other one holds `key:<its id>` and no slot key.
         */
        fun assertSingleHolder(planId: String, slot: Long, key: String) {
            phones.forEach { phone ->
                val rows = phone.query("SELECT id, idempotencyKey, terminalSlotKey FROM dose_events WHERE planId = '$planId' AND scheduledAt = $slot ORDER BY loggedAt, id")
                assertTrue("no dose event for the slot on ${phone.id}", rows.isNotEmpty())
                rows.forEachIndexed { index, row ->
                    val (id, idempotencyKey, slotKey) = row.split('|')
                    if (index == 0) {
                        assertEquals("the first event holds the key on ${phone.id}", key, idempotencyKey)
                        assertEquals("the first event holds the slot on ${phone.id}", "$planId:$slot", slotKey)
                    } else {
                        assertEquals("a later event holds a loser key on ${phone.id}", "$key:$id", idempotencyKey)
                        assertEquals("a later event holds no slot on ${phone.id}", "null", slotKey)
                    }
                }
            }
        }

        fun close() = phones.forEach { runCatching { it.close() } }

        fun advance(by: Duration) = phones.forEach { it.clock.advance(by) }

        fun slotMillis(offsetDays: Long): Long =
            LocalDateTime.of(2026, 11, 2, 20, 0).plusDays(offsetDays).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        fun recentOps(): String = "operations (seed $seed, chunk size $chunkRows):\n" + ops.joinToString("\n")

        fun report(problem: String?) {
            val line = stats.entries.joinToString(", ") { "${it.key}=${it.value[0]}/${it.value[0] + it.value[1]}" }
            android.util.Log.i("SyncConvergence", "seed $seed ${if (manual) "direct" else "engine"} ${if (problem == null) "ok" else "FAILED"}; applied/total per kind: $line; sync steps $syncSteps")
        }

        // ---- set-up --------------------------------------------------------------------------------------------------

        /** A is the family's first phone: starter people and one plan with stock. B and C join by pulling. */
        suspend fun bootstrap() {
            a.repo.initialize()
            val me = a.people().first()
            a.repo.upsertPerson(me.copy(notes = "Edited on A"))
            createPlan(a, "bootstrap")
            ops += "bootstrap: A initialized, one plan with stock"
            if (manual) {
                while (produce(a, 6)) Unit
                phones.filter { it !== a }.forEach { receiver -> deliverAll(receiver, a) }
            } else {
                push(a)
                pull(b)
                pull(c)
            }
        }

        // ---- the random run ------------------------------------------------------------------------------------------

        suspend fun randomRun(count: Int) {
            repeat(count) { step ->
                advance(Duration.ofSeconds(10L + rng.nextInt(50)))
                operation(step)
                while (rng.nextInt(100) < 40) {
                    advance(Duration.ofSeconds(1L + rng.nextInt(10)))
                    syncAction()
                }
            }
        }

        // ---- operations ----------------------------------------------------------------------------------------------

        private val weighted: List<Pair<String, Int>> = listOf(
            "createPerson" to 4, "editPerson" to 4, "deletePerson" to 2,
            "createAllergy" to 8, "editAllergy" to 6, "deleteAllergy" to 4,
            "createCondition" to 6, "editCondition" to 5, "deleteCondition" to 3,
            "createPlan" to 5, "editMedicine" to 2, "stopPlan" to 1,
            "logScheduled" to 9, "logUnscheduled" to 8, "undoDose" to 5,
            "reminderDose" to 7, "snooze" to 5,
            "refill" to 7, "adjustDown" to 4, "setStock" to 3,
            "concurrentEdit" to 8,
        )

        private fun pickKind(): String {
            var roll = rng.nextInt(weighted.sumOf { it.second })
            for ((kind, weight) in weighted) {
                if (roll < weight) return kind
                roll -= weight
            }
            error("unreachable")
        }

        private suspend fun operation(step: Int) {
            val p = phones.take(3).random(rng)
            val kind = pickKind()
            val note = try {
                perform(kind, p)
            } catch (error: IllegalArgumentException) {
                "SKIP precondition: ${error.message}"
            } catch (error: IllegalStateException) {
                "SKIP precondition: ${error.message}"
            }
            val applied = !note.startsWith("SKIP")
            stats.getOrPut(kind) { IntArray(2) }[if (applied) 0 else 1]++
            ops += "#$step ${p.id} $kind: $note"
        }

        private suspend fun perform(kind: String, p: Phone): String = when (kind) {
            "createPerson" -> {
                val n = ++counter
                p.repo.upsertPerson(Person("person-$n", "Person $n", dateOfBirth = "1985-06-15", colorArgb = 0xFF336699L, audit = audit))
                "created person-$n"
            }
            "editPerson" -> p.people().randomOrNull(rng)?.let {
                p.repo.upsertPerson(it.copy(notes = "note ${++counter}"))
                "edited ${it.id}"
            } ?: skip("no person")
            "deletePerson" -> p.people().filter { it.id.startsWith("person-") }.randomOrNull(rng)?.let { person ->
                val hasDependents = p.allergies().any { it.personId == person.id } || p.conditions().any { it.personId == person.id } || p.plans().any { it.personId == person.id }
                if (hasDependents) skip("${person.id} has records") else {
                    p.repo.softDeletePerson(person.id)
                    "deleted ${person.id}"
                }
            } ?: skip("no extra person")
            "createAllergy" -> p.people().randomOrNull(rng)?.let {
                val n = ++counter
                p.repo.upsertAllergy(Allergy("allergy-$n", it.id, "Allergen $n", severity = AllergySeverity.entries.random(rng), audit = audit))
                "created allergy-$n for ${it.id}"
            } ?: skip("no person")
            "editAllergy" -> p.allergies().randomOrNull(rng)?.let {
                p.repo.upsertAllergy(it.copy(substance = "Allergen ${++counter}"))
                "edited ${it.id}"
            } ?: skip("no allergy")
            "deleteAllergy" -> p.allergies().randomOrNull(rng)?.let {
                p.repo.softDeleteAllergy(it.id)
                "deleted ${it.id}"
            } ?: skip("no allergy")
            "createCondition" -> p.people().randomOrNull(rng)?.let {
                val n = ++counter
                p.repo.upsertCondition(HealthCondition("condition-$n", it.id, "Condition $n", audit = audit))
                "created condition-$n for ${it.id}"
            } ?: skip("no person")
            "editCondition" -> p.conditions().randomOrNull(rng)?.let {
                p.repo.upsertCondition(it.copy(name = "Condition ${++counter}", status = ConditionStatus.entries.random(rng)))
                "edited ${it.id}"
            } ?: skip("no condition")
            "deleteCondition" -> p.conditions().randomOrNull(rng)?.let {
                p.repo.softDeleteCondition(it.id)
                "deleted ${it.id}"
            } ?: skip("no condition")
            "createPlan" -> createPlan(p, "random")
            "editMedicine" -> p.dao.medicines().randomOrNull(rng)?.domain()?.let {
                p.repo.upsertMedicine(it.copy(notes = "note ${++counter}"))
                "edited ${it.id}"
            } ?: skip("no medicine")
            "stopPlan" -> p.plans().filter { it.active }.randomOrNull(rng)?.let {
                p.repo.stopMedicationPlan(it.id, java.time.LocalDate.now(p.clock).toString())
                "stopped ${it.id}"
            } ?: skip("no active plan")
            "logScheduled" -> logScheduled(p)
            "logUnscheduled" -> p.plans().filter { it.active }.randomOrNull(rng)?.let { plan ->
                val event = p.repo.logDose(LogDose(plan.id, null, p.clock.millis(), DoseAction.TAKEN, null, "Test", idempotencyKey = "dose:${++counter}"))
                p.recentDoses += event.id to p.clock.millis()
                "took ${plan.id} unscheduled as ${event.id}"
            } ?: skip("no active plan")
            "undoDose" -> {
                val now = p.clock.millis()
                val recent = p.recentDoses.filter { now - it.second < 8 * 60_000L && p.dao.doseEvent(it.first) != null }
                recent.randomOrNull(rng)?.let {
                    p.repo.undoDoseEvent(it.first)
                    p.recentDoses.remove(it)
                    "undid ${it.first}"
                } ?: skip("no recent dose")
            }
            "reminderDose" -> doseReminders(p).randomOrNull(rng)?.let { reminder ->
                // The key is the one a reminder's action uses, so two phones acting on the same slot collide on key and slot.
                val action = if (rng.nextInt(5) == 0) DoseAction.SKIPPED else DoseAction.TAKEN
                val event = p.repo.recordDoseAction(reminder.id, action, p.clock.millis(), "Test")
                p.recentDoses += event.id to p.clock.millis()
                "$action reminder ${reminder.id} as ${event.id}"
            } ?: skip("no open dose reminder")
            "snooze" -> doseReminders(p).filter { it.fireAt > p.clock.millis() + 60_000L }.randomOrNull(rng)?.let {
                val minutes = 5L + rng.nextInt(55)
                p.repo.snoozeReminder(it.id, p.clock.millis() + minutes * 60_000L)
                "snoozed ${it.id} by $minutes min"
            } ?: skip("no snoozable reminder")
            "refill" -> p.plans().filter { it.active }.randomOrNull(rng)?.let {
                val delta = (1 + rng.nextInt(30)).toDouble()
                val expiry = if (rng.nextInt(3) == 0) "2027-0${1 + rng.nextInt(9)}-01" else null
                p.repo.adjustMedicationStock(it.id, delta, expiry)
                "refilled ${it.id} by $delta"
            } ?: skip("no active plan")
            "adjustDown" -> p.plans().filter { it.active }.randomOrNull(rng)?.let { plan ->
                val item = plan.inventoryItemId?.let { p.dao.inventoryItem(it) }?.domain() ?: return@let skip("no stock for ${plan.id}")
                val room = item.quantityOnHand.toInt()
                if (room < 1) skip("stock of ${plan.id} is empty") else {
                    val delta = (1 + rng.nextInt(minOf(room, 5))).toDouble()
                    p.repo.adjustMedicationStock(plan.id, -delta)
                    "took $delta off the stock of ${plan.id}"
                }
            } ?: skip("no active plan")
            "setStock" -> p.dao.inventory().randomOrNull(rng)?.domain()?.let {
                val target = rng.nextInt(60).toDouble()
                p.repo.upsertInventoryItem(it.copy(quantityOnHand = target))
                "set ${it.id} to $target"
            } ?: skip("no inventory item")
            "concurrentEdit" -> concurrentEdit(p)
            else -> error("unknown operation $kind")
        }

        private fun skip(reason: String) = "SKIP $reason"

        private suspend fun doseReminders(p: Phone): List<Reminder> = p.dao.reminders().map { it.domain() }.filter {
            it.kind == ReminderKind.DOSE && it.state in setOf(ReminderState.SCHEDULED, ReminderState.FIRED, ReminderState.SNOOZED)
        }

        /** A new medicine and a daily 20:00 plan for a person this phone holds, with a first refill. */
        private suspend fun createPlan(p: Phone, why: String): String {
            val person = p.people().randomOrNull(rng) ?: return skip("no person")
            val n = ++counter
            p.repo.upsertMedicine(Medicine("medicine-$n", salt = "Salt $n", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
            p.repo.upsertMedicationPlan(
                MedicationPlan("plan-$n", person.id, medicineId = "medicine-$n", label = "Plan $n", doseAmount = 1.0, doseUnit = "tablet",
                    scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-10-01", audit = audit),
            )
            p.repo.adjustMedicationStock("plan-$n", (5 + rng.nextInt(30)).toDouble())
            return "created plan-$n ($why) for ${person.id}"
        }

        private suspend fun logScheduled(p: Phone): String {
            val plan = p.plans().filter { it.active }.randomOrNull(rng) ?: return skip("no active plan")
            val slot = slotMillis(rng.nextInt(4) - 2L)
            // Any slot, whether or not this phone holds a reminder row for it, and whether or not another phone logged it already.
            val action = if (rng.nextInt(5) == 0) DoseAction.SKIPPED else DoseAction.TAKEN
            val event = p.repo.logDose(LogDose(plan.id, slot, p.clock.millis(), action, null, "Test", idempotencyKey = "dose:${++counter}"))
            p.recentDoses += event.id to p.clock.millis()
            return "$action ${plan.id} slot ${slot / 60_000} as ${event.id}"
        }

        /** The same record edited on two phones that have not synced in between; sometimes one of them removes it instead. */
        private suspend fun concurrentEdit(first: Phone): String {
            val second = phones.take(3).filter { it !== first }.random(rng)
            val removeOnSecond = rng.nextInt(4) == 0
            return when (rng.nextInt(4)) {
                0 -> {
                    val shared = first.allergies().filter { second.dao.allergy(it.id) != null }.randomOrNull(rng) ?: return skip("no shared allergy")
                    first.repo.upsertAllergy(shared.copy(substance = "Allergen ${++counter}"))
                    advance(Duration.ofSeconds(1L + rng.nextInt(20)))
                    if (removeOnSecond) second.repo.softDeleteAllergy(shared.id)
                    else second.repo.upsertAllergy(requireNotNull(second.dao.allergy(shared.id)).domain().copy(substance = "Allergen ${++counter}"))
                    "${shared.id} on ${first.id} and ${second.id}${if (removeOnSecond) " (removed on second)" else ""}"
                }
                1 -> {
                    val shared = first.conditions().filter { second.dao.condition(it.id) != null }.randomOrNull(rng) ?: return skip("no shared condition")
                    first.repo.upsertCondition(shared.copy(name = "Condition ${++counter}"))
                    advance(Duration.ofSeconds(1L + rng.nextInt(20)))
                    if (removeOnSecond) second.repo.softDeleteCondition(shared.id)
                    else second.repo.upsertCondition(requireNotNull(second.dao.condition(shared.id)).domain().copy(name = "Condition ${++counter}"))
                    "${shared.id} on ${first.id} and ${second.id}${if (removeOnSecond) " (removed on second)" else ""}"
                }
                2 -> {
                    val shared = first.people().filter { second.dao.person(it.id) != null }.randomOrNull(rng) ?: return skip("no shared person")
                    first.repo.upsertPerson(shared.copy(notes = "note ${++counter}"))
                    advance(Duration.ofSeconds(1L + rng.nextInt(20)))
                    second.repo.upsertPerson(requireNotNull(second.dao.person(shared.id)).domain().copy(notes = "note ${++counter}"))
                    "${shared.id} on ${first.id} and ${second.id}"
                }
                else -> {
                    val shared = first.dao.inventory().map { it.domain() }.filter { second.dao.inventoryItem(it.id) != null }.randomOrNull(rng) ?: return skip("no shared stock")
                    first.repo.upsertInventoryItem(shared.copy(quantityOnHand = rng.nextInt(60).toDouble()))
                    advance(Duration.ofSeconds(1L + rng.nextInt(20)))
                    val other = requireNotNull(second.dao.inventoryItem(shared.id)).domain()
                    if (rng.nextBoolean()) second.repo.upsertInventoryItem(other.copy(quantityOnHand = rng.nextInt(60).toDouble()))
                    else second.repo.adjustMedicationStock(requireNotNull(other.planId) { "stock without a plan" }, (1 + rng.nextInt(9)).toDouble())
                    "${shared.id} on ${first.id} and ${second.id}"
                }
            }
        }

        // ---- delivery: engine ----------------------------------------------------------------------------------------

        private suspend fun push(p: Phone) {
            val result = p.engine.push()
            if (!result.ok) throw AssertionError("push of ${p.id} failed: ${result.failure}")
        }

        private suspend fun pull(p: Phone): Int {
            val result = p.engine.pull()
            if (!result.ok) throw AssertionError("pull of ${p.id} failed: ${result.failure} ${result.origins.filter { it.failure != null || it.updateNeeded }}")
            return result.chunksApplied
        }

        private suspend fun syncAction() {
            syncSteps++
            if (manual) directAction() else engineAction()
        }

        private suspend fun engineAction() {
            val x = phones.take(3).random(rng)
            val y = phones.take(3).filter { it !== x }.random(rng)
            val roll = rng.nextInt(100)
            val what = when {
                roll < 30 -> { push(x); pull(y); "push ${x.id}, pull ${y.id}" }
                roll < 50 -> { push(x); "push ${x.id}" }
                roll < 70 -> { pull(x); "pull ${x.id}" }
                roll < 80 -> { x.forgetAppliedCursors(); pull(x); "replay: ${x.id} forgets its cursors and pulls everything" }
                else -> {
                    val result = x.engine.sync()
                    if (!result.push.ok || result.pull?.ok != true) throw AssertionError("sync of ${x.id} failed: ${result.push.failure} ${result.pull?.failure}")
                    "sync ${x.id}"
                }
            }
            ops += "   sync: $what"
        }

        // ---- delivery: direct bundles --------------------------------------------------------------------------------

        private fun originOf(p: Phone) = origins.getOrPut(p.id) { Origin() }

        /** Cuts the next chunk of [from]'s own rows (at most [limit]); false when it has nothing new. */
        private suspend fun produce(from: Phone, limit: Int): Boolean {
            val origin = originOf(from)
            val rows = from.repo.syncOwnChangesAfter(origin.producedThrough, limit)
            if (rows.isEmpty()) return false
            origin.chunks += bundle(from, rows)
            origin.producedThrough = rows.last().sequence
            return true
        }

        private fun bundle(from: Phone, rows: List<com.familyhealth.app.domain.sync.SyncChangeRecord>) = SyncBundle(
            schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION, deviceId = "device-${from.id}", deviceDisplayName = "Device ${from.id}",
            exportedAt = from.clock.millis(), seqStart = rows.first().sequence, seqEnd = rows.last().sequence, changes = rows,
        )

        private suspend fun deliverAll(to: Phone, from: Phone): Int {
            val origin = originOf(from)
            var applied = 0
            var index = nextChunk[to.id to from.id] ?: 0
            while (index < origin.chunks.size) {
                applied += to.repo.importSyncBundle(origin.chunks[index]).applied
                index++
            }
            nextChunk[to.id to from.id] = index
            return applied
        }

        private suspend fun directAction() {
            val x = phones.take(3).random(rng)
            val y = phones.take(3).filter { it !== x }.random(rng)
            val roll = rng.nextInt(100)
            val what = when {
                roll < 25 -> {
                    val limit = 1 + rng.nextInt(6)
                    "cut ${x.id}'s next chunk of up to $limit rows: ${produce(x, limit)}"
                }
                roll < 70 -> {
                    // The next chunk of x's, in order, for y; cut one first when y has caught up with everything cut so far.
                    val origin = originOf(x)
                    val next = nextChunk[y.id to x.id] ?: 0
                    if (next >= origin.chunks.size) produce(x, 1 + rng.nextInt(6))
                    if (next < origin.chunks.size) {
                        val summary = y.repo.importSyncBundle(origin.chunks[next])
                        nextChunk[y.id to x.id] = next + 1
                        "deliver ${x.id} chunk $next to ${y.id}: applied ${summary.applied}, already ${summary.skippedAlreadyApplied}"
                    } else "nothing to deliver from ${x.id} to ${y.id}"
                }
                roll < 88 -> {
                    val origin = originOf(x)
                    val delivered = nextChunk[y.id to x.id] ?: 0
                    if (delivered == 0) "no chunk of ${x.id} delivered to ${y.id} yet" else {
                        val index = rng.nextInt(delivered)
                        val summary = y.repo.importSyncBundle(origin.chunks[index])
                        "duplicate: ${x.id} chunk $index to ${y.id} again: applied ${summary.applied}"
                    }
                }
                else -> {
                    // A bundle that starts two rows below what y has applied of x and runs past everything cut so far.
                    val after = maxOf(0L, y.stateStore.lastAppliedSequence("device-${x.id}") - 2)
                    val rows = x.repo.syncOwnChangesAfter(after, 6)
                    if (rows.isEmpty()) "no overlapping rows from ${x.id}" else {
                        val summary = y.repo.importSyncBundle(bundle(x, rows))
                        "overlap: ${x.id} rows ${rows.first().sequence}..${rows.last().sequence} to ${y.id}: applied ${summary.applied}, already ${summary.skippedAlreadyApplied}"
                    }
                }
            }
            ops += "   sync: $what"
        }

        // ---- the final full round ------------------------------------------------------------------------------------

        /** Everyone syncs until a whole round changes nothing, at most [MAX_SETTLE_ROUNDS] rounds. */
        suspend fun settle() {
            repeat(MAX_SETTLE_ROUNDS) { round ->
                var changed = false
                if (manual) {
                    phones.forEach { while (produce(it, 6)) changed = true }
                    for (receiver in phones.shuffled(rng)) for (origin in phones.shuffled(rng)) {
                        if (receiver === origin) continue
                        if (deliverAll(receiver, origin) > 0) changed = true
                    }
                } else {
                    for (p in phones.shuffled(rng)) {
                        val push = p.engine.push()
                        if (!push.ok) throw AssertionError("final push of ${p.id} failed: ${push.failure}")
                        if (push.rowsAcknowledged > 0) changed = true
                        if (pull(p) > 0) changed = true
                    }
                }
                ops += "   settle round ${round + 1}: ${if (changed) "changed something" else "nothing changed"}"
                if (!changed) return
            }
            throw AssertionError("the phones did not settle in $MAX_SETTLE_ROUNDS rounds")
        }

        // ---- the checks ----------------------------------------------------------------------------------------------

        /** Null when all phones agree and hold nothing parked, and every stock count matches its events. */
        fun verify(requireFilled: Boolean = true): String? {
            val problems = mutableListOf<String>()
            val dumps = phones.map { it.dump() }
            val reference = dumps.first()
            for (i in 1 until phones.size) {
                firstDifference(reference, dumps[i], phones.first(), phones[i])?.let { problems += it }
            }
            phones.forEach {
                if (it.parkedCount() > 0) problems += "phone ${it.id} still has ${it.parkedCount()} parked changes"
                val violations = it.stockViolations()
                if (violations.isNotEmpty()) problems += "phone ${it.id} breaks the stock invariant (id|quantityOnHand|openingBalance|eventSum): ${violations.first()}"
            }
            val counts = reference.mapValues { it.value.size }
            // Not vacuous: the tables the operations fill are non-empty.
            listOf("people", "medicines", "medication_plans", "inventory_items", "inventory_events").forEach {
                if (requireFilled && counts.getValue(it) == 0) problems += "table $it is empty on every phone: the run proved nothing for it"
            }
            lastCounts = counts
            android.util.Log.i("SyncConvergence", "seed $seed row counts: ${counts.filterValues { it > 0 }}")
            if (problems.isEmpty()) return null
            return problems.joinToString("\n")
        }

        private fun firstDifference(left: Map<String, List<String>>, right: Map<String, List<String>>, leftPhone: Phone, rightPhone: Phone): String? {
            for ((table, rows) in left) {
                val other = right.getValue(table)
                if (rows == other) continue
                val onlyLeft = rows.firstOrNull { it !in other }
                val onlyRight = other.firstOrNull { it !in rows }
                val leftId = leftPhone.id
                val rightId = rightPhone.id
                val entity = (onlyLeft ?: onlyRight)?.substringBefore('|')
                val history = entity?.let { id ->
                    listOf(leftPhone, rightPhone).joinToString("") { phone ->
                        "\n  change log of $id on ${phone.id} (device|originSeq|op|lamport|patch): " + phone.query(
                            "SELECT deviceId, originSequence, operation, lamport, substr(fieldPatchJson, 1, 160) FROM change_log WHERE entityId = '$id' ORDER BY lamport, deviceId",
                        ).joinToString(" ;; ")
                    }
                }.orEmpty()
                val raw = entity?.let { id ->
                    listOf(leftPhone, rightPhone).joinToString("") { phone ->
                        "\n  row $id in $table on ${phone.id} (unfiltered): " + phone.query("SELECT * FROM `$table` WHERE `id` = '$id'").joinToString(" ;; ")
                    }
                }.orEmpty()
                return "phones $leftId and $rightId differ in $table (${rows.size} vs ${other.size} rows); " +
                    "first row only on $leftId: ${onlyLeft ?: "none"}; first row only on $rightId: ${onlyRight ?: "none"}$history$raw"
            }
            return null
        }
    }

    private companion object {
        val ENGINE_SEEDS = (1L..20L).toList()
        val DIRECT_SEEDS = (101L..120L).toList()
        const val CHECKPOINT_SEED = 21L
        const val OPS_PER_SEED = 40
        const val MAX_SETTLE_ROUNDS = 6
    }
}
