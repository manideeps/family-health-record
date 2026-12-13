package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ClinicalProfileRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val personId = "person"
    private val today = LocalDate.of(2026, 9, 16)

    @Test fun userAllergiesAlwaysUseStatedSourceUnlessClinicianNotedAlready() {
        val stated = ClinicalProfileRules.preparedAllergy(
            Allergy("a", personId, "  Penicillin  ", reaction = " rash ", severity = AllergySeverity.MODERATE, audit = audit),
        )
        assertEquals("Penicillin", stated.substance)
        assertEquals("rash", stated.reaction)
        assertEquals(AllergySource.STATED, stated.source)

        val doctor = Allergy("b", personId, "Peanuts", source = AllergySource.DOCTOR, audit = audit)
        val preserved = ClinicalProfileRules.preparedAllergy(doctor.copy(substance = "Peanuts"), doctor)
        assertEquals(AllergySource.DOCTOR, preserved.source)
    }

    @Test fun conditionsRejectFutureSinceDatesAndBlankNames() {
        assertTrue(runCatching {
            ClinicalProfileRules.preparedCondition(
                HealthCondition("c", personId, "   ", audit = audit),
                today,
            )
        }.isFailure)
        assertTrue(runCatching {
            ClinicalProfileRules.preparedCondition(
                HealthCondition("c", personId, "Asthma", sinceDate = "2027-01-01", audit = audit),
                today,
            )
        }.isFailure)
    }

    @Test fun duplicateDetectionIsCaseInsensitivePerPerson() {
        val existing = Allergy("a", personId, "Penicillin", audit = audit)
        val duplicate = Allergy("b", personId, "penicillin", audit = audit)
        assertTrue(ClinicalProfileRules.duplicateAllergy(duplicate, listOf(existing)))
        assertFalse(ClinicalProfileRules.duplicateAllergy(existing, listOf(existing)))
    }
}
