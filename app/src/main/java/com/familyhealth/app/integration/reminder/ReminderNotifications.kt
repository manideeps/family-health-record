package com.familyhealth.app.integration.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.familyhealth.app.R
import com.familyhealth.app.domain.model.Reminder
import com.familyhealth.app.domain.model.ReminderKind
import com.familyhealth.app.widget.WidgetActions
import java.time.ZoneId

object ReminderNotifications {
    const val MEDICINES_CHANNEL = "medicines"
    const val TESTS_CHANNEL = "tests_visits"
    const val VACCINES_CHANNEL = "vaccines"
    const val STOCK_CHANNEL = "stock_expiry"
    const val SYNC_CHANNEL = "sync"

    /** All dose notifications share one group per family (DESIGN-V3 R-6). */
    internal const val DOSE_GROUP = "family_health_doses"
    private const val SUMMARY_TAG = "family_health_doses_summary"
    private const val SUMMARY_ID = 1
    private const val SUMMARY_LINES = 5

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(MEDICINES_CHANNEL, "Medicines", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(TESTS_CHANNEL, "Tests and visits", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(VACCINES_CHANNEL, "Vaccines", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(STOCK_CHANNEL, "Stock and expiry", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(SYNC_CHANNEL, "Sync", NotificationManager.IMPORTANCE_MIN).apply { setSound(null, null) },
            ),
        )
    }

    /**
     * Posts [reminder]. [copy] is the composed person/medicine/high-alert text; when it is null (anything could not be
     * looked up) the stored message is shown under the kind's fixed title, so a notification is never dropped.
     *
     * [highAlert] applies to DOSE reminders and defaults to true (unknown is treated as high-alert). A high-alert or
     * late dose gets an Open action in place of Taken, see [ReminderActionRules]. Every broadcast action requires the
     * phone to be unlocked.
     */
    fun show(context: Context, reminder: Reminder, copy: ReminderCopy? = null, highAlert: Boolean = true) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val kind = reminder.kind
        val reminderId = reminder.id
        val title = copy?.title ?: title(context, kind)
        val collapsed = copy?.collapsed ?: reminder.message
        val expanded = copy?.expanded ?: reminder.message
        val builder = NotificationCompat.Builder(context, channel(kind))
            .setSmallIcon(R.drawable.ic_health)
            .setContentTitle(title)
            .setContentText(collapsed)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setContentIntent(contentIntent(context, reminder))
            .setAutoCancel(true)
            .setCategory(if (kind == ReminderKind.DOSE) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_EVENT)
            .setPriority(if (kind == ReminderKind.DOSE) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

        if (kind == ReminderKind.DOSE) {
            // R-6 order: Taken · Snooze 30 min · Skip. Taken becomes Open when the app must guard the dose.
            val oneTapTaken = ReminderActionRules.canLogTakenFromNotification(
                highAlert = highAlert,
                slotAt = reminder.originalFireAt,
                nowAt = System.currentTimeMillis(),
                zone = ZoneId.systemDefault(),
            )
            builder.setGroup(DOSE_GROUP)
            if (oneTapTaken) {
                builder.addAction(lockedAction(context.getString(R.string.notification_action_taken), actionIntent(context, reminderId, ReminderIntents.ACTION_TAKEN)))
            } else {
                builder.addAction(0, context.getString(R.string.notification_action_open), openDoseIntent(context, reminder))
            }
            builder
                .addAction(lockedAction(context.getString(R.string.notification_action_snooze), actionIntent(context, reminderId, ReminderIntents.ACTION_SNOOZE)))
                .addAction(lockedAction(context.getString(R.string.notification_action_skip), actionIntent(context, reminderId, ReminderIntents.ACTION_SKIPPED)))
        }
        if (kind == ReminderKind.ORDER_BOOK) {
            builder.addAction(lockedAction(context.getString(R.string.notification_action_booked), actionIntent(context, reminderId, ReminderIntents.ACTION_ORDER_BOOKED)))
        }
        if (kind == ReminderKind.ORDER_PENDING) {
            builder.addAction(lockedAction(context.getString(R.string.notification_action_done), actionIntent(context, reminderId, ReminderIntents.ACTION_ORDER_DONE)))
        }
        if (kind == ReminderKind.VACCINE_DUE) {
            builder.addAction(lockedAction(context.getString(R.string.notification_action_given), actionIntent(context, reminderId, ReminderIntents.ACTION_VACCINE_GIVEN)))
        }
        val manager = NotificationManagerCompat.from(context)
        manager.notify(notificationId(reminderId), builder.build())
        if (kind == ReminderKind.DOSE) postSummaryIfGrouped(context, manager, notificationId(reminderId), "$title · $collapsed")
    }

    fun cancel(context: Context, reminderId: String) {
        val manager = NotificationManagerCompat.from(context)
        val id = notificationId(reminderId)
        manager.cancel(id)
        // A group summary with fewer than two children left is noise; remove it. The cancelled child is excluded by
        // id because it may still be listed for a moment.
        if (otherDoseNotifications(context, id).size < MIN_GROUPED) manager.cancel(SUMMARY_TAG, SUMMARY_ID)
    }

    /**
     * One summary for the family once two or more dose notifications are on screen; its own tag and id, tap opens
     * Today. The notification just posted ([ownId], [ownLine]) is counted explicitly because the system may not list
     * it yet.
     */
    private fun postSummaryIfGrouped(context: Context, manager: NotificationManagerCompat, ownId: Int, ownLine: String) {
        val others = otherDoseNotifications(context, ownId)
        val count = others.size + 1
        if (count < MIN_GROUPED) return
        val inbox = NotificationCompat.InboxStyle()
        inbox.addLine(ownLine)
        others.take(SUMMARY_LINES - 1).forEach { child ->
            val extras = child.notification.extras
            val line = listOfNotNull(extras.getCharSequence(Notification.EXTRA_TITLE), extras.getCharSequence(Notification.EXTRA_TEXT))
                .joinToString(" · ")
            if (line.isNotBlank()) inbox.addLine(line)
        }
        val summaryTitle = context.resources.getQuantityString(R.plurals.notification_doses_summary, count, count)
        val summary = NotificationCompat.Builder(context, MEDICINES_CHANNEL)
            .setSmallIcon(R.drawable.ic_health)
            .setContentTitle(summaryTitle)
            .setStyle(inbox.setSummaryText(summaryTitle))
            .setGroup(DOSE_GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    ReminderAlarmScheduler.requestCode(SUMMARY_TAG, "open"),
                    WidgetActions.openToday(context, null),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        manager.notify(SUMMARY_TAG, SUMMARY_ID, summary)
    }

    /** Dose notifications currently shown, without the group summary and without [excludingId]. */
    private fun otherDoseNotifications(context: Context, excludingId: Int): List<StatusBarNotification> = runCatching {
        context.getSystemService(NotificationManager::class.java).activeNotifications.filter {
            it.notification.group == DOSE_GROUP &&
                (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                !(it.tag == null && it.id == excludingId)
        }
    }.getOrDefault(emptyList())

    /**
     * Tap target (DESIGN-V3 R-6): a dose opens Today on that dose and a vaccine-due reminder opens the Vaccines screen
     * for its person, both through the slice 2a mapping; every other kind opens Today. Explicit MainActivity intents,
     * so immutable is safe, and the per-reminder request code keeps two reminders from sharing one PendingIntent.
     */
    private fun contentIntent(context: Context, reminder: Reminder): PendingIntent {
        val intent = when (reminder.kind) {
            ReminderKind.DOSE -> WidgetActions.doseIntent(context, reminder.personId, reminder.refId, reminder.originalFireAt)
            ReminderKind.VACCINE_DUE -> WidgetActions.openVaccines(context, reminder.personId)
            else -> WidgetActions.openToday(context, reminder.personId)
        }
        return PendingIntent.getActivity(
            context,
            ReminderAlarmScheduler.requestCode(reminder.id, "open"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** A notification action that writes a record, so it cannot be used from a locked phone (API 31+, no-op below). */
    private fun lockedAction(title: String, intent: PendingIntent): NotificationCompat.Action =
        NotificationCompat.Action.Builder(0, title, intent).setAuthenticationRequired(true).build()

    /**
     * The "Open" action: the same dose destination as the tap, in its own PendingIntent (separate request code) so the
     * dose is logged through the app's full card and guard. Explicit MainActivity intent, so immutable is safe.
     */
    private fun openDoseIntent(context: Context, reminder: Reminder): PendingIntent = PendingIntent.getActivity(
        context,
        ReminderAlarmScheduler.requestCode(reminder.id, "open_action"),
        WidgetActions.doseIntent(context, reminder.personId, reminder.refId, reminder.originalFireAt),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun actionIntent(context: Context, reminderId: String, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            ReminderAlarmScheduler.requestCode(reminderId, action),
            Intent(context, ReminderActionReceiver::class.java).apply {
                this.action = action
                data = ReminderIntents.uri(reminderId, action.substringAfterLast('.').lowercase())
                putExtra(ReminderIntents.EXTRA_REMINDER_ID, reminderId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun channel(kind: ReminderKind): String = when (kind) {
        ReminderKind.DOSE -> MEDICINES_CHANNEL
        ReminderKind.VACCINE_DUE -> VACCINES_CHANNEL
        ReminderKind.STOCK_LOW, ReminderKind.EXPIRY -> STOCK_CHANNEL
        else -> TESTS_CHANNEL
    }

    private fun title(context: Context, kind: ReminderKind): String = context.getString(
        when (kind) {
            ReminderKind.DOSE -> R.string.notification_title_dose
            ReminderKind.VACCINE_DUE -> R.string.notification_title_vaccine
            ReminderKind.STOCK_LOW -> R.string.notification_title_stock_low
            ReminderKind.EXPIRY -> R.string.notification_title_expiry
            ReminderKind.VISIT_TOMORROW -> R.string.notification_title_visit_tomorrow
            else -> R.string.notification_title_default
        },
    )

    internal fun notificationId(reminderId: String) = reminderId.hashCode() and Int.MAX_VALUE

    private const val MIN_GROUPED = 2
}
