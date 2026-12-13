package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.LocalDate

/** Only verified, catalog-mapped numeric results are comparable. Bounds retain each lab's range. */
data class LabTrendPoint(val result: LabResult, val date: LocalDate, val value: Double, val low: Double?, val high: Double?)
data class LabTrendSeries(val code: String, val name: String, val unit: String, val points: List<LabTrendPoint>)

/** Why a result is not drawn on a trend chart. [UNKNOWN_UNIT] is the one the person can act on: the printed unit is not one the app knows for the test. */
enum class ChartExclusion { NOT_VERIFIED, DELETED, TEST_NOT_CHARTABLE, NO_CANONICAL_UNIT, NOT_NUMERIC, BAD_DATE, BLANK_UNIT, UNKNOWN_UNIT, BAD_FACTOR }

object LabTrends {
    /** The single decision behind both [series] and [chartExclusion], so what is charted and what is explained cannot drift. */
    private class Plan(val exclusion: ChartExclusion?, val point: LabTrendPoint? = null)

    private fun plan(row: LabResult, test: LabTest?): Plan {
        if (!row.verified) return Plan(ChartExclusion.NOT_VERIFIED)
        if (row.audit.deletedAt != null) return Plan(ChartExclusion.DELETED)
        if (test == null || !test.chartable || test.isPanel) return Plan(ChartExclusion.TEST_NOT_CHARTABLE)
        val unit = test.canonicalUnit?.takeIf { it.isNotBlank() } ?: return Plan(ChartExclusion.NO_CANONICAL_UNIT)
        val raw = row.valueNumber?.takeIf(Double::isFinite) ?: return Plan(ChartExclusion.NOT_NUMERIC)
        val date = runCatching { LocalDate.parse(row.sampleDate) }.getOrNull() ?: return Plan(ChartExclusion.BAD_DATE)
        val printed = row.unitAsPrinted?.trim()?.takeIf { it.isNotBlank() } ?: return Plan(ChartExclusion.BLANK_UNIT)
        val conversion = if (printed.equals(unit.trim(), ignoreCase = true)) UnitConversion(unit, 1.0)
            else test.alternateUnits.firstOrNull { it.unit.trim().equals(printed, ignoreCase = true) } ?: return Plan(ChartExclusion.UNKNOWN_UNIT)
        if (!conversion.factorToCanonical.isFinite() || conversion.factorToCanonical <= 0 || !conversion.offsetToCanonical.isFinite()) return Plan(ChartExclusion.BAD_FACTOR)
        fun convert(value: Double?) = value?.takeIf(Double::isFinite)?.let { it * conversion.factorToCanonical + conversion.offsetToCanonical }?.takeIf(Double::isFinite)
        val value = convert(raw) ?: return Plan(ChartExclusion.BAD_FACTOR)
        val low = convert(row.referenceLow); val high = convert(row.referenceHigh)
        // Malformed/inverted bounds cannot become a shaded clinical range.
        val inverted = low != null && high != null && low > high
        return Plan(null, LabTrendPoint(row, date, value, low.takeUnless { inverted }, high.takeUnless { inverted }))
    }

    /** Why [result] is not on the chart for [test] (null when it is). [series] additionally filters by person. */
    fun chartExclusion(result: LabResult, test: LabTest?): ChartExclusion? = plan(result, test).exclusion

    fun series(results: List<LabResult>, personId: String, catalog: List<LabTest>): List<LabTrendSeries> {
        val tests = catalog.associateBy { it.code }
        return results.filter { it.personId == personId }
            .groupBy { it.code }.mapNotNull { (code, rows) ->
                val test = tests[code] ?: return@mapNotNull null
                val points = rows.mapNotNull { plan(it, test).point }
                    .sortedWith(compareBy<LabTrendPoint> { it.date }.thenBy { it.result.id })
                // Points exist only for a chartable test with a canonical unit.
                points.takeIf { it.isNotEmpty() }?.let { LabTrendSeries(code, test.displayName, test.canonicalUnit.orEmpty(), it) }
            }.sortedBy { it.code }
    }
}

/** Display the stored double without rounding away clinically meaningful decimal places. */
object LabNumbers {
    fun format(value: Double): String {
        if (!value.isFinite()) return "Not numeric"
        val decimal = java.math.BigDecimal.valueOf(value).stripTrailingZeros()
        val plain = decimal.toPlainString()
        return if (plain.length <= 24) plain else decimal.toEngineeringString()
    }
}

/** Scale before subtracting so opposite finite extremes never overflow a chart span. */
data class LabAxis private constructor(val scale: Double, val low: Double, val high: Double) {
    fun fraction(value: Double): Float = ((value / scale - low) / (high - low)).toFloat().coerceIn(0f, 1f)
    fun tick(fraction: Double): Double = (low + (high - low) * fraction.coerceIn(0.0, 1.0)).coerceIn(-1.0, 1.0) * scale
    companion object {
        fun of(values: List<Double>): LabAxis {
            val finite = values.filter(Double::isFinite)
            val scale = finite.maxOfOrNull { kotlin.math.abs(it) }?.takeIf { it > 0 } ?: 1.0
            val normalized = finite.map { it / scale }.ifEmpty { listOf(0.0) }
            val min = normalized.min(); val max = normalized.max()
            val pad = ((max - min) * 0.12).coerceAtLeast(0.02)
            return LabAxis(scale, (min - pad).coerceAtLeast(-1.0), (max + pad).coerceAtMost(1.0))
        }

        /**
         * An axis whose [intervals] ticks are round numbers (steps of 1, 2, 2.5 or 5 × 10ⁿ), never below zero when
         * every value is non-negative. Falls back to [of] for spans too extreme to round safely.
         */
        fun nice(values: List<Double>, intervals: Int = 4): LabAxis {
            val finite = values.filter(Double::isFinite)
            if (finite.isEmpty()) return of(values)
            val min = finite.min(); val max = finite.max()
            if (maxOf(kotlin.math.abs(min), kotlin.math.abs(max)) > 1e12) return of(values)
            val span = (max - min).takeIf { it > 1e-12 } ?: maxOf(kotlin.math.abs(max) * 0.2, 1.0)
            val nonNegative = min >= 0
            val padded = (min - span * 0.08).let { if (nonNegative) it.coerceAtLeast(0.0) else it } to max + span * 0.08
            var step = niceStep((padded.second - padded.first) / intervals)
            var lowTick = 0.0
            repeat(12) {
                lowTick = kotlin.math.floor(padded.first / step) * step
                if (nonNegative) lowTick = lowTick.coerceAtLeast(0.0)
                if (lowTick + step * intervals >= padded.second) return@repeat
                step = niceStep(step * 1.0001)
            }
            val highTick = lowTick + step * intervals
            val scale = maxOf(kotlin.math.abs(lowTick), kotlin.math.abs(highTick)).takeIf { it > 0 } ?: 1.0
            return LabAxis(scale, lowTick / scale, highTick / scale)
        }

        private fun niceStep(raw: Double): Double {
            val magnitude = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(raw)))
            val fraction = raw / magnitude
            val nice = when {
                fraction <= 1.0 -> 1.0
                fraction <= 2.0 -> 2.0
                fraction <= 2.5 -> 2.5
                fraction <= 5.0 -> 5.0
                else -> 10.0
            }
            return nice * magnitude
        }
    }
}
