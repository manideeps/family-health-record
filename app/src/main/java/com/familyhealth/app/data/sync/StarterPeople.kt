package com.familyhealth.app.data.sync

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.platform.DemoSeedData

/**
 * Tells the placeholder people a fresh install seeds ("Me", "Family member", "Child") from people someone really entered, so a
 * phone that joins a family can drop its own placeholders instead of pushing them into the family.
 *
 * A person is an untouched starter only when every one of these holds:
 * - it is live and its values are exactly what [DemoSeedData.blankStarterPeople] writes (a renamed "Me" is not);
 * - this device wrote it (its last writer is [deviceId]) and the change log holds exactly one change for it, the seed;
 * - nothing refers to it except other untouched starters (the seeded "Child" points at "Me"). The seeded "Child" itself is
 *   dropped even when "Me" stays (renamed): a link from a starter outward is not a reason to keep it.
 *
 * Pure: the repository supplies the facts.
 */
internal object StarterPeople {
    private val blank = AuditStamp(0L, 0L, "")

    /** The seeded values with everything that differs per install (id, link, audit) blanked out. */
    private val templates: List<Person> = DemoSeedData.blankStarterPeople(0L, "", "") { "" }

    private fun Person.shape() = copy(id = "", relatedPersonId = null, audit = blank)

    /**
     * @param people every person row, soft-deleted ones included.
     * @param changeCounts for each person id, how many changes the change log holds for it.
     * @param referencedByOthers ids that some row other than a person points at (for instance an allergy).
     * @return the ids to discard; empty when discarding would leave nobody.
     */
    fun untouchedIds(
        people: List<Person>,
        deviceId: String,
        changeCounts: Map<String, Int>,
        referencedByOthers: Set<String>,
    ): Set<String> {
        val live = people.filter { it.audit.deletedAt == null }
        val seeded = live.filter { person ->
            person.audit.updatedBy == deviceId &&
                changeCounts[person.id] == 1 &&
                templates.any { template ->
                    person.shape() == template.shape() && (person.relatedPersonId != null) == (template.relatedPersonId != null)
                }
        }
        var candidates: Set<String> = seeded.mapTo(HashSet()) { it.id }
        // Whatever something real points at stays (a person that stays can point at a starter through its link); repeat until stable.
        do {
            val keep = candidates.filter { id ->
                id in referencedByOthers || live.any { it.relatedPersonId == id && it.id !in candidates }
            }.toSet()
            candidates = candidates - keep
        } while (keep.isNotEmpty())
        return if (candidates.size >= live.size) emptySet() else candidates
    }
}
