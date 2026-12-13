package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Doctor
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.FacilityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryEntryRulesTest {
    private val audit = AuditStamp(1, 1, "device")

    @Test fun preparedDoctorContactTrimsFields() {
        val prepared = DirectoryEntryRules.preparedDoctorContact(
            Doctor("d", "  Dr Patel  ", specialty = " Rheum ", phone = " 9876543210 ", audit = audit),
        )
        assertEquals("Dr Patel", prepared.name)
        assertEquals("Rheum", prepared.specialty)
        assertEquals("9876543210", prepared.phone)
    }

    @Test(expected = IllegalArgumentException::class)
    fun preparedDoctorContactRejectsBlankName() {
        DirectoryEntryRules.preparedDoctorContact(Doctor("d", "  ", audit = audit))
    }

    @Test fun preparedFacilityTrimsAndKeepsMapsUrl() {
        val prepared = DirectoryEntryRules.preparedFacility(
            Facility("f", "  Apollo  ", FacilityType.HOSPITAL, address = " Main Road ", mapsUrl = " https://maps.example/clinic ", audit = audit),
        )
        assertEquals("Apollo", prepared.name)
        assertEquals("Main Road", prepared.address)
        assertEquals("https://maps.example/clinic", prepared.mapsUrl)
    }

    @Test fun dialUriNormalizesPhone() {
        assertEquals("tel:+919876543210", DirectoryEntryRules.dialUri("+91 98765 43210"))
    }

    @Test fun mapsUriPrefersExplicitUrl() {
        assertEquals("https://maps.example/x", DirectoryEntryRules.mapsUri(null, "https://maps.example/x"))
    }

    @Test fun mapsUriFallsBackToAddress() {
        assertTrue(DirectoryEntryRules.mapsUri("Sample Clinic, Mumbai", null)!!.startsWith("geo:0,0?q="))
    }

    @Test fun canOpenMapsRequiresAddressOrUrl() {
        assertFalse(DirectoryEntryRules.canOpenMaps(null, null))
        assertTrue(DirectoryEntryRules.canOpenMaps("Clinic road", null))
    }
}
