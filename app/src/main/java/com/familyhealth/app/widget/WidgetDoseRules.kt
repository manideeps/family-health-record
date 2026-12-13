package com.familyhealth.app.widget

import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.logic.MedicationSchedule
import com.familyhealth.app.domain.logic.TodayBoard
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.DoseEvent
import com.familyhealth.app.domain.model.MedicationPlan
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.ScheduleType
import java.time.Instant
import java.time.ZoneId

/**
 * Whether the Today's doses widget may log one dose as taken with a single tap (DESIGN-V3 R-7). The widget is reachable
 * from the lock screen and its parameters come from a PendingIntent, so the callback re-checks everything against the
 * current records instead of trusting what was drawn: the plan must be active, belong to the person on the button, have
 * a known non-high-alert medicine, and the slot must be one of today's scheduled occurrences that is still open.
 * Anything else is refused and the widget just refreshes. Pure, so it is unit-tested on the JVM.
 */
object WidgetDoseRules {
    enum class Refusal {
        /** A parameter was missing, blank or not a real slot time. */
        BAD_REQUEST,
        /** No active plan with that id (stopped, replaced, deleted, or an as-needed plan). */
        PLAN_NOT_ACTIVE,
        /** The plan belongs to someone other than the person on the button. */
        WRONG_PERSON,
        /** The medicine record is missing, so high-alert cannot be ruled out. */
        MEDICINE_UNKNOWN,
        /** High-alert doses are logged in the app, through the full card and the off-day guard (R-2). */
        HIGH_ALERT,
        /** The slot is not one of this plan's scheduled occurrences today. */
        NOT_TODAYS_SLOT,
        /** The slot already has a taken or skipped event. */
        ALREADY_LOGGED,
        /** The slot is not due yet (more than [TodayBoard.DUE_LEAD] away); an early dose is logged in the app. */
        NOT_DUE_YET,
    }

    sealed interface Check {
        /** [amount] is the scheduled amount for that slot (a taper step can differ from the plan's base amount). */
        data class Allowed(val plan: MedicationPlan, val amount: Double) : Check
        data class Refused(val reason: Refusal) : Check
    }

    fun checkTaken(
        planId: String?,
        scheduledAt: Long?,
        personId: String?,
        activePlans: List<MedicationPlan>,
        medicines: List<Medicine>,
        doseEvents: List<DoseEvent>,
        now: Instant,
        zone: ZoneId,
    ): Check {
        if (planId.isNullOrBlank() || scheduledAt == null || scheduledAt <= 0L || personId.isNullOrBlank()) {
            return Check.Refused(Refusal.BAD_REQUEST)
        }
        val plan = activePlans.firstOrNull { it.id == planId && it.active && it.scheduleType != ScheduleType.AS_NEEDED }
            ?: return Check.Refused(Refusal.PLAN_NOT_ACTIVE)
        if (plan.personId != personId) return Check.Refused(Refusal.WRONG_PERSON)
        val medicine = medicines.firstOrNull { it.id == plan.medicineId } ?: return Check.Refused(Refusal.MEDICINE_UNKNOWN)
        if (HighAlertRules.isHighAlert(medicine)) return Check.Refused(Refusal.HIGH_ALERT)

        val dayStart = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
        val dayEnd = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
        val slot = runCatching { MedicationSchedule.occurrences(plan, dayStart, dayEnd, zone) }.getOrNull()
            ?.firstOrNull { it.at.toEpochMilli() == scheduledAt }
            ?: return Check.Refused(Refusal.NOT_TODAYS_SLOT)

        val closed = doseEvents.any {
            it.planId == plan.id && it.scheduledAt == scheduledAt && (it.action == DoseAction.TAKEN || it.action == DoseAction.SKIPPED)
        }
        if (closed) return Check.Refused(Refusal.ALREADY_LOGGED)
        // One tap from a widget must not log a dose hours early by mistake; only due-now and overdue slots qualify.
        if (slot.at.isAfter(now.plus(TodayBoard.DUE_LEAD))) return Check.Refused(Refusal.NOT_DUE_YET)
        return Check.Allowed(plan, slot.amount)
    }

    /** The idempotency key the app uses for the same one-tap log (`TodayUi`, `RoomHealthRepository.recordDoseAction`). */
    fun takenKey(planId: String, scheduledAt: Long): String = "dose:$planId:$scheduledAt:${DoseAction.TAKEN}"
}
