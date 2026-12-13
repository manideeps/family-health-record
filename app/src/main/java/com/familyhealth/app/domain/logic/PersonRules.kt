package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.HouseholdRelationship
import com.familyhealth.app.domain.model.Person
import java.time.LocalDate

object PersonRules {
    const val LAST_PERSON_MESSAGE = "Keep at least one person in this household."

    fun canDelete(activeCount: Int): Boolean = activeCount > 1

    fun prepared(person: Person, household: Collection<Person>, today: LocalDate): Person {
        val name = person.name.trim()
        require(name.isNotEmpty()) { "Enter a name." }
        val dob = person.dateOfBirth.trim()
        if (dob.isNotEmpty()) {
            val parsed = runCatching { LocalDate.parse(dob) }.getOrElse {
                error("Use a valid date of birth, for example 2025-07-17.")
            }
            require(!parsed.isAfter(today)) { "Date of birth cannot be in the future." }
        }
        val relatedId = person.relatedPersonId?.trim()?.takeIf { it.isNotEmpty() }
        if (relatedId != null) {
            require(relatedId != person.id) { "A person cannot be related to themselves." }
            val related = household.firstOrNull { it.id == relatedId && it.audit.deletedAt == null }
            require(related != null && related.id != person.id) { "Choose an existing household member for this relationship." }
        }
        val clearedRelated = when (person.householdRelationship) {
            HouseholdRelationship.NOT_RECORDED, HouseholdRelationship.SELF -> null
            else -> relatedId
        }
        return person.copy(
            name = name,
            dateOfBirth = dob,
            bloodGroup = person.bloodGroup?.trim()?.takeIf { it.isNotEmpty() },
            relatedPersonId = clearedRelated,
        )
    }

    fun summary(person: Person, household: Collection<Person>): String? {
        val relatedName = household.firstOrNull { it.id == person.relatedPersonId }?.name
        return when (person.householdRelationship) {
            HouseholdRelationship.NOT_RECORDED -> relatedName?.let { "Related to $it" }
            HouseholdRelationship.SELF -> "Self"
            HouseholdRelationship.SPOUSE -> relatedName?.let { "Spouse of $it" } ?: "Spouse"
            HouseholdRelationship.PARENT -> relatedName?.let { "Parent of $it" } ?: "Parent"
            HouseholdRelationship.CHILD -> relatedName?.let { "Child of $it" } ?: "Child"
            HouseholdRelationship.SIBLING -> relatedName?.let { "Sibling of $it" } ?: "Sibling"
            HouseholdRelationship.OTHER -> relatedName?.let { "Related to $it" } ?: "Other"
        }
    }
}
