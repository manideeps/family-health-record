package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.entity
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class MedicineLifecycleTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private val now = Instant.parse("2026-09-16T12:00:00Z")
    private val audit = AuditStamp(now.toEpochMilli(), now.toEpochMilli(), "test", "Test")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "test", "Test", clock = Clock.fixed(now, ZoneOffset.UTC))
        repository.initialize()
        personId = repository.healthState.first().people.first().id
        repository.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
    }

    @After fun close() = database.close()

    @Test fun replacementAndStopPreserveHistoryAndDismissReminders() = runBlocking {
        repository.upsertMedicationPlan(plan("old", "2026-09-01"))
        repository.adjustMedicationStock("old", 10.0)
        repository.replaceMedicationPlan("old", plan("new", "2026-09-16"))
        var state = repository.healthState.first()
        assertEquals("new", state.activePlans.single().id)
        assertEquals("2026-09-15", state.allPlans.single { it.id == "old" }.endDate)
        assertEquals("new", state.allPlans.single { it.id == "old" }.replacedByPlanId)
        assertNull(state.allPlans.single { it.id == "old" }.inventoryItemId)
        assertEquals("new", state.inventory.single().planId)
        assertTrue(state.reminders.filter { it.refId == "old" }.all { it.state == ReminderState.DISMISSED })
        val slot = LocalDate.parse("2026-09-16").atTime(LocalTime.of(8, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val dose = LogDose("new", slot, now.toEpochMilli(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "replacement-dose")
        assertEquals(repository.logDose(dose).id, repository.logDose(dose).id)
        assertEquals(9.0, repository.healthState.first().inventory.single().quantityOnHand, 0.0)

        repository.stopMedicationPlan("new", "2026-09-16")
        state = repository.healthState.first()
        assertTrue(state.activePlans.isEmpty())
        assertEquals(2, state.allPlans.size)
        // Nothing is left open: the slot whose dose was logged stays DONE (its row is created on the logging phone, as on the
        // phones that import the dose), every other reminder of the stopped plan is dismissed.
        val stopped = state.reminders.filter { it.refId == "new" }
        assertTrue(stopped.all { it.state == ReminderState.DISMISSED || (it.state == ReminderState.DONE && it.originalFireAt == slot) })
        assertTrue(runCatching { repository.logDose(LogDose("new", loggedAt = now.toEpochMilli(), action = DoseAction.TAKEN, loggedByUser = "Test", idempotencyKey = "ended")) }.isFailure)
    }

    @Test fun atomicStockAdjustmentAndDoseIdempotenceDoNotCorruptOtherPatientStock() = runBlocking {
        repository.upsertMedicationPlan(plan("plan", "2026-09-01"))
        val stock = repository.adjustMedicationStock("plan", 10.0, "2027-01-01")
        assertEquals("plan", stock.planId)
        val slot = LocalDate.parse("2026-09-16").atTime(LocalTime.of(8, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val command = LogDose("plan", slot, now.toEpochMilli(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "same-dose")
        val first = repository.logDose(command)
        val second = repository.logDose(command)
        assertEquals(first.id, second.id)
        assertEquals(9.0, repository.healthState.first().inventory.single().quantityOnHand, 0.0)
        assertTrue(runCatching { repository.adjustMedicationStock("plan", -10.0) }.isFailure)
        assertEquals(9.0, repository.healthState.first().inventory.single().quantityOnHand, 0.0)
    }

    @Test fun replacementRejectsReusedIdentityForeignOwnerAndAcceptsFutureDate() = runBlocking {
        repository.upsertMedicationPlan(plan("old", "2026-09-01"))
        assertTrue(runCatching { repository.replaceMedicationPlan("old", plan("old", "2026-09-16")) }.isFailure)
        repository.replaceMedicationPlan("old", plan("future", "2026-09-20"))
        var state = repository.healthState.first()
        assertEquals("old", state.activePlans.single().id)
        assertEquals("future", state.allPlans.single { it.id == "old" }.replacedByPlanId)
        assertEquals("2026-09-19", state.allPlans.single { it.id == "old" }.endDate)
        assertTrue(state.allPlans.single { it.id == "old" }.active)
        assertEquals("future", state.allPlans.single { it.id == "future" }.id)
        assertTrue(state.activePlans.none { it.id == "future" })
        val other = repository.healthState.first().people.last().id
        assertTrue(runCatching { repository.replaceMedicationPlan("old", plan("foreign", "2026-09-16").copy(personId = other)) }.isFailure)
    }

    @Test fun sameDayReplacementEndsPreviousPlanOnStartDate() = runBlocking {
        repository.upsertMedicationPlan(plan("old", "2026-09-16"))
        repository.replaceMedicationPlan("old", plan("new", "2026-09-16").copy(doseAmount = 2.0))
        val state = repository.healthState.first()
        assertEquals("new", state.activePlans.single().id)
        assertEquals("2026-09-16", state.allPlans.single { it.id == "old" }.endDate)
        assertFalse(state.allPlans.single { it.id == "old" }.active)
    }

    @Test fun foreignStagedInventoryRollsBackDoseWithoutChangingStock() = runBlocking {
        val other = repository.healthState.first().people.last().id
        repository.upsertInventoryItem(InventoryItem("foreign-stock", other, "medicine", planId = "plan", unit = InventoryUnit.TABLET, quantityOnHand = 6.0, packSize = 6.0, audit = audit))
        repository.upsertMedicationPlan(plan("plan", "2026-09-01"))
        val slot = LocalDate.parse("2026-09-16").atTime(LocalTime.of(8, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val result = runCatching { repository.logDose(LogDose("plan", slot, now.toEpochMilli(), DoseAction.TAKEN, 1.0, "Test", idempotencyKey = "foreign")) }
        assertTrue(result.isFailure)
        val state = repository.healthState.first()
        assertEquals(6.0, state.inventory.single().quantityOnHand, 0.0)
        assertTrue(state.recentDoseEvents.isEmpty())
    }

    @Test fun taperReminderUsesOccurrenceAmountWhenActionOmitsAmount() = runBlocking {
        val taper = plan("taper", "2026-09-16").copy(
            scheduleType = ScheduleType.TAPER, times = listOf("20:00"),
            taperSteps = listOf(TaperStep("2026-09-16", 0.5, 2)),
        )
        repository.upsertMedicationPlan(taper)
        repository.adjustMedicationStock("taper", 10.0)
        val reminder = repository.healthState.first().reminders.filter { it.refId == "taper" && it.state == ReminderState.SCHEDULED }.minBy { it.fireAt }
        val event = repository.recordDoseAction(reminder.id, DoseAction.TAKEN, now.toEpochMilli(), "Test")
        assertEquals(0.5, event.amount!!, 0.0)
        assertEquals(9.5, repository.healthState.first().inventory.single().quantityOnHand, 0.0)
    }

    @Test fun confirmationReplacementTransfersOwnedInventory() = runBlocking {
        repository.upsertMedicationPlan(plan("old", "2026-09-01"))
        val stock = repository.adjustMedicationStock("old", 8.0)
        val imported = repository.importDocument(DocumentImport(
            personId, DocumentType.PRESCRIPTION, "Recorded prescription", "2026-09-16",
            source = DocumentSource.FILE_PICKER, isBackfill = false, originalMimeType = "application/pdf",
            originalBytes = testPdf("replacement"),
        )) as DocumentImportResult.Imported
        val draft = repository.storeExtractionDraft(ExtractionDraftInput(imported.document.id, "test", promptVersion = "test", rawJson = "{}"))
        val replacement = plan("new", "2026-09-16")
        repository.confirmExtraction(ConfirmExtraction(
            imported.document.id, draft.id, "{}",
            ConfirmationPayload(plans = listOf(replacement), planReplacements = mapOf("new" to "old")),
        ))
        val state = repository.healthState.first()
        assertEquals(stock.id, state.allPlans.single { it.id == "new" }.inventoryItemId)
        assertEquals("new", state.inventory.single().planId)
        assertEquals(8.0, state.inventory.single().quantityOnHand, 0.0)
    }

    @Test fun sameSaltDifferentCatalogMedicineKeepsSourceStockAndStartsNewStock() = runBlocking {
        repository.upsertMedicine(Medicine("medicine-2", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        repository.upsertMedicationPlan(plan("old", "2026-09-01"))
        val oldStock = repository.adjustMedicationStock("old", 6.0)
        repository.replaceMedicationPlan("old", plan("new", "2026-09-16").copy(medicineId = "medicine-2"))
        var state = repository.healthState.first()
        assertEquals(oldStock.id, state.allPlans.single { it.id == "old" }.inventoryItemId)
        assertNull(state.allPlans.single { it.id == "new" }.inventoryItemId)
        assertEquals("old", state.inventory.single().planId)
        repository.adjustMedicationStock("new", 4.0)
        state = repository.healthState.first()
        assertEquals(2, state.inventory.size)
        assertEquals(6.0, state.inventory.single { it.planId == "old" }.quantityOnHand, 0.0)
        assertEquals(4.0, state.inventory.single { it.planId == "new" }.quantityOnHand, 0.0)
    }

    @Test fun initializeRepairsInvertedReplacementFlagsAndLaterReplacementSucceeds() = runBlocking {
        val dao = database.healthDao()
        repository.upsertMedicine(Medicine("medicine-b", salt = "Other salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        // A: replaced same-day, but left active by the old bug. Created normally first so it has dose reminders.
        repository.upsertMedicationPlan(plan("oldA", "2026-09-01"))
        assertTrue(repository.healthState.first().reminders.any { it.refId == "oldA" && it.state != ReminderState.DISMISSED })
        dao.putMedicationPlan(plan("oldA", "2026-09-01").copy(endDate = "2026-09-16", replacedByPlanId = "newA").entity())
        dao.putMedicationPlan(plan("newA", "2026-09-16").entity())
        // B: replaced by a future plan, but set inactive immediately by the old bug.
        val planB = plan("oldB", "2026-09-01").copy(medicineId = "medicine-b")
        dao.putMedicationPlan(planB.copy(active = false, endDate = "2026-09-19", replacedByPlanId = "newB").entity())
        dao.putMedicationPlan(plan("newB", "2026-09-20").copy(medicineId = "medicine-b").entity())
        // setup() already initialized this vault; model one that predates the one-time repair.
        dao.putMeta(com.familyhealth.app.data.local.AppMetaEntity("plan_flag_repair_v1", ""))
        val changesBefore = dao.changesAfter(0).maxOfOrNull { it.sequence } ?: 0

        repository.initialize()

        var state = repository.healthState.first()
        assertFalse(state.allPlans.single { it.id == "oldA" }.active)
        assertTrue(state.allPlans.single { it.id == "oldB" }.active)
        assertTrue(state.allPlans.single { it.id == "newA" }.active)
        assertTrue(state.reminders.filter { it.refId == "oldA" }.all { it.state == ReminderState.DISMISSED })
        val repairedIds = dao.changesAfter(changesBefore).filter { it.entityType == "MedicationPlan" }.map { it.entityId }
        assertEquals(setOf("oldA", "oldB"), repairedIds.toSet())

        val afterRepair = dao.changesAfter(0).maxOf { it.sequence }
        repository.initialize()
        assertTrue(dao.changesAfter(afterRepair).none { it.entityType == "MedicationPlan" })

        repository.replaceMedicationPlan("newA", plan("newA2", "2026-09-17").copy(doseAmount = 2.0))
        repository.stopMedicationPlan("oldB", "2026-09-16")
        state = repository.healthState.first()
        assertEquals("newA2", state.allPlans.single { it.id == "newA" }.replacedByPlanId)
        assertEquals("newA", state.activePlans.single { it.medicineId == "medicine" }.id)
        assertFalse(state.allPlans.single { it.id == "oldB" }.active)
    }

    @Test fun planPastItsEndDateNoLongerBlocksNewOrReplacementPlan() = runBlocking {
        val dao = database.healthDao()
        dao.putMedicationPlan(plan("expired", "2026-08-01").copy(endDate = "2026-09-10").entity())
        repository.upsertMedicationPlan(plan("current", "2026-09-16"))
        repository.replaceMedicationPlan("current", plan("next", "2026-09-17"))
        assertEquals("next", repository.healthState.first().allPlans.single { it.id == "current" }.replacedByPlanId)

        // A plan that ends today is still current today, so it keeps blocking.
        repository.upsertMedicine(Medicine("medicine-c", salt = "Third salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        dao.putMedicationPlan(plan("ends-today", "2026-08-01").copy(medicineId = "medicine-c", endDate = "2026-09-16").entity())
        assertTrue(runCatching { repository.upsertMedicationPlan(plan("blocked", "2026-09-16").copy(medicineId = "medicine-c")) }.isFailure)
    }

    private fun plan(id: String, startDate: String) = MedicationPlan(
        id, personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = startDate, audit = audit,
    )
}
