package com.familyhealth.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.SyncParkedEntity
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.RepositorySyncLedger
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.logic.LabAliasResolver
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.checkpoint.CheckpointNames
import com.familyhealth.app.integration.sync.checkpoint.SyncCheckpoint
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.crypto.SyncCheckpointCodec
import com.familyhealth.app.integration.sync.engine.SyncEngine
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import com.familyhealth.app.integration.sync.transport.SyncPaths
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sync stage W1b: checkpoints built from and restored into real repositories. Phone A is the family's first phone with a rich
 * vault; phone B is a fresh install that joins by applying A's checkpoint (round-tripped through the real codec). Each phone
 * has its own in-memory database and its own `sync_state` preferences.
 */
@RunWith(AndroidJUnit4::class)
class CheckpointRestoreTest {
    private lateinit var context: Context
    private lateinit var clock: MutableClock
    private lateinit var slot: Instant
    private lateinit var transport: InMemorySyncTransport
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val email = "family@example.test"
    private val familyKey = ByteArray(32) { (it + 5).toByte() }
    private val chunkCodec = SyncChunkCodec()
    private val checkpointCodec = SyncCheckpointCodec()
    private val phones = mutableListOf<Phone>()
    private val derivedKinds = "('DOSE', 'VACCINE_DUE', 'STOCK_LOW', 'EXPIRY', 'TEST_DUE_STANDING')"

    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("checkpoint-$phone-$name", mode)
    }

    private inner class Phone(val id: String) {
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        val stateStore = SyncStateStore(PhoneContext(context, id))
        val repository = RoomHealthRepository(context, database, "device-$id", "Device $id", syncStateStore = stateStore, clock = clock)
        val ledger = RepositorySyncLedger(repository)
        val engine = SyncEngine(ledger, transport, chunkCodec, familyKey, email)
        val dao get() = database.healthDao()

        fun query(sql: String): List<String> = database.openHelper.readableDatabase.query(sql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { if (cursor.isNull(it)) "null" else cursor.getString(it) })
            }
        }

        fun scalar(sql: String): Int = database.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

        /** Every synced table, soft-deleted rows included, minus the SCHEDULED derived reminders each phone derives for itself. */
        fun canonical(): Map<String, List<String>> =
            (HealthDatabase.AUDITED_TABLES.map { it.first to it.second } + listOf("dose_events" to "id", "inventory_events" to "id")).associate { (table, key) ->
                val where = if (table == "reminders") "WHERE NOT (state = 'SCHEDULED' AND kind IN $derivedKinds)" else ""
                table to query("SELECT * FROM $table $where ORDER BY $key")
            }

        fun everything(): Map<String, List<String>> = canonical() + mapOf(
            "reminders-all" to query("SELECT * FROM reminders ORDER BY id"),
            "change_log" to query("SELECT deviceId, originSequence, entityType, entityId, operation, lamport FROM change_log ORDER BY sequence"),
            "parked" to query("SELECT originDeviceId, originSequence, entityType, entityId, operation, fieldPatchJson, lamport, reason FROM sync_parked ORDER BY originDeviceId, originSequence"),
            "cursors" to stateStore.lastAppliedByDevice().entries.sortedBy { it.key }.map { "${it.key}=${it.value}" },
        )

        fun stockViolations(): Int = scalar(
            "SELECT COUNT(*) FROM inventory_items i WHERE ABS(i.quantityOnHand - (i.openingBalance + " +
                "COALESCE((SELECT SUM(e.delta) FROM inventory_events e WHERE e.inventoryItemId = i.id), 0))) > 0.000001",
        )

        suspend fun livePeople() = dao.people().map { it.name to it.id }
    }

    /** What the rich phone A holds that a test may need to name. */
    private class Rich(val a: Phone, val undoneDoseId: String, val keptDoseId: String, val personId: String)

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        slot = LocalDateTime.of(2026, 11, 2, 20, 0).atZone(ZoneId.systemDefault()).toInstant()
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
        context.getSharedPreferences("checkpoint-$phone-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun phone(id: String) = Phone(id).also { phones += it }

    private fun tick() = clock.advance(Duration.ofSeconds(30))

    private fun roundTrip(checkpoint: SyncCheckpoint): SyncCheckpoint {
        val path = SyncPaths.checkpointPath(checkpoint.deviceId, CheckpointNames.format(checkpoint.createdAt))
        return checkpointCodec.decode(checkpointCodec.encode(checkpoint, familyKey, path), familyKey, path)
    }

    private suspend fun log(phone: Phone, key: String, note: String? = null): DoseEvent {
        tick()
        return phone.repository.logDose(LogDose("plan", slot.toEpochMilli(), clock.millis(), DoseAction.TAKEN, 1.0, "Test", note = note, idempotencyKey = key))
    }

    /**
     * A: edited and added people, medicine, plan with stock and a refill, a live and a soft-deleted allergy, a condition, an
     * appointment (with its reminders), a document, a dose that was undone and logged again (so the log holds an undo tombstone
     * and the slot's reminder is DONE), and one change parked because the row it patches has not arrived.
     */
    private suspend fun richA(): Rich {
        val a = phone("a")
        a.repository.initialize()
        val me = a.repository.healthState.first().people.single { it.name == "Me" }
        a.repository.upsertPerson(me.copy(notes = "Edited on A", dateOfBirth = "1990-01-01"))
        a.repository.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        a.repository.upsertMedicationPlan(
            MedicationPlan("plan", me.id, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-10-01", audit = audit),
        )
        a.repository.adjustMedicationStock("plan", 10.0)
        a.repository.adjustMedicationStock("plan", 5.0)
        a.repository.upsertAllergy(Allergy("allergy-live", me.id, "Kept allergy", audit = audit))
        a.repository.upsertAllergy(Allergy("allergy-gone", me.id, "Removed allergy", audit = audit))
        a.repository.softDeleteAllergy("allergy-gone")
        a.repository.upsertCondition(HealthCondition("condition", me.id, "Recorded condition", audit = audit))
        a.repository.upsertAppointment(Appointment("visit", me.id, date = "2026-11-20", audit = audit))
        val imported = a.repository.importDocument(
            DocumentImport(
                personId = me.id, type = DocumentType.OTHER, title = "Scan", documentDate = "2026-01-01", source = DocumentSource.FILE_PICKER,
                isBackfill = false, originalMimeType = "application/pdf", originalBytes = testPdf("checkpoint"),
            ),
        ) as DocumentImportResult.Imported
        a.repository.updateDriveState(imported.document.id, "drive-file-1", "Family Health/Inbox/x.pdf", DriveState.INBOX)

        val undone = log(a, "dose:first")
        tick()
        a.repository.undoDoseEvent(undone.id)
        val kept = log(a, "dose:second", note = "with food")

        // A change from a third phone that waits for a document this phone does not hold yet.
        a.dao.insertParked(
            SyncParkedEntity(
                originDeviceId = "device-x", originSequence = 7, entityType = "Document", entityId = "ghost-document",
                operation = "UPSERT", fieldPatchJson = "{\"status\":\"CONFIRMED\"}", lamport = 50, at = 50, deviceDisplayName = "Device X",
                reason = "missing-local", firstSeenAt = 1,
            ),
        )
        a.stateStore.markAppliedThrough("device-x", 7)
        return Rich(a, undone.id, kept.id, me.id)
    }

    private suspend fun pushThenPull(from: Phone, to: Phone) {
        val push = from.engine.push()
        assertTrue("push failed: ${push.failure}", push.ok)
        val pull = to.engine.pull()
        assertTrue("pull failed: ${pull.failure} ${pull.origins}", pull.ok)
    }

    private fun bundleOf(deviceId: String, rows: List<SyncChangeRecord>) = SyncBundle(
        schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION, deviceId = deviceId, deviceDisplayName = deviceId, exportedAt = clock.millis(),
        seqStart = rows.first().sequence, seqEnd = rows.last().sequence, changes = rows,
    )

    @Test fun aCustomLabTestTravelsInTheCheckpointRemovedOnesIncludedAndWorksOnTheNewPhone() = runBlocking {
        val a = phone("a")
        a.repository.initialize()
        a.repository.upsertLabCustomTest(LabCustomTest("ZINC", "Zinc", canonicalUnit = "ug/dL", audit = audit), isNew = true)
        a.repository.upsertLabCustomTest(LabCustomTest("GONE", "Gone", canonicalUnit = "mg/L", audit = audit), isNew = true)
        a.repository.softDeleteLabCustomTest("GONE")
        a.repository.upsertLabTestAlias(LabTestAlias("alias-zn", aliasText = "Serum Zn", code = "ZINC", audit = audit))

        val checkpoint = roundTrip(a.repository.buildCheckpoint(clock.millis()))

        val rows = checkpoint.rows.filter { it.entityType == "LabCustomTest" }.associateBy { it.entityId }
        assertEquals(setOf("GONE", "ZINC"), rows.keys)
        val deletedAt = Regex("\"deletedAt\":\\d+")
        assertTrue("a removed test is a row with its deletedAt", deletedAt.containsMatchIn(rows.getValue("GONE").fieldPatchJson))
        assertFalse(deletedAt.containsMatchIn(rows.getValue("ZINC").fieldPatchJson))

        val b = phone("b")
        b.repository.restoreFromCheckpoint(checkpoint)
        b.repository.initialize()

        assertEquals(2, a.canonical().getValue("lab_test_custom").size)
        assertEquals(a.canonical().getValue("lab_test_custom"), b.canonical().getValue("lab_test_custom"))
        val state = b.repository.healthState.first()
        assertEquals(listOf("ZINC"), state.labCustomTests.map { it.code })
        assertTrue(state.labCatalog.any { it.code == "ZINC" })
        assertFalse(state.labCatalog.any { it.code == "GONE" })
        assertEquals("ZINC", LabAliasResolver.resolveCode("Serum Zn", state.labCatalog, state.labTestAliases))

        // Restoring the same checkpoint again changes nothing.
        val before = b.canonical().getValue("lab_test_custom")
        b.repository.restoreFromCheckpoint(checkpoint)
        assertEquals(before, b.canonical().getValue("lab_test_custom"))
    }

    @Test fun aMedicineCatalogEntryTravelsInTheCheckpointRemovedOnesIncludedAndSharedBrandsStayApart() = runBlocking {
        val a = phone("a")
        a.repository.initialize()
        a.repository.upsertMedicineCatalogEntry(MedicineCatalogEntry("", "Zorbex", "", "zorbexine", audit = audit))
        a.repository.upsertMedicineCatalogEntry(MedicineCatalogEntry("", "Zorbex", "", "other salt", audit = audit))
        a.repository.upsertMedicineCatalogEntry(MedicineCatalogEntry("", "Gone", "", "x", audit = audit))
        val gone = a.repository.healthState.first().medicineCatalogCustom.single { it.brand == "Gone" }
        a.repository.softDeleteMedicineCatalogEntry(gone.id)

        val checkpoint = roundTrip(a.repository.buildCheckpoint(clock.millis()))

        val rows = checkpoint.rows.filter { it.entityType == "MedicineCatalogEntry" }.associateBy { it.entityId }
        assertEquals(3, rows.size)
        val deletedAt = Regex("\"deletedAt\":\\d+")
        assertTrue("a removed entry is a row with its deletedAt", deletedAt.containsMatchIn(rows.getValue(gone.id).fieldPatchJson))
        assertEquals(1, rows.values.count { deletedAt.containsMatchIn(it.fieldPatchJson) })

        val b = phone("b")
        b.repository.restoreFromCheckpoint(checkpoint)
        b.repository.initialize()

        assertEquals(3, a.canonical().getValue("medicine_catalog_custom").size)
        assertEquals(a.canonical().getValue("medicine_catalog_custom"), b.canonical().getValue("medicine_catalog_custom"))
        val state = b.repository.healthState.first()
        assertEquals(setOf("zorbexine", "other salt"), state.medicineCatalogCustom.map { it.salt }.toSet())

        // Restoring the same checkpoint again changes nothing.
        val before = b.canonical().getValue("medicine_catalog_custom")
        b.repository.restoreFromCheckpoint(checkpoint)
        assertEquals(before, b.canonical().getValue("medicine_catalog_custom"))
    }

    // ---- (a) a fresh phone ends with everything -----------------------------------------------------------------------

    @Test fun aFreshPhoneRestoredFromTheCheckpointHoldsEverythingThePhoneThatMadeItHas() = runBlocking {
        val rich = richA()
        val a = rich.a
        val checkpoint = roundTrip(a.repository.buildCheckpoint(clock.millis()))

        // What the checkpoint carries.
        assertTrue(checkpoint.rows.all { it.lamport > 0 && it.sequence == 0L && it.operation == "UPSERT" })
        assertTrue("a soft-deleted allergy is a row", checkpoint.rows.any { it.entityType == "Allergy" && it.entityId == "allergy-gone" && it.fieldPatchJson.contains("\"deletedAt\":") })
        assertTrue("appointment reminders are rows", checkpoint.rows.any { it.entityType == "Reminder" && it.fieldPatchJson.contains("VISIT_TOMORROW") })
        assertFalse(
            "derived SCHEDULED reminders stay home",
            checkpoint.rows.any { it.entityType == "Reminder" && it.fieldPatchJson.contains("\"kind\":\"DOSE\"") && it.fieldPatchJson.contains("\"state\":\"SCHEDULED\"") },
        )
        assertTrue("the finished slot's reminder is a row", checkpoint.rows.any { it.entityType == "Reminder" && it.fieldPatchJson.contains("\"state\":\"DONE\"") })
        assertTrue(checkpoint.events.any { it.entityType == "DoseEvent" && it.operation == "UPSERT" && it.entityId == rich.keptDoseId })
        assertFalse(checkpoint.events.any { it.entityType == "DoseEvent" && it.operation == "UPSERT" && it.entityId == rich.undoneDoseId })
        assertEquals(listOf(rich.undoneDoseId), checkpoint.events.filter { it.operation == "DELETE" }.map { it.entityId })
        assertTrue(checkpoint.events.count { it.entityType == "InventoryEvent" } >= 4)
        assertEquals(listOf("ghost-document"), checkpoint.parked.map { it.entityId })
        assertEquals(a.dao.maxOriginSequence("device-a"), checkpoint.vector["device-a"])
        assertEquals(7L, checkpoint.vector["device-x"])

        val b = phone("b")
        val summary = b.repository.restoreFromCheckpoint(checkpoint)

        assertEquals(a.canonical(), b.canonical())
        // The comparison is not vacuous: the tables the vault fills are non-empty.
        listOf("people", "allergies", "conditions", "documents", "document_pages", "medicines", "medication_plans", "inventory_items", "appointments", "reminders", "dose_events", "inventory_events")
            .forEach { assertTrue("$it must hold rows", a.canonical().getValue(it).isNotEmpty()) }
        assertEquals(0, b.stockViolations())
        assertEquals(0, a.stockViolations())
        assertEquals(1, summary.tombstonesRecorded)
        assertEquals(1, summary.parked)
        assertEquals(0, summary.starterPeopleDiscarded)
        assertFalse(summary.rejectedNewerSchema)

        // The undo tombstone is the only thing logged, under A's id and A's origin sequence.
        val tombstone = a.dao.doseUndoTombstones().single()
        assertEquals(listOf("device-a|${tombstone.originSequence}|DoseEvent|${rich.undoneDoseId}|DELETE|${tombstone.lamport}"), b.query("SELECT deviceId, originSequence, entityType, entityId, operation, lamport FROM change_log"))
        assertEquals(0, b.scalar("SELECT COUNT(*) FROM dose_events WHERE id = '${rich.undoneDoseId}'"))
        // The parked change was parked again, as received.
        assertEquals(a.query("SELECT originDeviceId, originSequence, entityType, entityId, operation, fieldPatchJson, lamport FROM sync_parked"), b.query("SELECT originDeviceId, originSequence, entityType, entityId, operation, fieldPatchJson, lamport FROM sync_parked"))
        // The cursors sit at the vector, and B's own origin is not among them.
        assertEquals(checkpoint.vector["device-a"], b.stateStore.lastAppliedSequence("device-a"))
        assertEquals(7L, b.stateStore.lastAppliedSequence("device-x"))
        assertEquals(0L, b.stateStore.lastAppliedSequence("device-b"))
        // Derived reminders were regenerated here for the next two days.
        assertTrue(b.scalar("SELECT COUNT(*) FROM reminders WHERE kind = 'DOSE' AND state = 'SCHEDULED'") > 0)
    }

    // ---- (b) restoring again changes nothing --------------------------------------------------------------------------

    @Test fun restoringTheSameCheckpointTwiceChangesNothing() = runBlocking {
        val checkpoint = roundTrip(richA().a.repository.buildCheckpoint(clock.millis()))
        val b = phone("b")
        b.repository.restoreFromCheckpoint(checkpoint)
        val first = b.everything()
        val clockBefore = b.query("SELECT value FROM app_meta WHERE `key` = 'sync_clock'")

        val second = b.repository.restoreFromCheckpoint(checkpoint)

        assertEquals(0, second.applied)
        assertEquals(0, second.tombstonesRecorded)
        assertTrue(second.cursors.isEmpty())
        assertEquals(first, b.everything())
        assertEquals(clockBefore, b.query("SELECT value FROM app_meta WHERE `key` = 'sync_clock'"))
    }

    // ---- (c) after a restore, the ordinary sync continues from the vector ---------------------------------------------

    @Test fun afterARestoreTheEngineAppliesOnlyWhatIsNewAndNothingBelowTheVectorTwice() = runBlocking {
        val rich = richA()
        val a = rich.a
        val b = phone("b")
        // A's rows are already on the transport when the checkpoint is made, like a family that has been syncing for a while.
        assertTrue(a.engine.push().ok)
        b.repository.restoreFromCheckpoint(roundTrip(a.repository.buildCheckpoint(clock.millis())))
        val logAfterRestore = b.query("SELECT * FROM change_log")

        val idle = b.engine.pull()
        assertTrue(idle.ok)
        assertEquals("every old chunk is at or below the vector", 0, idle.origins.sumOf { it.chunksApplied })
        assertEquals(logAfterRestore, b.query("SELECT * FROM change_log"))

        // A keeps writing; B pulls.
        val before = a.dao.maxChangeSequence()
        tick()
        a.repository.upsertAllergy(Allergy("allergy-new", rich.personId, "Written after the checkpoint", audit = audit))
        tick()
        a.repository.upsertAllergy(Allergy("allergy-live", rich.personId, "Kept allergy, edited", audit = audit))
        pushThenPull(a, b)

        assertEquals(a.canonical(), b.canonical())
        val newRows = a.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-a' AND sequence > $before")
        assertEquals(2, newRows)
        // The tombstone from the restore plus exactly the new rows: nothing under the vector was written again.
        assertEquals(1 + newRows, b.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-a'"))
        assertEquals(1 + newRows, b.scalar("SELECT COUNT(DISTINCT originSequence) FROM change_log WHERE deviceId = 'device-a'"))
        assertEquals(a.dao.maxChangeSequence(), b.stateStore.lastAppliedSequence("device-a"))
        assertTrue(b.dao.parkedChanges().size == 1)
    }

    @Test fun achunkThatSpansTheVectorAppliesOnlyTheRowsAboveIt() = runBlocking {
        val rich = richA()
        val a = rich.a
        val b = phone("b")
        // Nothing was pushed before the checkpoint, so the one chunk A pushes later holds rows below and above the vector.
        val checkpoint = roundTrip(a.repository.buildCheckpoint(clock.millis()))
        b.repository.restoreFromCheckpoint(checkpoint)
        tick()
        a.repository.upsertAllergy(Allergy("allergy-new", rich.personId, "Above the vector", audit = audit))
        val above = a.dao.maxChangeSequence()
        assertTrue(above > checkpoint.vector.getValue("device-a"))

        pushThenPull(a, b)

        assertEquals(a.canonical(), b.canonical())
        // Tombstone + the single row above the vector; the rows below it came with the checkpoint, not from the chunk.
        assertEquals(2, b.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-a'"))
        assertEquals(above, b.stateStore.lastAppliedSequence("device-a"))
    }

    // ---- (d) an undone dose does not come back ------------------------------------------------------------------------

    @Test fun anUndoneDoseDoesNotComeBackWhenTheOldChunksArePulledAgain() = runBlocking {
        val rich = richA()
        val a = rich.a
        val b = phone("b")
        assertTrue(a.engine.push().ok)
        b.repository.restoreFromCheckpoint(roundTrip(a.repository.buildCheckpoint(clock.millis())))
        assertEquals(0, b.scalar("SELECT COUNT(*) FROM dose_events WHERE id = '${rich.undoneDoseId}'"))

        // B forgets how far it got: every old chunk, including the one with the undone dose's UPSERT, is pulled and applied again.
        forgetCursors("b")
        val pull = b.engine.pull()
        assertTrue("pull failed: ${pull.failure}", pull.ok)
        assertTrue("the old chunks were applied again", pull.origins.sumOf { it.chunksApplied } > 0)
        assertEquals(0, b.scalar("SELECT COUNT(*) FROM dose_events WHERE id = '${rich.undoneDoseId}'"))
        assertEquals(1, b.scalar("SELECT COUNT(*) FROM dose_events WHERE id = '${rich.keptDoseId}'"))
        assertEquals(a.canonical(), b.canonical())
        assertEquals(0, b.stockViolations())
    }

    @Test fun aReplayedUpsertOfAnUndoneDoseAboveTheCursorIsStoppedByTheTombstone() = runBlocking {
        val rich = richA()
        val a = rich.a
        val b = phone("b")
        b.repository.restoreFromCheckpoint(roundTrip(a.repository.buildCheckpoint(clock.millis())))
        val cursor = b.stateStore.lastAppliedSequence("device-a")
        val original = a.repository.syncOwnChangesAfter(0, 10_000).single { it.entityType == "DoseEvent" && it.operation == "UPSERT" && it.entityId == rich.undoneDoseId }
        val replay = original.copy(sequence = cursor + 1_000)

        val summary = b.ledger.apply(bundleOf("device-a", listOf(replay)))

        assertEquals(0, summary.applied)
        assertEquals(1, summary.skippedAlreadyApplied)
        assertEquals(0, b.scalar("SELECT COUNT(*) FROM dose_events WHERE id = '${rich.undoneDoseId}'"))
    }

    // ---- (e) the joiner's starter people --------------------------------------------------------------------------------

    @Test fun theJoinersUntouchedStarterPeopleAreGoneAfterTheRestoreAndStayGoneOnTheOtherPhone() = runBlocking {
        val rich = richA()
        val a = rich.a
        val b = phone("b")
        b.repository.initialize()
        assertEquals(3, b.livePeople().size)
        val checkpoint = roundTrip(a.repository.buildCheckpoint(clock.millis()))

        val summary = b.repository.restoreFromCheckpoint(checkpoint)

        assertEquals(3, summary.starterPeopleDiscarded)
        assertEquals(a.livePeople().map { it.second }.toSet(), b.livePeople().map { it.second }.toSet())
        assertEquals(3, b.scalar("SELECT COUNT(*) FROM people WHERE deletedAt IS NOT NULL AND updatedBy = 'device-b'"))

        // The discards are B's own logged rows: pushed, they must not take anyone away from A.
        val aPeople = a.livePeople()
        pushThenPull(b, a)
        assertEquals(aPeople, a.livePeople())
        assertEquals(b.livePeople(), a.livePeople())
        assertEquals(6, b.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-b'"))
        // And a second restore on B discards nothing more.
        assertEquals(0, b.repository.restoreFromCheckpoint(checkpoint).starterPeopleDiscarded)
    }

    @Test fun aStarterPersonTheUserRenamedSurvivesTheRestore() = runBlocking {
        val a = richA().a
        val b = phone("b")
        b.repository.initialize()
        val me = b.repository.healthState.first().people.single { it.name == "Me" }
        tick()
        b.repository.upsertPerson(me.copy(name = "Alex", dateOfBirth = "1985-05-05"))

        val summary = b.repository.restoreFromCheckpoint(roundTrip(a.repository.buildCheckpoint(clock.millis())))

        assertEquals("the two untouched starters go", 2, summary.starterPeopleDiscarded)
        val live = b.livePeople()
        assertTrue("the renamed person stays: $live", live.contains("Alex" to me.id))
        assertEquals(a.livePeople().map { it.second }.toSet() + me.id, live.map { it.second }.toSet())
    }

    @Test fun aStarterPersonWithAnAllergyOnItIsKept() = runBlocking {
        val a = richA().a
        val b = phone("b")
        b.repository.initialize()
        val family = b.repository.healthState.first().people.single { it.name == "Family member" }
        tick()
        b.repository.upsertAllergy(Allergy("joiner-allergy", family.id, "Noted on the joiner", audit = audit))

        val summary = b.repository.restoreFromCheckpoint(roundTrip(a.repository.buildCheckpoint(clock.millis())))

        assertTrue(b.livePeople().any { it.second == family.id })
        assertEquals("Me and Child go; Family member has an allergy", 2, summary.starterPeopleDiscarded)
    }

    // ---- (f) the restoring phone's own origin ---------------------------------------------------------------------------

    @Test fun theRestoringPhonesOwnOriginCursorIsNeverMoved() = runBlocking {
        val a = richA().a
        val checkpoint = roundTrip(a.repository.buildCheckpoint(clock.millis()))
        // A had applied rows of an earlier life of B's id: the vector names device-b, which B must not adopt as applied.
        val named = checkpoint.copy(vector = checkpoint.vector + ("device-b" to 99L))
        val b = phone("b")
        b.stateStore.markAppliedThrough("device-a", 3)

        val summary = b.repository.restoreFromCheckpoint(named)

        assertEquals(0L, b.stateStore.lastAppliedSequence("device-b"))
        assertFalse(summary.cursors.containsKey("device-b"))
        assertEquals(checkpoint.vector["device-a"], b.stateStore.lastAppliedSequence("device-a"))
        // A cursor above the vector is never lowered.
        b.stateStore.markAppliedThrough("device-x", 100)
        b.repository.restoreFromCheckpoint(named)
        assertEquals(100L, b.stateStore.lastAppliedSequence("device-x"))
    }

    // ---- (g) the screens are told ---------------------------------------------------------------------------------------

    @Test fun theUiRevisionEmitsAfterARestore() = runBlocking {
        val a = richA().a
        val checkpoint = roundTrip(a.repository.buildCheckpoint(clock.millis()))
        val b = phone("b")
        b.repository.initialize()
        val emissions = AtomicInteger(0)
        val collector = launch(Dispatchers.IO) { b.repository.healthState.collect { emissions.incrementAndGet() } }
        try {
            withTimeout(10_000) { while (emissions.get() < 1) delay(20) }
            val before = emissions.get()

            b.repository.restoreFromCheckpoint(checkpoint)

            withTimeout(10_000) { while (emissions.get() <= before) delay(20) }
            assertTrue(b.scalar("SELECT CAST(value AS INTEGER) FROM app_meta WHERE `key` = 'external_revision'") > 0)
            // The last state the screens see is the restored one.
            val seen = b.repository.healthState.first()
            assertTrue(seen.people.any { it.id == a.livePeople().first().second })
        } finally {
            collector.cancel()
        }
    }

    // ---- guards ---------------------------------------------------------------------------------------------------------

    @Test fun aCheckpointFromANewerSchemaChangesNothing() = runBlocking {
        val a = richA().a
        val b = phone("b")
        val newer = a.repository.buildCheckpoint(clock.millis()).copy(schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION + 1)

        val summary = b.repository.restoreFromCheckpoint(newer)

        assertTrue(summary.rejectedNewerSchema)
        assertEquals(0, b.scalar("SELECT COUNT(*) FROM people"))
        assertTrue(b.stateStore.lastAppliedByDevice().isEmpty())
    }

    @Test fun theCheckpointBuildWaitsForTheSyncLock() = runBlocking {
        val a = richA().a
        val holding = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val holder = launch(Dispatchers.IO) { a.repository.withSyncLock { holding.complete(Unit); release.await() } }
        holding.await()

        val building = async(Dispatchers.IO) { a.repository.buildCheckpoint(clock.millis()) }
        delay(400)
        assertFalse("a checkpoint build must wait for the sync lock", building.isCompleted)

        release.complete(Unit)
        assertTrue(withTimeout(20_000) { building.await() }.rows.isNotEmpty())
        holder.join()
    }
}
