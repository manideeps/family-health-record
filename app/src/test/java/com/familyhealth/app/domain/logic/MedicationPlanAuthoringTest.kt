package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class MedicationPlanAuthoringTest {
    private val audit = AuditStamp(1, 1, "device")
    private val start = LocalDate.of(2026, 9, 16)

    @Test fun manualEveryNDaysPlanRequiresPositiveInterval() {
        assertTrue(runCatching {
            MedicationPlanAuthoring.preparedManualPlan(
                "p", "m", "plan", "Prednisone", 1.0, "tablet", ScheduleType.EVERY_N_DAYS,
                "08:00", weekdayNumber = null, everyNDays = 0, courseDurationDays = null,
                taperDrafts = emptyList(), instructions = "", startDate = start, audit = audit,
            )
        }.isFailure)
    }

    @Test fun manualCoursePlanComputesEndDate() {
        val plan = MedicationPlanAuthoring.preparedManualPlan(
            "p", "m", "plan", "Antibiotic", 1.0, "tablet", ScheduleType.COURSE,
            "08:00,20:00", weekdayNumber = null, everyNDays = null, courseDurationDays = 5,
            taperDrafts = emptyList(), instructions = "", startDate = start, audit = audit,
        )
        assertEquals(ScheduleType.COURSE, plan.scheduleType)
        assertEquals("2026-09-20", plan.endDate)
        assertEquals(listOf("08:00", "20:00"), plan.times)
    }

    @Test fun manualTaperPlanBuildsSequentialStepsFromStartDate() {
        val plan = MedicationPlanAuthoring.preparedManualPlan(
            "p", "m", "plan", "Prednisone", 4.0, "tablet", ScheduleType.TAPER,
            "08:00", weekdayNumber = null, everyNDays = null, courseDurationDays = null,
            taperDrafts = listOf(
                MedicationPlanAuthoring.TaperStepDraft(4.0, 3),
                MedicationPlanAuthoring.TaperStepDraft(2.0, 2),
            ),
            instructions = "", startDate = start, audit = audit,
        )
        assertEquals(ScheduleType.TAPER, plan.scheduleType)
        assertEquals(4.0, plan.doseAmount, 0.001)
        assertEquals(listOf(TaperStep("2026-09-16", 4.0, 3), TaperStep("2026-09-19", 2.0, 2)), plan.taperSteps)
    }

    @Test fun replacementTaperRequiresExplicitSteps() {
        val previous = MedicationPlan(
            id = "old", personId = "p", medicineId = "m", label = "Prednisone", doseAmount = 4.0, doseUnit = "tablet",
            scheduleType = ScheduleType.TAPER, times = listOf("08:00"), taperSteps = listOf(TaperStep("2026-09-01", 4.0, 3)),
            startDate = "2026-09-01", audit = audit,
        )
        val replacement = MedicationPlanAuthoring.preparedReplacementPlan(
            previous, "new", 4.0, listOf("08:00"), emptyList(), everyNDays = null, courseDurationDays = null,
            taperDrafts = listOf(MedicationPlanAuthoring.TaperStepDraft(2.0, 2)),
            effectiveDate = LocalDate.of(2026, 9, 16), today = start, audit = audit,
        )
        assertEquals(listOf(TaperStep("2026-09-16", 2.0, 2)), replacement.taperSteps)
    }

    @Test fun sameDayReplacementUsesPlanStartAsPreviousEnd() {
        val previous = MedicationPlan(
            id = "old", personId = "p", medicineId = "m", label = "Prednisone", doseAmount = 4.0, doseUnit = "tablet",
            scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = start.toString(), audit = audit,
        )
        val replacement = MedicationPlanAuthoring.preparedReplacementPlan(
            previous, "new", 2.0, listOf("08:00"), emptyList(), everyNDays = null, courseDurationDays = null,
            taperDrafts = emptyList(), effectiveDate = start, today = start, audit = audit,
        )
        assertEquals(start.toString(), replacement.startDate)
        assertNull(replacement.inventoryItemId)
    }

    @Test fun futureReplacementDoesNotAttachInventoryYet() {
        val previous = MedicationPlan(
            id = "old", personId = "p", medicineId = "m", label = "Prednisone", doseAmount = 4.0, doseUnit = "tablet",
            scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = "2026-09-01",
            inventoryItemId = "stock", audit = audit,
        )
        val replacement = MedicationPlanAuthoring.preparedReplacementPlan(
            previous, "new", 2.0, listOf("08:00"), emptyList(), everyNDays = null, courseDurationDays = null,
            taperDrafts = emptyList(), effectiveDate = start.plusDays(4), today = start, audit = audit,
        )
        assertNull(replacement.inventoryItemId)
        assertEquals("2026-09-20", replacement.startDate)
    }
}
