package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TodayAdherenceTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = Instant.parse("2026-09-16T12:00:00Z")
    private val audit = AuditStamp(1, 1, "device")

    private fun plan(
        id: String = "plan",
        personId: String = "person",
        schedule: ScheduleType = ScheduleType.DAILY,
        times: List<String> = listOf("08:00", "20:00"),
    ) = MedicationPlan(
        id = id,
        personId = personId,
        medicineId = "med",
        label = "Metformin",
        doseAmount = 1.0,
        doseUnit = "tablet",
        scheduleType = schedule,
        times = times,
        startDate = "2026-09-01",
        audit = audit,
    )

    private fun event(
        id: String,
        planId: String,
        scheduledAt: Long,
        action: DoseAction,
        loggedAt: Long = scheduledAt + 1,
    ) = DoseEvent(
        id = id,
        planId = planId,
        personId = "person",
        scheduledAt = scheduledAt,
        loggedAt = loggedAt,
        action = action,
        amount = 1.0,
        loggedByDeviceId = "device",
        loggedByUser = "Tester",
        idempotencyKey = id,
    )

    @Test fun doseProgressCountsTodayScheduledSlotsOnly() {
        val morning = LocalDateInstant.atTime(zone, 2026, 9, 16, 8, 0)
        val evening = LocalDateInstant.atTime(zone, 2026, 9, 16, 20, 0)
        val progress = TodayAdherence.doseProgress(
            listOf(plan()),
            listOf(event("one", "plan", morning, DoseAction.TAKEN)),
            now,
            zone,
        )
        assertEquals(2, progress.scheduled)
        assertEquals(1, progress.taken)
        assertEquals(1, progress.pending)
        assertEquals("1 of 2 doses logged today", progress.headline)
        assertTrue(progress.detail.contains("still due"))
    }

    @Test fun doseProgressIgnoresAsNeededPlans() {
        val progress = TodayAdherence.doseProgress(
            listOf(plan(schedule = ScheduleType.AS_NEEDED, times = emptyList())),
            emptyList(),
            now,
            zone,
        )
        assertEquals(0, progress.scheduled)
        assertTrue(progress.headline.isEmpty())
    }

    @Test fun planSnapshotsUseSevenDaySparklineAndRespectSelection() {
        val morning = LocalDateInstant.atTime(zone, 2026, 9, 16, 8, 0)
        val (snapshots, total) = TodayAdherence.planSnapshots(
            plans = listOf(plan(personId = "me"), plan(id = "other", personId = "child")),
            events = listOf(event("one", "plan", morning, DoseAction.TAKEN)),
            people = mapOf("me" to "Meera", "child" to "Anaya"),
            now = now,
            zoneId = zone,
            selectedPersonId = "me",
        )
        assertEquals(1, total)
        assertEquals(1, snapshots.size)
        assertEquals("Meera", snapshots.single().personName)
        assertTrue(snapshots.single().sparkline.summaryLine.contains("last 7 days"))
    }

    private object LocalDateInstant {
        fun atTime(zone: ZoneId, year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
            java.time.LocalDate.of(year, month, day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    }
}
