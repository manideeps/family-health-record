package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AppointmentStatus
import com.familyhealth.app.domain.model.Immunization
import com.familyhealth.app.domain.model.ImmunizationStatus
import com.familyhealth.app.domain.model.MedicalOrder
import com.familyhealth.app.domain.model.OrderStatus
import com.familyhealth.app.domain.model.ReminderKind

/** Notification action eligibility; explicit taps only — review/backfill never use these paths. */
object ReminderNotificationActions {
    fun supportsOrderBooked(kind: ReminderKind): Boolean = kind == ReminderKind.ORDER_BOOK

    fun supportsOrderDone(kind: ReminderKind): Boolean = kind == ReminderKind.ORDER_PENDING

    fun supportsVaccineGiven(kind: ReminderKind): Boolean = kind == ReminderKind.VACCINE_DUE

    fun pendingOrdersToBook(orders: List<MedicalOrder>, appointmentId: String): List<MedicalOrder> =
        orders.filter { it.appointmentId == appointmentId && it.status == OrderStatus.PENDING }

    fun unfinishedOrdersToComplete(orders: List<MedicalOrder>, appointmentId: String): List<MedicalOrder> =
        orders.filter { it.appointmentId == appointmentId && it.status in setOf(OrderStatus.PENDING, OrderStatus.BOOKED) }

    fun canMarkVaccineGiven(immunization: Immunization): Boolean =
        immunization.status in setOf(ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE) &&
            VaccineReminders.eligibleForReminders(immunization)

    fun activeAppointmentStatus(status: AppointmentStatus): Boolean =
        status in setOf(AppointmentStatus.PLANNED, AppointmentStatus.BOOKED)
}
