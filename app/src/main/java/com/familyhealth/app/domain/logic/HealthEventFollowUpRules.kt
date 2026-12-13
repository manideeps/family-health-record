package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.AppointmentStatus
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Visit
import java.time.LocalDate

/** Explicit follow-up appointment links from health-event visits. Never auto-associates from review/backfill UI. */
object HealthEventFollowUpRules {
    const val hint =
        "Link a follow-up appointment only through explicit choices here. Review confirmation still creates its own source-linked appointments when you confirm a document."

    fun eventVisits(state: HealthState, eventId: String): List<Visit> =
        state.visits
            .filter { it.episodeId == eventId && it.audit.deletedAt == null }
            .sortedByDescending { it.date }

    fun followUpAppointment(state: HealthState, visitId: String): Appointment? =
        state.appointments.firstOrNull { it.sourceVisitId == visitId && it.audit.deletedAt == null }

    fun candidateAppointments(state: HealthState, visit: Visit): List<Appointment> {
        val current = followUpAppointment(state, visit.id)
        return state.appointments.filter { appointment ->
            appointment.personId == visit.personId &&
                appointment.audit.deletedAt == null &&
                appointment.status in ACTIVE_STATUSES &&
                (appointment.sourceVisitId == null || appointment.sourceVisitId == visit.id || appointment.id == current?.id) &&
                isEligibleFollowUpDate(visit, appointment)
        }.sortedWith(compareBy({ it.date }, { it.id }))
    }

    fun validateAssociation(visit: Visit, appointment: Appointment, event: HealthEvent?) {
        require(visit.episodeId != null) { "Link this visit to the health event before associating a follow-up appointment." }
        require(event != null && visit.episodeId == event.id) { "This visit is not linked to the health event." }
        require(visit.personId == event.personId) { "Visit and event must belong to the same person." }
        require(appointment.personId == visit.personId) { "Follow-up appointment must belong to the same person." }
        require(appointment.status in ACTIVE_STATUSES) {
            "Only planned or booked appointments can be linked as follow-ups."
        }
        require(isEligibleFollowUpDate(visit, appointment)) {
            "Follow-up date must be on or after the source visit date."
        }
    }

    fun validateNewFollowUpDate(visit: Visit, event: HealthEvent?, date: String) {
        require(visit.episodeId != null) { "Link this visit to the health event before creating a follow-up appointment." }
        require(event != null && visit.episodeId == event.id) { "This visit is not linked to the health event." }
        val parsed = LocalDate.parse(date.trim())
        val visitDate = LocalDate.parse(visit.date)
        require(!parsed.isBefore(visitDate)) { "Follow-up date must be on or after the source visit date." }
    }

    private val ACTIVE_STATUSES = setOf(AppointmentStatus.PLANNED, AppointmentStatus.BOOKED)

    private fun isEligibleFollowUpDate(visit: Visit, appointment: Appointment): Boolean {
        val visitDate = runCatching { LocalDate.parse(visit.date) }.getOrNull() ?: return false
        val appointmentDate = runCatching { LocalDate.parse(appointment.date) }.getOrNull() ?: return false
        return !appointmentDate.isBefore(visitDate)
    }
}
