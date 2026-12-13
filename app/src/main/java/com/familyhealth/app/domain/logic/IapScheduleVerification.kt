package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.Person

object IapScheduleVerification {
    fun eligible(person: Person): Boolean = IapSchedule.eligible(person)

    fun needsVerification(personId: EntityId, person: Person, scheduleVersion: String, acknowledgedVersion: String?): Boolean {
        if (!eligible(person)) return false
        return acknowledgedVersion != scheduleVersion
    }

    fun validateAcknowledgement(confirmed: Boolean, note: String?) {
        require(confirmed) { "Confirm that you checked this schedule against your paediatrician and the child's card." }
        require((note?.length ?: 0) <= MAX_NOTE_LENGTH) { "Notes must be ${MAX_NOTE_LENGTH} characters or fewer." }
    }

    private const val MAX_NOTE_LENGTH = 240
}
