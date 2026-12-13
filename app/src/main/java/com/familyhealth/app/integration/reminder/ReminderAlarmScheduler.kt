package com.familyhealth.app.integration.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.familyhealth.app.domain.model.Reminder

class ReminderAlarmScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    fun schedule(reminder: Reminder): SchedulePrecision {
        val pendingIntent = fireIntent(reminder)
        val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canBeExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.fireAt, pendingIntent)
            return SchedulePrecision.EXACT
        }
        // Preserve the reminder when special access is declined. The UI can explain reduced precision.
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.fireAt, pendingIntent)
        return SchedulePrecision.INEXACT_PERMISSION_REQUIRED
    }

    fun cancel(reminderId: String) {
        alarmManager.cancel(fireIntent(reminderId))
    }

    private fun fireIntent(reminder: Reminder): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode(reminder.id, "fire"),
        Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderIntents.ACTION_FIRE
            data = ReminderIntents.uri(reminder.id, "fire")
            putExtra(ReminderIntents.EXTRA_REMINDER_ID, reminder.id)
            putExtra(ReminderIntents.EXTRA_MESSAGE, reminder.message)
            putExtra(ReminderIntents.EXTRA_KIND, reminder.kind.name)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun fireIntent(reminderId: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode(reminderId, "fire"),
        Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderIntents.ACTION_FIRE
            data = ReminderIntents.uri(reminderId, "fire")
        },
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) ?: PendingIntent.getBroadcast(
        context,
        requestCode(reminderId, "fire"),
        Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderIntents.ACTION_FIRE
            data = ReminderIntents.uri(reminderId, "fire")
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        internal fun requestCode(reminderId: String, action: String): Int =
            "$reminderId:$action".hashCode() and Int.MAX_VALUE
    }
}

enum class SchedulePrecision { EXACT, INEXACT_PERMISSION_REQUIRED }

internal object ReminderIntents {
    const val ACTION_FIRE = "com.familyhealth.app.reminder.FIRE"
    const val ACTION_TAKEN = "com.familyhealth.app.reminder.TAKEN"
    const val ACTION_SKIPPED = "com.familyhealth.app.reminder.SKIPPED"
    const val ACTION_SNOOZE = "com.familyhealth.app.reminder.SNOOZE"
    const val ACTION_ORDER_BOOKED = "com.familyhealth.app.reminder.ORDER_BOOKED"
    const val ACTION_ORDER_DONE = "com.familyhealth.app.reminder.ORDER_DONE"
    const val ACTION_VACCINE_GIVEN = "com.familyhealth.app.reminder.VACCINE_GIVEN"
    const val EXTRA_REMINDER_ID = "reminder_id"
    const val EXTRA_MESSAGE = "message"
    const val EXTRA_KIND = "kind"

    fun uri(reminderId: String, action: String): Uri =
        Uri.Builder().scheme("familyhealth").authority("reminder").appendPath(reminderId).appendPath(action).build()
}
