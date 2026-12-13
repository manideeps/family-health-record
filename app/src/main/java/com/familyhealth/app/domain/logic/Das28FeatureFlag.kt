package com.familyhealth.app.domain.logic

/** DAS28 stays off until the household explicitly confirms formula verification with their clinician. */
object Das28FeatureFlag {
    fun validateEnable(confirmedWithClinician: Boolean) {
        require(confirmedWithClinician) {
            "Confirm formula verification with your rheumatologist before enabling DAS28"
        }
    }
}
