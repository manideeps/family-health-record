package com.familyhealth.app.data.sync

import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.platform.DemoSeedData
import org.junit.Assert.assertEquals
import org.junit.Test

class StarterPeopleTest {
    /** The three seeded people, ids id-0 ("Me"), id-1 ("Family member") and id-2 ("Child", linked to id-0). */
    private fun seeded(deviceId: String = "device"): List<Person> {
        var counter = 0
        return DemoSeedData.blankStarterPeople(5L, deviceId, "Phone") { "id-${counter++}" }
    }

    private val once = mapOf("id-0" to 1, "id-1" to 1, "id-2" to 1)

    @Test
    fun allThreeUntouchedStartersAreDiscardedWhenSomeoneElseStays() {
        val real = Person("real", "Asha", dateOfBirth = "1990-01-01", colorArgb = 1L, audit = seeded()[0].audit.copy(updatedBy = "device-a"))
        val ids = StarterPeople.untouchedIds(seeded() + real, "device", once + ("real" to 0), emptySet())
        assertEquals(setOf("id-0", "id-1", "id-2"), ids)
    }

    @Test
    fun aRenamedPersonStaysAndTheChildStarterStillGoes() {
        val people = seeded().map { if (it.id == "id-0") it.copy(name = "Alex") else it }
        assertEquals(setOf("id-1", "id-2"), StarterPeople.untouchedIds(people, "device", once, emptySet()))
    }

    @Test
    fun aStarterLoggedMoreThanOnceStays() {
        val people = seeded()
        assertEquals(setOf("id-0", "id-2"), StarterPeople.untouchedIds(people, "device", once + ("id-1" to 2), emptySet()))
    }

    @Test
    fun aStarterSomethingPointsAtStaysAndSoDoesWhatItsLinkNames() {
        val people = seeded()
        // An allergy on "Me": Me stays. Nothing points at the Child (its own link goes outward), so it can still go.
        assertEquals(setOf("id-1", "id-2"), StarterPeople.untouchedIds(people, "device", once, setOf("id-0")))
        // A row on the Child: the Child stays, and it links to Me, so Me stays too.
        assertEquals(setOf("id-1"), StarterPeople.untouchedIds(people, "device", once, setOf("id-2")))
    }

    @Test
    fun aPersonAnotherDeviceWroteIsNeverAStarter() {
        assertEquals(emptySet<String>(), StarterPeople.untouchedIds(seeded("someone-else"), "device", once, emptySet()))
    }

    @Test
    fun discardingEveryoneIsRefused() {
        assertEquals(emptySet<String>(), StarterPeople.untouchedIds(seeded(), "device", once, emptySet()))
    }
}
