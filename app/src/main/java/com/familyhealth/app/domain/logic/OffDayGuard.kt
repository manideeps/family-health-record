package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import java.time.Instant
import java.time.ZoneId

/** What the dose-logging UI must do before it writes a dose for a plan (DESIGN-V3 R-2). */
sealed interface OffDayDecision {
    /** Not a high-alert plan: log as before. */
    data object NotHighAlert : OffDayDecision

    /** High-alert, and either scheduled today or not restricted to particular days: log as before. */
    data object ScheduledToday : OffDayDecision

    /**
     * High-alert, restricted to [scheduledDays] (ISO, 1 = Monday), and today is not one of them.
     * [previousSlot] is the latest scheduled slot at or before now, or null when the plan has none in the last week.
     * [previousSlotAlreadyLogged] is true when that slot already has a taken or skipped event, so a "taken late"
     * log would duplicate it.
     */
    data class OffDay(
        val previousSlot: Instant?,
        val previousSlotAlreadyLogged: Boolean,
        val scheduledDays: List<Int>,
    ) : OffDayDecision
}

/**
 * The off-day guard for high-alert medicines (DESIGN-V3 R-2). A weekly methotrexate dose logged on the wrong
 * weekday must never be written silently, so the UI asks first. Pure: no clock, no storage.
 */
object OffDayGuard {
    /** A weekly plan's previous slot is at most 7 days back; one more day covers a slot just before midnight. */
    private const val LOOKBACK_SECONDS = 8L * 86_400

    fun check(
        plan: MedicationPlan,
        medicine: Medicine?,
        now: Instant,
        zone: ZoneId,
        events: List<DoseEvent> = emptyList(),
    ): OffDayDecision {
        if (!HighAlertRules.isHighAlert(medicine)) return OffDayDecision.NotHighAlert
        val days = HighAlertRules.scheduledDays(plan)
        if (days.isEmpty() || now.atZone(zone).dayOfWeek.value in days) return OffDayDecision.ScheduledToday
        val previous = MedicationSchedule.occurrences(plan, now.minusSeconds(LOOKBACK_SECONDS), now.plusSeconds(1), zone)
            .lastOrNull { !it.at.isAfter(now) }
            ?.at
        val logged = previous != null && events.any {
            it.planId == plan.id && it.personId == plan.personId && it.scheduledAt == previous.toEpochMilli() && it.action != DoseAction.SNOOZED
        }
        return OffDayDecision.OffDay(previous, logged, days)
    }
}
