package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class VisitSummaryBuilderTest {
    private val audit = AuditStamp(1, 1, "test", "Test")
    private val person = Person("person-a", "A", dateOfBirth = "1990-01-01", colorArgb = 0L, audit = audit)
    private val other = person.copy(id = "person-b", name = "B")
    private val today = LocalDate.of(2026, 9, 16)
    private fun appointment(id: String, owner: String) = Appointment(id, owner, date = "2026-10-14", audit = audit)
    private fun report(id: String, owner: String) = LabReport(id, owner, "doc-$id", sampleDate = "2026-09-10", audit = audit)
    private fun result(id: String, owner: String, report: String, date: String, value: Double) = LabResult(id, report, owner, "CRP", valueNumber = value,
        unitAsPrinted = "mg/L", sampleDate = date, verified = true, audit = audit)

    @Test fun summaryUsesAppointmentOwnerAndQuestionsWithoutOtherPatientsRecords() {
        val appt = appointment("a", person.id).copy(questions = listOf("Question for A"))
        val state = HealthState(people = listOf(person, other), selectedPersonId = other.id, appointments = listOf(appt),
            allergies = listOf(Allergy("a", person.id, "Recorded allergy", audit = audit), Allergy("b", other.id, "SECRET", audit = audit)),
            pendingOrders = listOf(MedicalOrder("oa", appt.id, person.id, OrderKind.NOTE, freeText = "Bring records", audit = audit),
                MedicalOrder("ob", appt.id, other.id, OrderKind.NOTE, freeText = "SECRET", audit = audit)),
            labReports = listOf(report("ra", person.id), report("rb", other.id)),
            recentLabs = listOf(result("a", person.id, "ra", "2026-09-10", 0.04), result("b", other.id, "rb", "2026-09-10", 999.0), result("bad", person.id, "rb", "2026-09-10", 888.0)))
        val summary = VisitSummaryBuilder.build(state, person.id, appt.id, today)
        assertEquals("A", summary.personName)
        assertEquals(listOf("Question for A"), summary.questions)
        assertFalse(summary.toString().contains("SECRET"))
        assertEquals(1, summary.recentResults.size)
        assertTrue(summary.recentResults.single().contains("0.04 mg/L"))
    }

    @Test fun resultsRespectVisitPeriodAndIncludeEarlierValueWithItsOwnUnit() {
        val appt = appointment("a", person.id).copy(sourceVisitId = "visit")
        val previous = result("old", person.id, "r", "2026-08-01", 0.2).copy(unitAsPrinted = "mg/dL")
        val current = result("new", person.id, "r", "2026-09-10", 0.04)
        val state = HealthState(people = listOf(person), appointments = listOf(appt),
            visits = listOf(Visit("visit", person.id, date = "2026-09-01", audit = audit)),
            labReports = listOf(report("r", person.id)), recentLabs = listOf(previous, current,
                current.copy(id = "future", sampleDate = "2027-01-01"), current.copy(id = "unchecked", verified = false), current.copy(id = "deleted", audit = audit.copy(deletedAt = 1))))
        val summary = VisitSummaryBuilder.build(state, person.id, appt.id, today)
        assertEquals(1, summary.recentResults.size)
        assertTrue(summary.recentResults.single().contains("previous 0.2 mg/dL on 2026-08-01"))
        assertEquals("Since visit on 2026-09-01 through 2026-09-16", summary.period)
    }

    @Test fun medicineSummaryIncludesSaltAndWeeklyDayInsteadOfAmbiguousBrandOnly() {
        val medicine = Medicine("med", "Sample brand", "Recorded salt", "5 mg", MedicineForm.TABLET, "tablet", audit = audit)
        val plan = MedicationPlan(id = "plan", personId = person.id, medicineId = medicine.id, label = "Sample brand", doseAmount = 1.0, doseUnit = "tablet", scheduleType = ScheduleType.WEEKLY,
            times = listOf("20:00"), daysOfWeek = listOf(7), startDate = "2026-08-01", audit = audit)
        val summary = VisitSummaryBuilder.build(HealthState(people = listOf(person), medicines = listOf(medicine), activePlans = listOf(plan), allPlans = listOf(plan)), person.id, today = today)
        assertTrue(summary.currentMedicines.single().contains("Recorded salt"))
        assertTrue(summary.currentMedicines.single().contains("once a week on Sunday at 20:00"))
    }

    @Test fun medicationSideEffectsAppearInVisitSummaryPeriod() {
        val plan = MedicationPlan(id = "plan", personId = person.id, medicineId = "med", label = "Methotrexate", doseAmount = 15.0, doseUnit = "mg", scheduleType = ScheduleType.WEEKLY, times = listOf("20:00"), daysOfWeek = listOf(7), startDate = "2026-08-01", audit = audit)
        val effect = MedicationSideEffect("se1", plan.id, person.id, java.time.LocalDate.of(2026, 9, 10).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), "mild nausea", audit)
        val appt = appointment("a", person.id).copy(sourceVisitId = "visit")
        val state = HealthState(
            people = listOf(person),
            appointments = listOf(appt),
            visits = listOf(Visit("visit", person.id, date = "2026-09-01", audit = audit)),
            activePlans = listOf(plan),
            allPlans = listOf(plan),
            medicationSideEffects = listOf(effect),
        )
        val summary = VisitSummaryBuilder.build(state, person.id, appt.id, today)
        assertEquals(1, summary.medicationSideEffects.size)
        assertTrue(summary.medicationSideEffects.single().contains("Methotrexate: mild nausea"))
    }

    @Test fun wrongAppointmentOwnerCannotGenerateSummary() {
        val state = HealthState(people = listOf(person, other), appointments = listOf(appointment("b", other.id)))
        assertThrows(IllegalArgumentException::class.java) { VisitSummaryBuilder.build(state, person.id, "b", today) }
    }

    @Test fun doctorUsualTestsProduceMiniChartsWhenHistoryExists() {
        val crp = LabTest("CRP", displayName = "C-reactive protein", category = "Inflammation", canonicalUnit = "mg/L", alternateUnits = listOf(UnitConversion("mg/dL", 10.0)))
        val doctor = Doctor("doc", "Dr Kumar", specialty = "Rheumatology", usualTests = listOf(DoctorUsualTest(OrderKind.LAB_TEST, labTestCode = "CRP", freeText = "CRP")), audit = audit)
        val appt = appointment("a", person.id).copy(doctorId = "doc", sourceVisitId = "visit")
        val results = listOf(
            result("r1", person.id, "r", "2026-08-01", 0.2).copy(unitAsPrinted = "mg/dL"),
            result("r2", person.id, "r", "2026-09-10", 0.04),
        )
        val state = HealthState(
            people = listOf(person),
            doctors = listOf(doctor),
            appointments = listOf(appt),
            visits = listOf(Visit("visit", person.id, date = "2026-09-01", audit = audit)),
            labReports = listOf(report("r", person.id)),
            recentLabs = results,
            labCatalog = listOf(crp),
        )
        val summary = VisitSummaryBuilder.build(state, person.id, appt.id, today)
        assertEquals(1, summary.labTrendCharts.size)
        assertEquals("CRP", summary.labTrendCharts.first().code)
    }

    @Test fun miniChartsIncludeMedicationMarkersFromPlanHistory() {
        val crp = LabTest("CRP", displayName = "C-reactive protein", category = "Inflammation", canonicalUnit = "mg/L", alternateUnits = listOf(UnitConversion("mg/dL", 10.0)))
        val doctor = Doctor("doc", "Dr Kumar", specialty = "Rheumatology", usualTests = listOf(DoctorUsualTest(OrderKind.LAB_TEST, labTestCode = "CRP", freeText = "CRP")), audit = audit)
        val medicine = Medicine("med", salt = "methotrexate", brandName = null, strength = "15 mg", form = MedicineForm.TABLET, unitPerDose = "tablet", audit = audit)
        val plan = MedicationPlan(
            id = "plan",
            personId = person.id,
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
        val appt = appointment("a", person.id).copy(doctorId = "doc", sourceVisitId = "visit")
        val results = listOf(
            result("r1", person.id, "r", "2026-08-01", 0.2).copy(unitAsPrinted = "mg/dL"),
            result("r2", person.id, "r", "2026-09-10", 0.04),
        )
        val state = HealthState(
            people = listOf(person),
            doctors = listOf(doctor),
            medicines = listOf(medicine),
            allPlans = listOf(plan),
            activePlans = listOf(plan),
            appointments = listOf(appt),
            visits = listOf(Visit("visit", person.id, date = "2026-09-01", audit = audit)),
            labReports = listOf(report("r", person.id)),
            recentLabs = results,
            labCatalog = listOf(crp),
        )
        val summary = VisitSummaryBuilder.build(state, person.id, appt.id, today)
        assertEquals(1, summary.labTrendCharts.first().medicationMarkers.size)
    }

    @Test fun rapid3TrendAppearsInVisitSummary() {
        val appt = appointment("a", person.id).copy(sourceVisitId = "visit")
        val state = HealthState(
            people = listOf(person),
            appointments = listOf(appt),
            visits = listOf(Visit("visit", person.id, date = "2026-09-01", audit = audit)),
            symptoms = listOf(
                SymptomEntry("s1", person.id, "2026-09-05", painScore = 4.0, morningStiffnessMinutes = 20, fatigue = 4.0, patientGlobal = 4.0, rapid3 = 4.0, audit = audit),
                SymptomEntry("s2", person.id, "2026-09-12", painScore = 6.0, morningStiffnessMinutes = 40, fatigue = 6.0, patientGlobal = 6.0, rapid3 = 8.0, audit = audit),
            ),
        )
        val summary = VisitSummaryBuilder.build(state, person.id, appt.id, today)
        assertNotNull(summary.rapid3Trend)
        assertTrue(summary.qrPayload.contains(person.name))
        assertTrue(summary.qrPayload.contains(person.dateOfBirth))
    }

    @Test fun childFeverSummariesAppearInVisitPeriodOnly() {
        val child = person.copy(id = "child", isChildOverride = true, temperatureUnit = TemperatureUnit.FAHRENHEIT)
        val zone = java.time.ZoneOffset.UTC
        val started = java.time.LocalDate.of(2026, 9, 10).atStartOfDay(zone).toInstant().toEpochMilli()
        val episode = FeverEpisode("ep", child.id, started, endedAt = null, audit = audit)
        val reading = FeverReading("r", episode.id, child.id, started + 3_600_000L, 101.0, TemperatureUnit.FAHRENHEIT, audit = audit)
        val appt = appointment("a", child.id).copy(sourceVisitId = "visit")
        val state = HealthState(
            people = listOf(child),
            appointments = listOf(appt),
            visits = listOf(Visit("visit", child.id, date = "2026-09-01", audit = audit)),
            feverEpisodes = listOf(episode),
            feverReadings = listOf(reading),
        )
        val summary = VisitSummaryBuilder.build(state, child.id, appt.id, today)
        assertEquals(1, summary.feverEpisodes.size)
        assertTrue(summary.feverEpisodes.single().contains("101 °F"))
        val adult = VisitSummaryBuilder.build(state.copy(people = listOf(child.copy(isChildOverride = false))), child.id, appt.id, today)
        assertTrue(adult.feverEpisodes.isEmpty())
    }
}
