package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class HealthEventArchiveRulesTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun event(id: String, personId: String, related: String? = null) =
        HealthEvent(id, personId, "Stay", HealthEventType.HOSPITAL_STAY, "2025-01-01", relatedEventId = related, audit = audit)

    @Test
    fun summarizeCountsLinkedRecordsForOwnerOnly() {
        val stay = event("stay", "person")
        val birth = event("birth", "baby", related = "stay")
        val state = HealthState(
            people = listOf(Person("person", "A", dateOfBirth = "", colorArgb = 0, audit = audit)),
            events = listOf(stay, birth),
            documents = listOf(
                HealthDocument("d1", "person", DocumentType.BILL, "Bill", "2025-01-02", episodeId = "stay", source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "h", pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/a", audit = audit),
                HealthDocument("d2", "baby", DocumentType.BILL, "Other", "2025-01-02", episodeId = "stay", source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "h2", pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/b", audit = audit),
            ),
            visits = listOf(Visit("v1", "person", date = "2025-01-02", episodeId = "stay", audit = audit)),
            bills = listOf(Bill("b1", "person", "d1", "2025-01-02", amount = 1.0, category = BillCategory.OTHER, episodeId = "stay", audit = audit)),
        )
        val summary = HealthEventArchiveRules.summarize(state, "stay")
        assertEquals(1, summary.documentCount)
        assertEquals(1, summary.visitCount)
        assertEquals(1, summary.billCount)
        assertEquals(1, summary.relatedFromCount)
    }
}
