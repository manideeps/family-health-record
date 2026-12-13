package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class LabTrendsTest {
    private val stamp = AuditStamp(1, 1, "test", "Test")
    private val crp = LabTest("CRP", displayName = "C-reactive protein", category = "Inflammation", canonicalUnit = "mg/L", alternateUnits = listOf(UnitConversion("mg/dL", 10.0)))
    private fun row(id: String = "r", person: String = "a", value: Double = 0.7, unit: String = "mg/dL") = LabResult(id, "report", person, "CRP", valueNumber = value, unitAsPrinted = unit, referenceLow = 0.1, referenceHigh = 0.6, sampleDate = "2026-09-01", verified = true, audit = stamp)
    @Test fun convertsValuesAndPerResultBoundsTogether() {
        val series = LabTrends.series(listOf(row(), row("second", value = 5.0, unit = "mg/L").copy(referenceLow = 2.0, referenceHigh = 8.0)), "a", listOf(crp)).single()
        assertEquals("mg/L", series.unit)
        assertEquals(7.0, series.points[0].value, 0.0)
        assertEquals(1.0, series.points[0].low!!, 0.0)
        assertEquals(6.0, series.points[0].high!!, 0.0)
        assertEquals(8.0, series.points[1].high!!, 0.0)
    }
    @Test fun excludesOtherPatientsUnverifiedDeletedAndUnknownUnits() {
        val rows = listOf(row("other", "b"), row("draft").copy(verified = false), row("deleted").copy(audit = stamp.copy(deletedAt = 2)), row("unknown", unit = "something"), row("missing").copy(unitAsPrinted = null))
        assertTrue(LabTrends.series(rows, "a", listOf(crp)).isEmpty())
    }
    @Test fun textNonfiniteAndInvalidDatesAreNotPlotted() {
        val rows = listOf(row("text").copy(valueNumber = null, valueText = "positive"), row("nan", value = Double.NaN), row("bad").copy(sampleDate = "unknown"))
        assertTrue(LabTrends.series(rows, "a", listOf(crp)).isEmpty())
    }
    @Test fun keepsOneSidedBoundsAndDoesNotInventRange() {
        val point = LabTrends.series(listOf(row().copy(referenceLow = null)), "a", listOf(crp)).single().points.single()
        assertNull(point.low); assertEquals(6.0, point.high!!, 0.0)
        val invalid = LabTrends.series(listOf(row().copy(referenceLow = 3.0, referenceHigh = 1.0)), "a", listOf(crp)).single().points.single()
        assertNull(invalid.low); assertNull(invalid.high)
    }
    @Test fun chronologicalOrderUsesActualDatesWithStableTieBreak() {
        val rows = listOf(row("z").copy(sampleDate = "2026-09-03"), row("b"), row("a"))
        assertEquals(listOf("a", "b", "z"), LabTrends.series(rows, "a", listOf(crp)).single().points.map { it.result.id })
    }
    @Test fun supportsOffsetConversionsWithoutApplyingPrintedBoundsToCanonicalValues() {
        val test = crp.copy(alternateUnits = listOf(UnitConversion("other", 2.0, 5.0)))
        val point = LabTrends.series(listOf(row(value = 3.0, unit = "other")), "a", listOf(test)).single().points.single()
        assertEquals(11.0, point.value, 0.0); assertEquals(5.2, point.low!!, 0.0001)
    }
    @Test fun chartExclusionAgreesWithSeriesForEveryReason() {
        val panel = LabTest("PANEL", displayName = "Panel", category = "x", canonicalUnit = "mg/L", isPanel = true)
        val noUnit = LabTest("NOUNIT", displayName = "No unit", category = "x", canonicalUnit = null)
        val badFactor = LabTest("BADF", displayName = "Bad factor", category = "x", canonicalUnit = "mg/L", alternateUnits = listOf(UnitConversion("odd", 0.0)))
        val overflow = LabTest("BIG", displayName = "Big", category = "x", canonicalUnit = "mg/L", alternateUnits = listOf(UnitConversion("huge", 1e308)))
        val hidden = LabTest("HIDDEN", displayName = "Hidden", category = "x", canonicalUnit = "mg/L", chartable = false)
        val catalog = listOf(crp, panel, noUnit, badFactor, overflow, hidden)
        val expected = linkedMapOf<LabResult, ChartExclusion?>(
            row("ok") to null,
            row("ok-canonical", unit = "MG/L") to null,
            row("draft").copy(verified = false) to ChartExclusion.NOT_VERIFIED,
            row("deleted").copy(audit = stamp.copy(deletedAt = 2)) to ChartExclusion.DELETED,
            row("panel").copy(code = "PANEL", unitAsPrinted = "mg/L") to ChartExclusion.TEST_NOT_CHARTABLE,
            row("hidden").copy(code = "HIDDEN", unitAsPrinted = "mg/L") to ChartExclusion.TEST_NOT_CHARTABLE,
            row("uncatalogued").copy(code = "MISSING") to ChartExclusion.TEST_NOT_CHARTABLE,
            row("nounit").copy(code = "NOUNIT") to ChartExclusion.NO_CANONICAL_UNIT,
            row("text").copy(valueNumber = null, valueText = "positive") to ChartExclusion.NOT_NUMERIC,
            row("nan", value = Double.NaN) to ChartExclusion.NOT_NUMERIC,
            row("date").copy(sampleDate = "unknown") to ChartExclusion.BAD_DATE,
            row("blank").copy(unitAsPrinted = "  ") to ChartExclusion.BLANK_UNIT,
            row("missing").copy(unitAsPrinted = null) to ChartExclusion.BLANK_UNIT,
            row("xyz", unit = "xyz") to ChartExclusion.UNKNOWN_UNIT,
            row("factor").copy(code = "BADF", unitAsPrinted = "odd") to ChartExclusion.BAD_FACTOR,
            row("overflow", value = 1e10).copy(code = "BIG", unitAsPrinted = "huge") to ChartExclusion.BAD_FACTOR,
        )
        val tests = catalog.associateBy { it.code }
        expected.forEach { (result, reason) -> assertEquals(result.id, reason, LabTrends.chartExclusion(result, tests[result.code])) }
        val chartedIds = LabTrends.series(expected.keys.toList(), "a", catalog).flatMap { it.points }.map { it.result.id }.toSet()
        assertEquals(expected.filterValues { it == null }.keys.map { it.id }.toSet(), chartedIds)
        // Another person's results are left out of the series whatever their reason; chartExclusion is about the result itself.
        assertTrue(LabTrends.series(listOf(row("other", "b")), "a", catalog).isEmpty())
        assertNull(LabTrends.chartExclusion(row("other", "b"), crp))
    }
    @Test fun displayPreservesSmallFractionsAndLargeCounts() {
        assertEquals("0.04", LabNumbers.format(0.04))
        assertEquals("0.75", LabNumbers.format(0.75))
        assertEquals("3000000000", LabNumbers.format(3_000_000_000.0))
    }
    @Test fun axisStaysFiniteForExtremeSingleAndZeroValues() {
        listOf(listOf(-Double.MAX_VALUE, Double.MAX_VALUE), listOf(Double.MAX_VALUE), listOf(0.0), listOf(Double.MIN_VALUE)).forEach { values ->
            val axis = LabAxis.of(values)
            values.forEach { assertTrue(axis.fraction(it).isFinite()) }
            (0..4).forEach { assertTrue(axis.tick(it / 4.0).isFinite()) }
        }
    }
    @Test fun niceAxisUsesRoundTicksAndNeverGoesBelowZeroForNonNegativeValues() {
        // CRP with its printed range 0–6: the old axis padded down to -0.864.
        val ticks = LabAxis.nice(listOf(0.0, 6.0, 5.5, 7.2, 4.1)).let { axis -> (0..4).map { axis.tick(it / 4.0) } }
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0, 8.0), ticks.map { Math.round(it * 1000) / 1000.0 })
    }
    @Test fun niceAxisCoversEveryValueAndHandlesNegativeAndFlatSeries() {
        listOf(listOf(-3.2, 4.8), listOf(5.0), listOf(0.04, 0.07), listOf(120.0, 180.0, 95.0)).forEach { values ->
            val axis = LabAxis.nice(values)
            val low = axis.tick(0.0); val high = axis.tick(1.0)
            values.forEach { assertTrue("$it within $low..$high", it >= low - 1e-9 && it <= high + 1e-9) }
            if (values.all { it >= 0 }) assertTrue(low >= 0)
        }
    }
    @Test fun niceAxisFallsBackSafelyForExtremeValues() {
        listOf(listOf(-Double.MAX_VALUE, Double.MAX_VALUE), listOf(Double.MAX_VALUE), listOf(0.0)).forEach { values ->
            val axis = LabAxis.nice(values)
            (0..4).forEach { assertTrue(axis.tick(it / 4.0).isFinite()) }
        }
    }
}
