package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class AdherenceSparklineTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = Instant.parse("2026-09-16T12:00:00Z")
    private val audit = AuditStamp(1, 1, "test")

    @Test
    fun scheduledSparklineUsesTakenOfScheduledSummary() {
        val plan = plan(schedule = ScheduleType.WEEKLY, days = listOf(3), times = listOf("08:00"))
        val slot = LocalDate.of(2026, 9, 16).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val sparkline = AdherenceSparkline.build(
            plan,
            listOf(event("taken", slot, DoseAction.TAKEN, slot + 1)),
            30,
            now,
            zone,
        )
        assertEquals("1 of 3 taken in the last 30 days", sparkline.summaryLine)
        assertEquals(SparklineDayState.COMPLETE, sparkline.days.last().state)
    }

    @Test
    fun missedScheduledDayMarksSparklineSegment() {
        val plan = plan()
        val sparkline = AdherenceSparkline.build(plan, emptyList(), 7, now, zone)
        assertTrue(sparkline.days.any { it.state == SparklineDayState.MISSED })
        assertTrue(sparkline.summaryLine.contains("0 of"))
        assertTrue(sparkline.detailLine.contains("not logged"))
    }

    @Test
    fun prnSparklineCountsExplicitLogsWithoutMissedLanguage() {
        val plan = plan(schedule = ScheduleType.AS_NEEDED, times = emptyList())
        val loggedAt = now.minusSeconds(60).toEpochMilli()
        val sparkline = AdherenceSparkline.build(
            plan,
            listOf(event("manual", null, DoseAction.TAKEN, loggedAt)),
            30,
            now,
            zone,
        )
        assertEquals("1 dose logged in the last 30 days", sparkline.summaryLine)
        assertEquals(SparklineDayState.LOGGED, sparkline.days.last().state)
        assertTrue(sparkline.detailLine.isEmpty())
    }

    private fun plan(schedule: ScheduleType = ScheduleType.DAILY, days: List<Int> = emptyList(), times: List<String> = listOf("08:00")) = MedicationPlan(
        "plan", "person", medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = schedule, times = times, daysOfWeek = days, startDate = "2026-09-01", audit = audit,
    )

    private fun event(id: String, scheduledAt: Long?, action: DoseAction, loggedAt: Long) = DoseEvent(
        id, "plan", "person", scheduledAt, loggedAt, action, 1.0, "device", "Tester", idempotencyKey = id,
    )
}
