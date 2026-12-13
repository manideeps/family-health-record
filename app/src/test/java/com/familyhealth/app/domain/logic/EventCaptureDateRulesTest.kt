package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DatePrecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventCaptureDateRulesTest {
    @Test
    fun eventScopedDayDateKeepsExactFlagWhenNotApproximate() {
        val parsed = EventCaptureDateRules.normalize("2026-09-14", approximate = false, precision = DatePrecision.DAY, eventScoped = true)
        assertEquals("2026-09-14", parsed.documentDate)
        assertFalse(parsed.documentDateApproximate)
        assertEquals(DatePrecision.DAY, parsed.datePrecision)
    }

    @Test
    fun eventScopedApproximateDayPreservesApproximateFlag() {
        val parsed = EventCaptureDateRules.normalize("2026-09-14", approximate = true, precision = DatePrecision.DAY, eventScoped = true)
        assertEquals("2026-09-14", parsed.documentDate)
        assertTrue(parsed.documentDateApproximate)
    }

    @Test
    fun monthPrecisionStoresMonthPlaceholderAndRequiresApproximate() {
        val parsed = EventCaptureDateRules.normalize("2026-03", approximate = true, precision = DatePrecision.MONTH, eventScoped = true)
        assertEquals("2026-03-00", parsed.documentDate)
        assertTrue(parsed.documentDateApproximate)
        assertEquals(DatePrecision.MONTH, parsed.datePrecision)
        assertTrue(runCatching {
            EventCaptureDateRules.normalize("2026-03", approximate = false, precision = DatePrecision.MONTH, eventScoped = true)
        }.isFailure)
    }

    @Test
    fun yearPrecisionStoresYearPlaceholderAndRequiresApproximate() {
        val parsed = EventCaptureDateRules.normalize("2024", approximate = true, precision = DatePrecision.YEAR, eventScoped = true)
        assertEquals("2024-00-00", parsed.documentDate)
        assertTrue(parsed.documentDateApproximate)
        assertEquals(DatePrecision.YEAR, parsed.datePrecision)
    }

    @Test
    fun nonEventCaptureAllowsApproximateMonth() {
        val parsed = EventCaptureDateRules.normalize("2026-03", approximate = true, precision = DatePrecision.MONTH, eventScoped = false)
        assertEquals("2026-03-00", parsed.documentDate)
        assertTrue(parsed.documentDateApproximate)
    }
}
