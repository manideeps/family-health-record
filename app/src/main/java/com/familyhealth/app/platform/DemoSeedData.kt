package com.familyhealth.app.platform

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.HouseholdRelationship
import com.familyhealth.app.domain.model.Person

/** Blank starter profiles for production; fictional demo data lives in DesignPreviewData only. */
object DemoSeedData {
    fun blankStarterPeople(now: Long, deviceId: String, deviceDisplayName: String, idGenerator: () -> String): List<Person> {
        val seedAudit = AuditStamp(now, now, deviceId, deviceDisplayName)
        val me = Person(
            idGenerator(),
            "Me",
            dateOfBirth = "",
            householdRelationship = HouseholdRelationship.SELF,
            colorArgb = 0xFF2F6FED,
            audit = seedAudit,
        )
        val family = Person(
            idGenerator(),
            "Family member",
            dateOfBirth = "",
            householdRelationship = HouseholdRelationship.OTHER,
            colorArgb = 0xFF9C5BCE,
            audit = seedAudit,
        )
        val child = Person(
            idGenerator(),
            "Child",
            dateOfBirth = "",
            isChildOverride = true,
            householdRelationship = HouseholdRelationship.CHILD,
            relatedPersonId = me.id,
            colorArgb = 0xFFE2725B,
            audit = seedAudit,
        )
        return listOf(me, family, child)
    }
}
