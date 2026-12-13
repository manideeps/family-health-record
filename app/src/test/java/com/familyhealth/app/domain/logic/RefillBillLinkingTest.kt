package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class RefillBillLinkingTest {
    private val audit = AuditStamp(1, 1, "device")
    private val personId = "person"
    private val pharmacyBill = Bill(
        id = "bill",
        personId = personId,
        documentId = "doc",
        date = "2026-09-10",
        amount = 450.0,
        category = BillCategory.PHARMACY,
        audit = audit,
    )

    @Test fun positiveDeltaUsesRefillReason() {
        assertEquals(InventoryEventReason.REFILL, RefillBillLinking.eventReason(10.0))
        assertEquals(InventoryEventReason.ADJUST, RefillBillLinking.eventReason(-2.0))
    }

    @Test fun billLinkRequiresPositiveRefillAndKnownBill() {
        RefillBillLinking.validateBillLink(10.0, pharmacyBill.id, pharmacyBill)
        assertTrue(runCatching { RefillBillLinking.validateBillLink(-1.0, pharmacyBill.id, pharmacyBill) }.isFailure)
        assertTrue(runCatching { RefillBillLinking.validateBillLink(10.0, pharmacyBill.id, null) }.isFailure)
    }

    @Test fun eligibleBillsPreferSamePersonPharmacyHistory() {
        val labBill = pharmacyBill.copy(id = "lab", category = BillCategory.LAB)
        val eligible = RefillBillLinking.eligibleBills(personId, listOf(pharmacyBill, labBill))
        assertEquals(listOf(pharmacyBill), eligible)
    }
}
