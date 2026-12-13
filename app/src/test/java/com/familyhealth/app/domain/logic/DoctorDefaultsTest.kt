package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class DoctorDefaultsTest {
    private val audit = AuditStamp(1, 1, "device")
    private val doctor = Doctor("doc", "Dr Patel", defaultLeadDaysForTests = 10, audit = audit)

    private fun usual(code: String, fasting: Boolean = false) = DoctorUsualTest(
        kind = OrderKind.LAB_TEST,
        labTestCode = code,
        freeText = code,
        fasting = fasting,
    )

    private fun order(code: String, appointmentId: String = "appt") = MedicalOrder(
        id = "order-$code",
        appointmentId = appointmentId,
        personId = "person",
        kind = OrderKind.LAB_TEST,
        labTestCode = code,
        freeText = code,
        audit = audit,
    )

    @Test fun validateLeadDaysAllowsZero() {
        assertEquals(0, DoctorDefaults.validateLeadDays(0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun validateLeadDaysRejectsNegative() {
        DoctorDefaults.validateLeadDays(-1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun validateLeadDaysRejectsVeryLargeValues() {
        DoctorDefaults.validateLeadDays(91)
    }

    @Test fun learnFromOrdersAddsDistinctTestsWithoutRemovingExisting() {
        val existing = listOf(usual("CBC"))
        val learned = DoctorDefaults.learnFromOrders(
            existing,
            listOf(order("CBC"), order("ESR"), order("CRP"), order("ESR")),
        )
        assertEquals(listOf("CBC", "ESR", "CRP"), learned.map { it.labTestCode })
    }

    @Test fun applyProposalsSkipExistingOrders() {
        val appointment = Appointment("appt", "person", doctorId = doctor.id, date = "2026-10-14", audit = audit)
        val proposals = DoctorDefaults.applyProposals(
            appointment = appointment,
            doctor = doctor.copy(usualTests = listOf(usual("CBC"), usual("ESR"), usual("LFT", fasting = true))),
            existingOrders = listOf(order("CBC")),
            catalog = listOf(LabTest("LFT", displayName = "LFT", category = "LFT", defaultTurnaroundDays = 2, fastingRequired = true)),
        )
        assertEquals(listOf("ESR", "LFT"), proposals.map { it.labTestCode })
        assertTrue(proposals.last().fasting)
        assertEquals(2, proposals.last().turnaroundDays)
    }

    @Test fun applyOrderIdIsStable() {
        val key = DoctorDefaults.matchKey(usual("CBC"))
        assertEquals(
            DoctorDefaults.applyOrderId(key, "appt"),
            DoctorDefaults.applyOrderId(key, "appt"),
        )
    }

    @Test fun inheritLeadDaysUsesDoctorDefault() {
        val appointment = Appointment("appt", "person", doctorId = doctor.id, leadDaysForTests = 7, date = "2026-10-14", audit = audit)
        assertEquals(10, DoctorDefaults.inheritLeadDays(appointment, doctor).leadDaysForTests)
    }

    @Test fun preparedDoctorNormalizesBlankUsualTests() {
        val prepared = DoctorDefaults.preparedDoctor(
            doctor,
            defaultLeadDaysForTests = 8,
            notes = "  Bring prior reports  ",
            usualTests = listOf(
                DoctorUsualTest(freeText = "  ", labTestCode = "CBC"),
                DoctorUsualTest(freeText = "ESR", labTestCode = null),
            ),
        )
        assertEquals(8, prepared.defaultLeadDaysForTests)
        assertEquals("Bring prior reports", prepared.notes)
        assertEquals(2, prepared.usualTests.size)
    }
}
