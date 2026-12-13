package com.familyhealth.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Reminder
import com.familyhealth.app.domain.model.ReminderKind
import com.familyhealth.app.integration.reminder.ReminderNotifications
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Posts real dose notifications on the device and reads them back from the NotificationManager, so the action set and
 * the unlock requirement are checked on Android itself rather than only in JVM rule tests: a record-writing action must
 * require the phone to be unlocked, and a high-alert dose must offer Open instead of a one-tap Taken.
 */
@RunWith(AndroidJUnit4::class)
class ReminderNotificationDeviceTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val ids = listOf("device-test-plain", "device-test-high-alert")

    @Before fun grantNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @After fun cleanUp() = ids.forEach { ReminderNotifications.cancel(context, it) }

    private fun post(id: String, highAlert: Boolean): android.app.Notification {
        val now = System.currentTimeMillis()
        val reminder = Reminder(
            id = id, personId = "person", kind = ReminderKind.DOSE, refId = "plan-$id", fireAt = now,
            message = "Sample dose", audit = AuditStamp(now, now, "device"),
        )
        ReminderNotifications.show(context, reminder, copy = null, highAlert = highAlert)
        // notify() is enqueued asynchronously by NotificationManagerService, so read back for up to 5 s, not once.
        var posted: android.service.notification.StatusBarNotification? = null
        val deadline = System.currentTimeMillis() + 5_000
        while (posted == null && System.currentTimeMillis() < deadline) {
            posted = manager.activeNotifications.firstOrNull { it.notification.extras.getCharSequence("android.text")?.toString() == "Sample dose" && it.notification.actions?.isNotEmpty() == true && it.id == ReminderNotifications.notificationId(id) }
            if (posted == null) Thread.sleep(100)
        }
        assertTrue("dose notification $id was posted", posted != null)
        return posted!!.notification
    }

    @Test fun anOrdinaryDueDoseOffersTakenSnoozeSkipAndEachRequiresUnlock() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val actions = post("device-test-plain", highAlert = false).actions
        assertEquals(listOf("Taken", "Snooze 30 min", "Skip"), actions.map { it.title.toString() })
        actions.forEach { assertTrue("${it.title} must require unlock", it.isAuthenticationRequired) }
    }

    @Test fun aHighAlertDoseOffersOpenInsteadOfTaken() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val actions = post("device-test-high-alert", highAlert = true).actions
        assertEquals(listOf("Open", "Snooze 30 min", "Skip"), actions.map { it.title.toString() })
        // Open only starts the app (behind the keyguard anyway); the two record-writing actions require unlock.
        actions.drop(1).forEach { assertTrue("${it.title} must require unlock", it.isAuthenticationRequired) }
    }
}
