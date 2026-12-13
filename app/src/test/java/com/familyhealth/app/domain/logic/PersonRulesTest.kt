package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HouseholdRelationship
import com.familyhealth.app.domain.model.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PersonRulesTest {
    private val audit = AuditStamp(1, 1, "device")
    private val today = LocalDate.of(2026, 9, 17)
    private val me = Person("me", "Me", dateOfBirth = "", householdRelationship = HouseholdRelationship.SELF, colorArgb = 1, audit = audit)
    private val child = Person(
        "child",
        "Child",
        dateOfBirth = "",
        isChildOverride = true,
        householdRelationship = HouseholdRelationship.CHILD,
        relatedPersonId = me.id,
        colorArgb = 2,
        audit = audit,
    )

    @Test fun allowsBlankDateOfBirth() {
        val prepared = PersonRules.prepared(me.copy(name = "  Meera  "), listOf(me, child), today)
        assertEquals("Meera", prepared.name)
        assertEquals("", prepared.dateOfBirth)
    }

    @Test fun rejectsInvalidOrFutureDateOfBirth() {
        assertTrue(runCatching { PersonRules.prepared(me.copy(dateOfBirth = "17-09-2026"), listOf(me), today) }.isFailure)
        assertTrue(runCatching { PersonRules.prepared(me.copy(dateOfBirth = "2026-09-18"), listOf(me), today) }.isFailure)
    }

    @Test fun rejectsSelfRelationAndUnknownRelatedPerson() {
        assertTrue(runCatching { PersonRules.prepared(me.copy(relatedPersonId = me.id, householdRelationship = HouseholdRelationship.OTHER), listOf(me), today) }.isFailure)
        assertTrue(runCatching { PersonRules.prepared(child.copy(relatedPersonId = "missing"), listOf(me, child), today) }.isFailure)
    }

    @Test fun clearsRelatedPersonForSelfAndKeepsChildMapping() {
        val self = PersonRules.prepared(me.copy(relatedPersonId = child.id), listOf(me, child), today)
        assertNull(self.relatedPersonId)
        val preparedChild = PersonRules.prepared(child, listOf(me, child), today)
        assertEquals(me.id, preparedChild.relatedPersonId)
        assertEquals("Child of Me", PersonRules.summary(preparedChild, listOf(me, child)))
    }

    @Test fun keepsAtLeastOnePerson() {
        assertFalse(PersonRules.canDelete(1))
        assertTrue(PersonRules.canDelete(2))
    }
}
