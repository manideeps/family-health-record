package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.ChangeLogEntity
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.local.entity
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.logic.HistoryRestoreResult
import com.familyhealth.app.domain.logic.HistoryRestoreRules
import com.familyhealth.app.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** "Restore this version": a restore is a new, logged, versioned write through the type's own upsert, and what cannot be restored is refused. */
@RunWith(AndroidJUnit4::class)
class HistoryRestoreTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private val dao get() = database.healthDao()

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "history-restore", "History restore")
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    @After fun close() { database.close() }

    private fun stamp(createdAt: Long = 111L) = AuditStamp(createdAt, createdAt, "test", "History restore test")

    private fun bp(systolic: Double, diastolic: Double, createdAt: Long = 111L) = Vital(
        id = "vital", personId = personId, at = 1_700_000_000_000L, type = VitalType.BP, value1 = systolic, value2 = diastolic,
        unit = "mmHg", audit = stamp(createdAt),
    )

    /** The record's entries, oldest first. */
    private suspend fun log(type: String, id: String) = dao.changesForEntity(type, id).reversed()

    private suspend fun restore(type: String, id: String, entry: ChangeLogEntity) = repository.restoreHistoryVersion(type, id, entry.sequence)

    private fun refusedWith(expected: String, result: HistoryRestoreResult) {
        assertTrue("expected a refusal but got $result", result is HistoryRestoreResult.Refused)
        assertEquals(expected, (result as HistoryRestoreResult.Refused).message)
    }

    @Test fun restoringTheFirstVersionOfAVitalWritesItBackAsANewEditWithANewerVersion() = runBlocking {
        repository.upsertVital(bp(120.0, 80.0))
        repository.upsertVital(bp(130.0, 85.0, createdAt = 222L))
        repository.upsertVital(bp(140.0, 90.0, createdAt = 222L))
        val before = log("Vital", "vital")
        assertEquals(3, before.size)
        val newestBefore = before.last()
        val currentBefore = checkNotNull(dao.vitalIncludingDeleted("vital")).domain()
        assertEquals(222L, currentBefore.audit.createdAt)

        val result = restore("Vital", "vital", before.first())

        assertEquals(HistoryRestoreResult.Restored, result)
        val restored = checkNotNull(dao.vitalIncludingDeleted("vital")).domain()
        assertEquals(120.0, restored.value1, 0.0)
        assertEquals(80.0, restored.value2!!, 0.0)
        // The record keeps its own creation time and is not removed.
        assertEquals(currentBefore.audit.createdAt, restored.audit.createdAt)
        assertNull(restored.audit.deletedAt)
        // A new UPSERT was logged, newer than every earlier one, and it carries the version the row now has.
        val after = log("Vital", "vital")
        assertEquals(4, after.size)
        val added = after.last()
        assertEquals("UPSERT", added.operation)
        assertTrue(added.sequence > newestBefore.sequence)
        assertTrue("fresh version ${added.lamport} must beat ${newestBefore.lamport}", added.lamport > newestBefore.lamport)
        assertEquals(added.lamport, restored.audit.hlc)
        assertTrue(restored.audit.hlc > currentBefore.audit.hlc)
        assertTrue(HistoryRestoreRules.isWholeRow(added.fieldPatchJson))
    }

    @Test fun restoringAVersionThatMatchesTheCurrentValuesChangesNothing() = runBlocking {
        repository.upsertVital(bp(120.0, 80.0))
        repository.upsertVital(bp(130.0, 85.0))
        repository.upsertVital(bp(120.0, 80.0))
        val entries = log("Vital", "vital")
        val rowBefore = checkNotNull(dao.vitalIncludingDeleted("vital")).domain()

        // The newest entry is the current one, and the first entry holds the same values as it.
        assertEquals(HistoryRestoreResult.AlreadyCurrent, restore("Vital", "vital", entries.last()))
        assertEquals(HistoryRestoreResult.AlreadyCurrent, restore("Vital", "vital", entries.first()))

        assertEquals(entries.size, log("Vital", "vital").size)
        assertEquals(rowBefore, checkNotNull(dao.vitalIncludingDeleted("vital")).domain())
    }

    @Test fun medicationPlanDocumentAndInventoryEntriesAreRefused() = runBlocking {
        val whole = "{\"id\":\"x\",\"audit\":{\"createdAt\":1,\"updatedAt\":2,\"updatedBy\":\"d\"}}"
        val rows = listOf("MedicationPlan", "Document", "InventoryItem", "InventoryEvent", "DoseEvent", "Reminder").map { type ->
            type to dao.appendChange(ChangeLogEntity(deviceId = "d", deviceDisplayName = "D", entityType = type, entityId = "x", operation = "UPSERT", fieldPatchJson = whole, at = 1L, lamport = 1L))
        }
        val logSize = dao.maxChangeSequence()
        rows.forEach { (type, sequence) ->
            refusedWith(HistoryRestoreRules.NOT_RESTORABLE_TYPE, repository.restoreHistoryVersion(type, "x", sequence))
        }
        assertEquals(logSize, dao.maxChangeSequence())
    }

    @Test fun aRemovalEntryAndAPartialEntryAreRefused() = runBlocking {
        repository.upsertAllergy(Allergy("allergy", personId, "Penicillin", audit = stamp()))
        repository.upsertAllergy(Allergy("allergy", personId, "Penicillin", reaction = "Rash", audit = stamp()))
        repository.softDeleteAllergy("allergy")
        val entries = log("Allergy", "allergy")
        assertEquals("DELETE", entries.last().operation)
        refusedWith(HistoryRestoreRules.NOT_AN_EDIT, restore("Allergy", "allergy", entries.last()))
        val partial = dao.appendChange(ChangeLogEntity(deviceId = "d", deviceDisplayName = "D", entityType = "Allergy", entityId = "allergy", operation = "UPSERT", fieldPatchJson = "{\"reaction\":\"Hives\"}", at = 1L, lamport = 1L))
        refusedWith(HistoryRestoreRules.PARTIAL_CHANGE, repository.restoreHistoryVersion("Allergy", "allergy", partial))
    }

    @Test fun aRemovedRecordIsNeverBroughtBack() = runBlocking {
        repository.upsertAllergy(Allergy("allergy", personId, "Penicillin", audit = stamp()))
        repository.upsertAllergy(Allergy("allergy", personId, "Penicillin", reaction = "Rash", audit = stamp()))
        repository.softDeleteAllergy("allergy")
        refusedWith(HistoryRestoreRules.RECORD_REMOVED, restore("Allergy", "allergy", log("Allergy", "allergy").first()))
        assertNull(dao.allergy("allergy"))

        // Doctors are looked up with their removed rows too; the audit's deletedAt is what refuses.
        repository.upsertDoctor(Doctor("doctor", "Dr First", audit = stamp()))
        repository.upsertDoctor(Doctor("doctor", "Dr Second", audit = stamp()))
        repository.softDeleteDoctor("doctor")
        val sizeBefore = log("Doctor", "doctor").size
        refusedWith(HistoryRestoreRules.RECORD_REMOVED, restore("Doctor", "doctor", log("Doctor", "doctor").first()))
        assertEquals(sizeBefore, log("Doctor", "doctor").size)
        assertNotNull(checkNotNull(dao.doctor("doctor")).audit.deletedAt)
    }

    private fun labReport() = LabReport("lab-report", personId, "doc-1", sampleDate = "2026-09-16", audit = stamp())
    private fun labResult(value: Double) = LabResult(
        "lab-result", "lab-report", personId, "CRP", valueNumber = value, unitAsPrinted = "mg/dL", referenceHigh = 0.5,
        sampleDate = "2026-09-16", verified = true, audit = stamp(),
    )

    @Test fun aLabResultIsRestoredThroughTheNormalPathSoItsCanonicalValueAndFlagFollow() = runBlocking {
        repository.upsertLabReport(labReport(), listOf(labResult(0.04)))
        val first = checkNotNull(dao.labResult("lab-result")).domain()
        repository.upsertLabReport(labReport(), listOf(labResult(2.0)))
        val second = checkNotNull(dao.labResult("lab-result")).domain()
        assertEquals(LabFlag.HIGH, second.flag)
        val reportVersion = checkNotNull(dao.labReport("lab-report")).domain().audit.hlc

        assertEquals(HistoryRestoreResult.Restored, restore("LabResult", "lab-result", log("LabResult", "lab-result").first()))

        val restored = checkNotNull(dao.labResult("lab-result")).domain()
        assertEquals(0.04, restored.valueNumber!!, 0.0)
        assertEquals(first.valueCanonical!!, restored.valueCanonical!!, 0.000001)
        assertEquals(first.flag, restored.flag)
        assertTrue(restored.audit.hlc > second.audit.hlc)
        assertEquals(3, log("LabResult", "lab-result").size)
        // Only the result is rewritten, not the report beside it.
        assertEquals(reportVersion, checkNotNull(dao.labReport("lab-report")).domain().audit.hlc)
        assertEquals(2, log("LabReport", "lab-report").size)
    }

    @Test fun aLabResultWhoseReportWasRemovedSinceIsRefused() = runBlocking {
        repository.upsertLabReport(labReport(), listOf(labResult(0.04)))
        repository.upsertLabReport(labReport(), listOf(labResult(2.0)))
        val report = checkNotNull(dao.labReport("lab-report")).domain()
        dao.putLabReport(report.copy(audit = report.audit.copy(deletedAt = 5L)).entity())
        val before = checkNotNull(dao.labResult("lab-result")).domain()

        refusedWith(HistoryRestoreRules.parentRemoved("the lab report"), restore("LabResult", "lab-result", log("LabResult", "lab-result").first()))

        assertEquals(before, checkNotNull(dao.labResult("lab-result")).domain())
        assertEquals(2, log("LabResult", "lab-result").size)
    }

    @Test fun aVersionSavedBeforeAFieldExistedDecodesWithItsDefaults() = runBlocking {
        val oldRow = "{\"id\":\"allergy\",\"personId\":\"$personId\",\"substance\":\"Penicillin\",\"audit\":{\"createdAt\":1,\"updatedAt\":2,\"updatedBy\":\"old\"}}"
        val oldSequence = dao.appendChange(ChangeLogEntity(deviceId = "old", deviceDisplayName = "Old phone", entityType = "Allergy", entityId = "allergy", operation = "UPSERT", fieldPatchJson = oldRow, at = 1L, lamport = 1L))
        repository.upsertAllergy(Allergy("allergy", personId, "Peanuts", reaction = "Rash", severity = AllergySeverity.SEVERE, audit = stamp()))

        assertEquals(HistoryRestoreResult.Restored, repository.restoreHistoryVersion("Allergy", "allergy", oldSequence))

        val restored = checkNotNull(dao.allergy("allergy")).domain()
        assertEquals("Penicillin", restored.substance)
        assertNull(restored.reaction)
        assertEquals(AllergySeverity.MILD, restored.severity)
        assertEquals(111L, restored.audit.createdAt)
    }

    @Test fun aVersionThatCannotBeReadIsRefusedCleanlyAndNothingIsWritten() = runBlocking {
        val missingField = "{\"id\":\"allergy\",\"personId\":\"$personId\",\"audit\":{\"createdAt\":1,\"updatedAt\":2,\"updatedBy\":\"old\"}}"
        val unknownValue = "{\"id\":\"allergy\",\"personId\":\"$personId\",\"substance\":\"Penicillin\",\"severity\":\"EXTREME\",\"audit\":{\"createdAt\":1,\"updatedAt\":2,\"updatedBy\":\"old\"}}"
        val sequences = listOf(missingField, unknownValue).map { json ->
            dao.appendChange(ChangeLogEntity(deviceId = "old", deviceDisplayName = "Old phone", entityType = "Allergy", entityId = "allergy", operation = "UPSERT", fieldPatchJson = json, at = 1L, lamport = 1L))
        }
        repository.upsertAllergy(Allergy("allergy", personId, "Peanuts", audit = stamp()))
        val before = checkNotNull(dao.allergy("allergy")).domain()
        val logged = dao.maxChangeSequence()

        sequences.forEach { refusedWith(HistoryRestoreRules.UNREADABLE_VERSION, repository.restoreHistoryVersion("Allergy", "allergy", it)) }

        assertEquals(before, checkNotNull(dao.allergy("allergy")).domain())
        assertEquals(logged, dao.maxChangeSequence())
    }

    @Test fun aSequenceThatBelongsToAnotherRecordOrNoRecordIsRefused() = runBlocking {
        repository.upsertVital(bp(120.0, 80.0))
        repository.upsertVital(bp(130.0, 85.0))
        val vitalEntry = log("Vital", "vital").first()
        refusedWith(HistoryRestoreRules.VERSION_NOT_FOUND, repository.restoreHistoryVersion("Vital", "another", vitalEntry.sequence))
        refusedWith(HistoryRestoreRules.VERSION_NOT_FOUND, repository.restoreHistoryVersion("Vital", "vital", 9_999_999L))
    }

    @Test fun anOrderIsRestoredToItsEarlierStatusAndKeepsItsAppointment() = runBlocking {
        repository.upsertAppointment(Appointment("visit", personId, date = "2026-10-14", audit = stamp()))
        repository.upsertOrder(MedicalOrder("order", "visit", personId, OrderKind.LAB_TEST, "LFT", "Liver panel", audit = stamp()))
        repository.setOrderStatus("order", OrderStatus.DONE)
        assertEquals(OrderStatus.DONE, checkNotNull(dao.order("order")).domain().status)

        assertEquals(HistoryRestoreResult.Restored, restore("MedicalOrder", "order", log("MedicalOrder", "order").first()))

        val restored = checkNotNull(dao.order("order")).domain()
        assertEquals(OrderStatus.PENDING, restored.status)
        assertNull(restored.fulfilledAt)
        assertEquals("visit", restored.appointmentId)
        assertEquals(3, log("MedicalOrder", "order").size)
    }

    @Test fun simpleRecordsAreRestoredByTheirOwnUpsert() = runBlocking {
        repository.upsertFacility(Facility("facility", "City Clinic", FacilityType.CLINIC, audit = stamp()))
        repository.upsertFacility(Facility("facility", "City Hospital", FacilityType.HOSPITAL, audit = stamp()))
        assertEquals(HistoryRestoreResult.Restored, restore("Facility", "facility", log("Facility", "facility").first()))
        assertEquals("City Clinic", checkNotNull(dao.facility("facility")).domain().name)

        repository.upsertCondition(HealthCondition("condition", personId, "Asthma", audit = stamp()))
        repository.upsertCondition(HealthCondition("condition", personId, "Asthma", status = ConditionStatus.RESOLVED, audit = stamp()))
        assertEquals(HistoryRestoreResult.Restored, restore("Condition", "condition", log("Condition", "condition").first()))
        assertEquals(ConditionStatus.ACTIVE, checkNotNull(dao.condition("condition")).domain().status)

        repository.upsertVisit(Visit("visit-1", personId, date = "2026-10-12", reason = "Fever", audit = stamp()))
        repository.upsertVisit(Visit("visit-1", personId, date = "2026-10-12", reason = "Follow-up", audit = stamp()))
        assertEquals(HistoryRestoreResult.Restored, restore("Visit", "visit-1", log("Visit", "visit-1").first()))
        assertEquals("Fever", checkNotNull(dao.visit("visit-1")).domain().reason)

        repository.upsertSymptom(SymptomEntry("diary", personId, "2026-10-12", 3.0, 20, 4.0, 3.0, audit = stamp()))
        repository.upsertSymptom(SymptomEntry("diary", personId, "2026-10-12", 6.0, 40, 5.0, 5.0, audit = stamp()))
        assertEquals(HistoryRestoreResult.Restored, restore("SymptomEntry", "diary", log("SymptomEntry", "diary").first()))
        assertEquals(3.0, repository.healthState.first().symptoms.single { it.id == "diary" }.painScore, 0.0)
    }

    @Test fun aVisitThatPointsAtADoctorRemovedSinceIsRefused() = runBlocking {
        repository.upsertDoctor(Doctor("doctor", "Dr Gone", audit = stamp()))
        repository.upsertVisit(Visit("visit-1", personId, doctorId = "doctor", date = "2026-10-12", reason = "Fever", audit = stamp()))
        repository.upsertVisit(Visit("visit-1", personId, doctorId = null, date = "2026-10-12", reason = "Follow-up", audit = stamp()))
        repository.softDeleteDoctor("doctor")

        refusedWith(HistoryRestoreRules.parentRemoved("the doctor"), restore("Visit", "visit-1", log("Visit", "visit-1").first()))
        assertEquals("Follow-up", checkNotNull(dao.visit("visit-1")).domain().reason)
    }
}
