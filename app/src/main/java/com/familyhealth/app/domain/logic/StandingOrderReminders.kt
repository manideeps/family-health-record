package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.logic.ReminderDraft
import com.familyhealth.app.domain.model.ReminderKind
import com.familyhealth.app.domain.model.StandingOrder
import com.familyhealth.app.domain.model.StandingOrderStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** TEST_DUE_STANDING reminders for user-confirmed standing orders only. */
object StandingOrderReminders {
    fun create(
        order: StandingOrder,
        planStartDate: LocalDate,
        zoneId: ZoneId,
        today: LocalDate,
        leadDays: Int = 7,
    ): List<ReminderDraft> {
        if (order.status != StandingOrderStatus.ACTIVE) return emptyList()
        val dueDate = StandingOrderFulfilment.dueDate(order, planStartDate, zoneId)
        val fireDate = dueDate.minusDays(leadDays.toLong()).let { candidate -> if (candidate.isBefore(today)) today else candidate }
        if (fireDate.isAfter(dueDate)) return emptyList()
        return listOf(
            ReminderDraft(
                ReminderKind.TEST_DUE_STANDING,
                order.id,
                fireDate.atTime(LocalTime.of(9, 0)).atZone(zoneId).toInstant(),
                "${order.freeText} due · your doctor may want this checked regularly",
            ),
        )
    }
}
