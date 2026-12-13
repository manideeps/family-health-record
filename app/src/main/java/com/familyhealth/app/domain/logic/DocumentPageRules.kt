package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentPage
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.HealthDocument

/** Explicit page add/reorder/split before confirmation. Never auto-runs from review confirmation or backfill. */
object DocumentPageRules {
    const val editHint =
        "Page changes rebuild the stored original and clear OCR/searchable copies. Confirm extraction again after changing pages."

    private val editableStatuses = setOf(DocumentStatus.CAPTURED, DocumentStatus.NEEDS_REVIEW)

    fun requireEditable(document: HealthDocument) {
        require(document.audit.deletedAt == null) { "Cannot edit pages on a removed document." }
        require(document.status in editableStatuses) {
            "Pages can only be changed before confirmation."
        }
    }

    fun validateReorder(pages: List<DocumentPage>, orderedPageIds: List<String>) {
        require(pages.isNotEmpty()) { "This document has no pages." }
        require(orderedPageIds.size == pages.size) { "Every page must appear once in the new order." }
        require(orderedPageIds.toSet().size == orderedPageIds.size) { "Duplicate page ids in reorder request." }
        require(orderedPageIds.all { id -> pages.any { page -> page.id == id } }) {
            "Unknown page in reorder request."
        }
    }

    fun validateSplit(pages: List<DocumentPage>, pageIds: List<String>, newTitle: String) {
        require(pages.size >= 2) { "Split requires at least two pages." }
        require(pageIds.isNotEmpty()) { "Choose at least one page to split out." }
        require(pageIds.size < pages.size) { "Leave at least one page in the original document." }
        require(pageIds.toSet().size == pageIds.size) { "Duplicate page ids in split request." }
        require(pageIds.all { id -> pages.any { page -> page.id == id } }) { "Unknown page in split request." }
        require(newTitle.trim().isNotBlank()) { "Enter a title for the new document." }
    }

    fun validateAddPages(document: HealthDocument, incomingCount: Int) {
        requireEditable(document)
        require(incomingCount > 0) { "Choose at least one page to add." }
        require(document.pageCount + incomingCount <= MAX_PAGES) {
            "A document can have at most $MAX_PAGES pages."
        }
    }

    fun orderedPages(pages: List<DocumentPage>, orderedPageIds: List<String>): List<DocumentPage> {
        validateReorder(pages, orderedPageIds)
        val byId = pages.associateBy { it.id }
        return orderedPageIds.mapIndexed { index, id ->
            byId.getValue(id).copy(pageIndex = index)
        }
    }

    private const val MAX_PAGES = 30
}
