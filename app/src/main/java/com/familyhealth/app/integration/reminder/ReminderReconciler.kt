package com.familyhealth.app.integration.reminder

import android.content.Context
import android.content.SharedPreferences
import com.familyhealth.app.domain.model.Reminder

/** Keeps OS alarms and visible notifications in step with the persisted reminder set. */
class ReminderReconciler(
    private val context: Context,
    private val preferences: SharedPreferences,
    private val scheduler: ReminderAlarmScheduler = ReminderAlarmScheduler(context),
) {
    fun reconcile(liveIds: Set<String>, toSchedule: List<Reminder>) {
        val previousIds = preferences.getStringSet(KEY_IDS, emptySet()).orEmpty().toSet()
        val plan = ReminderIdPlanner.plan(previousIds, liveIds, toSchedule.mapTo(linkedSetOf()) { it.id })

        plan.cancelIds.forEach { reminderId ->
            scheduler.cancel(reminderId)
            ReminderNotifications.cancel(context, reminderId)
        }
        toSchedule.forEach(scheduler::schedule)
        preferences.edit().putStringSet(KEY_IDS, plan.trackedIds).apply()
    }

    private companion object {
        const val KEY_IDS = "scheduled_reminder_ids_v2"
    }
}

internal data class ReminderReconcilePlan(
    val cancelIds: Set<String>,
    val scheduleIds: Set<String>,
    val trackedIds: Set<String>,
)

/** Pure planner used by the reconciler and its JVM test. */
internal object ReminderIdPlanner {
    fun plan(previousIds: Set<String>, liveIds: Set<String>, toScheduleIds: Set<String>): ReminderReconcilePlan =
        ReminderReconcilePlan(
            cancelIds = previousIds - (liveIds + toScheduleIds),
            scheduleIds = toScheduleIds,
            trackedIds = liveIds + toScheduleIds,
        )
}
