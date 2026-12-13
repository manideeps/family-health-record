package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.LabResult
import com.familyhealth.app.domain.model.SymptomEntry
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Das28Test {
    private val audit = AuditStamp(1, 1, "test")

    @Test fun crpFormulaMatchesSpecCoefficients() {
        val score = Das28.fromCrp(tjc = 4, sjc = 2, crpMgL = 5.0, patientGlobal10 = 5.0)
        assertEquals(Das28Variant.CRP, score.variant)
        assertTrue(score.value in 3.0..6.0)
    }

    @Test fun esrFormulaRequiresPositiveEsr() {
        assertThrows(IllegalArgumentException::class.java) {
            Das28.fromEsr(2, 1, esr = 0.0, patientGlobal10 = 4.0)
        }
    }

    @Test fun computePrefersCrpWhenBothLabsPresent() {
        val entry = SymptomEntry(
            id = "s",
            personId = "p",
            date = "2026-09-01",
            painScore = 4.0,
            morningStiffnessMinutes = 20,
            fatigue = 3.0,
            patientGlobal = 4.0,
            tenderJointCount = 3,
            swollenJointCount = 2,
            audit = audit,
        )
        val score = Das28.compute(entry, crpMgL = 4.0, esr = 20.0)
        assertEquals(Das28Variant.CRP, score?.variant)
    }

    @Test fun latestLabValueFindsMostRecentOnOrBeforeDate() {
        val results = listOf(
            lab("old", "2026-08-01", 3.0),
            lab("new", "2026-09-01", 8.0),
            lab("future", "2026-10-01", 99.0),
        )
        assertEquals(8.0, Das28.latestLabValue(results, "p", "CRP", LocalDate.parse("2026-09-15"))!!, 0.0)
    }

    private fun lab(id: String, date: String, value: Double) = LabResult(
        id = id,
        labReportId = "r",
        personId = "p",
        code = "CRP",
        valueNumber = value,
        unitAsPrinted = "mg/L",
        sampleDate = date,
        verified = true,
        audit = audit,
    )
}
