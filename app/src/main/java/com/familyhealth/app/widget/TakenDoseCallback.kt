package com.familyhealth.app.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.data.sync.DoseReminderCompletion
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.ReminderKind
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.integration.reminder.ReminderNotifications
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Parameter keys for the Today's doses widget callbacks. */
object WidgetDoseParams {
    val PLAN_ID = ActionParameters.Key<String>("widget_dose_plan_id")
    val SCHEDULED_AT = ActionParameters.Key<Long>("widget_dose_scheduled_at")
    val PERSON_ID = ActionParameters.Key<String>("widget_dose_person_id")
    val EVENT_ID = ActionParameters.Key<String>("widget_dose_event_id")
}

/**
 * The widget's Taken / Given button (DESIGN-V3 R-7). Re-validates the dose against current records
 * ([WidgetDoseRules.checkTaken]), logs it idempotently through the repository (which also completes the matching dose
 * reminder and takes the stock), cancels that reminder's notification, remembers a confirmation row with Undo (R-1),
 * and redraws. Any refusal or failure logs nothing and just redraws.
 */
class TakenDoseCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appContext = context.applicationContext
        try {
            logTaken(appContext, parameters)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Nothing was shown as logged; the redraw below shows the true state.
        }
        HomeWidgetUpdater.updateTodayDoses(appContext)
    }

    private suspend fun logTaken(context: Context, parameters: ActionParameters) {
        val repository = (context as HealthApplication).repository
        val planId = parameters[WidgetDoseParams.PLAN_ID]
        val scheduledAt = parameters[WidgetDoseParams.SCHEDULED_AT]
        val personId = parameters[WidgetDoseParams.PERSON_ID]
        val state = repository.healthState.first()
        val now = Instant.now()
        val check = WidgetDoseRules.checkTaken(
            planId = planId,
            scheduledAt = scheduledAt,
            personId = personId,
            activePlans = state.activePlans,
            medicines = state.medicines,
            doseEvents = state.recentDoseEvents,
            now = now,
            zone = ZoneId.systemDefault(),
        )
        val allowed = check as? WidgetDoseRules.Check.Allowed ?: return
        val slotAt = scheduledAt ?: return
        val loggedAt = now.toEpochMilli()
        val event = repository.logDose(
            LogDose(
                planId = allowed.plan.id,
                scheduledAt = slotAt,
                loggedAt = loggedAt,
                action = DoseAction.TAKEN,
                amount = allowed.amount,
                loggedByUser = LOGGED_BY,
                idempotencyKey = WidgetDoseRules.takenKey(allowed.plan.id, slotAt),
            ),
        )
        // The repository returns an existing event when another tap or device logged this slot first. That is not ours
        // to confirm or undo, so no confirmation row is made for it.
        if (event.action != DoseAction.TAKEN || event.loggedAt != loggedAt) return

        // logDose already marked the reminder DONE; take its notification down so it does not fire or linger.
        val reminderId = state.reminders.firstOrNull {
            it.kind == ReminderKind.DOSE && it.refId == allowed.plan.id && it.originalFireAt == slotAt
        }?.id ?: DoseReminderCompletion.reminderId(allowed.plan.id, slotAt)
        ReminderNotifications.cancel(context, reminderId)

        DoseConfirmationStore(context).put(
            allowed.plan.personId,
            DoseConfirmation(allowed.plan.id, slotAt, event.id, loggedAt, writtenAt = System.currentTimeMillis()),
        )
    }

    private companion object {
        /** Same attribution as the Today tab's one-tap log. */
        const val LOGGED_BY = "Household"
    }
}

/**
 * The widget's Undo (R-1). Works only for the dose the confirmation row is showing, and only inside the repository's
 * 10-minute same-device window; outside it the repository refuses and nothing changes. The confirmation is cleared
 * either way, so a refused Undo does not stay on screen.
 */
class UndoDoseCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appContext = context.applicationContext
        try {
            val personId = parameters[WidgetDoseParams.PERSON_ID]
            val eventId = parameters[WidgetDoseParams.EVENT_ID]
            if (!personId.isNullOrBlank() && !eventId.isNullOrBlank()) {
                val store = DoseConfirmationStore(appContext)
                if (store.get(personId)?.eventId == eventId) {
                    try {
                        (appContext as HealthApplication).repository.undoDoseEvent(eventId)
                    } finally {
                        store.clear(personId)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Refused (window over, already undone, other device): the dose stays as logged; the redraw shows that.
        }
        HomeWidgetUpdater.updateTodayDoses(appContext)
    }
}
