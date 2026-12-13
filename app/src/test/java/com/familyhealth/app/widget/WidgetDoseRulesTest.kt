package com.familyhealth.app.widget

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import com.familyhealth.app.domain.model.ScheduleType
import com.familyhealth.app.widget.WidgetDoseRules.Check
import com.familyhealth.app.widget.WidgetDoseRules.Refusal
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Today's doses widget's Taken callback may log (DESIGN-V3 R-7); the callback logs only on [Check.Allowed]. */
class WidgetDoseRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-09-16T10:00:00Z") // a Wednesday
    private val slot = Instant.parse("2026-09-16T09:00:00Z").toEpochMilli()

    private val folic = Medicine("m-fa", salt = "Folic acid", strength = "5 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)
    private val mtx = Medicine("m-mtx", brandName = "Folitrax", salt = "Methotrexate sodium", strength = "2.5 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)

    private fun plan(
        id: String = "p1",
        medicineId: String = "m-fa",
        personId: String = "person",
        type: ScheduleType = ScheduleType.DAILY,
        days: List<Int> = emptyList(),
        active: Boolean = true,
        amount: Double = 1.0,
    ) = MedicationPlan(
        id, personId, medicineId = medicineId, label = "Plan $id", doseAmount = amount, doseUnit = "tablet",
        scheduleType = type, times = listOf("09:00"), daysOfWeek = days, startDate = "2026-01-01", active = active, audit = audit,
    )

    private fun event(planId: String, at: Long, action: DoseAction) = DoseEvent(
        "e", planId, "person", at, at, action, 1.0, "device", "Household", null, "dose:$planId:$at:$action",
    )

    private fun check(
        planId: String? = "p1",
        scheduledAt: Long? = slot,
        personId: String? = "person",
        plans: List<MedicationPlan> = listOf(plan()),
        medicines: List<Medicine> = listOf(folic),
        events: List<DoseEvent> = emptyList(),
        at: Instant = now,
    ) = WidgetDoseRules.checkTaken(planId, scheduledAt, personId, plans, medicines, events, at, zone)

    private fun assertRefused(reason: Refusal, result: Check) = assertEquals(Check.Refused(reason), result)

    @Test fun anOrdinaryDueDoseIsAllowedWithItsScheduledAmount() {
        val result = check(plans = listOf(plan(amount = 2.0)))
        assertTrue(result is Check.Allowed)
        result as Check.Allowed
        assertEquals("p1", result.plan.id)
        assertEquals(2.0, result.amount, 0.0)
    }

    @Test fun aDoseIsOnlyLoggableFromItsDueWindowOn() {
        // The 09:00 slot: two hours early is refused, twenty minutes early (inside the 30-minute lead) is allowed.
        assertRefused(Refusal.NOT_DUE_YET, check(at = Instant.parse("2026-09-16T07:00:00Z")))
        assertTrue(check(at = Instant.parse("2026-09-16T08:40:00Z")) is Check.Allowed)
    }

    @Test fun missingOrBlankParametersAreRefused() {
        assertRefused(Refusal.BAD_REQUEST, check(planId = null))
        assertRefused(Refusal.BAD_REQUEST, check(planId = " "))
        assertRefused(Refusal.BAD_REQUEST, check(scheduledAt = null))
        assertRefused(Refusal.BAD_REQUEST, check(scheduledAt = 0L))
        assertRefused(Refusal.BAD_REQUEST, check(personId = null))
    }

    @Test fun aPlanThatIsNotActiveIsRefused() {
        assertRefused(Refusal.PLAN_NOT_ACTIVE, check(plans = emptyList()))
        assertRefused(Refusal.PLAN_NOT_ACTIVE, check(planId = "other"))
        assertRefused(Refusal.PLAN_NOT_ACTIVE, check(plans = listOf(plan(active = false))))
        assertRefused(Refusal.PLAN_NOT_ACTIVE, check(plans = listOf(plan(type = ScheduleType.AS_NEEDED))))
    }

    @Test fun aPlanBelongingToSomeoneElseIsRefused() {
        assertRefused(Refusal.WRONG_PERSON, check(personId = "someone-else"))
    }

    @Test fun aHighAlertMedicineIsNeverLoggedFromTheWidget() {
        val weekly = plan(medicineId = "m-mtx", type = ScheduleType.WEEKLY, days = listOf(3))
        assertRefused(Refusal.HIGH_ALERT, check(plans = listOf(weekly), medicines = listOf(mtx)))
        // On its scheduled weekday, off it, or daily: refused on every schedule.
        assertRefused(Refusal.HIGH_ALERT, check(plans = listOf(plan(medicineId = "m-mtx")), medicines = listOf(mtx)))
    }

    @Test fun anUnknownMedicineIsRefusedBecauseHighAlertCannotBeRuledOut() {
        assertRefused(Refusal.MEDICINE_UNKNOWN, check(medicines = emptyList()))
    }

    @Test fun onlyTodaysScheduledSlotsAreAllowed() {
        val yesterday = Instant.parse("2026-09-15T09:00:00Z").toEpochMilli()
        val tomorrow = Instant.parse("2026-09-17T09:00:00Z").toEpochMilli()
        val notASlot = Instant.parse("2026-09-16T09:07:00Z").toEpochMilli()
        assertRefused(Refusal.NOT_TODAYS_SLOT, check(scheduledAt = yesterday))
        assertRefused(Refusal.NOT_TODAYS_SLOT, check(scheduledAt = tomorrow))
        assertRefused(Refusal.NOT_TODAYS_SLOT, check(scheduledAt = notASlot))
    }

    @Test fun aWeeklyPlanOnAnotherWeekdayHasNoSlotToday() {
        val mondaysOnly = plan(type = ScheduleType.WEEKLY, days = listOf(1))
        assertRefused(Refusal.NOT_TODAYS_SLOT, check(plans = listOf(mondaysOnly)))
    }

    @Test fun aSlotThatIsAlreadyTakenOrSkippedIsRefused() {
        assertRefused(Refusal.ALREADY_LOGGED, check(events = listOf(event("p1", slot, DoseAction.TAKEN))))
        assertRefused(Refusal.ALREADY_LOGGED, check(events = listOf(event("p1", slot, DoseAction.SKIPPED))))
    }

    @Test fun aSnoozeOrAnotherPlansEventDoesNotCloseTheSlot() {
        val events = listOf(event("p1", slot, DoseAction.SNOOZED), event("p2", slot, DoseAction.TAKEN))
        assertTrue(check(events = events) is Check.Allowed)
    }

    @Test fun theIdempotencyKeyMatchesTheAppsOneTapLog() {
        assertEquals("dose:p1:$slot:TAKEN", WidgetDoseRules.takenKey("p1", slot))
    }
}
