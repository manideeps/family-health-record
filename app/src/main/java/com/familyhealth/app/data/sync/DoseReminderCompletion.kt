package com.familyhealth.app.data.sync

import com.familyhealth.app.data.local.HealthDao
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.local.entity
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.sync.ChangeLogMerger
import com.familyhealth.app.domain.sync.SyncChangeRecord
import java.util.UUID

/**
 * The reminder kinds whose rows are derived on each phone from plans, stock, vaccines and standing orders. Their SCHEDULED
 * rows are local state: created, regenerated and deleted without a change-log row, at the lowest version (0). Only a state
 * transition (done, snoozed, dismissed, an undo that reopens) is logged and synced. Every other kind (the appointment
 * reminders) is a record the user's own action created, and syncs like one.
 */
internal object DerivedReminders {
    val kinds: Set<ReminderKind> = setOf(
        ReminderKind.DOSE,
        ReminderKind.VACCINE_DUE,
        ReminderKind.STOCK_LOW,
        ReminderKind.EXPIRY,
        ReminderKind.TEST_DUE_STANDING,
    )

    fun isDerived(kind: ReminderKind): Boolean = kind in kinds
}

/** Cross-phone dose reminder completion; idempotent and explicit only. */
internal object DoseReminderCompletion {
    fun reminderId(planId: EntityId, scheduledAt: Long): EntityId =
        UUID.nameUUIDFromBytes("dose:$planId:$scheduledAt".toByteArray()).toString()

    /**
     * Completes the reminder of an imported dose, without logging anything: the reminder carries the version of the DoseEvent
     * change that moved it, so it is ordered like any other transition. A reminder that already holds a newer version stays.
     */
    suspend fun reconcileImportedDose(dao: HealthDao, event: DoseEvent, change: SyncChangeRecord) {
        val scheduledAt = event.scheduledAt ?: return
        if (event.action !in setOf(DoseAction.TAKEN, DoseAction.SKIPPED, DoseAction.SNOOZED)) return
        val reminder = dao.reminder(reminderId(event.planId, scheduledAt))?.domain() ?: return
        if (reminder.state in setOf(ReminderState.DONE, ReminderState.DISMISSED)) return
        val nextState = when (event.action) {
            DoseAction.TAKEN, DoseAction.SKIPPED -> ReminderState.DONE
            DoseAction.SNOOZED -> ReminderState.SNOOZED
            else -> return
        }
        if (reminder.state == nextState) return
        if (!ChangeLogMerger.incomingWins(change, reminder.audit)) return
        val stamped = reminder.audit.copy(
            updatedAt = change.at,
            updatedBy = change.deviceId,
            updatedByName = change.deviceDisplayName,
            hlc = change.lamport,
            hlcDevice = change.deviceId,
        )
        dao.putReminder(reminder.copy(state = nextState, audit = stamped).entity())
    }
}
