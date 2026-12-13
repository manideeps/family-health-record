package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import com.familyhealth.app.platform.IapScheduleLoader
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class IapScheduleTest {
    @Before fun installCatalog() {
        IapScheduleLoader.installFromClasspath()
    }

    private val audit = AuditStamp(1, 1, "device")
    private val child = Person(
        id = "child",
        name = "Anaya",
        dateOfBirth = "2024-06-01",
        isChildOverride = true,
        colorArgb = 1,
        audit = audit,
    )
    private val today = LocalDate.of(2025, 8, 1)

    @Test fun matchesCommonCardNamesToCanonicalScheduleCodes() {
        assertEquals("PENTA", IapSchedule.matchScheduleEntry("PENTA", 1)?.code)
        assertEquals("MMR", IapSchedule.matchScheduleEntry("MMR", 2)?.code)
        assertEquals("MMR", IapSchedule.matchScheduleEntry("measles", 1)?.code)
    }

    @Test fun appendixScheduleListsMmr2AndVaricellaAtFifteenMonths() {
        val rows = IapSchedule.scheduleView(child, emptyList(), today).orEmpty()
        val mmr2 = rows.single { it.entry.code == "MMR" && it.entry.doseNumber == 2 }
        val var1 = rows.single { it.entry.code == "VAR" && it.entry.doseNumber == 1 }
        assertEquals(LocalDate.parse("2024-06-01").plusDays(456), mmr2.dueDate)
        assertEquals(mmr2.dueDate, var1.dueDate)
        assertEquals(ImmunizationStatus.DUE, mmr2.status)
    }

    @Test fun givenCardHistoryUpgradesExistingScheduleRow() {
        val scheduleId = IapSchedule.scheduleImmunizationId(child.id, "PENTA", 1)
        val dueRow = Immunization(
            scheduleId, child.id, "PENTA", 1,
            dueDate = "2024-07-13",
            status = ImmunizationStatus.DUE,
            audit = audit,
        )
        val cardGiven = Immunization(
            "card-row", child.id, "PENTA", 1,
            dateGiven = "2024-07-20",
            dueDate = "2024-07-20",
            status = ImmunizationStatus.GIVEN,
            brand = "Sample A",
            documentId = "doc",
            audit = audit,
        )
        val document = HealthDocument(
            "doc", child.id, DocumentType.VACCINE_CARD, "Card", "2024-07-20",
            source = DocumentSource.FILE_PICKER, isBackfill = false,
            status = DocumentStatus.NEEDS_REVIEW, contentHash = "hash", pageCount = 1,
            originalMimeType = "application/pdf", originalLocalPath = "/tmp/card", audit = audit,
        )
        val resolved = IapSchedule.resolveIncoming(child, document, listOf(cardGiven), listOf(dueRow), today, audit)
        assertEquals(1, resolved.size)
        assertEquals(scheduleId, resolved.single().id)
        assertEquals(ImmunizationStatus.GIVEN, resolved.single().status)
        assertEquals("2024-07-20", resolved.single().dateGiven)
        assertEquals("Sample A", resolved.single().brand)
    }

    @Test fun ensureScheduleRowsSkipGivenAndDoctorSuggestedNextVaccines() {
        val given = Immunization(
            "given", child.id, "PENTA", 1,
            dateGiven = "2024-07-20",
            dueDate = "2024-07-20",
            status = ImmunizationStatus.GIVEN,
            documentId = "doc",
            audit = audit,
        )
        val doctorSuggested = Immunization(
            "next", child.id, "Typhoid", 1,
            dueDate = "2025-12-01",
            status = ImmunizationStatus.DUE,
            documentId = "growth-doc",
            audit = audit,
        )
        val rows = IapSchedule.ensureScheduleRows(child, listOf(given, doctorSuggested), listOf(given), today, audit)
        assertTrue(rows.none { it.code == "PENTA" && it.doseNumber == 1 })
        assertTrue(rows.any { it.code == "MMR" && it.doseNumber == 2 })
        assertTrue(rows.none { it.code.equals("Typhoid", ignoreCase = true) })
    }

    @Test fun unmatchedGivenHistoryKeepsFreeTextCodes() {
        val unmatched = Immunization(
            "other", child.id, "Rabies", 1,
            dateGiven = "2024-01-01",
            dueDate = "2024-01-01",
            status = ImmunizationStatus.GIVEN,
            documentId = "doc",
            audit = audit,
        )
        assertEquals(listOf(unmatched), IapSchedule.unmatchedGivenHistory(child.id, listOf(unmatched)))
    }

    @Test fun vaccineRemindersFireSevenDaysBeforeAndOnDueDate() {
        val dueRow = Immunization(
            IapSchedule.scheduleImmunizationId(child.id, "MMR", 2),
            child.id,
            "MMR",
            2,
            dueDate = "2025-09-01",
            status = ImmunizationStatus.DUE,
            audit = audit,
        )
        val zone = java.time.ZoneId.of("Asia/Kolkata")
        val reminders = VaccineReminders.create(dueRow, zone, LocalDate.of(2025, 8, 20))
        assertEquals(2, reminders.size)
        assertEquals(listOf(LocalDate.of(2025, 8, 25), LocalDate.of(2025, 9, 1)), reminders.map { it.fireAt.atZone(zone).toLocalDate() })
        assertTrue(reminders.all { it.kind == ReminderKind.VACCINE_DUE })
        assertEquals(dueRow.id, reminders.first().refId)
    }

    @Test fun vaccineRemindersSkipDoctorSuggestedRowsAndGivenHistory() {
        val growthSuggested = Immunization(
            "next", child.id, "Typhoid", 1,
            dueDate = "2025-12-01",
            status = ImmunizationStatus.DUE,
            documentId = "growth-doc",
            audit = audit,
        )
        val given = growthSuggested.copy(status = ImmunizationStatus.GIVEN, dateGiven = "2025-01-01")
        assertFalse(VaccineReminders.eligibleForReminders(growthSuggested))
        assertFalse(VaccineReminders.eligibleForReminders(given))
        assertTrue(VaccineReminders.create(growthSuggested, java.time.ZoneOffset.UTC, today).isEmpty())
    }

    @Test fun overdueVaccinesDoNotSchedulePastReminders() {
        val overdue = Immunization(
            IapSchedule.scheduleImmunizationId(child.id, "PENTA", 1),
            child.id,
            "PENTA",
            1,
            dueDate = "2024-07-01",
            status = ImmunizationStatus.OVERDUE,
            audit = audit,
        )
        assertTrue(VaccineReminders.create(overdue, java.time.ZoneOffset.UTC, today).isEmpty())
    }

    @Test fun userAddedCustomDueVaccinesGetReminders() {
        val flu = Immunization(
            "flu",
            child.id,
            "Flu",
            1,
            dueDate = "2025-09-01",
            status = ImmunizationStatus.DUE,
            audit = audit,
        )
        assertTrue(VaccineReminders.eligibleForReminders(flu))
        val reminders = VaccineReminders.create(flu, java.time.ZoneOffset.UTC, LocalDate.of(2025, 8, 20))
        assertEquals(2, reminders.size)
    }

    @Test fun scheduleViewRetainsSkippedRowsWithReason() {
        val skipped = Immunization(
            IapSchedule.scheduleImmunizationId(child.id, "PENTA", 1),
            child.id,
            "PENTA",
            1,
            dueDate = "2024-07-13",
            status = ImmunizationStatus.SKIPPED,
            skipReason = "Doctor advised",
            audit = audit,
        )
        val row = IapSchedule.scheduleView(child, listOf(skipped), today).orEmpty()
            .single { it.entry.code == "PENTA" && it.entry.doseNumber == 1 }
        assertEquals(ImmunizationStatus.SKIPPED, row.status)
        assertEquals("Doctor advised", row.immunization?.skipReason)
    }

    @Test fun ensureScheduleRowsPreserveEditedDueDates() {
        val editedDue = Immunization(
            IapSchedule.scheduleImmunizationId(child.id, "PENTA", 1),
            child.id,
            "PENTA",
            1,
            dueDate = "2024-08-15",
            status = ImmunizationStatus.DUE,
            audit = audit,
        )
        val rows = IapSchedule.ensureScheduleRows(child, listOf(editedDue), emptyList(), today, audit)
        assertEquals("2024-08-15", rows.single { it.code == "PENTA" && it.doseNumber == 1 }.dueDate)
    }

    @Test fun scheduleViewUsesPersistedDueDateOverCatalogDefault() {
        val editedDue = Immunization(
            IapSchedule.scheduleImmunizationId(child.id, "PENTA", 1),
            child.id,
            "PENTA",
            1,
            dueDate = "2024-08-15",
            status = ImmunizationStatus.DUE,
            audit = audit,
        )
        val row = IapSchedule.scheduleView(child, listOf(editedDue), today).orEmpty()
            .single { it.entry.code == "PENTA" && it.entry.doseNumber == 1 }
        assertEquals(LocalDate.parse("2024-08-15"), row.dueDate)
    }
}
