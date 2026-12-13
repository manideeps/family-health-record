package com.familyhealth.app.integration.reminder

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Medicine
import com.familyhealth.app.domain.model.MedicineForm
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DESIGN-V3 R-2 / R-6: when a dose notification may log Taken without opening the app. */
class ReminderActionRulesTest {
    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val audit = AuditStamp(1, 1, "device")

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun medicine(salt: String) =
        Medicine("m", salt = salt, strength = "10 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)

    private fun canTake(highAlert: Boolean, slot: Long, now: Long) =
        ReminderActionRules.canLogTakenFromNotification(highAlert, slot, now, zone)

    @Test
    fun highAlertIsTreatedAsHighAlertAndUnknownToo() {
        assertTrue(ReminderActionRules.treatAsHighAlert(medicine("Methotrexate")))
        assertTrue(ReminderActionRules.treatAsHighAlert(null))
        assertFalse(ReminderActionRules.treatAsHighAlert(medicine("folic acid")))
    }

    @Test
    fun highAlertNeverLogsFromNotificationEvenOnTime() {
        assertFalse(canTake(highAlert = true, slot = at(3, 20), now = at(3, 20, 1)))
        assertFalse(canTake(highAlert = true, slot = at(3, 20), now = at(3, 20)))
    }

    @Test
    fun ordinaryDoseOnTimeOrLateTheSameDayIsAllowed() {
        assertTrue(canTake(highAlert = false, slot = at(3, 8), now = at(3, 8, 5)))
        // Same calendar day, hours past the Today overdue window: still the same day, still allowed.
        assertTrue(canTake(highAlert = false, slot = at(3, 8), now = at(3, 21)))
    }

    @Test
    fun slotJustBeforeMidnightAnsweredWithinTheWindowAfterMidnightIsAllowed() {
        assertTrue(canTake(highAlert = false, slot = at(3, 23, 50), now = at(4, 0, 20)))
        // Exactly the 60 minute edge is not "more than" the window.
        assertTrue(canTake(highAlert = false, slot = at(3, 23, 30), now = at(4, 0, 30)))
    }

    @Test
    fun previousDaySlotPastTheWindowIsRefused() {
        assertFalse(canTake(highAlert = false, slot = at(3, 23, 30), now = at(4, 0, 31)))
        assertFalse(canTake(highAlert = false, slot = at(3, 8), now = at(4, 9)))
        assertFalse(canTake(highAlert = false, slot = at(3, 20), now = at(5, 8)))
    }

    @Test
    fun futureSlotIsNotRefusedByTheLatenessRule() {
        assertTrue(canTake(highAlert = false, slot = at(3, 20), now = at(3, 19)))
    }
}
