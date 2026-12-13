package com.familyhealth.app.integration.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import com.familyhealth.app.HealthApplication
import com.familyhealth.app.domain.logic.MedicationSchedule
import com.familyhealth.app.domain.model.DoseAction
import com.familyhealth.app.domain.model.Reminder
import com.familyhealth.app.domain.model.ReminderKind
import com.familyhealth.app.domain.model.ReminderState
import com.familyhealth.app.integration.sync.runtime.FamilySyncRuntime
import com.familyhealth.app.integration.sync.runtime.FamilySyncScheduler
import com.familyhealth.app.integration.sync.runtime.FamilySyncTriggers
import com.familyhealth.app.platform.ReminderPersonPreferencesStore
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderIntents.ACTION_FIRE) return
        val reminderId = intent.getStringExtra(ReminderIntents.EXTRA_REMINDER_ID) ?: return
        val pending = goAsync()
        val application = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val reminder = ReminderRuntime.require().repository.getReminder(reminderId)
                if (reminder != null && reminder.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED)) {
                    if (ReminderPersonPreferencesStore(application).enabled(reminder.personId)) {
                        val loaded = ReminderCopyLoader.loadDose(application, reminder)
                        ReminderNotifications.show(application, reminder, loaded.copy, loaded.highAlert)
                        // After the notification, never before it: another phone may already have logged this dose, and the
                        // sync that follows closes it here. Enqueues work only; no network in the receiver.
                        if (reminder.kind == ReminderKind.DOSE) DoseAlarmSync.request(application)
                    } else {
                        ReminderNotifications.cancel(application, reminderId)
                    }
                } else {
                    ReminderNotifications.cancel(application, reminderId)
                }
            } catch (_: Exception) {
                // A repository/runtime failure must not crash the broadcast process or show stale data.
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * W7: asks for a sync when a dose alarm fires. One [FamilySyncTriggers] per process holds the "at most one request a
 * minute" memory; readiness and the paused/restore-pending state are read from the sync runtime at call time, so it is a
 * no-op when family sync is not set up. A failure here must never reach the notification, so it is swallowed.
 */
internal object DoseAlarmSync {
    @Volatile private var triggers: FamilySyncTriggers? = null

    fun request(application: Context): Boolean = try {
        val current = triggers ?: synchronized(this) {
            triggers ?: FamilySyncTriggers(
                isReady = FamilySyncRuntime::isReady,
                isSuspended = { FamilySyncRuntime.peek()?.status?.let { it.paused || it.restorePending } ?: true },
                hasUnsentChanges = { false },
                requestSoon = { FamilySyncScheduler.syncSoon(application) },
                clock = System::currentTimeMillis,
            ).also { triggers = it }
        }
        current.onDoseAlarm()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}

/**
 * Looks up the person, plan and medicine behind a dose reminder at show time, so the text reflects today's records
 * (rows materialised before this change still carry the old stored message). Any miss or failure returns null and the
 * caller shows the stored message instead: the notification is never dropped and the receiver never crashes.
 */
internal object ReminderCopyLoader {
    suspend fun load(application: Context, reminder: Reminder): ReminderCopy? = loadDose(application, reminder).copy

    /**
     * The copy plus whether the dose must be treated as high-alert. A lookup that fails, or a plan or medicine that
     * cannot be found, is high-alert (see [ReminderActionRules.treatAsHighAlert]); a non-dose reminder is not.
     */
    suspend fun loadDose(application: Context, reminder: Reminder): LoadedDose {
        if (reminder.kind != ReminderKind.DOSE) return LoadedDose(null, highAlert = false)
        return try {
            val repository = (application as? HealthApplication)?.repository ?: return LoadedDose(null, highAlert = true)
            val state = repository.healthState.first()
            val plan = state.allPlans.firstOrNull { it.id == reminder.refId } ?: return LoadedDose(null, highAlert = true)
            val medicine = state.medicines.firstOrNull { it.id == plan.medicineId }
            val person = state.people.firstOrNull { it.id == reminder.personId }
            val zone = ZoneId.systemDefault()
            val slot = reminder.originalFireAt
            val amount = runCatching {
                MedicationSchedule.occurrences(plan, Instant.ofEpochMilli(slot), Instant.ofEpochMilli(slot + 1), zone).firstOrNull()?.amount
            }.getOrNull() ?: plan.doseAmount
            val copy = ReminderCopyBuilder.dose(
                person = person,
                plan = plan,
                medicine = medicine,
                slotAt = slot,
                doseAmount = amount,
                zone = zone,
                locale = Locale.getDefault(),
                is24Hour = DateFormat.is24HourFormat(application),
                text = ResourcesReminderCopyText(application.resources),
            )
            LoadedDose(copy, ReminderActionRules.treatAsHighAlert(medicine))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LoadedDose(null, highAlert = true)
        }
    }

    data class LoadedDose(val copy: ReminderCopy?, val highAlert: Boolean)
}

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(ReminderIntents.EXTRA_REMINDER_ID) ?: return
        val pending = goAsync()
        val application = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val runtime = ReminderRuntime.require()
                val now = System.currentTimeMillis()
                when (intent.action) {
                    ReminderIntents.ACTION_TAKEN -> {
                        // Defence in depth: an old notification (or a late one) may still carry Taken. Re-check before
                        // writing; if refused, log nothing and put back the notification, which now offers Open.
                        val reminder = runtime.repository.getReminder(reminderId) ?: return@launch
                        if (reminder.kind != ReminderKind.DOSE) return@launch
                        val loaded = ReminderCopyLoader.loadDose(application, reminder)
                        if (!ReminderActionRules.canLogTakenFromNotification(loaded.highAlert, reminder.originalFireAt, now, ZoneId.systemDefault())) {
                            if (reminder.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED)) {
                                ReminderNotifications.show(application, reminder, loaded.copy, loaded.highAlert)
                            }
                            return@launch
                        }
                        runtime.repository.recordDoseAction(reminderId, DoseAction.TAKEN, now, runtime.loggedByUser())
                    }
                    ReminderIntents.ACTION_SKIPPED -> runtime.repository.recordDoseAction(
                        reminderId,
                        DoseAction.SKIPPED,
                        now,
                        runtime.loggedByUser(),
                    )
                    ReminderIntents.ACTION_SNOOZE -> {
                        val newTime = now + TimeUnit.MINUTES.toMillis(30)
                        runtime.repository.snoozeReminder(reminderId, newTime)
                        runtime.repository.getReminder(reminderId)?.let(runtime.scheduler::schedule)
                    }
                    ReminderIntents.ACTION_ORDER_BOOKED -> runtime.repository.recordOrderReminderBooked(reminderId)
                    ReminderIntents.ACTION_ORDER_DONE -> runtime.repository.recordOrderReminderDone(reminderId)
                    ReminderIntents.ACTION_VACCINE_GIVEN -> runtime.repository.recordVaccineReminderGiven(reminderId)
                    else -> return@launch
                }
                ReminderNotifications.cancel(application, reminderId)
            } catch (_: Exception) {
                // Keep the notification visible so the user can retry; repository writes are idempotent.
            } finally {
                pending.finish()
            }
        }
    }
}

class ReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in RESCHEDULE_ACTIONS) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val runtime = ReminderRuntime.require()
                val now = System.currentTimeMillis()
                runtime.repository.remindersToSchedule(now, now + LOOKAHEAD_MILLIS)
                    .forEach(runtime.scheduler::schedule)
            } catch (_: Exception) {
                // The next app start/periodic refresh will try again.
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val RESCHEDULE_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
        val LOOKAHEAD_MILLIS = TimeUnit.HOURS.toMillis(49)
    }
}
