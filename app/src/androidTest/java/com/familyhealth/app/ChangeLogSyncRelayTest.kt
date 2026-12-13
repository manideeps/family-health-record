package com.familyhealth.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.asJson
import com.familyhealth.app.data.local.entity
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.model.*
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

/**
 * Sync stage S0a (items 1 and 2): export carries own rows only, import never loses, echoes or double-applies a change.
 * Each phone is a real repository with its own database and its own `sync_state` preferences, as on real phones.
 */
@RunWith(AndroidJUnit4::class)
class ChangeLogSyncRelayTest {
    private lateinit var context: Context
    private lateinit var clock: MutableClock
    private val passphrase = "family sync passphrase".toCharArray()
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val files = mutableListOf<File>()
    private val phones = mutableListOf<Phone>()

    /** Gives each phone its own `sync_state` preferences; production has one phone per app install. */
    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("relay-$phone-$name", mode)
    }

    private inner class Phone(val id: String, phoneClock: java.time.Clock = clock) {
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        val stateStore = SyncStateStore(PhoneContext(context, id))
        val repository = RoomHealthRepository(context, database, id, id, syncStateStore = stateStore, clock = phoneClock)
        val dao get() = database.healthDao()

        fun scalar(sql: String): Int = database.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
        fun longScalar(sql: String): Long = database.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getLong(0) }
        fun logSize() = scalar("SELECT COUNT(*) FROM change_log")
        fun ownRows() = scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = '$id'")
        fun ownRowsWithoutOrigin() = scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = '$id' AND (originSequence IS NULL OR originSequence != sequence)")
        fun importedRowsWithoutOrigin() = scalar("SELECT COUNT(*) FROM change_log WHERE deviceId != '$id' AND originSequence IS NULL")
        suspend fun parked() = dao.parkedChanges()

        suspend fun state(): List<String> {
            val state = repository.healthState.first()
            return state.people.map { "person:${it.id}" }.sorted() +
                state.allergies.map { "allergy:${it.id}:${it.substance}" }.sorted() +
                state.emergencyContacts.map { "contact:${it.id}:${it.name}" }.sorted()
        }
    }

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        clock = MutableClock(Instant.parse("2026-11-20T10:00:00Z"))
        clearPrefs()
    }

    @After fun close() {
        phones.forEach { it.database.close() }
        files.forEach { it.delete() }
        clearPrefs()
    }

    private fun clearPrefs() = listOf("a", "b", "c", "c2").forEach { forgetCursors(it) }

    private fun forgetCursors(phone: String) {
        context.getSharedPreferences("relay-$phone-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun phone(id: String, phoneClock: java.time.Clock = clock) = Phone(id, phoneClock).also { phones += it }

    private fun tick() = clock.advance(Duration.ofSeconds(30))

    private suspend fun export(from: Phone): File {
        val file = File(context.cacheDir, "relay-${files.size}.fhsync").also { files += it }
        from.repository.exportSyncBundle(passphrase.copyOf(), file)
        return file
    }

    private suspend fun import(into: Phone, file: File) = into.repository.importSyncBundle(file, passphrase.copyOf())

    private suspend fun personOf(phone: Phone) = phone.repository.healthState.first().people.first().id

    /** A starts with a person, B (and C) learn it from A's first bundle. */
    private suspend fun seededA(): Phone {
        val a = phone("a")
        a.repository.initialize()
        return a
    }

    private suspend fun allergy(phone: Phone, id: String, substance: String, personId: String) {
        tick()
        phone.repository.upsertAllergy(Allergy(id, personId, substance, audit = audit))
    }

    private suspend fun contact(phone: Phone, id: String, name: String, personId: String) {
        tick()
        phone.repository.upsertEmergencyContact(EmergencyContact(id, personId, name, "000", audit = audit))
    }

    @Test fun everyOwnRowCarriesItsSequenceAsItsOriginSequence() = runBlocking {
        val a = seededA()
        allergy(a, "allergy-1", "Substance one", personOf(a))
        assertTrue(a.ownRows() > 0)
        assertEquals(0, a.ownRowsWithoutOrigin())
    }

    @Test fun rowsFromBeforeV21GetTheirOriginSequenceWhenTheRepositoryStarts() = runBlocking {
        val a = seededA()
        allergy(a, "allergy-1", "Substance one", personOf(a))
        a.database.openHelper.writableDatabase.execSQL("UPDATE change_log SET originSequence = NULL")
        assertTrue(a.ownRowsWithoutOrigin() > 0)

        a.repository.initialize()

        assertEquals(0, a.ownRowsWithoutOrigin())
    }

    @Test fun anExportThenImportRoundTripDoesNotEchoOrGrowTheLog() = runBlocking {
        val a = seededA()
        val b = phone("b")
        allergy(a, "allergy-1", "Substance one", personOf(a))
        import(b, export(a))
        contact(b, "contact-1", "Contact one", personOf(b))
        import(a, export(b))

        val sizeA = a.logSize()
        val sizeB = b.logSize()
        val ownA = a.ownRows()
        val ownB = b.ownRows()
        repeat(3) {
            tick()
            val toB = import(b, export(a))
            val toA = import(a, export(b))
            assertEquals(0, toB.applied)
            assertEquals(0, toA.applied)
        }

        assertEquals(sizeA, a.logSize())
        assertEquals(sizeB, b.logSize())
        assertEquals(ownA, a.ownRows())
        assertEquals(ownB, b.ownRows())
        assertEquals(0, a.importedRowsWithoutOrigin())
        assertEquals(0, b.importedRowsWithoutOrigin())
        assertEquals(a.state(), b.state())
        assertTrue(a.parked().isEmpty() && b.parked().isEmpty())
    }

    @Test fun anExportCarriesOnlyTheDevicesOwnRows() = runBlocking {
        val a = seededA()
        val b = phone("b")
        allergy(a, "allergy-1", "Substance one", personOf(a))
        import(b, export(a))
        contact(b, "contact-1", "Contact one", personOf(b))
        // B now holds rows of A in its log, and must not send them on.
        assertTrue(b.logSize() > b.ownRows())

        val file = File(context.cacheDir, "relay-own-only.fhsync").also { files += it }
        val summary = b.repository.exportSyncBundle(passphrase.copyOf(), file)

        assertEquals(b.ownRows(), summary.changeCount)
        val decoded = ChangeLogSyncCodec().decode(file.readBytes(), passphrase.copyOf())
        assertTrue(decoded.changes.all { it.deviceId == "b" })
        assertEquals(SyncFormat.CURRENT_SCHEMA_VERSION, decoded.schemaVersion)
    }

    @Test fun anExportMovesNoCursorSoTheSameRowsAreSentAgain() = runBlocking {
        val a = seededA()
        allergy(a, "allergy-1", "Substance one", personOf(a))
        val first = a.repository.exportSyncBundle(passphrase.copyOf(), File(context.cacheDir, "relay-x1.fhsync").also { files += it })
        val second = a.repository.exportSyncBundle(passphrase.copyOf(), File(context.cacheDir, "relay-x2.fhsync").also { files += it })
        assertEquals(first.changeCount, second.changeCount)
        assertEquals(first.seqStart, second.seqStart)
        assertEquals(0L, a.stateStore.acknowledgedExportSequence())

        // Once a transport confirms delivery, the rows are no longer sent.
        a.stateStore.acknowledgeExportedThrough(second.seqEnd)
        assertEquals(
            "No new changes to export",
            runCatching { a.repository.exportSyncBundle(passphrase.copyOf(), File(context.cacheDir, "relay-x3.fhsync").also { files += it }) }
                .exceptionOrNull()?.message,
        )
    }

    @Test fun threeDevicesEndIdenticalWhateverOrderCReceivesTheBundles() = runBlocking {
        val a = seededA()
        val b = phone("b")
        val c = phone("c")
        val c2 = phone("c2")
        val personId = personOf(a)
        allergy(a, "allergy-1", "Substance one", personId)
        import(b, export(a))
        contact(b, "contact-1", "Contact one", personId)
        allergy(b, "allergy-2", "Substance two", personId)
        allergy(a, "allergy-1", "Substance one, edited", personId)
        contact(a, "contact-2", "Contact two", personId)
        import(a, export(b))
        import(b, export(a))
        assertEquals(a.state(), b.state())

        val bundleA = export(a)
        val bundleB = export(b)
        val first = import(c, bundleA)
        val second = import(c, bundleB)
        // The other order: B's rows arrive before A's rows.
        import(c2, bundleB)
        import(c2, bundleA)

        assertEquals(a.state(), c.state())
        assertEquals(a.state(), c2.state())
        assertTrue(first.applied > 0 && second.applied > 0)
        assertTrue(c.parked().isEmpty())
        assertTrue(c2.parked().isEmpty())
        assertEquals(0, c.importedRowsWithoutOrigin())
        // C holds each origin's rows once, under the origin's own numbers.
        assertEquals(a.ownRows(), c.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'a'"))
        assertEquals(b.ownRows(), c.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'b'"))
        assertEquals(c.logSize(), c2.logSize())
        // No phone sent C's rows anywhere: C has nothing of its own.
        assertEquals(0, c.ownRows())
    }

    @Test fun aWholeRowRemovalThatArrivesBeforeTheCreateIsStoredRemovedAndTheCreateLoses() = runBlocking {
        val a = seededA()
        val b = phone("b")
        val c = phone("c")
        val personId = personOf(a)
        contact(a, "contact-1", "Contact one", personId)
        val fromA = export(a)
        import(b, fromA)
        tick()
        b.repository.softDeleteEmergencyContact("contact-1")
        val fromB = export(b)

        // Schema 25: C gets B's delete (the whole removed row) before A's create, and stores the row already removed.
        val early = import(c, fromB)
        assertEquals(0, early.parked)
        assertTrue(c.parked().isEmpty())
        assertTrue(c.state().none { it.startsWith("contact:") })
        assertEquals(1, c.scalar("SELECT COUNT(*) FROM emergency_contacts WHERE id = 'contact-1' AND deletedAt IS NOT NULL"))

        // A's create (an older version) then loses; the contact stays removed and nothing is parked.
        import(c, fromA)
        assertTrue(c.parked().isEmpty())
        assertTrue(c.state().none { it.startsWith("contact:") })
        assertEquals(a.state().filterNot { it.startsWith("contact:") }, c.state())
        assertEquals(0, c.importedRowsWithoutOrigin())
        val sizeBefore = c.logSize()
        assertEquals(0, import(c, fromB).applied)
        assertEquals(sizeBefore, c.logSize())
    }

    @Test fun aChangeThatArrivesBeforeTheRecordItDependsOnIsParkedThenApplied() = runBlocking {
        val a = seededA()
        val b = phone("b")
        val c = phone("c")
        val personId = personOf(a)
        contact(a, "contact-1", "Contact one", personId)
        val fromA = export(a)
        import(b, fromA)
        tick()
        b.repository.softDeleteEmergencyContact("contact-1")
        // A phone on schema 24 logged a removal as a bare `{"deletedAt"}` patch: rewrite B's bundle into that form.
        val fromB = export(b).let { file ->
            val bundle = ChangeLogSyncCodec().decode(file.readBytes(), passphrase.copyOf())
            val bare = bundle.copy(
                schemaVersion = 24,
                changes = bundle.changes.map { change ->
                    if (change.operation != "DELETE") change
                    else change.copy(fieldPatchJson = "{\"deletedAt\":${clock.millis()}}")
                },
            )
            file.writeBytes(ChangeLogSyncCodec().encode(bare, passphrase.copyOf()))
            file
        }

        // C gets B's bare delete before A's create.
        val early = import(c, fromB)
        assertEquals(0, early.applied)
        assertEquals(1, early.parked)
        assertEquals(1, c.parked().size)
        assertEquals("missing-local", c.parked().single().reason)
        assertTrue(c.state().none { it.startsWith("contact:") })

        // Looking again before the create arrives only counts an attempt.
        val attemptsBefore = c.parked().single().attempts
        assertEquals(0, c.repository.retryParkedChanges())
        assertEquals(attemptsBefore + 1, c.parked().single().attempts)

        // A's bundle arrives: the create applies, then the parked delete does.
        val late = import(c, fromA)
        assertTrue(late.applied > 0)
        assertTrue(c.parked().isEmpty())
        assertTrue(c.state().none { it.startsWith("contact:") })
        assertEquals(a.state().filterNot { it.startsWith("contact:") }, c.state())
        assertEquals(0, c.importedRowsWithoutOrigin())
        // The parked delete became a normal imported row: importing B again changes nothing.
        val sizeBefore = c.logSize()
        assertEquals(0, import(c, fromB).applied)
        assertEquals(sizeBefore, c.logSize())
    }

    @Test fun importingTheSameBundleTwiceIsANoOp() = runBlocking {
        val a = seededA()
        val b = phone("b")
        allergy(a, "allergy-1", "Substance one", personOf(a))
        val bundle = export(a)
        assertTrue(import(b, bundle).applied > 0)
        val sizeBefore = b.logSize()
        val stateBefore = b.state()

        val again = import(b, bundle)
        assertEquals(0, again.applied)
        assertEquals(0, again.parked)
        assertEquals(sizeBefore, b.logSize())
        assertEquals(stateBefore, b.state())

        // Even with the applied cursors forgotten, the log itself says the rows are already here.
        forgetCursors("b")
        val replay = import(b, bundle)
        assertEquals(0, replay.applied)
        assertEquals(sizeBefore, b.logSize())
        assertEquals(stateBefore, b.state())
    }

    @Test fun importingTheDevicesOwnBundleIsANoOp() = runBlocking {
        val a = seededA()
        allergy(a, "allergy-1", "Substance one", personOf(a))
        val sizeBefore = a.logSize()
        val stateBefore = a.state()

        val summary = import(a, export(a))

        assertTrue(summary.ownBundle)
        assertEquals(0, summary.applied)
        assertEquals(sizeBefore, a.logSize())
        assertEquals(stateBefore, a.state())
    }

    @Test fun aBundleFromANewerSchemaIsRejectedWithoutChangingAnything() = runBlocking {
        val b = phone("b")
        val bundle = SyncBundle(
            schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION + 1,
            deviceId = "a",
            deviceDisplayName = "Device A",
            exportedAt = clock.millis(),
            seqStart = 1,
            seqEnd = 1,
            changes = listOf(
                SyncChangeRecord(
                    sequence = 1, deviceId = "a", deviceDisplayName = "Device A", entityType = "Allergy", entityId = "allergy-1",
                    operation = "UPSERT", fieldPatchJson = Allergy("allergy-1", "person-1", "Substance one", audit = audit).asJson(),
                    at = clock.millis(), lamport = clock.millis(),
                ),
            ),
        )
        val file = File(context.cacheDir, "relay-newer.fhsync").also { files += it }
        file.writeBytes(ChangeLogSyncCodec().encode(bundle, passphrase.copyOf()))
        val sizeBefore = b.logSize()
        val stateBefore = b.state()

        val summary = import(b, file)

        assertTrue(summary.rejectedNewerSchema)
        assertEquals(0, summary.applied)
        assertEquals(sizeBefore, b.logSize())
        assertEquals(stateBefore, b.state())
        assertTrue(b.parked().isEmpty())
        assertEquals(0L, b.stateStore.lastAppliedSequence("a"))
    }

    @Test fun anInflatedPreV21AppliedCursorIsDroppedAndNoRealRowIsSkipped() = runBlocking {
        // Before v21 an import set this cursor from a relayed row's local sequence, so it can sit far above the origin's real numbers.
        context.getSharedPreferences("relay-b-sync_state", Context.MODE_PRIVATE).edit()
            .putLong("applied_seq_a", 1000L).putLong("applied_seq_c", 7L).commit()
        val a = seededA()
        val b = phone("b")
        allergy(a, "allergy-1", "Substance one", personOf(a))
        allergy(a, "allergy-2", "Substance two", personOf(a))

        val summary = import(b, export(a))

        assertTrue(summary.applied > 0)
        assertEquals(a.state(), b.state())
        assertEquals(a.ownRows(), b.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'a'"))
        val prefs = context.getSharedPreferences("relay-b-sync_state", Context.MODE_PRIVATE)
        assertFalse(prefs.contains("applied_seq_a"))
        assertFalse(prefs.contains("applied_seq_c"))
        // The new cursor is the origin's real highest sequence, not the inflated value.
        assertEquals(a.dao.maxChangeSequence(), b.stateStore.lastAppliedSequence("a"))
    }

    /** A creates contact-1; B and C both learn it from A's bundle. Returns the three phones. */
    private suspend fun threePhonesSharingAContact(): Triple<Phone, Phone, Phone> {
        val a = seededA()
        val b = phone("b")
        val c = phone("c")
        contact(a, "contact-1", "Contact one", personOf(a))
        val fromA = export(a)
        import(b, fromA)
        import(c, fromA)
        assertEquals(1, c.state().count { it.startsWith("contact:contact-1") })
        return Triple(a, b, c)
    }

    @Test fun aLocalDeleteNewerThanAnIncomingEditKeepsTheRecordDeleted() = runBlocking {
        val (_, b, c) = threePhonesSharingAContact()
        contact(b, "contact-1", "Contact one, edited on B", personOf(b))
        tick()
        c.repository.softDeleteEmergencyContact("contact-1")

        val summary = import(c, export(b))

        assertEquals(0, summary.applied)
        assertEquals(1, summary.skippedConflict)
        assertTrue(c.state().none { it.startsWith("contact:") })
        assertTrue(c.parked().isEmpty())
    }

    @Test fun anIncomingEditNewerThanALocalDeleteRestoresTheRecord() = runBlocking {
        val (_, b, c) = threePhonesSharingAContact()
        tick()
        c.repository.softDeleteEmergencyContact("contact-1")
        assertTrue(c.state().none { it.startsWith("contact:") })
        contact(b, "contact-1", "Contact one, edited on B", personOf(b))

        val summary = import(c, export(b))

        assertEquals(1, summary.applied)
        assertEquals(listOf("contact:contact-1:Contact one, edited on B"), c.state().filter { it.startsWith("contact:") })
        assertTrue(c.parked().isEmpty())
    }

    @Test fun anIncomingDeleteOlderThanANewerLocalEditLeavesTheRecordLive() = runBlocking {
        val (_, b, c) = threePhonesSharingAContact()
        tick()
        b.repository.softDeleteEmergencyContact("contact-1")
        contact(c, "contact-1", "Contact one, edited on C", personOf(c))

        val summary = import(c, export(b))

        assertEquals(0, summary.applied)
        assertEquals(1, summary.skippedConflict)
        assertEquals(listOf("contact:contact-1:Contact one, edited on C"), c.state().filter { it.startsWith("contact:") })
        assertTrue(c.parked().isEmpty())
    }

    @Test fun aDeleteOfAnAlreadyDeletedRecordIsAlreadyPresentAndParksNothing() = runBlocking {
        val (a, b, c) = threePhonesSharingAContact()
        tick()
        b.repository.softDeleteEmergencyContact("contact-1")
        val fromB = export(b)
        tick()
        a.repository.softDeleteEmergencyContact("contact-1")
        // C meets the newer delete (A's) first, then the older one (B's).
        val first = import(c, export(a))
        assertTrue(first.applied > 0)
        assertTrue(c.state().none { it.startsWith("contact:") })
        val sizeBefore = c.logSize()

        val second = import(c, fromB)

        assertEquals(0, second.applied)
        assertEquals(0, second.parked)
        assertEquals(0, second.skippedConflict)
        assertEquals(1, second.skippedAlreadyApplied)
        assertTrue(c.parked().isEmpty())
        assertEquals(sizeBefore, c.logSize())
        assertTrue(c.state().none { it.startsWith("contact:") })
    }

    @Test fun deletesThatArriveNewestFirstOrOldestFirstLeaveEveryPhoneOnTheLatestDelete() = runBlocking {
        val (a, b, c) = threePhonesSharingAContact()
        val c2 = phone("c2")
        import(c2, export(a))
        tick()
        b.repository.softDeleteEmergencyContact("contact-1")
        val fromB = export(b)
        tick()
        a.repository.softDeleteEmergencyContact("contact-1")
        val fromA = export(a)

        import(c, fromB)
        import(c, fromA)
        import(c2, fromA)
        import(c2, fromB)

        assertTrue(c.state().none { it.startsWith("contact:") })
        assertTrue(c2.state().none { it.startsWith("contact:") })
        assertTrue(c.parked().isEmpty() && c2.parked().isEmpty())
        assertEquals(
            c.longScalar("SELECT deletedAt FROM emergency_contacts WHERE id = 'contact-1'"),
            c2.longScalar("SELECT deletedAt FROM emergency_contacts WHERE id = 'contact-1'"),
        )
    }

    // S0b B1: persisted hybrid logical clock and row versions.

    private fun document(id: String, personId: String) = HealthDocument(
        id = id, personId = personId, type = DocumentType.OTHER, title = "Probe document", documentDate = "2026-01-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CAPTURED, contentHash = "hash-$id", pageCount = 1,
        originalMimeType = "application/pdf", originalLocalPath = "/a/$id.pdf", audit = audit,
    )

    /** Everything about the row that must be identical on every phone once the exchange is complete. */
    private fun Phone.documentRow(id: String): String = database.openHelper.readableDatabase.query(
        "SELECT status || '|' || COALESCE(lastErrorCode, '-') || '|' || driveState || '|' || COALESCE(driveFileId, '-') || '|' || COALESCE(drivePath, '-') || '|' || hlc || '|' || hlcDevice FROM documents WHERE id = ?",
        arrayOf<Any?>(id),
    ).use { it.moveToFirst(); it.getString(0) }

    private fun Phone.documentColumn(id: String, column: String): String? = database.openHelper.readableDatabase.query(
        "SELECT $column FROM documents WHERE id = ?", arrayOf<Any?>(id),
    ).use { it.moveToFirst(); it.getString(0) }

    private fun Phone.allergySubstance(id: String): String? = database.openHelper.readableDatabase.query(
        "SELECT substance FROM allergies WHERE id = ?", arrayOf<Any?>(id),
    ).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun bundleWithSingleChange(change: SyncChangeRecord, from: String): File {
        val bundle = SyncBundle(
            schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION, deviceId = from, deviceDisplayName = from, exportedAt = clock.millis(),
            seqStart = change.sequence, seqEnd = change.sequence, changes = listOf(change),
        )
        return File(context.cacheDir, "relay-single-${files.size}.fhsync").also {
            files += it
            it.writeBytes(ChangeLogSyncCodec().encode(bundle, passphrase.copyOf()))
        }
    }

    @Test fun aLocalWriteStampsTheRowWithTheSameTickItLogsAsTheChangesLamport() = runBlocking {
        val a = seededA()
        val personId = personOf(a)
        allergy(a, "allergy-1", "Substance one", personId)
        contact(a, "contact-1", "Contact one", personId)

        fun check(table: String, type: String, id: String) {
            val row = a.database.openHelper.readableDatabase.query("SELECT hlc, hlcDevice FROM $table WHERE id = ?", arrayOf<Any?>(id))
                .use { it.moveToFirst(); it.getLong(0) to it.getString(1) }
            val logged = a.longScalar("SELECT lamport FROM change_log WHERE entityType = '$type' AND entityId = '$id' ORDER BY sequence DESC LIMIT 1")
            assertEquals("$type hlc is the logged lamport", logged, row.first)
            assertEquals("$type hlcDevice", "a", row.second)
            assertTrue("$type hlc is set", row.first > 0)
        }
        check("allergies", "Allergy", "allergy-1")
        check("emergency_contacts", "EmergencyContact", "contact-1")
        check("people", "Person", personId)

        // A soft delete is a versioned write like any other.
        tick()
        a.repository.softDeleteEmergencyContact("contact-1")
        val deletedVersion = a.longScalar("SELECT hlc FROM emergency_contacts WHERE id = 'contact-1'")
        assertEquals(a.longScalar("SELECT lamport FROM change_log WHERE entityType = 'EmergencyContact' AND operation = 'DELETE' ORDER BY sequence DESC LIMIT 1"), deletedVersion)

        // Every change this phone logs carries a distinct, increasing lamport.
        val lamports = a.database.openHelper.readableDatabase.query("SELECT lamport FROM change_log WHERE deviceId = 'a' ORDER BY sequence")
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        assertEquals(lamports.sorted(), lamports)
        assertEquals(lamports.size, lamports.toSet().size)
    }

    @Test fun aPhoneWhoseClockRunsFortyMinutesAheadDoesNotOutrankALaterEditOnAnotherPhone() = runBlocking {
        val a = seededA()
        val skewed = MutableClock(clock.instant().plus(Duration.ofMinutes(40)))
        val b = phone("b", skewed)
        val personId = personOf(a)
        import(b, export(a))

        // B, forty minutes ahead, writes R.
        tick(); skewed.advance(Duration.ofSeconds(30))
        b.repository.upsertAllergy(Allergy("allergy-r", personId, "Written on B", audit = audit))
        val bVersion = b.longScalar("SELECT hlc FROM allergies WHERE id = 'allergy-r'")
        import(a, export(b))
        assertEquals("Written on B", a.allergySubstance("allergy-r"))

        // A, on the normal clock, edits R afterwards. A saw B's lamport, so the edit must be ordered after it.
        tick()
        a.repository.upsertAllergy(Allergy("allergy-r", personId, "Edited on A", audit = audit))
        val aVersion = a.longScalar("SELECT hlc FROM allergies WHERE id = 'allergy-r'")
        assertTrue("A's edit ($aVersion) must be above B's version ($bVersion)", aVersion > bVersion)

        import(b, export(a))
        import(a, export(b))
        assertEquals("Edited on A", a.allergySubstance("allergy-r"))
        assertEquals("Edited on A", b.allergySubstance("allergy-r"))
        assertEquals(a.state(), b.state())
        assertTrue(a.parked().isEmpty() && b.parked().isEmpty())
    }

    @Test fun aRestartedRepositoryNeverIssuesAVersionBelowALamportItObserved() = runBlocking {
        val a = seededA()
        val personId = personOf(a)
        allergy(a, "allergy-1", "Substance one", personId)
        val farFuture = clock.millis() + Duration.ofHours(1).toMillis()
        // A change that is neither applied nor parked (a device-local setting) leaves no trace in the change log.
        val observed = bundleWithSingleChange(
            SyncChangeRecord(sequence = 1, deviceId = "z", deviceDisplayName = "z", entityType = "LargeText", entityId = "app",
                operation = "UPSERT", fieldPatchJson = "{\"enabled\":true}", at = farFuture, lamport = farFuture),
            from = "z",
        )
        val summary = import(a, observed)
        assertEquals(0, summary.applied)
        assertEquals(1, summary.skippedUnsupported)

        // The same vault, opened again by a fresh repository instance on the same database.
        val restarted = RoomHealthRepository(context, a.database, "a", "a", syncStateStore = a.stateStore, clock = clock)
        restarted.initialize()
        tick()
        restarted.upsertAllergy(Allergy("allergy-2", personId, "Substance two", audit = audit))

        assertTrue(a.longScalar("SELECT hlc FROM allergies WHERE id = 'allergy-2'") > farFuture)
        assertTrue(a.longScalar("SELECT MAX(lamport) FROM change_log WHERE deviceId = 'a'") > farFuture)
    }

    @Test fun aRestartSeedsFromTheChangeLogAndTheRowVersionsWhenThePersistedClockIsGone() = runBlocking {
        val a = seededA()
        val personId = personOf(a)
        val farFuture = clock.millis() + Duration.ofHours(2).toMillis()
        // An applied remote change with a far-future lamport lands in the change log and in the row's version.
        val remoteAllergy = Allergy("allergy-far", personId, "From far ahead", audit = audit)
        val incoming = bundleWithSingleChange(
            SyncChangeRecord(sequence = 1, deviceId = "z", deviceDisplayName = "z", entityType = "Allergy", entityId = "allergy-far",
                operation = "UPSERT", fieldPatchJson = remoteAllergy.asJson(), at = farFuture, lamport = farFuture),
            from = "z",
        )
        assertEquals(1, import(a, incoming).applied)
        assertEquals(farFuture, a.longScalar("SELECT hlc FROM allergies WHERE id = 'allergy-far'"))
        assertEquals("z", a.database.openHelper.readableDatabase.query("SELECT hlcDevice FROM allergies WHERE id = 'allergy-far'").use { it.moveToFirst(); it.getString(0) })

        // Lose the persisted clock and the log: only the row versions remain (a restored or half-joined vault).
        a.database.openHelper.writableDatabase.execSQL("DELETE FROM app_meta WHERE `key` = 'sync_clock'")
        val withLogOnly = RoomHealthRepository(context, a.database, "a", "a", syncStateStore = a.stateStore, clock = clock)
        withLogOnly.initialize()
        tick()
        withLogOnly.upsertAllergy(Allergy("allergy-1", personId, "After restart, log known", audit = audit))
        assertTrue(a.longScalar("SELECT hlc FROM allergies WHERE id = 'allergy-1'") > farFuture)

        a.database.openHelper.writableDatabase.execSQL("DELETE FROM change_log")
        a.database.openHelper.writableDatabase.execSQL("DELETE FROM app_meta WHERE `key` = 'sync_clock'")
        val withRowsOnly = RoomHealthRepository(context, a.database, "a", "a", syncStateStore = a.stateStore, clock = clock)
        withRowsOnly.initialize()
        tick()
        withRowsOnly.upsertAllergy(Allergy("allergy-2", personId, "After restart, rows only", audit = audit))
        val newest = a.longScalar("SELECT MAX(hlc) FROM allergies WHERE id != 'allergy-2'")
        assertTrue(a.longScalar("SELECT hlc FROM allergies WHERE id = 'allergy-2'") > newest)
        assertTrue(newest >= farFuture)
    }

    @Test fun twoPhonesChangingDifferentDocumentFieldsOfflineEndWithIdenticalRows() = runBlocking {
        val a = seededA()
        val b = phone("b")
        val personId = personOf(a)
        a.dao.putDocument(document("doc-1", personId).entity())
        tick()
        a.repository.markExtracting("doc-1") // logs the whole Document row
        import(b, export(a))
        assertEquals(a.documentRow("doc-1"), b.documentRow("doc-1"))

        // Offline: A changes status and error code, B changes the Drive state of the same document.
        tick()
        a.repository.markExtractionFailed("doc-1", "transient_network")
        tick()
        b.repository.updateDriveState("doc-1", "file-b", "/Family Health/doc-1", DriveState.UPLOADED)

        val fromA = export(a)
        val fromB = export(b)
        import(a, fromB)
        import(b, fromA)

        assertEquals(a.documentRow("doc-1"), b.documentRow("doc-1"))
        assertTrue(a.parked().isEmpty() && b.parked().isEmpty())
        // Repeating the exchange changes nothing.
        import(a, export(b))
        import(b, export(a))
        assertEquals(a.documentRow("doc-1"), b.documentRow("doc-1"))
    }

    @Test fun aRemoteDocumentUpsertNeverOverwritesTheLocalFilePaths() = runBlocking {
        val a = seededA()
        val b = phone("b")
        val personId = personOf(a)
        a.dao.putDocument(document("doc-1", personId).entity())
        tick()
        a.repository.markExtracting("doc-1")
        import(b, export(a))
        // B has its own copy of the file, at its own path.
        b.database.openHelper.writableDatabase.execSQL("UPDATE documents SET originalLocalPath = '/b/doc-1.pdf', searchablePdfPath = '/b/doc-1-searchable.pdf' WHERE id = 'doc-1'")

        tick()
        a.repository.markExtractionFailed("doc-1", "transient_network")
        tick()
        a.repository.updateSearchablePdf("doc-1", "/a/doc-1-searchable.pdf", "text from A")
        import(b, export(a))

        assertEquals("/b/doc-1.pdf", b.documentColumn("doc-1", "originalLocalPath"))
        assertEquals("/b/doc-1-searchable.pdf", b.documentColumn("doc-1", "searchablePdfPath"))
        // The rest of the row did arrive.
        assertEquals("text from A", b.documentColumn("doc-1", "ocrText"))
        assertEquals("/a/doc-1.pdf", a.documentColumn("doc-1", "originalLocalPath"))
    }

    @Test fun anUndeliveredBundleLosesNothingBecauseTheNextExportRepeatsItsRows() = runBlocking {
        val a = seededA()
        val c = phone("c")
        val personId = personOf(a)
        allergy(a, "allergy-1", "Substance one", personId)
        export(a) // exported, never delivered
        allergy(a, "allergy-2", "Substance two", personId)
        contact(a, "contact-1", "Contact one", personId)
        export(a) // exported, never delivered either
        allergy(a, "allergy-1", "Substance one, edited", personId)
        val delivered = export(a)

        val summary = import(c, delivered)

        assertTrue(summary.applied > 0)
        assertEquals(a.state(), c.state())
        assertTrue(c.parked().isEmpty())
        assertEquals(a.ownRows(), c.scalar("SELECT COUNT(*) FROM change_log WHERE deviceId = 'a'"))
    }
}
