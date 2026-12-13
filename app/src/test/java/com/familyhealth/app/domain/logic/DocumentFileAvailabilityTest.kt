package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.logic.DocumentFileAvailability.PageEditing
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentPage
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentFileAvailabilityTest {
    private val audit = AuditStamp(1L, 1L, "device")
    private val document = HealthDocument(
        id = "doc-1", personId = "p", type = DocumentType.OTHER, title = "T", documentDate = "2026-01-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CAPTURED, contentHash = "h",
        pageCount = 2, originalMimeType = "application/pdf", originalLocalPath = "/files/documents/doc-1/original.pdf", audit = audit,
    )

    private fun page(index: Int) = DocumentPage("page-$index", "doc-1", index, "/files/documents/doc-1/pages/page-$index.jpg", 100, 100, 0, audit)

    @Test fun `every page file present allows editing`() {
        assertEquals(PageEditing.Available, DocumentFileAvailability.pageEditing(document, listOf(page(0), page(1))) { true })
    }

    @Test fun `one missing page file blocks editing`() {
        val result = DocumentFileAvailability.pageEditing(document, listOf(page(0), page(1))) { it.endsWith("page-0.jpg") }
        assertEquals(PageEditing.PageImagesOnOtherPhone, result)
    }

    @Test fun `no page files at all blocks editing even though the rows are there`() {
        assertEquals(PageEditing.PageImagesOnOtherPhone, DocumentFileAvailability.pageEditing(document, listOf(page(0), page(1))) { false })
    }

    @Test fun `a document without page rows needs its original to render them`() {
        assertEquals(PageEditing.Available, DocumentFileAvailability.pageEditing(document, emptyList()) { it == document.originalLocalPath })
        assertEquals(PageEditing.PageImagesOnOtherPhone, DocumentFileAvailability.pageEditing(document, emptyList()) { false })
    }
}
