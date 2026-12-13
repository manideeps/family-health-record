package com.familyhealth.app.domain.logic

import org.junit.Assert.assertThrows
import org.junit.Test

class Das28FeatureFlagTest {
    @Test fun enableRequiresClinicianConfirmation() {
        assertThrows(IllegalArgumentException::class.java) {
            Das28FeatureFlag.validateEnable(confirmedWithClinician = false)
        }
        Das28FeatureFlag.validateEnable(confirmedWithClinician = true)
    }
}
