package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PlanRepairRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val today = LocalDate.of(2026, 9, 16)

    private fun plan(id: String, start: String, end: String? = null, active: Boolean = true, replacedBy: String? = null, deleted: Boolean = false) =
        MedicationPlan(
            id = id, personId = "person", medicineId = "med", label = "Sample", doseAmount = 1.0, doseUnit = "tablet",
            scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = start, endDate = end,
            active = active, replacedByPlanId = replacedBy,
            audit = if (deleted) audit.copy(deletedAt = 2) else audit,
        )

    @Test fun activePlanReplacedOnOrBeforeTodayIsEnded() {
        val sameDay = listOf(plan("old", "2026-09-01", "2026-09-16", replacedBy = "new"), plan("new", "2026-09-16"))
        val past = listOf(plan("old", "2026-09-01", "2026-09-09", replacedBy = "new"), plan("new", "2026-09-10"))
        assertEquals(listOf(PlanRepairRules.Repair("old", active = false)), PlanRepairRules.repairs(sameDay, today))
        assertEquals(listOf(PlanRepairRules.Repair("old", active = false)), PlanRepairRules.repairs(past, today))
    }

    @Test fun inactivePlanReplacedByFuturePlanIsRestored() {
        val plans = listOf(plan("old", "2026-09-01", "2026-09-19", active = false, replacedBy = "new"), plan("new", "2026-09-20"))
        assertEquals(listOf(PlanRepairRules.Repair("old", active = true)), PlanRepairRules.repairs(plans, today))
    }

    @Test fun inactiveFuturePlanWithoutEndDateSignatureIsLeftAlone() {
        val wrongEnd = listOf(plan("old", "2026-09-01", "2026-09-10", active = false, replacedBy = "new"), plan("new", "2026-09-20"))
        val noEnd = listOf(plan("old", "2026-09-01", null, active = false, replacedBy = "new"), plan("new", "2026-09-20"))
        assertTrue(PlanRepairRules.repairs(wrongEnd, today).isEmpty())
        assertTrue(PlanRepairRules.repairs(noEnd, today).isEmpty())
    }

    @Test fun correctRowsAreLeftAlone() {
        val pastEnded = listOf(plan("old", "2026-09-01", "2026-09-09", active = false, replacedBy = "new"), plan("new", "2026-09-10"))
        val futureActive = listOf(plan("old", "2026-09-01", "2026-09-19", active = true, replacedBy = "new"), plan("new", "2026-09-20"))
        assertTrue(PlanRepairRules.repairs(pastEnded, today).isEmpty())
        assertTrue(PlanRepairRules.repairs(futureActive, today).isEmpty())
    }

    @Test fun unreplacedDeletedAndOrphanedRowsAreLeftAlone() {
        val unreplaced = listOf(plan("solo", "2026-09-01", "2026-09-10"), plan("stopped", "2026-09-01", "2026-09-10", active = false))
        val deletedOld = listOf(plan("old", "2026-09-01", "2026-09-16", replacedBy = "new", deleted = true), plan("new", "2026-09-16"))
        val deletedReplacement = listOf(plan("old", "2026-09-01", "2026-09-16", replacedBy = "new"), plan("new", "2026-09-16", deleted = true))
        val missingReplacement = listOf(plan("old", "2026-09-01", "2026-09-16", replacedBy = "gone"))
        assertTrue(PlanRepairRules.repairs(unreplaced, today).isEmpty())
        assertTrue(PlanRepairRules.repairs(deletedOld, today).isEmpty())
        assertTrue(PlanRepairRules.repairs(deletedReplacement, today).isEmpty())
        assertTrue(PlanRepairRules.repairs(missingReplacement, today).isEmpty())
    }

    @Test fun repairIsIdempotentOnceApplied() {
        val damaged = listOf(plan("old", "2026-09-01", "2026-09-16", replacedBy = "new"), plan("new", "2026-09-16"))
        val repaired = damaged.map { p -> PlanRepairRules.repairs(damaged, today).firstOrNull { it.planId == p.id }?.let { p.copy(active = it.active) } ?: p }
        assertTrue(PlanRepairRules.repairs(repaired, today).isEmpty())
    }
}
