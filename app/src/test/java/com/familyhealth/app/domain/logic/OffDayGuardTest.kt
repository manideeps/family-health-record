package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.ScheduleType
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OffDayGuardTest {
    private val audit = AuditStamp(1, 1, "device")
    private val utc: ZoneId = ZoneId.of("UTC")
    private val mtx = medicine("Methotrexate")

    private fun medicine(salt: String) =
        Medicine("m", salt = salt, strength = "2.5 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)

    private fun plan(type: ScheduleType, days: List<Int> = emptyList(), start: String = "2026-10-01") = MedicationPlan(
        "p", "person", medicineId = "m", label = "Methotrexate 15 mg", doseAmount = 6.0, doseUnit = "tablet",
        scheduleType = type, times = listOf("20:00"), daysOfWeek = days, startDate = start, audit = audit,
    )

    /** 2026-11-02 is a Monday. */
    private fun at(date: String, time: String, zone: ZoneId = utc): Instant =
        LocalDateTime.parse("${date}T$time").atZone(zone).toInstant()

    private fun event(slot: Instant, action: DoseAction = DoseAction.TAKEN, planId: String = "p") = DoseEvent(
        "e", planId, "person", slot.toEpochMilli(), slot.toEpochMilli() + 60_000, action,
        loggedByDeviceId = "device", loggedByUser = "Test", idempotencyKey = "k-$planId-$action",
    )

    private fun offDay(decision: OffDayDecision) = decision as OffDayDecision.OffDay

    @Test fun weeklyPlanOnItsOwnDayIsAllowedBeforeAndAfterTheSlot() {
        val weekly = plan(ScheduleType.WEEKLY, listOf(1))
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(weekly, mtx, at("2026-11-02", "07:00"), utc))
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(weekly, mtx, at("2026-11-02", "22:30"), utc))
    }

    @Test fun weeklyPlanOnAnotherDayIsOffDayWithThePreviousSlot() {
        val weekly = plan(ScheduleType.WEEKLY, listOf(1))
        val decision = offDay(OffDayGuard.check(weekly, mtx, at("2026-11-04", "10:00"), utc))
        assertEquals(at("2026-11-02", "20:00"), decision.previousSlot)
        assertFalse(decision.previousSlotAlreadyLogged)
        assertEquals(listOf(1), decision.scheduledDays)
    }

    @Test fun thePreviousSlotIsFoundAcrossAWeekAndMonthBoundary() {
        // Sunday plan, checked on Tuesday: the slot was Sunday 1 November, two days and a month ago in the calendar.
        val sunday = offDay(OffDayGuard.check(plan(ScheduleType.WEEKLY, listOf(7)), mtx, at("2026-11-03", "09:00"), utc))
        assertEquals(at("2026-11-01", "20:00"), sunday.previousSlot)
        // Thursday plan, checked on the Tuesday of the following week: the slot was Thursday 5 November.
        val thursday = offDay(OffDayGuard.check(plan(ScheduleType.WEEKLY, listOf(4)), mtx, at("2026-11-10", "09:00"), utc))
        assertEquals(at("2026-11-05", "20:00"), thursday.previousSlot)
        // Monday plan, checked the day after: yesterday's slot.
        val monday = offDay(OffDayGuard.check(plan(ScheduleType.WEEKLY, listOf(1)), mtx, at("2026-11-03", "08:00"), utc))
        assertEquals(at("2026-11-02", "20:00"), monday.previousSlot)
    }

    @Test fun severalDaysUseTheMostRecentSlotAndListEveryDay() {
        val twice = plan(ScheduleType.WEEKLY, listOf(4, 1))
        val wednesday = offDay(OffDayGuard.check(twice, mtx, at("2026-11-04", "09:00"), utc))
        assertEquals(at("2026-11-02", "20:00"), wednesday.previousSlot)
        assertEquals(listOf(1, 4), wednesday.scheduledDays)
        val sunday = offDay(OffDayGuard.check(twice, mtx, at("2026-11-08", "09:00"), utc))
        assertEquals(at("2026-11-05", "20:00"), sunday.previousSlot)
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(twice, mtx, at("2026-11-05", "09:00"), utc))
    }

    @Test fun aDailyPlanRestrictedToSomeDaysIsGuardedOnTheOthers() {
        val allButMonday = plan(ScheduleType.DAILY, listOf(2, 3, 4, 5, 6, 7))
        val monday = offDay(OffDayGuard.check(allButMonday, mtx, at("2026-11-02", "09:00"), utc))
        assertEquals(at("2026-11-01", "20:00"), monday.previousSlot)
        assertEquals(listOf(2, 3, 4, 5, 6, 7), monday.scheduledDays)
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(allButMonday, mtx, at("2026-11-03", "09:00"), utc))
    }

    @Test fun plansOfOtherMedicinesAreNeverGuarded() {
        val weekly = plan(ScheduleType.WEEKLY, listOf(1))
        val offDayInstant = at("2026-11-04", "10:00")
        assertEquals(OffDayDecision.NotHighAlert, OffDayGuard.check(weekly, medicine("Folic acid"), offDayInstant, utc))
        assertEquals(OffDayDecision.NotHighAlert, OffDayGuard.check(weekly, null, offDayInstant, utc))
    }

    @Test fun aHighAlertPlanWithNoDayRestrictionIsNotGuarded() {
        val offDayInstant = at("2026-11-04", "10:00")
        // A daily methotrexate plan is flagged elsewhere as a warning; there is no off day to guard.
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(plan(ScheduleType.DAILY), mtx, offDayInstant, utc))
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(plan(ScheduleType.DAILY, (1..7).toList()), mtx, offDayInstant, utc))
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(plan(ScheduleType.AS_NEEDED), mtx, offDayInstant, utc))
    }

    @Test fun anAlreadyLoggedPreviousSlotIsReportedSoItCannotBeLoggedTwice() {
        val weekly = plan(ScheduleType.WEEKLY, listOf(1))
        val now = at("2026-11-04", "10:00")
        val slot = at("2026-11-02", "20:00")
        assertTrue(offDay(OffDayGuard.check(weekly, mtx, now, utc, listOf(event(slot)))).previousSlotAlreadyLogged)
        assertTrue(offDay(OffDayGuard.check(weekly, mtx, now, utc, listOf(event(slot, DoseAction.SKIPPED)))).previousSlotAlreadyLogged)
        // A snooze does not close the slot, another plan's event is not this plan's, and an earlier week is another slot.
        assertFalse(offDay(OffDayGuard.check(weekly, mtx, now, utc, listOf(event(slot, DoseAction.SNOOZED)))).previousSlotAlreadyLogged)
        assertFalse(offDay(OffDayGuard.check(weekly, mtx, now, utc, listOf(event(slot, planId = "other")))).previousSlotAlreadyLogged)
        assertFalse(offDay(OffDayGuard.check(weekly, mtx, now, utc, listOf(event(at("2026-10-26", "20:00"))))).previousSlotAlreadyLogged)
    }

    @Test fun aPlanThatStartedAfterThePreviousWeekdayHasNoPreviousSlot() {
        val started = plan(ScheduleType.WEEKLY, listOf(1), start = "2026-11-03")
        val decision = offDay(OffDayGuard.check(started, mtx, at("2026-11-04", "10:00"), utc))
        assertNull(decision.previousSlot)
        assertFalse(decision.previousSlotAlreadyLogged)
    }

    @Test fun theWeekdayIsTheLocalOneNotTheUtcOne() {
        val tuesday = plan(ScheduleType.WEEKLY, listOf(2))
        val instant = Instant.parse("2026-11-03T20:00:00Z")
        // 20:00 UTC on Tuesday is already 01:30 on Wednesday in Kolkata.
        assertEquals(OffDayDecision.ScheduledToday, OffDayGuard.check(tuesday, mtx, instant, utc))
        val kolkata = offDay(OffDayGuard.check(tuesday, mtx, instant, ZoneId.of("Asia/Kolkata")))
        assertEquals(at("2026-11-03", "20:00", ZoneId.of("Asia/Kolkata")), kolkata.previousSlot)
        assertEquals(listOf(2), kolkata.scheduledDays)
    }
}
