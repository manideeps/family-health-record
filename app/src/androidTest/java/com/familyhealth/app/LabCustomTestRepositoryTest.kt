package com.familyhealth.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.local.entity
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.logic.LabAliasResolver
import com.familyhealth.app.domain.logic.LabTrends
import com.familyhealth.app.domain.model.*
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
 * User additions to the lab catalog (spec 5.4): a custom test joins the catalog every lab read uses, so aliases, result
 * normalization and trends treat it like a built-in test; it cannot be removed while a live result or alias uses it; and it
 * travels between phones as an ordinary synced row.
 */
@RunWith(AndroidJUnit4::class)
class LabCustomTestRepositoryTest {
    private lateinit var context: Context
    private val clock: Clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC)
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val phones = mutableListOf<Phone>()
    private val files = mutableListOf<File>()

    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("labcustom-$phone-$name", mode)
    }

    private inner class Phone(val id: String) {
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        val repository = RoomHealthRepository(
            context, database, "device-$id", "Device $id", syncStateStore = SyncStateStore(PhoneContext(context, id)), clock = clock,
        )
        val dao get() = database.healthDao()
        suspend fun state() = repository.healthState.first()
        suspend fun personId() = state().people.first().id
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
        context.getSharedPreferences("labcustom-$id-sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun phone(id: String) = Phone(id).also { phones += it; it.repository.initialize() }

    private fun zinc(name: String = "Zinc") = LabCustomTest("ZINC", name, canonicalUnit = "ug/dL", audit = audit)

    private fun alias(id: String, text: String, code: String) = LabTestAlias(id, aliasText = text, code = code, audit = audit)

    private suspend fun result(phone: Phone, id: String, value: Double, date: String, code: String = "ZINC"): LabResult {
        val personId = phone.personId()
        val report = LabReport("report-$id", personId, "document-$id", sampleDate = date, audit = audit)
        val row = LabResult(
            id, report.id, personId, code, valueNumber = value, unitAsPrinted = "ug/dL", referenceLow = 60.0, referenceHigh = 120.0,
            sampleDate = date, verified = true, audit = audit,
        )
        phone.repository.upsertLabReport(report, listOf(row))
        return row
    }

    private suspend fun refusal(block: suspend () -> Unit): String {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("expected a refusal, got $error", error is IllegalArgumentException)
        return error?.message.orEmpty()
    }

    private suspend fun syncAcross(from: Phone, to: Phone) {
        val passphrase = "family sync passphrase".toCharArray()
        val file = File(context.cacheDir, "labcustom-${files.size}.fhsync").also { files += it }
        from.repository.exportSyncBundle(passphrase.copyOf(), file)
        to.repository.importSyncBundle(file, passphrase.copyOf())
    }

    @Test fun aCustomTestJoinsTheCatalogAndTakesAnAliasLikeABuiltInOne() = runBlocking {
        val a = phone("a")
        val builtInCount = a.state().labCatalog.size
        assertTrue("an alias to an unknown code is refused", refusal { a.repository.upsertLabTestAlias(alias("alias-zinc", "Serum Zn", "ZINC")) }.contains("Unknown catalog code"))

        a.repository.upsertLabCustomTest(zinc(), isNew = true)
        a.repository.upsertLabTestAlias(alias("alias-zinc", "Serum Zn", "zinc"))

        val state = a.state()
        assertEquals(builtInCount + 1, state.labCatalog.size)
        val entry = state.labCatalog.single { it.code == "ZINC" }
        assertEquals("Zinc", entry.displayName)
        assertEquals("ug/dL", entry.canonicalUnit)
        assertTrue(entry.chartable)
        assertEquals(listOf("ZINC"), state.labCustomTests.map { it.code })
        assertEquals("ZINC", state.labTestAliases.single().code)
        // The name resolver (review mapping) finds it by its name and by the alias.
        assertEquals("ZINC", LabAliasResolver.resolveCode("Zinc", state.labCatalog, state.labTestAliases))
        assertEquals("ZINC", LabAliasResolver.resolveCode("Serum Zn", state.labCatalog, state.labTestAliases))
        assertTrue(LabAliasResolver.isMapped("Serum Zn", "Serum Zn", state.labCatalog, state.labTestAliases))
        // A built-in test is untouched.
        assertEquals("Haemoglobin", state.labCatalog.single { it.code == "HB" }.displayName)
    }

    @Test fun aResultOfACustomTestIsNormalizedFlaggedAndChartedLikeABuiltInOne() = runBlocking {
        val a = phone("a")
        a.repository.upsertLabCustomTest(zinc(), isNew = true)
        result(a, "result-1", 70.0, "2026-06-01")
        result(a, "result-2", 150.0, "2026-09-01")

        val state = a.state()
        val stored = state.recentLabs.associateBy { it.id }
        assertEquals(LabFlag.NORMAL, stored.getValue("result-1").flag)
        assertEquals(LabFlag.HIGH, stored.getValue("result-2").flag)
        assertEquals(70.0, stored.getValue("result-1").valueCanonical!!, 0.0)
        assertEquals("ug/dL", stored.getValue("result-1").unitCanonical)
        val series = LabTrends.series(state.recentLabs, a.personId(), state.labCatalog).single { it.code == "ZINC" }
        assertEquals("Zinc", series.name)
        assertEquals("ug/dL", series.unit)
        assertEquals(listOf(70.0, 150.0), series.points.map { it.value })
    }

    @Test fun aTextTestIsInTheCatalogButNeverCharted() = runBlocking {
        val a = phone("a")
        a.repository.upsertLabCustomTest(LabCustomTest("HPYLORI", "H. pylori", valueType = LabValueType.TEXT, audit = audit), isNew = true)

        val entry = a.state().labCatalog.single { it.code == "HPYLORI" }
        assertEquals(LabValueType.TEXT, entry.valueType)
        assertFalse(entry.chartable)
        assertNull(entry.canonicalUnit)
    }

    @Test fun theRulesApplyOnTheWayIn() = runBlocking {
        val a = phone("a")
        assertTrue(refusal { a.repository.upsertLabCustomTest(zinc().copy(code = "HB"), isNew = true) }.contains("built-in"))
        assertTrue(refusal { a.repository.upsertLabCustomTest(zinc().copy(code = "RA_PROFILE"), isNew = true) }.contains("built-in"))
        assertTrue(refusal { a.repository.upsertLabCustomTest(zinc().copy(canonicalUnit = null), isNew = true) }.contains("unit is required"))
        assertTrue(refusal { a.repository.upsertLabCustomTest(zinc().copy(displayName = "Haemoglobin", code = "ZN"), isNew = true) }.contains("built-in"))
        a.repository.upsertLabCustomTest(zinc(), isNew = true)
        assertTrue(refusal { a.repository.upsertLabCustomTest(zinc("Other"), isNew = true) }.contains("already exists"))
        assertEquals(1, a.state().labCustomTests.size)
        // Editing keeps one row and its creation time.
        a.repository.upsertLabCustomTest(zinc("Zinc, serum"), isNew = false)
        assertEquals(listOf("Zinc, serum"), a.state().labCustomTests.map { it.displayName })
    }

    @Test fun aTestUsedByAResultOrAnAliasCannotBeRemovedAndAFreeOneCan() = runBlocking {
        val a = phone("a")
        a.repository.upsertLabCustomTest(zinc(), isNew = true)
        a.repository.upsertLabCustomTest(LabCustomTest("COPPER", "Copper", canonicalUnit = "ug/dL", audit = audit), isNew = true)
        result(a, "result-1", 70.0, "2026-06-01")
        a.repository.upsertLabTestAlias(alias("alias-cu", "Serum Cu", "COPPER"))

        assertTrue(refusal { a.repository.softDeleteLabCustomTest("ZINC") }.contains("1 lab result"))
        assertTrue(refusal { a.repository.softDeleteLabCustomTest("COPPER") }.contains("1 alias"))
        assertEquals(listOf("COPPER", "ZINC"), a.state().labCustomTests.map { it.code })
        assertEquals(1, a.dao.changesForEntity("LabCustomTest", "ZINC").size)

        // Once the alias is removed the test can go; the result keeps ZINC in use.
        a.repository.softDeleteLabTestAlias("alias-cu")
        a.repository.softDeleteLabCustomTest("COPPER")
        assertEquals(listOf("ZINC"), a.state().labCustomTests.map { it.code })
        assertNull(a.state().labCatalog.firstOrNull { it.code == "COPPER" })
        assertTrue(a.dao.changesForEntity("LabCustomTest", "COPPER").first().operation == "DELETE")
        assertTrue(refusal { a.repository.softDeleteLabCustomTest("COPPER") }.contains("already removed"))

        // A removed code can be added again: the row comes back live.
        a.repository.upsertLabCustomTest(LabCustomTest("COPPER", "Copper, serum", canonicalUnit = "ug/dL", audit = audit), isNew = true)
        assertEquals(listOf("COPPER", "ZINC"), a.state().labCustomTests.map { it.code })
        assertNull(a.dao.labCustomTestIncludingDeleted("COPPER")?.audit?.deletedAt)
    }

    @Test fun anAddedTestAndItsRemovalReachTheOtherPhone() = runBlocking {
        val a = phone("a")
        val b = phone("b")
        a.repository.upsertLabCustomTest(zinc(), isNew = true)
        a.repository.upsertLabTestAlias(alias("alias-zinc", "Serum Zn", "ZINC"))
        result(a, "result-1", 70.0, "2026-06-01")
        syncAcross(a, b)

        val onB = b.state()
        assertEquals(listOf("ZINC"), onB.labCustomTests.map { it.code })
        assertTrue(onB.labCatalog.any { it.code == "ZINC" })
        assertEquals("ZINC", LabAliasResolver.resolveCode("Serum Zn", onB.labCatalog, onB.labTestAliases))
        // B charts A's result with the test A added.
        val series = LabTrends.series(onB.recentLabs, a.personId(), onB.labCatalog)
        assertEquals(listOf("ZINC"), series.map { it.code })
        // The same row, version included, on both phones.
        assertEquals(a.dao.labCustomTestIncludingDeleted("ZINC"), b.dao.labCustomTestIncludingDeleted("ZINC"))

        // A cannot remove it while the result is there; after the alias and the result go, the removal travels.
        a.repository.softDeleteLabTestAlias("alias-zinc")
        assertTrue(refusal { a.repository.softDeleteLabCustomTest("ZINC") }.contains("1 lab result"))
        // There is no result-removal call yet; a removed result is a soft-deleted row.
        val stored = checkNotNull(a.dao.labResult("result-1")).domain()
        a.dao.putLabResults(listOf(stored.copy(audit = stored.audit.copy(deletedAt = 5L)).entity()))
        a.repository.softDeleteLabCustomTest("ZINC")
        syncAcross(a, b)
        assertTrue(b.state().labCustomTests.isEmpty())
        assertNull(b.state().labCatalog.firstOrNull { it.code == "ZINC" })
        assertEquals(a.dao.labCustomTestIncludingDeleted("ZINC"), b.dao.labCustomTestIncludingDeleted("ZINC"))
    }

    @Test fun twoPhonesAddingTheSameCodeEndOnOneRow() = runBlocking {
        val a = phone("a")
        val b = phone("b")
        a.repository.upsertLabCustomTest(zinc("Zinc from A"), isNew = true)
        b.repository.upsertLabCustomTest(zinc("Zinc from B"), isNew = true)

        syncAcross(a, b)
        syncAcross(b, a)

        val rowOnA = a.dao.labCustomTestIncludingDeleted("ZINC")
        val rowOnB = b.dao.labCustomTestIncludingDeleted("ZINC")
        assertEquals(rowOnA, rowOnB)
        assertEquals(1, a.state().labCustomTests.size)
        assertEquals(1, b.state().labCustomTests.size)
        assertEquals(a.state().labCustomTests.single().displayName, b.state().labCustomTests.single().displayName)
    }
}
