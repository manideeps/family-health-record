package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class AdherenceCsvTest {
    private val audit = AuditStamp(1, 1, "test", "Test")
    private val person = Person("p", "Fictional person", dateOfBirth = "1990-01-01", colorArgb = 0, audit = audit)
    private val plan = MedicationPlan("plan", "p", medicineId = "medicine", label = "=unsafe,\"label\"", doseAmount = 1.0,
        doseUnit = "tablet", scheduleType = ScheduleType.DAILY, times = listOf("08:00"), startDate = "2026-09-16", audit = audit)

    @Test fun exportsOnlyChosenPersonsPlansWithSafeCsvAndExplicitSampleLabel() {
        val state = HealthState(people = listOf(person, person.copy(id = "other", name = "Other person")),
            allPlans = listOf(plan, plan.copy(id = "foreign", personId = "other", label = "Foreign medicine")), isDemoDataVisible = true)
        val csv = AdherenceCsvContent.build(state, "p", 7, Instant.parse("2026-09-16T12:00:00Z"), ZoneOffset.UTC)
        assertTrue(csv.contains("\"'=unsafe,\"\"label\"\"\""))
        assertTrue(csv.contains("SAMPLE"))
        assertTrue(csv.contains("not_logged"))
        assertFalse(csv.contains("Foreign medicine"))
        assertFalse(csv.contains("Other person"))
        assertEquals(7, csv.lineSequence().count { it.startsWith("\"DAY\"") })
    }

    @Test fun prnLogsRemainSeparateFromScheduledAdherence() {
        val now = Instant.parse("2026-09-16T12:00:00Z")
        val prn = plan.copy(scheduleType = ScheduleType.AS_NEEDED, times = emptyList())
        val event = DoseEvent("dose", "plan", "p", loggedAt = now.minusSeconds(60).toEpochMilli(), action = DoseAction.TAKEN,
            amount = 0.5, loggedByDeviceId = "test", loggedByUser = "Test", note = "@note", idempotencyKey = "one")
        val csv = AdherenceCsvContent.build(HealthState(people = listOf(person), allPlans = listOf(prn), recentDoseEvents = listOf(event)), "p", 30, now, ZoneOffset.UTC)
        assertTrue(csv.contains("\"UNSCHEDULED_LOG\""))
        assertTrue(csv.contains("\"0.5\""))
        assertTrue(csv.contains("\"'@note\""))
        assertTrue(csv.lineSequence().first { it.startsWith("\"PLAN\"") }.contains("\"0\",\"0\",\"0\",\"0\""))
        assertTrue(runCatching { AdherenceCsvContent.build(HealthState(people = listOf(person)), "unknown", 7, now) }.isFailure)
    }
}
