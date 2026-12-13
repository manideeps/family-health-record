package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthEventFollowUpRulesTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun event(id: String = "event") =
        HealthEvent(id, "person", "Surgery", HealthEventType.SURGERY, "2025-01-01", audit = audit)

    private fun visit(id: String, date: String, episodeId: String? = "event") =
        Visit(id, "person", date = date, episodeId = episodeId, audit = audit)

    private fun appointment(id: String, date: String, sourceVisitId: String? = null) =
        Appointment(id, "person", date = date, sourceVisitId = sourceVisitId, audit = audit)

    @Test
    fun listsCandidatesOnOrAfterVisitDate() {
        val state = HealthState(
            visits = listOf(visit("visit", "2025-02-01")),
            appointments = listOf(
                appointment("early", "2025-01-15"),
                appointment("linked", "2025-03-01", "visit"),
                appointment("free", "2025-03-15"),
            ),
        )
        assertEquals(listOf("linked", "free"), HealthEventFollowUpRules.candidateAppointments(state, state.visits.single()).map(Appointment::id))
    }

    @Test
    fun validatesSamePersonEventLinkedVisit() {
        val visit = visit("visit", "2025-02-01")
        val followUp = appointment("follow-up", "2025-03-01")
        HealthEventFollowUpRules.validateAssociation(visit, followUp, event())
        assertTrue(
            runCatching {
                HealthEventFollowUpRules.validateAssociation(
                    visit.copy(episodeId = null),
                    followUp,
                    event(),
                )
            }.isFailure,
        )
    }

    @Test
    fun rejectsFollowUpBeforeVisitDate() {
        val visit = visit("visit", "2025-02-01")
        val followUp = appointment("follow-up", "2025-01-20")
        assertTrue(runCatching { HealthEventFollowUpRules.validateAssociation(visit, followUp, event()) }.isFailure)
        assertTrue(
            runCatching { HealthEventFollowUpRules.validateNewFollowUpDate(visit, event(), "2025-01-20") }.isFailure,
        )
    }

    @Test
    fun findsFollowUpBySourceVisitId() {
        val state = HealthState(
            visits = listOf(visit("visit", "2025-02-01")),
            appointments = listOf(appointment("follow-up", "2025-03-01", "visit")),
        )
        assertEquals("follow-up", HealthEventFollowUpRules.followUpAppointment(state, "visit")?.id)
    }
}
