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
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * User additions to the medicine catalog (spec 6.3 "add to catalog"): keyed by id because brand names are not unique, validated
 * on the way in, soft-deleted, synced as an ordinary row, and sent to the extraction as brand-to-salt hints. Saving one never
 * touches a saved medicine.
 */
@RunWith(AndroidJUnit4::class)
class MedicineCatalogRepositoryTest {
    private lateinit var context: Context
    private val clock: Clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC)
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val phones = mutableListOf<Phone>()
    private val files = mutableListOf<File>()

    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("medcatalog-$phone-$name", mode)
    }

    private inner class Phone(val id: String) {
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        val repository = RoomHealthRepository(
            context, database, "device-$id", "Device $id", syncStateStore = SyncStateStore(PhoneContext(context, id)), clock = clock,
        )
        val dao get() = database.healthDao()
        suspend fun state() = repository.healthState.first()
    }

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        forgetCursors()
    }

    @After fun close() {
        phones.forEach { it.database.close() }
        files.forEach { it.delete() }
        forgetCursors()
    }

    private fun forgetCursors() = listOf("a", "b").forEach { id ->
        context.getSharedPreferences("medcatalog-$id-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun phone(id: String) = Phone(id).also { phones += it; it.repository.initialize() }

    private fun entry(brand: String, salt: String, id: String = "", form: String? = null) =
        MedicineCatalogEntry(id, brand, "", salt, form, audit = audit)

    private suspend fun refusal(block: suspend () -> Unit): String {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("expected a refusal, got $error", error is IllegalArgumentException)
        return error?.message.orEmpty()
    }

    private suspend fun syncAcross(from: Phone, to: Phone) {
        val passphrase = "family sync passphrase".toCharArray()
        val file = File(context.cacheDir, "medcatalog-${files.size}.fhsync").also { files += it }
        from.repository.exportSyncBundle(passphrase.copyOf(), file)
        to.repository.importSyncBundle(file, passphrase.copyOf())
    }

    @Test fun anAddedEntryIsPreparedStoredAndLoggedOnceUnderAGeneratedId() = runBlocking {
        val a = phone("a")
        a.repository.upsertMedicineCatalogEntry(entry("  Tab. Zorbex mg ", "  zorbexine ", form = " tablet "))

        val stored = a.state().medicineCatalogCustom.single()
        assertTrue(stored.id.isNotBlank())
        assertEquals("Tab. Zorbex mg", stored.brand)
        assertEquals("zorbex", stored.brandKey)
        assertEquals("zorbexine", stored.salt)
        assertEquals("tablet", stored.form)
        assertNull(stored.audit.deletedAt)
        assertTrue(stored.audit.hlc > 0)
        assertEquals(listOf("UPSERT"), a.dao.changesForEntity("MedicineCatalogEntry", stored.id).map { it.operation })
    }

    @Test fun theRulesApplyOnTheWayInAndNothingIsWritten() = runBlocking {
        val a = phone("a")
        assertEquals("A salt is required.", refusal { a.repository.upsertMedicineCatalogEntry(entry("Zorbex", "  ")) })
        assertEquals("A brand name is required.", refusal { a.repository.upsertMedicineCatalogEntry(entry("   ", "zorbexine")) })
        refusal { a.repository.upsertMedicineCatalogEntry(entry("x".repeat(500), "zorbexine")) }
        assertTrue(a.state().medicineCatalogCustom.isEmpty())
        assertTrue(a.dao.pageMedicineCatalogCustom("", 10).isEmpty())
    }

    @Test fun brandNamesAreNotUniqueSoTwoEntriesCanShareOne() = runBlocking {
        val a = phone("a")
        a.repository.upsertMedicineCatalogEntry(entry("Zorbex", "zorbexine"))
        a.repository.upsertMedicineCatalogEntry(entry("Zorbex", "other salt"))

        val rows = a.state().medicineCatalogCustom
        assertEquals(2, rows.size)
        assertEquals(1, rows.map { it.brandKey }.toSet().size)
        assertEquals(2, rows.map { it.id }.toSet().size)
    }

    @Test fun anEditKeepsTheCreationTimeAndARemovedEntryCanBeSavedAgain() = runBlocking {
        val a = phone("a")
        a.repository.upsertMedicineCatalogEntry(entry("Zorbex", "zorbexine"))
        val first = a.state().medicineCatalogCustom.single()

        a.repository.upsertMedicineCatalogEntry(first.copy(salt = "zorbexine hydrochloride"))
        val edited = a.state().medicineCatalogCustom.single()
        assertEquals(first.id, edited.id)
        assertEquals(first.audit.createdAt, edited.audit.createdAt)
        assertEquals("zorbexine hydrochloride", edited.salt)
        assertTrue(edited.audit.hlc > first.audit.hlc)

        a.repository.softDeleteMedicineCatalogEntry(first.id)
        assertTrue(a.state().medicineCatalogCustom.isEmpty())
        assertNotNull(a.dao.medicineCatalogCustomIncludingDeleted(first.id)?.audit?.deletedAt)
        assertEquals("Medicine catalog entry is already removed", refusal { a.repository.softDeleteMedicineCatalogEntry(first.id) })
        assertTrue(refusal { a.repository.softDeleteMedicineCatalogEntry("nope") }.contains("Unknown"))
        // Newest first.
        assertEquals(listOf("DELETE", "UPSERT", "UPSERT"), a.dao.changesForEntity("MedicineCatalogEntry", first.id).map { it.operation })

        a.repository.upsertMedicineCatalogEntry(edited)
        assertEquals(listOf(first.id), a.state().medicineCatalogCustom.map { it.id })
    }

    @Test fun savingOrRemovingAnEntryNeverChangesASavedMedicine() = runBlocking {
        val a = phone("a")
        val medicine = Medicine("med-1", "Zorbex", "kept salt", "10 mg", MedicineForm.TABLET, "tablet", audit = audit)
        a.repository.upsertMedicine(medicine)
        val before = a.dao.medicine("med-1")

        a.repository.upsertMedicineCatalogEntry(entry("Zorbex", "zorbexine"))
        val id = a.state().medicineCatalogCustom.single().id
        a.repository.softDeleteMedicineCatalogEntry(id)

        assertEquals(before, a.dao.medicine("med-1"))
        assertEquals("kept salt", a.state().medicines.single { it.id == "med-1" }.salt)
    }

    @Test fun anAddedEntryAndItsRemovalReachTheOtherPhone() = runBlocking {
        val a = phone("a")
        val b = phone("b")
        a.repository.upsertMedicineCatalogEntry(entry("Zorbex", "zorbexine"))
        a.repository.upsertMedicineCatalogEntry(entry("Gone", "x"))
        val gone = a.state().medicineCatalogCustom.single { it.brand == "Gone" }
        syncAcross(a, b)

        assertEquals(setOf("Zorbex", "Gone"), b.state().medicineCatalogCustom.map { it.brand }.toSet())
        assertEquals(a.dao.medicineCatalogCustomIncludingDeleted(gone.id), b.dao.medicineCatalogCustomIncludingDeleted(gone.id))

        a.repository.softDeleteMedicineCatalogEntry(gone.id)
        syncAcross(a, b)
        assertEquals(listOf("Zorbex"), b.state().medicineCatalogCustom.map { it.brand })
        assertEquals(a.dao.medicineCatalogCustomIncludingDeleted(gone.id), b.dao.medicineCatalogCustomIncludingDeleted(gone.id))
    }

    @Test fun theExtractionJobCarriesTheOwnEntriesAsHints() = runBlocking {
        val a = phone("a")
        a.repository.upsertMedicineCatalogEntry(entry("Zorbex", "zorbexine"))
        a.repository.upsertMedicineCatalogEntry(entry("Gone", "x"))
        a.repository.softDeleteMedicineCatalogEntry(a.state().medicineCatalogCustom.single { it.brand == "Gone" }.id)
        val person = a.state().people.first()
        val document = (a.repository.importDocument(
            DocumentImport(
                person.id, DocumentType.PRESCRIPTION, "Hint record", "2026-09-16", source = DocumentSource.FILE_PICKER,
                isBackfill = false, originalMimeType = "application/pdf", originalBytes = testPdf("hints ${System.nanoTime()}"),
            ),
        ) as DocumentImportResult.Imported).document

        val job = checkNotNull(a.repository.loadExtractionJob(document.id))
        assertEquals(listOf("Zorbex"), job.customMedicines.map { it.brand })
        assertEquals("zorbexine", job.customMedicines.single().salt)
    }
}
