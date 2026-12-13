package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class DocumentPageRulesTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun document(status: DocumentStatus = DocumentStatus.CAPTURED) = HealthDocument(
        "doc",
        "person",
        DocumentType.OTHER,
        "Title",
        "2025-01-01",
        source = DocumentSource.FILE_PICKER,
        isBackfill = false,
        status = status,
        contentHash = "hash",
        pageCount = 2,
        originalMimeType = "application/pdf",
        originalLocalPath = "/tmp/doc.pdf",
        audit = audit,
    )

    private fun page(id: String, index: Int) = DocumentPage(id, "doc", index, "/tmp/$id.jpg", 100, 100, audit = audit)

    @Test
    fun rejectsConfirmedDocumentEdits() {
        assertTrue(runCatching { DocumentPageRules.requireEditable(document(DocumentStatus.CONFIRMED)) }.isFailure)
    }

    @Test
    fun reordersPagesByIdList() {
        val pages = listOf(page("a", 0), page("b", 1))
        val reordered = DocumentPageRules.orderedPages(pages, listOf("b", "a"))
        assertEquals(listOf("b", "a"), reordered.map { it.id })
        assertEquals(listOf(0, 1), reordered.map { it.pageIndex })
    }

    @Test
    fun validatesSplitLeavesOriginalPages() {
        val pages = listOf(page("a", 0), page("b", 1))
        DocumentPageRules.validateSplit(pages, listOf("b"), "Split copy")
        assertTrue(runCatching { DocumentPageRules.validateSplit(pages, listOf("a", "b"), "All") }.isFailure)
    }

    @Test
    fun capsAddedPageCount() {
        val doc = document().copy(pageCount = 29)
        DocumentPageRules.validateAddPages(doc, 1)
        assertTrue(runCatching { DocumentPageRules.validateAddPages(doc, 2) }.isFailure)
    }
}
