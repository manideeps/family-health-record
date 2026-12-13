package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RepositorySafetyTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private val time = Instant.parse("2026-09-16T09:00:00Z")
    private val stamp = AuditStamp(time.toEpochMilli(), time.toEpochMilli(), "test", "Test device")
    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "test", "Test device", clock = Clock.fixed(time, ZoneOffset.UTC))
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }
    @After fun close() { database.close() }

    @Test fun invalidLabNumbersRollbackTheWholeReport() = runBlocking {
        val document = capture(false)
        val report = LabReport("lab-validation", personId, document.id, sampleDate = "2026-09-16", audit = stamp)
        val base = LabResult("result", report.id, personId, "CRP", valueNumber = 0.04, unitAsPrinted = "mg/dL", sampleDate = report.sampleDate, verified = true, audit = stamp)
        listOf(base.copy(valueNumber = Double.NaN), base.copy(referenceHigh = Double.POSITIVE_INFINITY), base.copy(referenceLow = 6.0, referenceHigh = 2.0), base.copy(valueNumber = Double.MAX_VALUE)).forEach { invalid ->
            assertTrue(runCatching { repository.upsertLabReport(report, listOf(base, invalid.copy(id = "bad"))) }.isFailure)
            assertTrue(repository.healthState.first().labReports.isEmpty())
            assertTrue(repository.healthState.first().recentLabs.isEmpty())
        }
        repository.upsertLabReport(report, listOf(base))
        assertEquals(0.4, repository.healthState.first().recentLabs.single().valueCanonical!!, 0.000001)
    }

    private fun plan(id: String = UUID.randomUUID().toString(), inventoryId: String? = null) = MedicationPlan(
        id = id, personId = personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0,
        doseUnit = "tablet", scheduleType = ScheduleType.DAILY, times = listOf("20:00"), startDate = "2026-09-16", inventoryItemId = inventoryId, audit = stamp,
    )
    private suspend fun capture(backfill: Boolean): HealthDocument {
        val request = DocumentImport(personId, DocumentType.PRESCRIPTION, "Test prescription", "2023-01-15", source = DocumentSource.FILE_PICKER, isBackfill = backfill, originalMimeType = "application/pdf", originalBytes = testPdf("test ${UUID.randomUUID()}"))
        return (repository.importDocument(request) as DocumentImportResult.Imported).document
    }

    @Test fun aiDraftCannotActivateMedicineAndHistoricalConfirmationRejectsPlans() = runBlocking {
        val document = capture(true)
        val draft = repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test-model", promptVersion = "test", rawJson = "{\"medicines\":[]}"))
        assertTrue(repository.healthState.first().activePlans.isEmpty())
        val result = runCatching {
            repository.confirmExtraction(ConfirmExtraction(document.id, draft.id, draft.rawJson, ConfirmationPayload(plans = listOf(plan()))))
        }
        assertTrue(result.isFailure)
        val state = repository.healthState.first()
        assertTrue(state.activePlans.isEmpty())
        assertEquals(DocumentStatus.NEEDS_REVIEW, state.documents.single().status)
        assertEquals(ExtractionStatus.DRAFT, state.extractions.single().status)
        repository.confirmExtraction(ConfirmExtraction(document.id, draft.id, draft.rawJson))
        assertEquals(DocumentStatus.CONFIRMED, repository.healthState.first().documents.single().status)
    }

    @Test fun repeatedDoseActionDecrementsStockOnlyOnce() = runBlocking {
        repository.upsertMedicine(Medicine("medicine", salt = "Recorded medicine", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = stamp))
        val inventory = InventoryItem("stock", personId, "medicine", planId = "plan", unit = InventoryUnit.TABLET, quantityOnHand = 10.0, packSize = 10.0, audit = stamp)
        repository.upsertInventoryItem(inventory)
        val slot = time.minusSeconds(3600).atZone(java.time.ZoneId.systemDefault())
        repository.upsertMedicationPlan(plan("plan", "stock").copy(startDate = slot.toLocalDate().toString(), times = listOf(slot.toLocalTime().toString())))
        val dose = LogDose("plan", scheduledAt = slot.toInstant().toEpochMilli(), loggedAt = time.toEpochMilli(), action = DoseAction.TAKEN, loggedByUser = "Test", idempotencyKey = "one-slot")
        val first = repository.logDose(dose)
        val repeated = repository.logDose(dose)
        assertEquals(first.id, repeated.id)
        val state = repository.healthState.first()
        assertEquals(1, state.recentDoseEvents.size)
        assertEquals(9.0, state.inventory.single().quantityOnHand, 0.0001)
    }

    @Test fun repeatedOriginalIsDetectedAndOriginalSurvivesRecreation() = runBlocking {
        val bytes = testPdf("durable ${UUID.randomUUID()}")
        val input = DocumentImport(personId, DocumentType.LAB_REPORT, "Report", "2026-09-01", source = DocumentSource.FILE_PICKER, isBackfill = false, originalMimeType = "application/pdf", originalBytes = bytes)
        val captured = (repository.importDocument(input) as DocumentImportResult.Imported).document
        assertArrayEquals(bytes, java.io.File(captured.originalLocalPath).readBytes())
        val duplicate = repository.importDocument(input)
        assertTrue(duplicate is DocumentImportResult.Duplicate)
        assertEquals(1, repository.healthState.first().documents.size)
        assertTrue(repository.healthState.first().auditEntries.any { it.entityId == captured.id })
    }

    @Test fun snoozePreservesDoseSlotAndNeverConsumesInventory() = runBlocking {
        repository.upsertMedicine(
            Medicine("snooze-medicine", salt = "Recorded test medicine", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = stamp),
        )
        val inventory = InventoryItem("snooze-stock", personId, "snooze-medicine", planId = "snooze-plan", unit = InventoryUnit.TABLET, quantityOnHand = 10.0, packSize = 10.0, audit = stamp)
        repository.upsertInventoryItem(inventory)
        repository.upsertMedicationPlan(
            MedicationPlan(
                id = "snooze-plan", personId = personId, medicineId = "snooze-medicine", label = "Recorded medicine",
                doseAmount = 1.0, doseUnit = "tablet", scheduleType = ScheduleType.DAILY, times = listOf("20:00"),
                startDate = "2026-09-16", inventoryItemId = inventory.id, audit = stamp,
            ),
        )
        val original = repository.healthState.first().reminders.filter { it.refId == "snooze-plan" }.minBy { it.fireAt }
        val snoozedAt = original.fireAt + 30 * 60 * 1000L
        repository.snoozeReminder(original.id, snoozedAt)

        val snoozed = repository.healthState.first().reminders.single { it.id == original.id }
        assertEquals("snooze-plan", snoozed.refId)
        assertEquals(original.originalFireAt, snoozed.originalFireAt)
        assertEquals(snoozedAt, snoozed.fireAt)
        assertEquals(ReminderState.SNOOZED, snoozed.state)
        assertEquals(10.0, repository.healthState.first().inventory.single { it.id == inventory.id }.quantityOnHand, 0.0001)
        assertTrue(repository.healthState.first().recentDoseEvents.isEmpty())

        repository.recordDoseAction(original.id, DoseAction.SKIPPED, time.toEpochMilli(), "Test")
        assertTrue(runCatching { repository.snoozeReminder(original.id, snoozedAt + 30 * 60 * 1000L) }.isFailure)
        assertEquals(10.0, repository.healthState.first().inventory.single { it.id == inventory.id }.quantityOnHand, 0.0001)
    }
}
