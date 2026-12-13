package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonScopeTest {
    private val audit = AuditStamp(1, 1, "device")
    private fun person(id: String) = Person(id, id, dateOfBirth = "2000-01-01", colorArgb = 0L, audit = audit)
    private val people = listOf(person("a"), person("b"), person("c"))

    @Test fun theSelectedPersonWinsOverTheLastScopedPerson() {
        assertEquals("b", PersonScope.resolve(people, selectedPersonId = "b", lastScopedPersonId = "c"))
    }

    @Test fun everyoneOpensOnTheLastScopedPerson() {
        assertEquals("c", PersonScope.resolve(people, selectedPersonId = null, lastScopedPersonId = "c"))
    }

    @Test fun aMissingOrDeletedLastScopedPersonFallsBackToTheFirstPerson() {
        assertEquals("a", PersonScope.resolve(people, selectedPersonId = null, lastScopedPersonId = "deleted"))
        assertEquals("a", PersonScope.resolve(people, selectedPersonId = null, lastScopedPersonId = null))
    }

    @Test fun withNoChoiceThePreferredPersonWinsOverTheFirstPerson() {
        assertEquals("b", PersonScope.resolve(people, null, null, prefer = { it == "b" || it == "c" }))
        assertEquals("a", PersonScope.resolve(people, null, null, prefer = { false }))
    }

    @Test fun aPreferenceNeverOverridesAnEarlierChoice() {
        assertEquals("c", PersonScope.resolve(people, selectedPersonId = null, lastScopedPersonId = "c", prefer = { it == "b" }))
        assertEquals("a", PersonScope.resolve(people, selectedPersonId = "a", lastScopedPersonId = null, prefer = { it == "b" }))
    }

    @Test fun anUnknownSelectionFallsThroughToTheLastScopedPerson() {
        assertEquals("c", PersonScope.resolve(people, selectedPersonId = "deleted", lastScopedPersonId = "c"))
    }

    @Test fun noPeopleResolvesToNull() {
        assertNull(PersonScope.resolve(emptyList(), selectedPersonId = "a", lastScopedPersonId = "b"))
        assertNull(PersonScope.resolve(HealthState()))
    }

    @Test fun resolvingFromStateUsesBothScopeFields() {
        val state = HealthState(people = people, selectedPersonId = null, lastScopedPersonId = "b")
        assertEquals("b", PersonScope.resolve(state))
    }
}
