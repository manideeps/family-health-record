package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.repository.ConfirmationPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonCsvOnConfirmTest {
    @Test
    fun selectsLabsMedicinesAndVitalsFromPayload() {
        val payload = ConfirmationPayload(
            labReport = com.familyhealth.app.domain.model.LabReport(
                "lab", "person", "doc", sampleDate = "2026-01-01",
                audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device"),
            ),
            labResults = listOf(
                com.familyhealth.app.domain.model.LabResult(
                    "r1", "person", "lab", "CRP", sampleDate = "2026-01-01",
                    audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device"),
                ),
            ),
            medicines = listOf(
                com.familyhealth.app.domain.model.Medicine(
                    "med", salt = "Paracetamol", strength = "500 mg", form = com.familyhealth.app.domain.model.MedicineForm.TABLET,
                    unitPerDose = "1 tablet", audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device"),
                ),
            ),
            vitals = listOf(
                com.familyhealth.app.domain.model.Vital(
                    "v1", "person", 1,
                    type = com.familyhealth.app.domain.model.VitalType.BP,
                    value1 = 120.0, value2 = 80.0, unit = "mmHg",
                    source = com.familyhealth.app.domain.model.VitalSource.MANUAL,
                    audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "device"),
                ),
            ),
        )
        val kinds = com.familyhealth.app.integration.export.PersonCsvOnConfirm.kinds(payload)
        assertEquals(3, kinds.size)
        assertTrue(kinds.contains(com.familyhealth.app.integration.export.PersonCsvOnConfirm.Kind.LABS))
        assertTrue(kinds.contains(com.familyhealth.app.integration.export.PersonCsvOnConfirm.Kind.MEDICINES))
        assertTrue(kinds.contains(com.familyhealth.app.integration.export.PersonCsvOnConfirm.Kind.VITALS))
    }
}

class VitalTrendsTest {
    @Test
    fun buildsBpReadingsSortedByTime() {
        val readings = VitalTrends.bpReadings(
            listOf(
                vital(at = 2, sys = 130.0, dia = 85.0),
                vital(at = 1, sys = 118.0, dia = 76.0),
            ),
            personId = "person",
        )
        assertEquals(2, readings.size)
        assertEquals(118.0, readings.first().systolic, 0.001)
        assertEquals(130.0, readings.last().systolic, 0.001)
    }

    private fun vital(at: Long, sys: Double, dia: Double) = com.familyhealth.app.domain.model.Vital(
        id = "v$at",
        personId = "person",
        at = at,
        type = com.familyhealth.app.domain.model.VitalType.BP,
        value1 = sys,
        value2 = dia,
        unit = "mmHg",
        source = com.familyhealth.app.domain.model.VitalSource.MANUAL,
        audit = com.familyhealth.app.domain.model.AuditStamp(at, at, "device"),
    )
}
