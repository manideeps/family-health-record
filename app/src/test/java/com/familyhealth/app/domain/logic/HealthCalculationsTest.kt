package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class HealthCalculationsTest {
    private val audit = AuditStamp(1, 1, "device")
    private val zone = ZoneId.of("Asia/Kolkata")

    @Test fun weeklyScheduleFiresExactlyOnceOnSunday() {
        val plan = plan(ScheduleType.WEEKLY, days = listOf(7), times = listOf("20:00"))
        val doses = MedicationSchedule.occurrences(
            plan,
            LocalDate.of(2026, 9, 13).atStartOfDay(zone).toInstant(),
            LocalDate.of(2026, 9, 21).atStartOfDay(zone).toInstant(),
            zone,
        )
        assertEquals(listOf("2026-09-13", "2026-09-20"), doses.map { it.at.atZone(zone).toLocalDate().toString() })
        assertTrue(doses.all { it.at.atZone(zone).toLocalTime() == LocalTime.of(20, 0) })
    }

    @Test fun everyNDaysAnchorsToPlanStartAndPrnHasNoOccurrences() {
        val plan = plan(ScheduleType.EVERY_N_DAYS, everyNDays = 3, times = listOf("08:00"))
        val from = LocalDate.of(2026, 9, 1).atStartOfDay(zone).toInstant()
        val to = LocalDate.of(2026, 9, 12).atStartOfDay(zone).toInstant()
        assertEquals(listOf(1, 4, 7, 10), MedicationSchedule.occurrences(plan, from, to, zone).map { it.at.atZone(zone).dayOfMonth })
        assertTrue(MedicationSchedule.occurrences(plan.copy(scheduleType = ScheduleType.AS_NEEDED), from, to, zone).isEmpty())
    }

    @Test fun dailyCanExcludeSundayAndTaperStopsAfterLastStep() {
        val from = LocalDate.of(2026, 9, 1).atStartOfDay(zone).toInstant()
        val to = LocalDate.of(2026, 9, 15).atStartOfDay(zone).toInstant()
        val exceptSunday = plan(ScheduleType.DAILY, days = listOf(1, 2, 3, 4, 5, 6), times = listOf("08:00"))
        assertTrue(MedicationSchedule.occurrences(exceptSunday, from, to, zone).none { it.at.atZone(zone).dayOfWeek == DayOfWeek.SUNDAY })
        val taper = plan(ScheduleType.TAPER, times = listOf("08:00")).copy(taperSteps = listOf(TaperStep("2026-09-01", 2.0, 3), TaperStep("2026-09-04", 1.0, 2)))
        val doses = MedicationSchedule.occurrences(taper, from, to, zone)
        assertEquals(listOf(2.0, 2.0, 2.0, 1.0, 1.0), doses.map { it.amount })
    }

    @Test fun printedRangeControlsFlagWhileKnownUnitConverts() {
        val crp = LabTest("CRP", displayName = "CRP", category = "Inflammation", canonicalUnit = "mg/L", alternateUnits = listOf(UnitConversion("mg/dL", 10.0)))
        val result = LabCalculations.normalizeAndFlag(1.2, null, "mg/dL", 0.0, 0.5, crp)
        assertEquals(12.0, result.valueCanonical!!, 0.0001)
        assertEquals(LabFlag.HIGH, result.flag)
        assertEquals(LabFlag.UNKNOWN, LabCalculations.printedFlag(12.0, null, null, null))
    }

    @Test fun outOfRangeFlagsExcludeUnknownAndNormal() {
        assertTrue(LabCalculations.isOutOfRange(LabFlag.HIGH))
        assertTrue(LabCalculations.isOutOfRange(LabFlag.LOW))
        assertTrue(LabCalculations.isOutOfRange(LabFlag.ABNORMAL_TEXT))
        assertFalse(LabCalculations.isOutOfRange(LabFlag.NORMAL))
        assertFalse(LabCalculations.isOutOfRange(LabFlag.UNKNOWN))
    }

    @Test fun confirmedOutOfRangeCountRequiresHumanVerification() {
        val audit = AuditStamp(1, 1, "device")
        val high = LabResult("r1", "rep", "p", "CRP", valueNumber = 12.0, referenceLow = 0.0, referenceHigh = 6.0, sampleDate = "2026-01-01", flag = LabFlag.HIGH, verified = true, audit = audit)
        val unchecked = high.copy(id = "r2", verified = false)
        val normal = high.copy(id = "r3", valueNumber = 3.0, flag = LabFlag.NORMAL)
        assertEquals(1, LabRangeNotices.confirmedOutOfRangeCount(listOf(high, unchecked, normal)))
        assertEquals("2 results outside the lab's range", LabRangeNotices.bannerMessage(2))
    }

    @Test fun affineHbA1cConversionUsesAppendixFormula() {
        val hba1c = LabTest("HBA1C", displayName = "HbA1c", category = "Metabolic", canonicalUnit = "%", alternateUnits = listOf(UnitConversion("mmol/mol", 1.0 / 10.929, 2.15)))
        val result = LabCalculations.normalizeAndFlag(53.0, null, "mmol/mol", null, null, hba1c)
        assertEquals(7.0, result.valueCanonical!!, 0.01)
        assertEquals(LabFlag.UNKNOWN, result.flag)
    }

    @Test fun visitRemindersCountBackFromAppointmentAndTurnaround() {
        val appointment = Appointment("a", "p", date = "2026-10-14", leadDaysForTests = 7, audit = audit)
        val order = MedicalOrder("o", "a", "p", OrderKind.LAB_TEST, "LFT", "LFT", true, 2, audit = audit)
        val reminders = AppointmentReminders.create(appointment, listOf(order), zone)
        val book = reminders.single { it.kind == ReminderKind.ORDER_BOOK }
        val fasting = reminders.single { it.kind == ReminderKind.ORDER_FASTING }
        assertEquals(LocalDate.of(2026, 10, 5), book.fireAt.atZone(zone).toLocalDate())
        assertEquals(LocalDate.of(2026, 10, 6), fasting.fireAt.atZone(zone).toLocalDate())
    }

    @Test fun bookedFastingTestsUseTheirOwnDatesAndDoNotCreateBookNag() {
        val appointment = Appointment("a", "p", date = "2026-10-14", leadDaysForTests = 7, audit = audit)
        val orders = listOf(
            MedicalOrder("one", "a", "p", OrderKind.LAB_TEST, "LIPID", "Lipids", true, 1, OrderStatus.BOOKED, "2026-10-05", audit = audit),
            MedicalOrder("two", "a", "p", OrderKind.LAB_TEST, "GLUF", "Glucose", true, 1, OrderStatus.BOOKED, "2026-10-09", audit = audit),
        )
        val reminders = AppointmentReminders.create(appointment, orders, zone)
        assertTrue(reminders.none { it.kind == ReminderKind.ORDER_BOOK })
        assertEquals(
            listOf(LocalDate.of(2026, 10, 4), LocalDate.of(2026, 10, 8)),
            reminders.filter { it.kind == ReminderKind.ORDER_FASTING }.map { it.fireAt.atZone(zone).toLocalDate() },
        )
    }

    @Test fun rapid3UsesConvertedFunctionAndExactBands() {
        assertEquals(Rapid3Band.NEAR_REMISSION, Rapid3.calculate(3.0, 1.0, 1.0).band)
        assertEquals(13.0, Rapid3.calculate(15.0, 4.0, 4.0).score, 0.0001)
        assertEquals(Rapid3Band.HIGH, Rapid3.calculate(15.0, 4.0, 4.0).band)
    }

    @Test fun coverageUsesDocumentDateRatherThanInsertionTimestamp() {
        val newestInsertedOldDocument = document("old", "2023-05-09", DatePrecision.DAY, createdAt = 999)
        val yearOnly = document("year", "2024-00-00", DatePrecision.YEAR, createdAt = 1)
        val coverage = Coverage.byDocumentDate(listOf(newestInsertedOldDocument, yearOnly))
        assertEquals(2024, coverage[0].year)
        assertNull(coverage[0].month)
        assertEquals(2023, coverage[1].year)
        assertEquals(5, coverage[1].month)
    }

    private fun plan(type: ScheduleType, days: List<Int> = emptyList(), everyNDays: Int? = null, times: List<String>) = MedicationPlan(
        id = "plan", personId = "p", medicineId = "m", label = "Medicine", doseAmount = 1.0, doseUnit = "tablet",
        scheduleType = type, times = times, daysOfWeek = days, everyNDays = everyNDays, startDate = "2026-09-01", audit = audit,
    )

    private fun document(id: String, date: String, precision: DatePrecision, createdAt: Long) = HealthDocument(
        id = id, personId = "p", type = DocumentType.LAB_REPORT, title = id, documentDate = date,
        datePrecision = precision, source = DocumentSource.FILE_PICKER, isBackfill = true,
        status = DocumentStatus.CONFIRMED, contentHash = id, pageCount = 1, originalMimeType = "application/pdf",
        originalLocalPath = "/tmp/$id", audit = audit.copy(createdAt = createdAt),
    )
}
