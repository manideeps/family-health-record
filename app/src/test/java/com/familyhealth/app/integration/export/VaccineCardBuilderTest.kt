package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class VaccineCardBuilderTest {
    private val audit = AuditStamp(1, 1, "test", "Test")
    private val child = Person("child", "Anaya", dateOfBirth = "2024-06-01", isChildOverride = true, colorArgb = 1, audit = audit)
    private val other = child.copy(id = "other", name = "Other child")

    @Test fun exportsOnlyGivenDosesForChosenPersonInChronologicalOrder() {
        val state = HealthState(
            people = listOf(child, other),
            immunizations = listOf(
                Immunization("g2", child.id, "MMR", 1, dateGiven = "2025-02-01", dueDate = "2025-02-01", status = ImmunizationStatus.GIVEN, audit = audit),
                Immunization("due", child.id, "VAR", 1, dueDate = "2025-12-01", status = ImmunizationStatus.DUE, audit = audit),
                Immunization("skip", child.id, "PENTA", 2, dueDate = "2025-01-01", status = ImmunizationStatus.SKIPPED, skipReason = "Doctor advised", audit = audit),
                Immunization("g1", child.id, "PENTA", 1, dateGiven = "2024-07-20", dueDate = "2024-07-20", status = ImmunizationStatus.GIVEN, brand = "Sample A", batchNumber = "A1", site = "Left thigh", audit = audit),
                Immunization("foreign", other.id, "PENTA", 1, dateGiven = "2024-08-01", dueDate = "2024-08-01", status = ImmunizationStatus.GIVEN, audit = audit),
            ),
        )
        val card = VaccineCardBuilder.build(state, child.id)
        assertEquals("Anaya", card.personName)
        assertEquals(2, card.doses.size)
        assertEquals("Pentavalent", card.doses[0].vaccineName)
        assertEquals("2024-07-20", card.doses[0].dateGiven)
        assertEquals("Sample A", card.doses[0].brand)
        assertEquals("A1", card.doses[0].batchNumber)
        assertEquals("Left thigh", card.doses[0].site)
        assertEquals("2025-02-01", card.doses[1].dateGiven)
        assertFalse(card.isSample)
    }

    @Test fun usesIapDisplayNamesAndSampleLabel() {
        val state = HealthState(
            people = listOf(child),
            immunizations = listOf(
                Immunization("g1", child.id, "PENTA", 1, dateGiven = "2024-07-20", dueDate = "2024-07-20", status = ImmunizationStatus.GIVEN, audit = audit),
            ),
            isDemoDataVisible = true,
        )
        val card = VaccineCardBuilder.build(state, child.id)
        assertEquals("Pentavalent", card.doses.single().vaccineName)
        assertTrue(card.isSample)
    }

    @Test fun rejectsExportWhenNoConfirmedGivenDosesExist() {
        val state = HealthState(
            people = listOf(child),
            immunizations = listOf(
                Immunization("due", child.id, "PENTA", 1, dueDate = "2025-01-01", status = ImmunizationStatus.DUE, audit = audit),
            ),
        )
        assertTrue(runCatching { VaccineCardBuilder.build(state, child.id) }.isFailure)
    }

    @Test fun rejectsUnknownPerson() {
        assertTrue(runCatching { VaccineCardBuilder.build(HealthState(people = listOf(child)), "missing") }.isFailure)
    }
}
