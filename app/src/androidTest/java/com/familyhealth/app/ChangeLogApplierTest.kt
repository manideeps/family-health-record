package com.familyhealth.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDao
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.asJson
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.ApplyOutcome
import com.familyhealth.app.data.sync.ChangeLogApplier
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.sync.SyncChangeRecord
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
 * Sync stage S0a: the change-log applier must cover every change the repository logs. Each test applies remote
 * change rows to a real (in-memory SQLCipher) Room database and reads the stored result back.
 */
@RunWith(AndroidJUnit4::class)
class ChangeLogApplierTest {
    private lateinit var context: Context
    private lateinit var database: HealthDatabase
    private lateinit var dao: HealthDao
    private lateinit var applier: ChangeLogApplier
    private val remote = AuditStamp(10L, 10L, "remote-device", "Remote Phone")
    private val bundles = mutableListOf<File>()

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        clearSyncCursors()
        database = TestDatabases.inMemory(context).build()
        dao = database.healthDao()
        applier = ChangeLogApplier(dao)
    }

    @After fun close() {
        database.close()
        bundles.forEach { it.delete() }
        clearSyncCursors()
    }

    private fun clearSyncCursors() {
        context.getSharedPreferences("sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun change(
        type: String,
        id: String,
        operation: String,
        json: String,
        at: Long = 5_000L,
        deviceId: String = "remote-device",
        deviceName: String = "Remote Phone",
    ) = SyncChangeRecord(
        sequence = 1L, deviceId = deviceId, deviceDisplayName = deviceName, entityType = type, entityId = id,
        operation = operation, fieldPatchJson = json, at = at, lamport = at,
    )

    private suspend fun upsert(type: String, id: String, json: String) =
        applier.apply(change(type, id, "UPSERT", json, at = 100L))

    private data class RawAudit(val updatedAt: Long, val updatedBy: String, val updatedByName: String, val deletedAt: Long?)

    /** Reads the audit columns straight from the table, so soft-deleted rows (which the DAO lookups hide) are visible. */
    private fun rawAudit(table: String, id: String): RawAudit? =
        database.openHelper.readableDatabase
            .query("SELECT updatedAt, updatedBy, updatedByName, deletedAt FROM $table WHERE id = ?", arrayOf<Any?>(id))
            .use { cursor ->
                if (!cursor.moveToFirst()) null
                else RawAudit(cursor.getLong(0), cursor.getString(1), cursor.getString(2), if (cursor.isNull(3)) null else cursor.getLong(3))
            }

    private fun rawVersion(table: String, id: String): Pair<Long, String>? =
        database.openHelper.readableDatabase
            .query("SELECT hlc, hlcDevice FROM $table WHERE id = ?", arrayOf<Any?>(id))
            .use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) to cursor.getString(1) else null }

    private fun changeAt(
        type: String,
        id: String,
        operation: String,
        json: String,
        lamport: Long,
        deviceId: String,
    ) = SyncChangeRecord(
        sequence = 1L, deviceId = deviceId, deviceDisplayName = deviceId, entityType = type, entityId = id,
        operation = operation, fieldPatchJson = json, at = lamport - 7, lamport = lamport,
    )

    // One stored record per entity type, and how to find it again through the DAO.
    private class Case(val type: String, val id: String, val json: String, val stored: suspend HealthDao.() -> Boolean)

    private fun cases(): List<Case> = listOf(
        Case("Person", "person-1", Person("person-1", "Test Person", dateOfBirth = "1990-01-01", colorArgb = 1L, audit = remote).asJson()) { person("person-1") != null },
        Case("Allergy", "allergy-1", Allergy("allergy-1", "person-1", "Test substance", audit = remote).asJson()) { allergy("allergy-1") != null },
        Case("Condition", "condition-1", HealthCondition("condition-1", "person-1", "Test condition", audit = remote).asJson()) { condition("condition-1") != null },
        Case("HealthEvent", "event-1", HealthEvent("event-1", "person-1", "Test event", HealthEventType.OTHER, "2026-01-01", audit = remote).asJson()) { healthEvent("event-1") != null },
        Case("Document", "doc-1", docFixture("doc-1").asJson()) { document("doc-1") != null },
        Case("DocumentPage", "page-1", pageFixture("page-1", "doc-1", 0).asJson()) { allDocumentPages().any { it.id == "page-1" } },
        Case("Extraction", "extraction-1", extractionFixture("extraction-1", ExtractionStatus.DRAFT).asJson()) { extraction("extraction-1") != null },
        Case("Doctor", "doctor-1", Doctor("doctor-1", "Test Doctor", audit = remote).asJson()) { doctor("doctor-1") != null },
        Case("Facility", "facility-1", Facility("facility-1", "Test Facility", FacilityType.CLINIC, audit = remote).asJson()) { facility("facility-1") != null },
        Case("Visit", "visit-1", Visit("visit-1", "person-1", date = "2026-01-02", audit = remote).asJson()) { visit("visit-1") != null },
        Case("Appointment", "appointment-1", Appointment("appointment-1", "person-1", date = "2026-02-01", audit = remote).asJson()) { appointment("appointment-1") != null },
        Case("MedicalOrder", "order-1", MedicalOrder("order-1", "appointment-1", "person-1", OrderKind.NOTE, freeText = "Bring reports", audit = remote).asJson()) { order("order-1") != null },
        Case("StandingOrder", "standing-1", StandingOrder("standing-1", "person-1", "plan-1", freeText = "Repeat test", everyDays = 90, suggestedEveryDays = 90, audit = remote).asJson()) { standingOrder("standing-1") != null },
        Case("LabReport", "report-1", LabReport("report-1", "person-1", "doc-1", sampleDate = "2026-01-03", audit = remote).asJson()) { labReports().any { it.id == "report-1" } },
        Case("LabResult", "result-1", LabResult("result-1", "report-1", "person-1", "HB", valueNumber = 12.0, sampleDate = "2026-01-03", audit = remote).asJson()) { labResults().any { it.id == "result-1" } },
        Case("Medicine", "medicine-1", Medicine("medicine-1", salt = "Test salt", strength = "5 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = remote).asJson()) { medicine("medicine-1") != null },
        Case("Prescription", "prescription-1", Prescription("prescription-1", "person-1", documentId = "doc-1", date = "2026-01-04", audit = remote).asJson()) { prescriptions().any { it.id == "prescription-1" } },
        Case("PrescriptionItem", "item-1", PrescriptionItem("item-1", "prescription-1", nameAsWritten = "Test medicine", audit = remote).asJson()) { prescriptionItems().any { it.id == "item-1" } },
        Case(
            "MedicationPlan", "plan-1",
            MedicationPlan("plan-1", "person-1", medicineId = "medicine-1", label = "Test plan", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = "2026-01-05", audit = remote).asJson(),
        ) { medicationPlan("plan-1") != null },
        Case("InventoryItem", "stock-1", InventoryItem("stock-1", "person-1", "medicine-1", unit = InventoryUnit.TABLET, quantityOnHand = 10.0, packSize = 10.0, audit = remote).asJson()) { inventoryItem("stock-1") != null },
        Case("Vital", "vital-1", Vital("vital-1", "person-1", at = 1_000L, type = VitalType.WEIGHT, value1 = 60.0, unit = "kg", audit = remote).asJson()) { vitals().any { it.id == "vital-1" } },
        Case("SymptomEntry", "symptom-1", symptomFixture("symptom-1", "2026-10-15").asJson()) { symptoms().any { it.id == "symptom-1" } },
        Case("MedicationSideEffect", "effect-1", MedicationSideEffect("effect-1", "plan-1", "person-1", loggedAt = 1_000L, text = "Test note", audit = remote).asJson()) { medicationSideEffects().any { it.id == "effect-1" } },
        Case("FeverEpisode", "fever-1", FeverEpisode("fever-1", "person-1", startedAt = 1_000L, audit = remote).asJson()) { feverEpisode("fever-1") != null },
        Case("FeverReading", "reading-1", FeverReading("reading-1", "fever-1", "person-1", at = 2_000L, temperature = 38.5, unit = TemperatureUnit.CELSIUS, audit = remote).asJson()) { feverReadings().any { it.id == "reading-1" } },
        Case("Immunization", "vaccine-1", Immunization("vaccine-1", "person-1", code = "BCG", doseNumber = 1, dueDate = "2026-01-06", status = ImmunizationStatus.DUE, audit = remote).asJson()) { immunization("vaccine-1") != null },
        Case("Bill", "bill-1", Bill("bill-1", "person-1", "doc-1", date = "2026-01-07", amount = 100.0, category = BillCategory.OTHER, audit = remote).asJson()) { bill("bill-1") != null },
        Case("BillLineItem", "line-1", BillLineItem("line-1", "bill-1", 0, "Test line", amount = 100.0, audit = remote).asJson()) { billLineItems().any { it.id == "line-1" } },
        Case("EmergencyCardSettings", "person-1", EmergencyCardSettings("person-1", audit = remote).asJson()) { emergencyCard("person-1") != null },
        Case("EmergencyContact", "contact-1", EmergencyContact("contact-1", "person-1", "Test Contact", "000", audit = remote).asJson()) { emergencyContact("contact-1") != null },
        Case("Reminder", "reminder-1", reminderFixture("reminder-1", ReminderState.SCHEDULED).asJson()) { reminder("reminder-1") != null },
        Case("LabTestAlias", "alias-1", LabTestAlias("alias-1", aliasText = "Test alias", code = "HB", audit = remote).asJson()) { labTestAlias("alias-1") != null },
        Case("LabCustomTest", "ZINC", LabCustomTest("ZINC", "Zinc", canonicalUnit = "ug/dL", audit = remote).asJson()) { labCustomTests().any { it.code == "ZINC" } },
        Case("MedicineCatalogEntry", "catalog-1", MedicineCatalogEntry("catalog-1", "Zorbex", "zorbex", "zorbexine", audit = remote).asJson()) { medicineCatalogCustom().any { it.id == "catalog-1" } },
        Case(
            "DoseEvent", "dose-1",
            DoseEvent("dose-1", "plan-1", "person-1", scheduledAt = null, loggedAt = 1_000L, action = DoseAction.TAKEN, amount = 1.0,
                loggedByDeviceId = "remote-device", loggedByUser = "Test", idempotencyKey = "dose:test:1").asJson(),
        ) { doseEvent("dose-1") != null },
        Case(
            "InventoryEvent", "event-stock-1",
            InventoryEvent("event-stock-1", "stock-1", at = 1_000L, delta = 5.0, reason = InventoryEventReason.REFILL).asJson(),
        ) { inventoryEvents().any { it.id == "event-stock-1" } },
    )

    private fun docFixture(id: String, status: DocumentStatus = DocumentStatus.CAPTURED) = HealthDocument(
        id = id, personId = "person-1", type = DocumentType.OTHER, title = "Test document", documentDate = "2026-01-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = status, contentHash = "hash-$id", pageCount = 1,
        originalMimeType = "application/pdf", originalLocalPath = "/remote/$id.pdf", audit = remote,
    )

    private fun pageFixture(id: String, documentId: String, index: Int, rotation: Int = 0) =
        DocumentPage(id, documentId, index, localPath = "/remote/$documentId/$id.png", width = 595, height = 842, rotation = rotation, audit = remote)

    private fun extractionFixture(id: String, status: ExtractionStatus) = Extraction(
        id = id, documentId = "doc-1", model = "test-model", promptVersion = "v1", runAt = 1_000L, rawJson = "{}", status = status, audit = remote,
    )

    private fun symptomFixture(id: String, date: String) = SymptomEntry(
        id = id, personId = "person-1", date = date, painScore = 3.0, morningStiffnessMinutes = 20, fatigue = 2.0, patientGlobal = 4.0, audit = remote,
    )

    private fun reminderFixture(id: String, state: ReminderState) = Reminder(
        id = id, personId = "person-1", kind = ReminderKind.DOSE, refId = "plan-1", fireAt = 1_000L, state = state, message = "Test", audit = remote,
    )

    @Test fun everyLoggedRecordTypeUpsertsAndIsStored() = runBlocking {
        for (case in cases()) {
            assertFalse("${case.type} should not exist before the change", case.stored(dao))
            assertEquals("${case.type} UPSERT", ApplyOutcome.Applied, upsert(case.type, case.id, case.json))
            assertTrue("${case.type} should be stored after UPSERT", case.stored(dao))
        }
    }

    @Test fun symptomsApplyUnderTheNameTheRepositoryLogsAndTheOldName() = runBlocking {
        assertEquals(ApplyOutcome.Applied, upsert("SymptomEntry", "symptom-1", symptomFixture("symptom-1", "2026-10-15").asJson()))
        assertEquals(ApplyOutcome.Applied, upsert("Symptom", "symptom-2", symptomFixture("symptom-2", "2026-10-16").copy(painScore = 7.0).asJson()))

        val stored = dao.symptoms().associateBy { it.id }
        assertEquals(3.0, stored.getValue("symptom-1").painScore, 0.0)
        assertEquals(7.0, stored.getValue("symptom-2").painScore, 0.0)
        // The merger asks localAudit/localHasRecord by the logged name, so both names must see the stored row.
        assertTrue(applier.localHasRecord("SymptomEntry", "symptom-1"))
        assertTrue(applier.localHasRecord("Symptom", "symptom-2"))
        assertEquals("remote-device", applier.localAudit("SymptomEntry", "symptom-1")?.updatedBy)
    }

    @Test fun documentPagesApplyAndAReplayReplacesTheRow() = runBlocking {
        assertEquals(ApplyOutcome.Applied, upsert("DocumentPage", "page-1", pageFixture("page-1", "doc-1", 0).asJson()))
        assertEquals(ApplyOutcome.Applied, upsert("DocumentPage", "page-2", pageFixture("page-2", "doc-1", 1, rotation = 90).asJson()))
        assertEquals(listOf("page-1", "page-2"), dao.documentPages("doc-1").map { it.id })
        assertEquals(90, dao.documentPages("doc-1").last().rotation)

        // A reorder or rotate logs the whole page again; the stored row is replaced, not duplicated.
        assertEquals(ApplyOutcome.Applied, upsert("DocumentPage", "page-2", pageFixture("page-2", "doc-1", 1, rotation = 180).asJson()))
        assertEquals(listOf(0, 180), dao.documentPages("doc-1").map { it.rotation })
        assertEquals("/remote/doc-1/page-1.png", dao.documentPages("doc-1").first().localPath)
        assertNotNull(applier.localAudit("DocumentPage", "page-1"))
        assertNull(applier.localAudit("DocumentPage", "page-unknown"))
    }

    @Test fun theLocalAuditOfASoftDeletedRecordShowsTheDeleteAndALaterDeleteReStampsIt() = runBlocking {
        upsert("Allergy", "allergy-1", Allergy("allergy-1", "person-1", "Test substance", audit = remote).asJson())
        applier.apply(change("Allergy", "allergy-1", "DELETE", "{\"deletedAt\":7777}", at = 7_777L, deviceId = "remote-2", deviceName = "Second Phone"))

        // The live-only getter hides the row; the audit the merge uses must not.
        assertNull(dao.allergy("allergy-1"))
        assertTrue(applier.localHasRecord("Allergy", "allergy-1"))
        val audit = checkNotNull(applier.localAudit("Allergy", "allergy-1"))
        assertEquals(7_777L, audit.deletedAt)
        assertEquals(7_777L, audit.updatedAt)
        assertEquals("remote-2", audit.updatedBy)

        // A newer delete finds the already-deleted row and replaces its stamp, instead of reporting it missing.
        assertEquals(
            ApplyOutcome.Applied,
            applier.apply(change("Allergy", "allergy-1", "DELETE", "{\"deletedAt\":9000}", at = 9_000L, deviceId = "remote-3", deviceName = "Third Phone")),
        )
        assertEquals(RawAudit(9_000L, "remote-3", "Third Phone", 9_000L), rawAudit("allergies", "allergy-1"))
    }

    @Test fun everyRecordTheRepositorySoftDeletesIsSoftDeletedHere() = runBlocking {
        val softDeleted = mapOf(
            "Person" to "people", "Allergy" to "allergies", "Condition" to "conditions", "HealthEvent" to "health_events",
            "Document" to "documents", "Extraction" to "extractions", "Doctor" to "doctors", "Facility" to "facilities",
            "LabTestAlias" to "lab_test_aliases", "EmergencyContact" to "emergency_contacts", "MedicineCatalogEntry" to "medicine_catalog_custom",
        )
        val byType = cases().associateBy { it.type }
        for ((type, table) in softDeleted) {
            val case = byType.getValue(type)
            assertEquals("$type UPSERT", ApplyOutcome.Applied, upsert(type, case.id, case.json))
            assertNull("$type is live before the DELETE", rawAudit(table, case.id)?.deletedAt)

            val outcome = applier.apply(change(type, case.id, "DELETE", "{\"deletedAt\":7777}", at = 7_777L, deviceId = "remote-2", deviceName = "Second Phone"))

            assertEquals("$type DELETE", ApplyOutcome.Applied, outcome)
            val audit = checkNotNull(rawAudit(table, case.id)) { "$type row must be kept (soft delete)" }
            assertEquals("$type deletedAt", 7_777L, audit.deletedAt)
            assertEquals("$type updatedAt", 7_777L, audit.updatedAt)
            assertEquals("$type updatedBy", "remote-2", audit.updatedBy)
            assertEquals("$type updatedByName", "Second Phone", audit.updatedByName)
        }
    }

    @Test fun aCustomLabTestIsKeyedByItsCodeAndASchema25StyleRemovalCarriesTheWholeRow() = runBlocking {
        val zinc = LabCustomTest("ZINC", "Zinc", canonicalUnit = "ug/dL", audit = remote)
        assertEquals(ApplyOutcome.Applied, upsert("LabCustomTest", "ZINC", zinc.asJson()))
        assertEquals("remote-device", applier.localAudit("LabCustomTest", "ZINC")?.updatedBy)
        assertTrue(applier.localHasRecord("LabCustomTest", "ZINC"))
        assertNull(applier.localAudit("LabCustomTest", "NOPE"))

        // A newer edit replaces the row (no second row, no unique-key clash).
        assertEquals(ApplyOutcome.Applied, applier.apply(change("LabCustomTest", "ZINC", "UPSERT", zinc.copy(displayName = "Zinc, serum").asJson(), at = 200L)))
        assertEquals(listOf("Zinc, serum"), dao.labCustomTests().map { it.displayName })

        // The removal logs the whole soft-deleted row (it has "code", not "id") and is applied as a full-row write.
        val removed = zinc.copy(displayName = "Zinc, serum", audit = remote.copy(deletedAt = 7_777L))
        assertEquals(ApplyOutcome.Applied, applier.apply(change("LabCustomTest", "ZINC", "DELETE", removed.asJson(), at = 7_777L, deviceId = "remote-2", deviceName = "Second Phone")))
        assertTrue(dao.labCustomTests().isEmpty())
        val stored = checkNotNull(dao.labCustomTestIncludingDeleted("ZINC"))
        assertEquals(7_777L, stored.audit.deletedAt)
        // The row's version is the removal change's own (lamport, device), whatever the JSON says.
        assertEquals(7_777L to "remote-2", stored.audit.hlc to stored.audit.hlcDevice)
        assertEquals("Zinc, serum", stored.displayName)

        // A bare removal ({"deletedAt"}) of another row is applied too, and one for a row that is not here is reported missing.
        upsert("LabCustomTest", "COPPER", LabCustomTest("COPPER", "Copper", canonicalUnit = "ug/dL", audit = remote).asJson())
        assertEquals(ApplyOutcome.Applied, applier.apply(change("LabCustomTest", "COPPER", "DELETE", "{\"deletedAt\":8000}", at = 8_000L)))
        assertEquals(8_000L, dao.labCustomTestIncludingDeleted("COPPER")?.audit?.deletedAt)
        assertEquals(ApplyOutcome.MissingLocal, applier.apply(change("LabCustomTest", "NOPE", "DELETE", "{\"deletedAt\":8000}")))
    }

    @Test fun aMedicineCatalogEntryIsKeyedByIdAndItsRemovalCarriesTheWholeRow() = runBlocking {
        val entry = MedicineCatalogEntry("catalog-1", "Zorbex", "zorbex", "zorbexine", audit = remote)
        assertEquals(ApplyOutcome.Applied, upsert("MedicineCatalogEntry", "catalog-1", entry.asJson()))
        // Brand names are not unique: a second entry with the same brand key is a second row, not a replacement.
        assertEquals(ApplyOutcome.Applied, upsert("MedicineCatalogEntry", "catalog-2", entry.copy(id = "catalog-2", salt = "other").asJson()))
        assertEquals(setOf("catalog-1", "catalog-2"), dao.medicineCatalogCustom().map { it.id }.toSet())
        assertEquals("remote-device", applier.localAudit("MedicineCatalogEntry", "catalog-1")?.updatedBy)
        assertTrue(applier.localHasRecord("MedicineCatalogEntry", "catalog-1"))
        assertNull(applier.localAudit("MedicineCatalogEntry", "nope"))

        val removed = entry.copy(audit = remote.copy(deletedAt = 7_777L))
        assertEquals(ApplyOutcome.Applied, applier.apply(change("MedicineCatalogEntry", "catalog-1", "DELETE", removed.asJson(), at = 7_777L, deviceId = "remote-2", deviceName = "Second Phone")))
        assertEquals(listOf("catalog-2"), dao.medicineCatalogCustom().map { it.id })
        val stored = checkNotNull(dao.medicineCatalogCustomIncludingDeleted("catalog-1"))
        assertEquals(7_777L, stored.audit.deletedAt)
        assertEquals(7_777L to "remote-2", stored.audit.hlc to stored.audit.hlcDevice)
        assertEquals("zorbexine", stored.salt)

        assertEquals(ApplyOutcome.MissingLocal, applier.apply(change("MedicineCatalogEntry", "nope", "DELETE", "{\"deletedAt\":8000}")))
    }

    @Test fun aNearDuplicateMergeSoftDeletesTheMergedDocument() = runBlocking {
        upsert("Document", "doc-merge", docFixture("doc-merge").asJson())

        val outcome = applier.apply(change("Document", "doc-merge", "DELETE", "{\"mergedInto\":\"doc-keep\"}", at = 4_321L))

        assertEquals(ApplyOutcome.Applied, outcome)
        assertNull(dao.document("doc-merge"))
        assertEquals(4_321L, rawAudit("documents", "doc-merge")?.deletedAt)
    }

    @Test fun anUndoneDoseIsHardDeleted() = runBlocking {
        val dose = cases().first { it.type == "DoseEvent" }
        upsert("DoseEvent", dose.id, dose.json)
        assertNotNull(dao.doseEvent("dose-1"))

        val outcome = applier.apply(change("DoseEvent", "dose-1", "DELETE", "{\"deletedAt\":9000,\"reason\":\"UNDO\"}", at = 9_000L))

        assertEquals(ApplyOutcome.Applied, outcome)
        assertNull(dao.doseEvent("dose-1"))
    }

    @Test fun aDeleteForATypeTheRepositoryNeverDeletesIsNotInvented() = runBlocking {
        val vital = cases().first { it.type == "Vital" }
        upsert("Vital", vital.id, vital.json)

        val outcome = applier.apply(change("Vital", "vital-1", "DELETE", "{\"deletedAt\":7777}"))

        assertEquals(ApplyOutcome.Unsupported, outcome)
        assertTrue(dao.vitals().any { it.id == "vital-1" })
    }

    @Test fun aDeleteForARecordThatIsNotHereIsReportedMissing() = runBlocking {
        assertEquals(ApplyOutcome.MissingLocal, applier.apply(change("Allergy", "nope", "DELETE", "{\"deletedAt\":7777}")))
        assertEquals(ApplyOutcome.MissingLocal, applier.apply(change("EmergencyContact", "nope", "DELETE", "{\"deletedAt\":7777}")))
        assertEquals(ApplyOutcome.MissingLocal, applier.apply(change("Document", "nope", "DELETE", "{\"mergedInto\":\"x\"}")))
    }

    @Test fun partialPatchesStampTheAuditFromTheChange() = runBlocking {
        upsert("Reminder", "reminder-1", reminderFixture("reminder-1", ReminderState.SCHEDULED).asJson())
        upsert("Document", "doc-1", docFixture("doc-1").asJson())
        upsert("Extraction", "extraction-1", extractionFixture("extraction-1", ExtractionStatus.ACCEPTED).asJson())

        assertEquals(
            ApplyOutcome.Applied,
            applier.apply(change("Reminder", "reminder-1", "UPSERT", "{\"state\":\"SNOOZED\",\"fireAt\":2500}", at = 6_000L, deviceId = "remote-2", deviceName = "Second Phone")),
        )
        val reminder = checkNotNull(dao.reminder("reminder-1")).let { it.state to it.fireAt }
        assertEquals(ReminderState.SNOOZED.name to 2_500L, reminder)
        assertEquals(RawAudit(6_000L, "remote-2", "Second Phone", null), rawAudit("reminders", "reminder-1"))

        assertEquals(ApplyOutcome.Applied, applier.apply(change("Document", "doc-1", "UPSERT", "{\"status\":\"FAILED\",\"errorCode\":\"transient_network\"}", at = 6_100L, deviceId = "remote-2", deviceName = "Second Phone")))
        assertEquals(ApplyOutcome.Applied, applier.apply(change("Document", "doc-1", "UPSERT", "{\"driveState\":\"UPLOADED\"}", at = 6_200L, deviceId = "remote-3", deviceName = "Third Phone")))
        assertEquals(ApplyOutcome.Applied, applier.apply(change("Document", "doc-1", "UPSERT", "{\"searchablePdfPath\":\"/remote/doc-1-searchable.pdf\",\"ocrTextChanged\":true}", at = 6_300L, deviceId = "remote-3", deviceName = "Third Phone")))
        val doc = checkNotNull(dao.document("doc-1"))
        assertEquals("FAILED", doc.status)
        assertEquals("transient_network", doc.lastErrorCode)
        assertEquals("UPLOADED", doc.driveState)
        // The searchable PDF path is a file on the phone that ran OCR: another phone's patch never sets it here.
        assertNull(doc.searchablePdfPath)
        assertEquals(RawAudit(6_300L, "remote-3", "Third Phone", null), rawAudit("documents", "doc-1"))

        assertEquals(ApplyOutcome.Applied, applier.apply(change("Extraction", "extraction-1", "UPSERT", "{\"status\":\"DRAFT\"}", at = 6_400L, deviceId = "remote-2", deviceName = "Second Phone")))
        assertEquals("DRAFT", dao.extraction("extraction-1")?.status)
        assertEquals(RawAudit(6_400L, "remote-2", "Second Phone", null), rawAudit("extractions", "extraction-1"))
    }

    @Test fun everyApplyStoresTheChangesVersionNotTheOneInThePatchJson() = runBlocking {
        // The JSON claims a version; the change's own (lamport, deviceId) is what must be stored.
        val lying = remote.copy(hlc = 999_999L, hlcDevice = "liar")
        val person = Person("person-1", "Test Person", dateOfBirth = "1990-01-01", colorArgb = 1L, audit = lying).asJson()
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("Person", "person-1", "UPSERT", person, lamport = 4_000L, deviceId = "remote-x")))
        assertEquals(4_000L to "remote-x", rawVersion("people", "person-1"))
        assertEquals(4_000L, applier.localAudit("Person", "person-1")?.hlc)
        assertEquals("remote-x", applier.localAudit("Person", "person-1")?.hlcDevice)

        // A soft delete is stamped too.
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("Person", "person-1", "DELETE", "{\"deletedAt\":5000}", lamport = 5_000L, deviceId = "remote-y")))
        assertEquals(5_000L to "remote-y", rawVersion("people", "person-1"))

        // A bare field patch (older builds) is stamped too.
        upsert("Document", "doc-1", docFixture("doc-1").asJson())
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("Document", "doc-1", "UPSERT", "{\"status\":\"FAILED\",\"errorCode\":\"x\"}", lamport = 6_000L, deviceId = "remote-z")))
        assertEquals(6_000L to "remote-z", rawVersion("documents", "doc-1"))
        upsert("Reminder", "reminder-1", reminderFixture("reminder-1", ReminderState.SCHEDULED).asJson())
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("Reminder", "reminder-1", "UPSERT", "{\"state\":\"DONE\"}", lamport = 7_000L, deviceId = "remote-z")))
        assertEquals(7_000L to "remote-z", rawVersion("reminders", "reminder-1"))
    }

    @Test fun aRemoteDocumentOrPageNeverOverwritesThePathsOfTheFilesOnThisPhone() = runBlocking {
        // This phone holds the document and its page with working local files.
        val local = docFixture("doc-1").copy(originalLocalPath = "/local/doc-1.pdf", searchablePdfPath = "/local/doc-1-searchable.pdf")
        upsert("Document", "doc-1", local.asJson())
        upsert("DocumentPage", "page-1", pageFixture("page-1", "doc-1", 0).copy(localPath = "/local/doc-1/page-1.png").asJson())

        // Another phone sends a newer full row of both, carrying its own paths.
        val fromRemote = docFixture("doc-1").copy(title = "Renamed on the other phone", originalLocalPath = "/remote/doc-1.pdf", searchablePdfPath = "/remote/searchable.pdf", ocrText = "remote text")
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("Document", "doc-1", "UPSERT", fromRemote.asJson(), lamport = 9_000L, deviceId = "remote-x")))
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("DocumentPage", "page-1", "UPSERT", pageFixture("page-1", "doc-1", 0).copy(rotation = 90, localPath = "/remote/page-1.png").asJson(), lamport = 9_001L, deviceId = "remote-x")))

        val doc = checkNotNull(dao.document("doc-1"))
        assertEquals("Renamed on the other phone", doc.title)
        assertEquals("remote text", doc.ocrText)
        assertEquals("/local/doc-1.pdf", doc.originalLocalPath)
        assertEquals("/local/doc-1-searchable.pdf", doc.searchablePdfPath)
        val page = dao.documentPages("doc-1").single()
        assertEquals(90, page.rotation)
        assertEquals("/local/doc-1/page-1.png", page.localPath)
    }

    @Test fun aDocumentOrPageThisPhoneDoesNotHaveKeepsWhatArrives() = runBlocking {
        val fromRemote = docFixture("doc-new").copy(originalLocalPath = "/remote/doc-new.pdf", searchablePdfPath = "/remote/doc-new-searchable.pdf")
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("Document", "doc-new", "UPSERT", fromRemote.asJson(), lamport = 9_000L, deviceId = "remote-x")))
        assertEquals(ApplyOutcome.Applied, applier.apply(changeAt("DocumentPage", "page-new", "UPSERT", pageFixture("page-new", "doc-new", 0).asJson(), lamport = 9_001L, deviceId = "remote-x")))

        val doc = checkNotNull(dao.document("doc-new"))
        assertEquals("/remote/doc-new.pdf", doc.originalLocalPath)
        assertEquals("/remote/doc-new-searchable.pdf", doc.searchablePdfPath)
        assertEquals("/remote/doc-new/page-new.png", dao.documentPages("doc-new").single().localPath)
    }

    @Test fun aPartialPatchForARecordThatIsNotHereIsReportedMissing() = runBlocking {
        // A bare reminder patch (schema 23 and older) is dropped, never parked: a past slot is never materialized here.
        assertEquals(ApplyOutcome.Dropped, applier.apply(change("Reminder", "nope", "UPSERT", "{\"state\":\"DONE\"}")))
        assertEquals(ApplyOutcome.MissingLocal, applier.apply(change("Document", "nope", "UPSERT", "{\"status\":\"CAPTURED\"}")))
        assertEquals(ApplyOutcome.MissingLocal, applier.apply(change("Extraction", "nope", "UPSERT", "{\"status\":\"DRAFT\"}")))
    }

    @Test fun aPatchWithAnUnknownValueIsUnsupportedNotAnImportFailure() = runBlocking {
        upsert("Reminder", "reminder-1", reminderFixture("reminder-1", ReminderState.SCHEDULED).asJson())

        val outcome = applier.apply(change("Reminder", "reminder-1", "UPSERT", "{\"state\":\"FROM_THE_FUTURE\"}"))

        assertEquals(ApplyOutcome.Unsupported, outcome)
        assertEquals("SCHEDULED", dao.reminder("reminder-1")?.state)
    }

    @Test fun anInventoryEventPatchUsesTheChangesIdAndTime() = runBlocking {
        val patch = "{\"inventoryItemId\":\"stock-1\",\"delta\":-1.0,\"reason\":\"DOSE\"}"

        assertEquals(ApplyOutcome.Applied, applier.apply(change("InventoryEvent", "stock-event-a", "UPSERT", patch, at = 5_000L)))
        // Same item, delta and reason, a different event: it must not collapse into the first.
        assertEquals(ApplyOutcome.Applied, applier.apply(change("InventoryEvent", "stock-event-b", "UPSERT", patch, at = 6_000L)))
        assertEquals(ApplyOutcome.AlreadyPresent, applier.apply(change("InventoryEvent", "stock-event-a", "UPSERT", patch, at = 5_000L)))

        val stored = dao.inventoryEvents().associateBy { it.id }
        assertEquals(setOf("stock-event-a", "stock-event-b"), stored.keys)
        assertEquals(5_000L, stored.getValue("stock-event-a").at)
        assertEquals(6_000L, stored.getValue("stock-event-b").at)
        assertTrue(applier.localHasRecord("InventoryEvent", "stock-event-a"))
    }

    @Test fun anInventoryEventPatchKeepsTheNoteAndBill() = runBlocking {
        val patch = "{\"inventoryItemId\":\"stock-1\",\"delta\":5.0,\"reason\":\"ADJUST\",\"note\":\"Counted again\",\"billId\":\"bill-1\"}"

        assertEquals(ApplyOutcome.Applied, applier.apply(change("InventoryEvent", "stock-event-c", "UPSERT", patch, at = 8_000L)))

        val stored = dao.inventoryEvents().single()
        assertEquals("Counted again", stored.note)
        assertEquals("bill-1", stored.billId)
        assertEquals("ADJUST", stored.reason)
    }

    @Test fun anInventoryEventPatchCarriesItsDoseAndNeverReplacesAnotherEventForTheSameDose() = runBlocking {
        val patch = "{\"inventoryItemId\":\"stock-1\",\"delta\":-1.0,\"reason\":\"DOSE\",\"doseEventId\":\"dose-1\"}"

        assertEquals(ApplyOutcome.Applied, applier.apply(change("InventoryEvent", "stock-event-d", "UPSERT", patch, at = 9_000L)))
        // doseEventId is a unique index and the insert replaces on conflict: a second event for the dose is skipped.
        assertEquals(ApplyOutcome.AlreadyPresent, applier.apply(change("InventoryEvent", "stock-event-e", "UPSERT", patch, at = 9_500L)))

        val stored = dao.inventoryEvents().single()
        assertEquals("stock-event-d", stored.id)
        assertEquals("dose-1", stored.doseEventId)
    }

    @Test fun appliedStockIsTheOpeningBalancePlusThisPhonesEventsWhateverTheRemoteCountSays() = runBlocking {
        // An event that arrives before its item changes nothing yet.
        applier.apply(change("InventoryEvent", "stock-event-f", "UPSERT", "{\"inventoryItemId\":\"stock-9\",\"delta\":-2.0,\"reason\":\"DOSE\"}"))
        // The remote row claims 50 on hand, but its opening balance is 20 and this phone's events add -2.
        val item = InventoryItem("stock-9", "person-1", "medicine-1", unit = InventoryUnit.TABLET, quantityOnHand = 50.0, packSize = 10.0, openingBalance = 20.0, audit = remote)
        assertEquals(ApplyOutcome.Applied, upsert("InventoryItem", "stock-9", item.asJson()))
        assertEquals(18.0, dao.inventoryItem("stock-9")!!.quantityOnHand, 0.0)
        assertEquals(20.0, dao.inventoryItem("stock-9")!!.openingBalance, 0.0)

        // A later event moves the stored count with it.
        applier.apply(change("InventoryEvent", "stock-event-g", "UPSERT", "{\"inventoryItemId\":\"stock-9\",\"delta\":5.0,\"reason\":\"REFILL\"}"))
        assertEquals(23.0, dao.inventoryItem("stock-9")!!.quantityOnHand, 0.0)
        // Replaying it changes nothing.
        assertEquals(ApplyOutcome.AlreadyPresent, applier.apply(change("InventoryEvent", "stock-event-g", "UPSERT", "{\"inventoryItemId\":\"stock-9\",\"delta\":5.0,\"reason\":\"REFILL\"}")))
        assertEquals(23.0, dao.inventoryItem("stock-9")!!.quantityOnHand, 0.0)
    }

    @Test fun aReplayedSideEffectIsSkippedNotFailed() = runBlocking {
        val effect = cases().first { it.type == "MedicationSideEffect" }
        assertEquals(ApplyOutcome.Applied, upsert(effect.type, effect.id, effect.json))

        assertEquals(ApplyOutcome.AlreadyPresent, upsert(effect.type, effect.id, effect.json))
        assertEquals(1, dao.medicationSideEffects().count { it.id == "effect-1" })
    }

    @Test fun deviceLocalSettingsAreNeverApplied() = runBlocking {
        val patches = mapOf(
            "AppMeta" to "{\"selectedPersonId\":\"person-1\"}",
            "LabRangeNotice" to "{\"count\":2}",
            "ReminderPreference" to "{\"enabled\":false}",
            "Das28Feature" to "{\"enabled\":true}",
            "LargeText" to "{\"enabled\":true}",
            "IapScheduleVerification" to "{\"version\":\"2024\"}",
        )
        for ((type, json) in patches) {
            assertEquals("$type UPSERT", ApplyOutcome.Unsupported, applier.apply(change(type, "selected_person", "UPSERT", json)))
            assertEquals("$type DELETE", ApplyOutcome.Unsupported, applier.apply(change(type, "selected_person", "DELETE", "{\"deletedAt\":1}")))
        }
        assertNull(dao.meta("selected_person"))
    }

    // End to end: what one device's repository logs, another device's importer must apply.

    @Test fun symptomsAndEmergencyContactsTravelBetweenDevices() = runBlocking {
        val clock = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneOffset.UTC)
        val databaseB = TestDatabases.inMemory(context).build()
        try {
            val a = RoomHealthRepository(context, database, "device-a", "Device A", clock = clock)
            val b = RoomHealthRepository(context, databaseB, "device-b", "Device B", clock = clock)
            a.initialize()
            val personId = a.healthState.first().people.first().id
            a.upsertSymptom(symptomFixture("symptom-e2e", "2026-01-15").copy(personId = personId))
            a.upsertEmergencyContact(EmergencyContact("contact-e2e", personId, "Test Contact", "000", audit = remote))

            importOnB(a, b)
            assertEquals(listOf("symptom-e2e"), b.healthState.first().symptoms.map { it.id })
            assertEquals(listOf("contact-e2e"), b.healthState.first().emergencyContacts.map { it.id })

            a.softDeleteEmergencyContact("contact-e2e")
            importOnB(a, b)
            assertTrue(b.healthState.first().emergencyContacts.isEmpty())
            assertEquals(listOf("symptom-e2e"), b.healthState.first().symptoms.map { it.id })
        } finally {
            databaseB.close()
        }
    }

    private suspend fun importOnB(a: RoomHealthRepository, b: RoomHealthRepository) {
        val passphrase = "family sync passphrase".toCharArray()
        val file = File(context.cacheDir, "applier-sync-${bundles.size}.fhsync").also { bundles += it }
        a.exportSyncBundle(passphrase.copyOf(), file)
        b.importSyncBundle(file, passphrase.copyOf())
    }
}
