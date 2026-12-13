package com.familyhealth.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.RepositorySyncLedger
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.domain.logic.ReminderPersonPreferences
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.LogDose
import com.familyhealth.app.integration.reminder.ReminderNotifications
import com.familyhealth.app.integration.reminder.ReminderReconciler
import com.familyhealth.app.integration.sync.crypto.SyncChunkCodec
import com.familyhealth.app.integration.sync.engine.SyncEngine
import com.familyhealth.app.integration.sync.transport.InMemorySyncTransport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * S6, end to end: a dose logged on one phone closes the other phone's reminder (and its notification) through the sync.
 * Two real repositories, each with its own in-memory database, `sync_state` preferences, device id and clock, exchange through
 * [RepositorySyncLedger] and [SyncEngine] over one shared [InMemorySyncTransport]. The plan is made on A and pulled by B; both
 * phones hold the derived DOSE reminders for today's 20:00 and 21:00 slots.
 *
 * The notification half posts a real notification for B's reminder and runs [ReminderReconciler.reconcile] the way
 * `HealthApplication` does after every data change (its collector over `healthState` is private to the application class, so
 * the same inputs are computed here and handed to the same reconciler). The alarms are not scheduled in this test, see
 * [reconcileLikeTheApp].
 */
@RunWith(AndroidJUnit4::class)
class CrossPhoneDoseDismissalTest {
    private lateinit var context: Context
    private lateinit var slot: Instant
    private lateinit var lateSlot: Instant
    private lateinit var transport: InMemorySyncTransport
    private lateinit var a: Phone
    private lateinit var b: Phone
    private lateinit var reconcilerPreferences: SharedPreferences
    private lateinit var personId: String
    private val audit = AuditStamp(1L, 1L, "test", "Test")
    private val email = "family@example.test"
    private val familyKey = ByteArray(32) { (it + 41).toByte() }
    private val codec = SyncChunkCodec()
    private val phones = mutableListOf<Phone>()
    private val postedReminderIds = mutableListOf<String>()

    private class PhoneContext(base: Context, private val phone: String) : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("cross-$phone-$name", mode)
    }

    private inner class Phone(val id: String, skew: Duration) {
        val clock = MutableClock(slot.minus(Duration.ofMinutes(5)).plus(skew))
        val database: HealthDatabase = TestDatabases.inMemory(context).build()
        val stateStore = SyncStateStore(PhoneContext(context, id))
        val repository = RoomHealthRepository(context, database, "device-$id", "Device $id", syncStateStore = stateStore, clock = clock)
        val engine = SyncEngine(RepositorySyncLedger(repository), transport, codec, familyKey, email)

        fun query(sql: String): List<String> = database.openHelper.readableDatabase.query(sql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { if (cursor.isNull(it)) "null" else cursor.getString(it) })
            }
        }

        suspend fun reminder(at: Instant = slot) =
            repository.healthState.first().reminders.single { it.refId == "plan" && it.originalFireAt == at.toEpochMilli() }

        /** The dose events of both slots, every column, in a form that is the same on every phone once they agree. */
        fun doseEvents(): List<String> = query("SELECT * FROM dose_events ORDER BY scheduledAt, id")

        suspend fun toSchedule(): List<Reminder> = repository.remindersToSchedule(clock.millis(), clock.millis() + Duration.ofHours(49).toMillis())
    }

    @Before fun setup() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        grantNotifications()
        ReminderNotifications.createChannels(context)
        // 19:55 local on A (B's clock runs three minutes ahead): both slots are still ahead and a dose stays inside the undo window.
        slot = LocalDateTime.of(2026, 11, 2, 20, 0).atZone(ZoneId.systemDefault()).toInstant()
        lateSlot = slot.plus(Duration.ofHours(1))
        transport = InMemorySyncTransport(accountEmail = email)
        clearPrefs()
        reconcilerPreferences = context.getSharedPreferences(RECONCILER_PREFS, Context.MODE_PRIVATE)
        a = newPhone("a", Duration.ZERO)
        b = newPhone("b", Duration.ofMinutes(3))
        a.repository.initialize()
        personId = a.repository.healthState.first().people.first().id
        a.repository.upsertMedicine(Medicine("medicine", salt = "Recorded salt", strength = "1 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit))
        a.repository.upsertMedicationPlan(
            MedicationPlan(
                "plan", personId, medicineId = "medicine", label = "Recorded medicine", doseAmount = 1.0, doseUnit = "tablet",
                scheduleType = ScheduleType.DAILY, times = listOf("20:00", "21:00"), startDate = "2026-10-01", audit = audit,
            ),
        )
        a.repository.adjustMedicationStock("plan", 10.0)
        push(a)
        pull(b)
        // Each phone holds its own derived reminders for both slots, nothing logged yet.
        listOf(a, b).forEach { phone ->
            listOf(slot, lateSlot).forEach { assertEquals("${phone.id} $it", ReminderState.SCHEDULED, phone.reminder(it).state) }
        }
    }

    @After fun close() {
        postedReminderIds.forEach { ReminderNotifications.cancel(context, it) }
        phones.forEach { it.database.close() }
        clearPrefs()
    }

    private fun newPhone(id: String, skew: Duration) = Phone(id, skew).also { phones += it }

    private fun clearPrefs() {
        listOf("a", "b").forEach { context.getSharedPreferences("cross-$it-sync_state", Context.MODE_PRIVATE).edit().clear().commit() }
        context.getSharedPreferences(RECONCILER_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun grantNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private suspend fun push(from: Phone) {
        val result = from.engine.push()
        assertTrue("push from ${from.id} failed: ${result.failure}", result.ok)
    }

    private suspend fun pull(to: Phone) {
        val result = to.engine.pull()
        assertTrue("pull on ${to.id} failed: ${result.failure} ${result.origins}", result.ok)
    }

    private suspend fun sync(from: Phone, to: Phone) {
        push(from)
        pull(to)
    }

    private fun tick(vararg on: Phone, by: Duration = Duration.ofSeconds(30)) = on.forEach { it.clock.advance(by) }

    /** What the Today screen's one-tap Taken or Skip writes (`TodayUi.log`): the same repository call and key. */
    private suspend fun logAsToday(phone: Phone, action: DoseAction, at: Instant = slot): DoseEvent = phone.repository.logDose(
        LogDose(
            "plan", scheduledAt = at.toEpochMilli(), loggedAt = phone.clock.millis(), action = action, amount = 1.0,
            loggedByUser = "Household", idempotencyKey = "dose:plan:${at.toEpochMilli()}:$action",
        ),
    )

    // ---- the notification: post one for B's reminder, then run the reconciliation the app runs after a data change ------------

    private val notifications get() = context.getSystemService(NotificationManager::class.java)

    private fun active(reminderId: String) = notifications.activeNotifications.any { it.id == ReminderNotifications.notificationId(reminderId) && it.tag == null }

    private fun awaitUntil(what: String, condition: () -> Boolean) {
        // notify() and cancel() are handled asynchronously by NotificationManagerService, so poll rather than read once.
        val deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(5)
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue(what, condition())
    }

    /** The reminder alarm firing on [phone]: the receiver posts the notification for a live DOSE reminder. */
    private suspend fun postNotificationFor(phone: Phone, reminder: Reminder) {
        postedReminderIds += reminder.id
        assertTrue("the reminder is open on ${phone.id}", reminder.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED))
        ReminderNotifications.show(context, reminder, copy = null, highAlert = false)
        awaitUntil("the dose notification for ${reminder.id} is on screen") { active(reminder.id) }
        reconcileLikeTheApp(phone)
    }

    /**
     * The body of `HealthApplication`'s `healthState.collectLatest` as it concerns notifications: live ids are the reminders of
     * people with reminders on that are SCHEDULED, SNOOZED or FIRED, and anything tracked earlier that is no longer live is
     * cancelled (alarm and notification). `toSchedule` is left empty, a deviation from the app: this test's slots are fixed
     * dates in the past on the real clock, and an alarm for such a time fires at once into the app's own receiver, which would
     * cancel the notification under test for the wrong reason. What the app would schedule is asserted from
     * `remindersToSchedule` instead (see [assertNoAlarmWouldBeScheduled]).
     */
    private suspend fun reconcileLikeTheApp(phone: Phone) {
        val state = phone.repository.healthState.first()
        val enabledPersonIds = ReminderPersonPreferences.enabledPersonIds(state.reminderPersonPreferences)
        val liveIds = state.reminders
            .filter { it.personId in enabledPersonIds }
            .filter { it.state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED, ReminderState.FIRED) }
            .mapTo(linkedSetOf()) { it.id }
        ReminderReconciler(context, reconcilerPreferences).reconcile(liveIds, emptyList())
    }

    private suspend fun assertNoAlarmWouldBeScheduled(phone: Phone, reminder: Reminder) {
        assertTrue("no alarm is scheduled for ${reminder.id}", phone.toSchedule().none { it.id == reminder.id })
        // And the alarm receiver, were it to fire, shows only SCHEDULED and SNOOZED reminders and cancels any other.
        assertFalse(phone.reminder(Instant.ofEpochMilli(reminder.originalFireAt)).state in setOf(ReminderState.SCHEDULED, ReminderState.SNOOZED))
    }

    // ---- the tests -------------------------------------------------------------------------------------------------------

    @Test fun aTakenDoseOnAClosesBsReminderAndCancelsItsNotification() = runBlocking {
        val before = b.reminder()
        postNotificationFor(b, before)
        assertTrue("B would still alarm for the slot", b.toSchedule().any { it.id == before.id })

        tick(a, b)
        val event = logAsToday(a, DoseAction.TAKEN)
        sync(a, b)
        // The reconciler runs after the pull moved B's data, as the app's collector does.
        reconcileLikeTheApp(b)

        val onA = a.reminder()
        val onB = b.reminder()
        assertEquals(ReminderState.DONE, onB.state)
        assertEquals("A's version of the reminder", onA.audit.hlc to onA.audit.hlcDevice, onB.audit.hlc to onB.audit.hlcDevice)
        assertEquals("device-a", onB.audit.hlcDevice)
        assertEquals(listOf(event.id), b.repository.healthState.first().recentDoseEvents.map { it.id })
        assertNoAlarmWouldBeScheduled(b, onB)
        awaitUntil("the dose notification is cancelled on B") { !active(before.id) }
        // B's other slot is untouched.
        assertEquals(ReminderState.SCHEDULED, b.reminder(lateSlot).state)
        assertTrue(b.toSchedule().any { it.originalFireAt == lateSlot.toEpochMilli() })
        assertEquals("B wrote nothing of its own", listOf("0"), b.query("SELECT COUNT(*) FROM change_log WHERE deviceId = 'device-b'"))
        assertTrue(b.database.healthDao().parkedChanges().isEmpty())
    }

    @Test fun aSkippedDoseOnAClosesBsReminderForThatSlot() = runBlocking {
        val before = b.reminder(lateSlot)
        postNotificationFor(b, before)

        tick(a, b)
        logAsToday(a, DoseAction.SKIPPED, lateSlot)
        sync(a, b)
        reconcileLikeTheApp(b)

        val onB = b.reminder(lateSlot)
        assertEquals(ReminderState.DONE, onB.state)
        assertEquals("device-a", onB.audit.hlcDevice)
        assertEquals(DoseAction.SKIPPED, b.repository.healthState.first().recentDoseEvents.single().action)
        assertNoAlarmWouldBeScheduled(b, onB)
        awaitUntil("the dose notification is cancelled on B") { !active(before.id) }
        assertEquals(ReminderState.SCHEDULED, b.reminder(slot).state)
    }

    @Test fun anUndoOnAWithinTheWindowReopensBsReminderAfterTheNextSync() = runBlocking {
        tick(a, b)
        val event = logAsToday(a, DoseAction.TAKEN)
        sync(a, b)
        assertEquals(ReminderState.DONE, b.reminder().state)

        tick(a, b, by = Duration.ofMinutes(1))
        a.repository.undoDoseEvent(event.id)
        // Until A's next push, B still holds the dose and its closed reminder.
        assertEquals(ReminderState.DONE, b.reminder().state)
        sync(a, b)

        val onA = a.reminder()
        val onB = b.reminder()
        assertEquals(ReminderState.SCHEDULED, onA.state)
        assertEquals(ReminderState.SCHEDULED, onB.state)
        assertEquals("device-a", onB.audit.hlcDevice)
        assertEquals(onA.audit.hlc to onA.audit.hlcDevice, onB.audit.hlc to onB.audit.hlcDevice)
        assertTrue(b.repository.healthState.first().recentDoseEvents.isEmpty())
        assertTrue("B alarms for the reopened slot again", b.toSchedule().any { it.id == onB.id })
    }

    @Test fun anUndoOfASnoozedSlotReopensItSnoozedOnB() = runBlocking {
        val pushedTo = slot.plus(Duration.ofMinutes(30)).toEpochMilli()
        tick(a, b)
        a.repository.snoozeReminder(a.reminder().id, pushedTo)
        sync(a, b)
        assertEquals(ReminderState.SNOOZED, b.reminder().state)

        tick(a, b)
        val event = logAsToday(a, DoseAction.TAKEN)
        sync(a, b)
        assertEquals(ReminderState.DONE, b.reminder().state)

        tick(a, b)
        a.repository.undoDoseEvent(event.id)
        sync(a, b)

        listOf(a, b).forEach { phone ->
            val reminder = phone.reminder()
            assertEquals("on ${phone.id}", ReminderState.SNOOZED, reminder.state)
            assertEquals("on ${phone.id}", pushedTo, reminder.fireAt)
        }
    }

    @Test fun bothPhonesLoggingTheSameSlotBeforeSyncingEndWithTheSameDoseEventsAndTheReminderDone() = runBlocking {
        // B's clock is three minutes ahead, so its event is the later one and loses the slot to A's.
        tick(a, b)
        val eventA = logAsToday(a, DoseAction.TAKEN)
        val eventB = logAsToday(b, DoseAction.TAKEN)
        assertEquals(ReminderState.DONE, a.reminder().state)
        assertEquals(ReminderState.DONE, b.reminder().state)

        push(a)
        push(b)
        pull(a)
        pull(b)
        // A second round settles anything the first one only made visible.
        sync(a, b)
        sync(b, a)

        assertEquals(setOf(eventA.id, eventB.id), a.query("SELECT id FROM dose_events").toSet())
        assertEquals("identical dose_events on both phones", a.doseEvents(), b.doseEvents())
        assertEquals(2, a.doseEvents().size)
        listOf(a, b).forEach { phone ->
            assertEquals("reminder on ${phone.id}", ReminderState.DONE, phone.reminder().state)
            assertTrue("nothing parked on ${phone.id}", phone.database.healthDao().parkedChanges().isEmpty())
        }
        // One version of the reminder on both phones.
        assertEquals(a.reminder().audit.hlc to a.reminder().audit.hlcDevice, b.reminder().audit.hlc to b.reminder().audit.hlcDevice)
    }

    private companion object {
        const val RECONCILER_PREFS = "cross-phone-reminder-schedule"
    }
}
