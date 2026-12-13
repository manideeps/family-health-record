package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class EmergencyCardRulesTest {
    private val stamp = AuditStamp(1L, 1L, "dev", "Device")

    @Test
    fun validateSettingsRejectsOverlongInsurance() {
        assertThrows(IllegalArgumentException::class.java) {
            EmergencyCardRules.validateSettings(
                EmergencyCardSettings("p1", insuranceProvider = "x".repeat(121), audit = stamp),
            )
        }
    }

    @Test
    fun validateContactRequiresNameAndPhone() {
        assertThrows(IllegalArgumentException::class.java) {
            EmergencyCardRules.validateContact(EmergencyContact("c1", "p1", name = " ", phone = "999", audit = stamp))
        }
    }
}
