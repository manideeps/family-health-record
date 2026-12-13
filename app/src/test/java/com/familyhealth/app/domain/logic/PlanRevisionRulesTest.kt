package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PlanRevisionRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val today = LocalDate.of(2026, 9, 16)
    private val plan = MedicationPlan(
        id = "plan",
        personId = "person",
        medicineId = "med",
        label = "Sample",
        doseAmount = 1.0,
        doseUnit = "tablet",
        scheduleType = ScheduleType.DAILY,
        times = listOf("08:00"),
        startDate = "2026-09-16",
        audit = audit,
    )

    @Test fun sameDayRevisionEndsPreviousOnStartDate() {
        val end = PlanRevisionRules.previousEndDate(LocalDate.parse(plan.startDate), today)
        assertEquals(today, end)
        assertEquals(PlanRevisionRules.Timing.SAME_DAY, PlanRevisionRules.timing(today, today))
        assertTrue(PlanRevisionRules.endsPreviousImmediately(PlanRevisionRules.Timing.SAME_DAY))
    }

    @Test fun futureEffectiveDateKeepsPreviousActiveUntilThen() {
        val future = today.plusDays(4)
        PlanRevisionRules.validateEffectiveDate(plan.copy(startDate = "2026-09-01"), future, today)
        assertEquals(PlanRevisionRules.Timing.FUTURE, PlanRevisionRules.timing(future, today))
        assertFalse(PlanRevisionRules.endsPreviousImmediately(PlanRevisionRules.Timing.FUTURE))
        assertFalse(PlanRevisionRules.dismissPreviousReminders(PlanRevisionRules.Timing.FUTURE))
        assertEquals(today.plusDays(3), PlanRevisionRules.previousEndDate(LocalDate.parse("2026-09-01"), future))
    }

    @Test fun effectiveDateBeforePreviousStartRejected() {
        assertTrue(runCatching {
            PlanRevisionRules.validateEffectiveDate(plan, today.minusDays(1), today)
        }.isFailure)
    }

    @Test fun parseEffectiveTimeAcceptsHourMinute() {
        assertEquals("14:30", PlanRevisionRules.parseEffectiveTime("14:30"))
        assertNull(PlanRevisionRules.parseEffectiveTime(null))
        assertNull(PlanRevisionRules.parseEffectiveTime("  "))
    }

    @Test fun sameDayReplacementWithEffectiveTimeSplitsDoses() {
        val zone = java.time.ZoneId.of("UTC")
        val previous = plan.copy(times = listOf("08:00", "20:00"))
        val replacement = MedicationPlanAuthoring.preparedReplacementPlan(
            previous = previous,
            replacementId = "new",
            doseAmount = 2.0,
            times = listOf("08:00", "20:00"),
            daysOfWeek = emptyList(),
            everyNDays = null,
            courseDurationDays = null,
            taperDrafts = emptyList(),
            effectiveDate = today,
            today = today,
            effectiveTime = "14:00",
            audit = audit,
        )
        val ended = previous.copy(endDate = today.toString(), effectiveTime = "14:00")
        val from = today.atStartOfDay(zone).toInstant()
        val to = today.plusDays(1).atStartOfDay(zone).toInstant()
        val oldDoses = MedicationSchedule.occurrences(ended, from, to, zone)
        val newDoses = MedicationSchedule.occurrences(replacement, from, to, zone)
        assertEquals(listOf("08:00"), oldDoses.map { it.at.atZone(zone).toLocalTime().toString() })
        assertEquals(listOf("20:00"), newDoses.map { it.at.atZone(zone).toLocalTime().toString() })
    }
}
