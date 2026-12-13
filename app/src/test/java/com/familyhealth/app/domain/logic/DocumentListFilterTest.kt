package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentListFilterTest {
    @Test fun anEmptyFilterIsInactive() {
        val filter = DocumentListFilter()
        assertEquals(0, filter.activeCount)
        assertFalse(filter.isActive)
        assertFalse(filter.toSearchFilters().isActive())
        assertNull(filter.dateError())
    }

    @Test fun eachKindOfFilterCountsOnce() {
        assertEquals(1, DocumentListFilter(type = DocumentType.LAB_REPORT).activeCount)
        assertEquals(1, DocumentListFilter(tag = " kidney ").activeCount)
        assertEquals(1, DocumentListFilter(doctorId = "doc-1").activeCount)
        assertEquals(1, DocumentListFilter(dateFrom = "2026-01-01").activeCount)
        assertEquals(1, DocumentListFilter(dateFrom = "2026-01-01", dateTo = "2026-02-01").activeCount)
        assertEquals(4, DocumentListFilter(DocumentType.BILL, "2026-01-01", "2026-02-01", "claim", "doc-1").activeCount)
    }

    @Test fun blankTextDoesNotCount() {
        assertEquals(0, DocumentListFilter(dateFrom = "  ", dateTo = "", tag = "   ", doctorId = " ").activeCount)
    }

    @Test fun searchFiltersAreTrimmedAndBlankBecomesNull() {
        val search = DocumentListFilter(DocumentType.PRESCRIPTION, " 2026-03-01 ", "", " iron ", null).toSearchFilters()
        assertEquals(DocumentType.PRESCRIPTION, search.type)
        assertEquals("2026-03-01", search.dateFrom)
        assertNull(search.dateTo)
        assertEquals("iron", search.tag)
        assertNull(search.doctorId)
    }

    @Test fun abnormalOnlyCountsOnceAndReachesTheSearchFilters() {
        val filter = DocumentListFilter(abnormalOnly = true)
        assertEquals(1, filter.activeCount)
        assertTrue(filter.isActive)
        assertTrue(filter.toSearchFilters().abnormalOnly)
        assertTrue(filter.toSearchFilters().isActive())
        assertEquals(5, DocumentListFilter(DocumentType.BILL, "2026-01-01", "2026-02-01", "claim", "doc-1", true).activeCount)
        assertFalse(DocumentListFilter().toSearchFilters().abnormalOnly)
    }

    @Test fun savedStateRoundTripsAndOldFiveEntryStateStillRestores() {
        val filter = DocumentListFilter(DocumentType.LAB_REPORT, "2026-01-01", "2026-02-01", "kidney", "doc-1", true)
        assertEquals(filter, DocumentListFilter.fromSaved(filter.toSaved()))
        assertEquals(DocumentListFilter(), DocumentListFilter.fromSaved(DocumentListFilter().toSaved()))
        val older = listOf("BILL", "2026-01-01", "", "claim", null)
        assertEquals(DocumentListFilter(DocumentType.BILL, "2026-01-01", "", "claim", null, false), DocumentListFilter.fromSaved(older))
    }

    @Test fun validRangesHaveNoError() {
        assertNull(DocumentListFilter(dateFrom = "2026-03-01").dateError())
        assertNull(DocumentListFilter(dateTo = "2026-03-01").dateError())
        assertNull(DocumentListFilter(dateFrom = "2026-03-01", dateTo = "2026-03-01").dateError())
        assertNull(DocumentListFilter(dateFrom = " 2026-03-01 ", dateTo = "2026-04-01").dateError())
    }

    @Test fun anUnparseableDateIsReportedBeforeItReachesTheSearch() {
        assertEquals(DocumentFilterDateError.InvalidFrom, DocumentListFilter(dateFrom = "1 March").dateError())
        assertEquals(DocumentFilterDateError.InvalidFrom, DocumentListFilter(dateFrom = "2026-02-30").dateError())
        assertEquals(DocumentFilterDateError.InvalidTo, DocumentListFilter(dateFrom = "2026-03-01", dateTo = "2026-13-01").dateError())
        assertEquals(DocumentFilterDateError.InvalidFrom, DocumentListFilter(dateFrom = "x", dateTo = "y").dateError())
    }

    @Test fun aReversedRangeIsAnError() {
        assertEquals(DocumentFilterDateError.Reversed, DocumentListFilter(dateFrom = "2026-04-01", dateTo = "2026-03-01").dateError())
        assertTrue(DocumentListFilter(dateFrom = "2026-04-01", dateTo = "2026-03-01").hasDateRange)
    }
}
