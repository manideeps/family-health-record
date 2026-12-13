package com.familyhealth.app.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSeedDataTest {
    @Test
    fun blankStartersHaveNoClinicalRows() {
        var counter = 0
        val people = DemoSeedData.blankStarterPeople(1L, "device", "Phone") { "id-${counter++}" }
        assertEquals(3, people.size)
        assertTrue(people.all { it.notes.isBlank() })
        assertTrue(people.none { it.name.contains("SAMPLE", ignoreCase = true) })
        assertEquals("Me", people[0].name)
        assertEquals(people[0].id, people[2].relatedPersonId)
        assertEquals(com.familyhealth.app.domain.model.HouseholdRelationship.CHILD, people[2].householdRelationship)
    }
}
