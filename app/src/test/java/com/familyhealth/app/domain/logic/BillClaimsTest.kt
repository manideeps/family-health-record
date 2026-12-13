package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class BillClaimsTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    @Test
    fun spendSummaryGroupsByYearAndCategory() {
        val bills = listOf(
            Bill("b1", "p", "d1", "2025-03-01", amount = 100.0, category = BillCategory.PHARMACY, audit = audit),
            Bill("b2", "p", "d2", "2025-01-15", amount = 250.0, category = BillCategory.HOSPITAL, audit = audit),
            Bill("b3", "p", "d3", "2024-12-20", amount = 80.0, category = BillCategory.LAB, audit = audit),
        )
        val summary = BillSpendSummary.summarize(bills)
        assertEquals(listOf(2025, 2024), summary.map(BillSpendSummary.YearTotal::year))
        val twentyTwentyFive = summary.first { it.year == 2025 }
        assertEquals(350.0, twentyTwentyFive.totalsByCurrency.getValue("INR"), 0.001)
        assertEquals(2, twentyTwentyFive.categories.size)
    }

    @Test
    fun claimStatusUpdateRequiresConfirmedBillDocument() {
        val confirmed = HealthDocument(
            "d1", "p", DocumentType.BILL, "Bill", "2025-01-01", source = DocumentSource.FILE_PICKER,
            isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "h", pageCount = 1,
            originalMimeType = "application/pdf", originalLocalPath = "/tmp/a.pdf", audit = audit,
        )
        val pending = confirmed.copy(status = DocumentStatus.NEEDS_REVIEW)
        assertTrue(BillClaimRules.canUpdateClaimStatus(confirmed))
        assertFalse(BillClaimRules.canUpdateClaimStatus(pending))
        assertTrue(BillClaimRules.canUpdateClaimStatus(null))
    }
}
