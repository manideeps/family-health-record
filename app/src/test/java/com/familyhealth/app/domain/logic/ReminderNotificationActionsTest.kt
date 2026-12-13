package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class ReminderNotificationActionsTest {
    private val audit = AuditStamp(1, 1, "device")

    @Test fun orderBookedActionOnlyOnOrderBookReminders() {
        assertTrue(ReminderNotificationActions.supportsOrderBooked(ReminderKind.ORDER_BOOK))
        assertFalse(ReminderNotificationActions.supportsOrderBooked(ReminderKind.ORDER_PENDING))
    }

    @Test fun orderDoneActionOnlyOnOrderPendingReminders() {
        assertTrue(ReminderNotificationActions.supportsOrderDone(ReminderKind.ORDER_PENDING))
        assertFalse(ReminderNotificationActions.supportsOrderDone(ReminderKind.ORDER_BOOK))
    }

    @Test fun pendingOrdersToBookFiltersPendingOnly() {
        val orders = listOf(
            MedicalOrder("one", "appt", "person", OrderKind.LAB_TEST, "CBC", "CBC", status = OrderStatus.PENDING, audit = audit),
            MedicalOrder("two", "appt", "person", OrderKind.LAB_TEST, "LFT", "LFT", status = OrderStatus.BOOKED, bookedFor = "2026-10-01", audit = audit),
        )
        assertEquals(1, ReminderNotificationActions.pendingOrdersToBook(orders, "appt").size)
    }

    @Test fun unfinishedOrdersToCompleteIncludesBooked() {
        val orders = listOf(
            MedicalOrder("one", "appt", "person", OrderKind.LAB_TEST, "CBC", "CBC", status = OrderStatus.PENDING, audit = audit),
            MedicalOrder("two", "appt", "person", OrderKind.LAB_TEST, "LFT", "LFT", status = OrderStatus.BOOKED, bookedFor = "2026-10-01", audit = audit),
            MedicalOrder("three", "appt", "person", OrderKind.LAB_TEST, "ESR", "ESR", status = OrderStatus.DONE, audit = audit),
        )
        assertEquals(2, ReminderNotificationActions.unfinishedOrdersToComplete(orders, "appt").size)
    }

    @Test fun vaccineGivenRequiresDueScheduleRow() {
        val due = Immunization(
            IapSchedule.scheduleImmunizationId("child", "MMR", 2),
            "child",
            "MMR",
            2,
            dueDate = "2026-10-01",
            status = ImmunizationStatus.DUE,
            audit = audit,
        )
        val growthSuggested = due.copy(id = "next", code = "Typhoid", documentId = "doc")
        assertTrue(ReminderNotificationActions.canMarkVaccineGiven(due))
        assertFalse(ReminderNotificationActions.canMarkVaccineGiven(growthSuggested))
    }
}
