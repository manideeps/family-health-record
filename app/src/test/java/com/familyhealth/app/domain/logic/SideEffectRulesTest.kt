package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class SideEffectRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val plan = MedicationPlan(
        id = "plan",
        personId = "person",
        medicineId = "med",
        label = "Sample brand",
        doseAmount = 1.0,
        doseUnit = "tablet",
        scheduleType = ScheduleType.DAILY,
        times = listOf("08:00"),
        startDate = "2026-01-01",
        audit = audit,
    )

    @Test fun preparedTrimsAndStoresSideEffect() {
        val entry = SideEffectRules.prepared(plan, "  nausea  ", 100L, "se1", audit)
        assertEquals("nausea", entry.text)
        assertEquals(plan.id, entry.planId)
        assertEquals(plan.personId, entry.personId)
    }

    @Test fun blankSideEffectRejected() {
        assertTrue(runCatching { SideEffectRules.prepared(plan, "   ", 100L, "se1", audit) }.isFailure)
    }

    @Test fun deletedPlanRejected() {
        val ended = plan.copy(audit = audit.copy(deletedAt = 2L))
        assertTrue(runCatching { SideEffectRules.prepared(ended, "rash", 100L, "se1", audit) }.isFailure)
    }
}
