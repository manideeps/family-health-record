package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Immunization
import com.familyhealth.app.domain.model.ImmunizationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImmunizationRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val due = Immunization(
        id = "due",
        personId = "child",
        code = "PENTA",
        doseNumber = 1,
        dueDate = "2025-01-01",
        status = ImmunizationStatus.DUE,
        audit = audit,
    )

    @Test fun skippedRequiresNonBlankReason() {
        assertEquals(
            "Doctor advised",
            ImmunizationRules.preparedForUpsert(due.copy(status = ImmunizationStatus.SKIPPED, skipReason = "Doctor advised")).skipReason,
        )
        assertEquals(
            "Doctor advised",
            ImmunizationRules.preparedForUpsert(due.copy(status = ImmunizationStatus.SKIPPED, skipReason = "  Doctor advised  ")).skipReason,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun skippedRejectsBlankReason() {
        ImmunizationRules.preparedForUpsert(due.copy(status = ImmunizationStatus.SKIPPED, skipReason = "   "))
    }

    @Test fun givenRequiresDateGivenAndClearsSkipReason() {
        val given = ImmunizationRules.preparedForUpsert(
            due.copy(status = ImmunizationStatus.GIVEN, dateGiven = "2025-01-02", skipReason = "old"),
        )
        assertEquals("2025-01-02", given.dateGiven)
        assertNull(given.skipReason)
    }

    @Test fun dueAndOverdueClearSkipMetadata() {
        val overdue = ImmunizationRules.preparedForUpsert(
            due.copy(status = ImmunizationStatus.OVERDUE, dateGiven = "2025-01-02", skipReason = "old"),
            dateOfBirth = "2024-01-01",
        )
        assertNull(overdue.dateGiven)
        assertNull(overdue.skipReason)
    }

    @Test fun givenRejectsFutureDateGiven() {
        val today = java.time.LocalDate.of(2025, 6, 1)
        assertEquals(
            "2025-05-01",
            ImmunizationRules.preparedForUpsert(
                due.copy(status = ImmunizationStatus.GIVEN, dateGiven = "2025-05-01"),
                dateOfBirth = "2024-01-01",
                today = today,
            ).dateGiven,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun givenRejectsDateBeforeDob() {
        ImmunizationRules.preparedForUpsert(
            due.copy(status = ImmunizationStatus.GIVEN, dateGiven = "2023-12-01"),
            dateOfBirth = "2024-01-01",
        )
    }

    @Test fun givenTrimsBrandBatchSite() {
        val given = ImmunizationRules.preparedForUpsert(
            due.copy(
                status = ImmunizationStatus.GIVEN,
                dateGiven = "2025-01-02",
                brand = "  Brand A  ",
                batchNumber = " B1 ",
                site = " Left arm ",
            ),
            dateOfBirth = "2024-01-01",
        )
        assertEquals("Brand A", given.brand)
        assertEquals("B1", given.batchNumber)
        assertEquals("Left arm", given.site)
    }

    @Test fun dueRecomputesOverdueFromPersistedDueDate() {
        val today = java.time.LocalDate.of(2025, 6, 1)
        val overdue = ImmunizationRules.preparedForUpsert(
            due.copy(status = ImmunizationStatus.DUE, dueDate = "2024-01-01"),
            dateOfBirth = "2024-01-01",
            today = today,
        )
        assertEquals(ImmunizationStatus.OVERDUE, overdue.status)
    }

    @Test fun customVaccineKeepsNameAndMarksOverdueAfterThirtyDays() {
        val today = java.time.LocalDate.of(2026, 9, 17)
        val prepared = ImmunizationRules.preparedForUpsert(
            due.copy(code = "  Flu  ", dueDate = "2026-07-01"),
            dateOfBirth = "1990-01-01",
            today = today,
        )
        assertEquals("Flu", prepared.code)
        assertEquals(ImmunizationStatus.OVERDUE, prepared.status)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankVaccineName() {
        ImmunizationRules.preparedForUpsert(due.copy(code = "   "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroDoseNumber() {
        ImmunizationRules.preparedForUpsert(due.copy(doseNumber = 0))
    }
}
