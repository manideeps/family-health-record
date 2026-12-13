package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.DocumentMetadataUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentMetadataRulesTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun document(episodeId: String? = null) = HealthDocument(
        id = "doc-1",
        personId = "person-a",
        type = DocumentType.LAB_REPORT,
        title = "Old title",
        documentDate = "2024-06-15",
        source = DocumentSource.FILE_PICKER,
        isBackfill = true,
        status = DocumentStatus.CAPTURED,
        contentHash = "hash",
        pageCount = 1,
        originalMimeType = "application/pdf",
        originalLocalPath = "/tmp/doc",
        episodeId = episodeId,
        audit = audit,
    )

    private fun event(id: String, personId: String) =
        HealthEvent(id, personId, "Stay", HealthEventType.HOSPITAL_STAY, "2024-06-01", audit = audit)

    @Test
    fun allowsApproximateMonthYearOnPostCaptureEdit() {
        val parsed = DocumentMetadataRules.prepare(
            DocumentMetadataUpdate(
                title = "Report",
                type = DocumentType.BILL,
                documentDate = "2024-03",
                documentDateApproximate = true,
                datePrecision = DatePrecision.MONTH,
                tags = listOf(" hospital "),
                episodeId = null,
            ),
            document(),
            emptyList(),
        )
        assertEquals("2024-03-00", parsed.documentDate)
        assertTrue(parsed.documentDateApproximate)
        assertEquals(DatePrecision.MONTH, parsed.datePrecision)
        assertEquals(listOf("hospital"), parsed.tags)
    }

    @Test
    fun rejectsBlankTitleAndCrossPersonEventLink() {
        val update = DocumentMetadataUpdate(" ", DocumentType.OTHER, "2024-01-01", false, DatePrecision.DAY, emptyList(), "event-b")
        assertFalse(DocumentMetadataRules.isValidInput(update))
        assertTrue(
            runCatching {
                DocumentMetadataRules.prepare(update.copy(title = "Bill"), document(), listOf(event("event-b", "person-b")))
            }.isFailure,
        )
    }

    @Test
    fun applyPreservesOriginalBytesAndStatus() {
        val existing = document("event-a")
        val parsed = DocumentMetadataRules.prepare(
            DocumentMetadataUpdate(
                title = "Updated",
                type = DocumentType.DISCHARGE_SUMMARY,
                documentDate = "2024-06-15",
                documentDateApproximate = false,
                datePrecision = DatePrecision.DAY,
                tags = listOf("discharge"),
                episodeId = "event-a",
            ),
            existing,
            listOf(event("event-a", "person-a")),
        )
        val updated = DocumentMetadataRules.apply(existing, parsed)
        assertEquals("Updated", updated.title)
        assertEquals(existing.contentHash, updated.contentHash)
        assertEquals(existing.originalLocalPath, updated.originalLocalPath)
        assertEquals(existing.status, updated.status)
    }
}
