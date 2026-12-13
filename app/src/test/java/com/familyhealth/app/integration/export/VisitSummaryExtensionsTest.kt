package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class VisitSummaryMiniChartsTest {
    private val audit = AuditStamp(1, 1, "test")
    private val crp = LabTest("CRP", displayName = "C-reactive protein", category = "Inflammation", canonicalUnit = "mg/L", alternateUnits = listOf(UnitConversion("mg/dL", 10.0)))
    private val esr = LabTest("ESR", displayName = "ESR", category = "Inflammation", canonicalUnit = "mm/hr")
    private val doctor = Doctor("doc", "Dr Kumar", specialty = "Rheumatology", usualTests = listOf(DoctorUsualTest(OrderKind.LAB_TEST, labTestCode = "CRP", freeText = "CRP")), audit = audit)

    @Test fun preferredCodesUseDoctorUsualTestsFirst() {
        val codes = VisitSummaryMiniCharts.preferredLabCodes(
            doctor,
            listOf(MedicalOrder("o1", "a", "p", OrderKind.LAB_TEST, labTestCode = "ESR", freeText = "ESR", audit = audit)),
            listOf(crp, esr),
        )
        assertEquals(listOf("CRP", "ESR"), codes)
    }

    @Test fun buildRequiresAtLeastTwoPoints() {
        val results = listOf(
            LabResult("r1", "rep", "p", "CRP", valueNumber = 0.7, unitAsPrinted = "mg/dL", sampleDate = "2026-08-01", verified = true, audit = audit),
            LabResult("r2", "rep", "p", "CRP", valueNumber = 0.5, unitAsPrinted = "mg/dL", sampleDate = "2026-09-01", verified = true, audit = audit),
        )
        val charts = VisitSummaryMiniCharts.build("p", results, listOf(crp), listOf("CRP"))
        assertEquals(1, charts.size)
        assertEquals(2, charts.first().points.size)
    }

    @Test fun buildAttachesMedicationMarkersInChartWindow() {
        val medicine = Medicine("med", salt = "methotrexate", brandName = null, strength = "15 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)
        val plan = MedicationPlan(
            id = "plan",
            personId = "p",
            medicineId = "med",
            label = "Methotrexate",
            doseAmount = 15.0,
            doseUnit = "mg",
            scheduleType = ScheduleType.WEEKLY,
            daysOfWeek = listOf(7),
            times = listOf("20:00"),
            startDate = "2026-08-15",
            audit = audit,
        )
        val results = listOf(
            LabResult("r1", "rep", "p", "CRP", valueNumber = 0.7, unitAsPrinted = "mg/dL", sampleDate = "2026-08-01", verified = true, audit = audit),
            LabResult("r2", "rep", "p", "CRP", valueNumber = 0.5, unitAsPrinted = "mg/dL", sampleDate = "2026-09-01", verified = true, audit = audit),
        )
        val charts = VisitSummaryMiniCharts.build("p", results, listOf(crp), listOf("CRP"), listOf(plan), listOf(medicine))
        assertEquals(1, charts.first().medicationMarkers.size)
        assertTrue(charts.first().medicationMarkers.single().label.contains("started"))
    }

    @Test fun buildOmitsMedicationMarkersOutsideChartWindow() {
        val medicine = Medicine("med", salt = "methotrexate", brandName = null, strength = "15 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)
        val plan = MedicationPlan(
            id = "plan",
            personId = "p",
            medicineId = "med",
            label = "Methotrexate",
            doseAmount = 15.0,
            doseUnit = "mg",
            scheduleType = ScheduleType.WEEKLY,
            daysOfWeek = listOf(7),
            times = listOf("20:00"),
            startDate = "2026-01-01",
            audit = audit,
        )
        val results = listOf(
            LabResult("r1", "rep", "p", "CRP", valueNumber = 0.7, unitAsPrinted = "mg/dL", sampleDate = "2026-08-01", verified = true, audit = audit),
            LabResult("r2", "rep", "p", "CRP", valueNumber = 0.5, unitAsPrinted = "mg/dL", sampleDate = "2026-09-01", verified = true, audit = audit),
        )
        val charts = VisitSummaryMiniCharts.build("p", results, listOf(crp), listOf("CRP"), listOf(plan), listOf(medicine))
        assertTrue(charts.first().medicationMarkers.isEmpty())
    }
}

class VisitSummaryTrendsTest {
    private val audit = AuditStamp(1, 1, "test")

    @Test fun rapid3TrendShowsDirectionAndFlares() {
        val entries = listOf(
            SymptomEntry("s1", "p", "2026-09-01", painScore = 4.0, morningStiffnessMinutes = 30, fatigue = 4.0, patientGlobal = 4.0, rapid3 = 4.0, audit = audit),
            SymptomEntry("s2", "p", "2026-09-10", painScore = 6.0, morningStiffnessMinutes = 45, fatigue = 6.0, patientGlobal = 6.0, rapid3 = 8.0, flare = true, audit = audit),
        )
        val trend = VisitSummaryTrends.rapid3Trend(entries)
        assertNotNull(trend)
        assertTrue(trend!!.contains("4 → 8"))
        assertTrue(trend.contains("2 entries"))
        assertTrue(trend.contains("1 flare period"))
    }
}
