package com.familyhealth.app.integration.sync.runtime

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.familyhealth.app.R
import com.familyhealth.app.integration.reminder.ReminderNotifications
import com.familyhealth.app.widget.WidgetActions

/**
 * Sync's notifications, on the existing minimum-importance `sync` channel (created by
 * [ReminderNotifications.createChannels]): silent, no heads-up, and shown only in the shade. The text carries no
 * names, accounts or record details, and nothing is logged. Tapping the reconnect prompt opens the app.
 */
class FamilySyncNotifications(context: Context) : ReconnectNotifier {
    private val context = context.applicationContext

    override fun show() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            context,
            OPEN_REQUEST_CODE,
            WidgetActions.openToday(context, null),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ReminderNotifications.SYNC_CHANNEL)
            .setSmallIcon(R.drawable.ic_health)
            .setContentTitle(context.getString(R.string.sync_reconnect_notification_title))
            .setContentText(context.getString(R.string.sync_reconnect_notification_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.sync_reconnect_notification_text)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        NotificationManagerCompat.from(context).notify(RECONNECT_TAG, RECONNECT_ID, notification)
    }

    override fun clear() {
        NotificationManagerCompat.from(context).cancel(RECONNECT_TAG, RECONNECT_ID)
    }

    companion object {
        private const val RECONNECT_TAG = "family_sync_reconnect"
        private const val RECONNECT_ID = 2
        private const val OPEN_REQUEST_CODE = 0x5F52

        /** The notification Android requires while expedited work runs as a foreground service (API 29 and 30 only). */
        fun foregroundNotification(context: Context): Notification =
            NotificationCompat.Builder(context, ReminderNotifications.SYNC_CHANNEL)
                .setSmallIcon(R.drawable.ic_health)
                .setContentTitle(context.getString(R.string.sync_foreground_notification_title))
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build()

        const val FOREGROUND_ID = 0x5F53
    }
}
