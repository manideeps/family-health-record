package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.HealthDocument

/** Guards for explicit bill-to-facility mapping. Never auto-creates directory rows. */
object BillFacilityRules {
    const val blockedReason = "Review and confirm this bill before mapping a facility."
    const val directoryHint =
        "Choose a facility from your directory. Extracted names are hints only and are not saved automatically."

    fun canMapFacility(document: HealthDocument?): Boolean =
        document == null || document.status == DocumentStatus.CONFIRMED

    fun validateLinkedFacility(facilityId: String?, facilities: Collection<Facility>) {
        if (facilityId.isNullOrBlank()) return
        val facility = facilities.firstOrNull { it.id == facilityId }
            ?: error("Choose a facility from your directory.")
        require(facility.audit.deletedAt == null) { "Facility is no longer available." }
    }

    fun facilityName(facilityId: String?, facilities: Collection<Facility>): String? =
        facilityId?.let { id -> facilities.firstOrNull { it.id == id && it.audit.deletedAt == null }?.name }
}
