package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class DocumentSearchRulesTest {
    private val audit = com.familyhealth.app.domain.model.AuditStamp(1, 1, "test", "Test")

    private fun document(
        id: String = "doc",
        type: DocumentType = DocumentType.LAB_REPORT,
        date: String = "2025-06-15",
        tags: List<String> = emptyList(),
    ) = HealthDocument(
        id, "person", type, "Title", date,
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CAPTURED,
        contentHash = id, pageCount = 1, originalMimeType = "application/pdf",
        originalLocalPath = "/tmp/$id", tags = tags, audit = audit,
    )

    @Test
    fun normalizesQueryToPrefixTokens() {
        assertEquals("lab*", DocumentSearchRules.normalizeQuery("lab"))
        assertEquals("crp* esr*", DocumentSearchRules.normalizeQuery("crp esr"))
        assertNull(DocumentSearchRules.normalizeQuery("a"))
    }

    @Test
    fun filtersByType() {
        val filters = DocumentSearchRules.DocumentSearchFilters(type = DocumentType.BILL)
        assertTrue(DocumentSearchRules.matchesFilters(document(type = DocumentType.BILL), filters))
        assertFalse(DocumentSearchRules.matchesFilters(document(type = DocumentType.LAB_REPORT), filters))
    }

    @Test
    fun filtersByTagCaseInsensitive() {
        val filters = DocumentSearchRules.DocumentSearchFilters(tag = "claim")
        assertTrue(DocumentSearchRules.matchesFilters(document(tags = listOf("Insurance claim")), filters))
        assertFalse(DocumentSearchRules.matchesFilters(document(tags = listOf("routine")), filters))
    }

    @Test
    fun filtersByDateRangeIncludingApproximateMonth() {
        val filters = DocumentSearchRules.DocumentSearchFilters(dateFrom = "2025-06-01", dateTo = "2025-06-30")
        assertTrue(DocumentSearchRules.matchesFilters(document(date = "2025-06-00"), filters))
        assertFalse(DocumentSearchRules.matchesFilters(document(date = "2025-05-00"), filters))
    }

    @Test
    fun filtersByDateRangeIncludingApproximateYear() {
        val filters = DocumentSearchRules.DocumentSearchFilters(dateFrom = "2024-01-01", dateTo = "2024-12-31")
        assertTrue(DocumentSearchRules.matchesFilters(document(date = "2024-00-00"), filters))
        assertFalse(DocumentSearchRules.matchesFilters(document(date = "2023-00-00"), filters))
    }

    @Test
    fun filtersByDoctorIncludingLinkedVisit() {
        val doc = document(type = DocumentType.VISIT_SHEET).copy(doctorId = "doc-a")
        val filters = DocumentSearchRules.DocumentSearchFilters(doctorId = "doc-a")
        assertTrue(DocumentSearchRules.matchesFilters(doc, filters))
        assertTrue(DocumentSearchRules.matchesFilters(document(), filters, linkedVisitDoctorId = "doc-a"))
        assertFalse(DocumentSearchRules.matchesFilters(document(), filters, linkedVisitDoctorId = "doc-b"))
    }

    @Test
    fun filtersActiveWhenDoctorSet() {
        assertTrue(DocumentSearchRules.DocumentSearchFilters(doctorId = "doc").isActive())
    }
}

class NearDuplicateRulesTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun document(id: String, date: String = "2025-01-10", status: DocumentStatus = DocumentStatus.NEEDS_REVIEW) =
        HealthDocument(
            id, "person", DocumentType.LAB_REPORT, "Lab", date,
            source = DocumentSource.FILE_PICKER, isBackfill = false, status = status,
            contentHash = id, pageCount = 1, originalMimeType = "application/pdf",
            originalLocalPath = "/tmp/$id", audit = audit,
        )

    private fun extraction(documentId: String, json: String) =
        Extraction(documentId, documentId, "test", promptVersion = "v1", runAt = 1, rawJson = json, audit = audit)

    @Test
    fun findsOverlappingLabTerms() {
        val source = document("source")
        val other = document("other")
        val json = """{"labResults":[{"code":"CRP"},{"code":"ESR"},{"code":"CBC"}]}"""
        val otherJson = """{"labResults":[{"code":"CRP"},{"code":"ESR"},{"code":"CBC"},{"code":"LDL"}]}"""
        val matches = NearDuplicateRules.findMatches(
            source,
            extraction("source", json),
            listOf(other),
            mapOf("other" to extraction("other", otherJson)),
        )
        assertEquals(1, matches.size)
        assertTrue(matches.single().overlapRatio >= 0.8)
    }

    @Test
    fun rejectsDifferentDates() {
        val source = document("source", "2025-01-10")
        val other = document("other", "2025-02-01")
        val json = """{"medicines":[{"name":"Paracetamol"}]}"""
        val matches = NearDuplicateRules.findMatches(
            source,
            extraction("source", json),
            listOf(other),
            mapOf("other" to extraction("other", json)),
        )
        assertTrue(matches.isEmpty())
    }

    @Test
    fun captureWarningFindsRecentConfirmedSameType() {
        val prior = document("prior", "2025-09-01", DocumentStatus.CONFIRMED)
        val warning = NearDuplicateRules.captureWarning(
            personId = "person",
            type = DocumentType.LAB_REPORT,
            documentDate = "2025-09-15",
            confirmedDocuments = listOf(prior),
        )
        assertEquals("prior", warning?.id)
    }

    @Test
    fun captureWarningIgnoresOlderThan90Days() {
        val prior = document("prior", "2025-05-01", DocumentStatus.CONFIRMED)
        val warning = NearDuplicateRules.captureWarning(
            personId = "person",
            type = DocumentType.LAB_REPORT,
            documentDate = "2025-09-15",
            confirmedDocuments = listOf(prior),
        )
        assertNull(warning)
    }

    @Test
    fun captureWarningIgnoresUnconfirmedDocuments() {
        val prior = document("prior", "2025-09-01", DocumentStatus.NEEDS_REVIEW)
        val warning = NearDuplicateRules.captureWarning(
            personId = "person",
            type = DocumentType.LAB_REPORT,
            documentDate = "2025-09-15",
            confirmedDocuments = listOf(prior),
        )
        assertNull(warning)
    }
}
