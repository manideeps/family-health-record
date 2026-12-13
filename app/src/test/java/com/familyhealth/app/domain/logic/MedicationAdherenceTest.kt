package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class MedicationAdherenceTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = Instant.parse("2026-09-16T12:00:00Z")
    private val audit = AuditStamp(1, 1, "test")

    @Test fun weeklyReportDeduplicatesTerminalEventsAndRejectsCrossPatientNoise() {
        val plan = plan(schedule = ScheduleType.WEEKLY, days = listOf(3), times = listOf("08:00"))
        val slot = LocalDate.of(2026, 9, 16).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val report = MedicationAdherence.report(plan, listOf(
            event("old", slot, DoseAction.SKIPPED, slot + 1),
            event("new", slot, DoseAction.TAKEN, slot + 2),
            event("snooze", slot, DoseAction.SNOOZED, slot + 3),
            event("foreign", slot, DoseAction.TAKEN, slot + 4, personId = "other"),
        ), 7, now, zone)
        assertEquals(1, report.scheduledTotal)
        assertEquals(1, report.taken)
        assertEquals(0, report.skipped)
        assertEquals(0, report.missed)
        assertEquals(listOf("new"), report.recentLogs.map { it.event.id })
    }

    @Test fun prnLogsAreManualAndNeverCreateMissedMetrics() {
        val plan = plan(schedule = ScheduleType.AS_NEEDED, times = emptyList())
        val report = MedicationAdherence.report(plan, listOf(event("manual", null, DoseAction.TAKEN, now.minusSeconds(60).toEpochMilli())), 30, now, zone)
        assertEquals(0, report.scheduledTotal)
        assertEquals(0, report.missed)
        assertEquals(false, report.recentLogs.single().scheduled)
    }

    @Test fun stoppedPlanKeepsBoundedHistoricalOccurrencesAndExcludesFutureLogs() {
        val plan = plan().copy(active = false, startDate = "2026-09-08", endDate = "2026-09-10")
        val slot = LocalDate.of(2026, 9, 10).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val report = MedicationAdherence.report(plan, listOf(
            event("taken", slot, DoseAction.TAKEN, slot + 1),
            event("future", null, DoseAction.TAKEN, now.plusSeconds(60).toEpochMilli()),
        ), 90, now, zone)
        assertEquals(3, report.scheduledTotal)
        assertEquals(1, report.taken)
        assertEquals(2, report.missed)
        assertEquals(listOf("taken"), report.recentLogs.map { it.event.id })
    }

    @Test fun inactivePlanWithoutKnownEndDoesNotInventMissedHistory() {
        val plan = plan().copy(active = false, endDate = null)
        val manual = event("recorded", null, DoseAction.TAKEN, now.minusSeconds(60).toEpochMilli())
        val report = MedicationAdherence.report(plan, listOf(manual), 90, now, zone)
        assertEquals(0, report.scheduledTotal)
        assertEquals(0, report.missed)
        assertEquals(listOf("recorded"), report.recentLogs.map { it.event.id })
    }

    private fun plan(schedule: ScheduleType = ScheduleType.DAILY, days: List<Int> = emptyList(), times: List<String> = listOf("08:00")) = MedicationPlan(
        "plan", "person", medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = schedule, times = times, daysOfWeek = days, startDate = "2026-09-01", audit = audit,
    )

    private fun event(id: String, scheduledAt: Long?, action: DoseAction, loggedAt: Long, personId: String = "person") = DoseEvent(
        id, "plan", personId, scheduledAt, loggedAt, action, 1.0, "device", "Tester", idempotencyKey = id,
    )
}
