package com.familyhealth.app.integration.reminder

import com.familyhealth.app.domain.logic.HighAlertRules
import com.familyhealth.app.domain.logic.TodayBoard
import com.familyhealth.app.domain.model.Medicine
import java.time.Instant
import java.time.ZoneId

/**
 * When a dose notification may log "Taken" on its own (DESIGN-V3 R-2, R-6, section 6). A notification can fire late
 * (reboot, Doze) or be an old one posted by an earlier build, and a one-tap broadcast has no off-day guard. So the
 * one-tap Taken is only for ordinary doses that are still current; everything else opens the app, where the full
 * dose card and the off-day sheet apply.
 */
object ReminderActionRules {
    /**
     * A high-alert medicine, or one that cannot be resolved (missing plan, medicine or a failed lookup): unknown is
     * treated as high-alert, because the safe failure is "open the app", never "log silently".
     */
    fun treatAsHighAlert(medicine: Medicine?): Boolean = medicine == null || HighAlertRules.isHighAlert(medicine)

    /**
     * Whether "Taken" may be logged straight from a notification. Never for a high-alert dose. Otherwise refused only
     * when the slot is on an earlier local calendar day than [nowAt] **and** more than [TodayBoard.DUE_GRACE]
     * (60 minutes, where Today starts calling a dose overdue) has passed since the slot. A late same-day dose is
     * allowed (Today shows it as overdue and the person is acting on it now), and so is a slot just before midnight
     * answered shortly after it. Yesterday's dose acknowledged this morning is not.
     */
    fun canLogTakenFromNotification(highAlert: Boolean, slotAt: Long, nowAt: Long, zone: ZoneId): Boolean {
        if (highAlert) return false
        val slotDay = Instant.ofEpochMilli(slotAt).atZone(zone).toLocalDate()
        val nowDay = Instant.ofEpochMilli(nowAt).atZone(zone).toLocalDate()
        val pastGrace = nowAt - slotAt > TodayBoard.DUE_GRACE.toMillis()
        return !(slotDay != nowDay && pastGrace)
    }
}
