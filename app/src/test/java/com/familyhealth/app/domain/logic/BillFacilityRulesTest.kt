package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.Facility
import com.familyhealth.app.domain.model.FacilityType
import com.familyhealth.app.domain.model.HealthDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillFacilityRulesTest {
    private val audit = AuditStamp(1, 1, "test", "Test")
    private val facility = Facility("f1", "City Hospital", FacilityType.HOSPITAL, address = "Main St", audit = audit)
    private val removed = facility.copy(audit = audit.copy(deletedAt = 2))

    @Test
    fun facilityMappingRequiresConfirmedBillDocument() {
        val confirmed = HealthDocument(
            "d1", "p", DocumentType.BILL, "Bill", "2025-01-01",
            source = DocumentSource.FILE_PICKER, isBackfill = false,
            status = DocumentStatus.CONFIRMED, contentHash = "h", pageCount = 1,
            originalMimeType = "application/pdf", originalLocalPath = "/a", audit = audit,
        )
        val pending = confirmed.copy(status = DocumentStatus.NEEDS_REVIEW)
        assertTrue(BillFacilityRules.canMapFacility(confirmed))
        assertFalse(BillFacilityRules.canMapFacility(pending))
    }

    @Test
    fun validateLinkedFacilityRejectsUnknownOrRemovedRows() {
        BillFacilityRules.validateLinkedFacility("f1", listOf(facility))
        assertTrue(runCatching { BillFacilityRules.validateLinkedFacility("missing", listOf(facility)) }.isFailure)
        assertTrue(runCatching { BillFacilityRules.validateLinkedFacility("f1", listOf(removed)) }.isFailure)
    }

    @Test
    fun facilityNameResolvesActiveDirectoryRow() {
        assertEquals("City Hospital", BillFacilityRules.facilityName("f1", listOf(facility)))
        assertEquals(null, BillFacilityRules.facilityName("f1", listOf(removed)))
    }
}
