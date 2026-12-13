package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.logic.Das28
import com.familyhealth.app.domain.logic.LabNumbers
import com.familyhealth.app.domain.logic.LabTrends
import com.familyhealth.app.domain.logic.MedicationTimeline
import com.familyhealth.app.domain.logic.Rapid3Band
import com.familyhealth.app.domain.logic.Rapid3Trends
import com.familyhealth.app.domain.model.*
import java.time.LocalDate

data class VisitSummaryMedicationMarker(
    val date: String,
    val label: String,
)

data class VisitSummaryLabChartPoint(
    val date: String,
    val value: Double,
    val low: Double?,
    val high: Double?,
)

data class VisitSummaryLabChart(
    val code: String,
    val name: String,
    val unit: String,
    val points: List<VisitSummaryLabChartPoint>,
    val medicationMarkers: List<VisitSummaryMedicationMarker> = emptyList(),
)

object VisitSummaryMiniCharts {
    fun preferredLabCodes(
        doctor: Doctor?,
        orders: List<MedicalOrder>,
        catalog: List<LabTest>,
        maxCharts: Int = 3,
    ): List<String> {
        val chartable = catalog.filter { it.chartable && !it.isPanel }.associateBy { it.code.uppercase() }
        fun resolve(codes: List<String>) = codes.mapNotNull { raw ->
            chartable.entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) }?.value?.code
        }
        val fromDoctor = resolve(doctor?.usualTests?.mapNotNull { it.labTestCode }.orEmpty())
        val fromOrders = resolve(orders.mapNotNull { it.labTestCode })
        return (fromDoctor + fromOrders).distinct().take(maxCharts)
    }

    fun build(
        personId: String,
        results: List<LabResult>,
        catalog: List<LabTest>,
        preferredCodes: List<String>,
        plans: List<MedicationPlan> = emptyList(),
        medicines: List<Medicine> = emptyList(),
        maxCharts: Int = 3,
        maxPoints: Int = 8,
    ): List<VisitSummaryLabChart> {
        if (preferredCodes.isEmpty()) return emptyList()
        val planMarkers = MedicationTimeline.markers(plans, medicines, personId)
        val seriesByCode = LabTrends.series(results, personId, catalog).associateBy { it.code.uppercase() }
        return preferredCodes.mapNotNull { code ->
            val series = seriesByCode.entries.firstOrNull { it.key.equals(code, ignoreCase = true) }?.value ?: return@mapNotNull null
            val points = series.points.takeLast(maxPoints).map { point ->
                VisitSummaryLabChartPoint(
                    date = point.date.toString(),
                    value = point.value,
                    low = point.low,
                    high = point.high,
                )
            }
            if (points.size < 2) return@mapNotNull null
            val firstDate = LocalDate.parse(points.first().date)
            val lastDate = LocalDate.parse(points.last().date)
            val medicationMarkers = MedicationTimeline.markersInRange(planMarkers, firstDate, lastDate)
                .map { VisitSummaryMedicationMarker(it.date.toString(), it.label) }
            VisitSummaryLabChart(series.code, series.name, series.unit, points, medicationMarkers)
        }.take(maxCharts)
    }
}

object VisitSummaryTrends {
    fun rapid3Trend(entries: List<SymptomEntry>): String? {
        val scored = entries.filter { it.rapid3 != null }.sortedBy { it.date }
        if (scored.isEmpty()) return null
        fun band(score: Double): String = when {
            score <= 3.0 -> "near remission"
            score <= 6.0 -> "low activity"
            score <= 12.0 -> "moderate activity"
            else -> "high activity"
        }
        val flares = Rapid3Trends.groupFlares(entries, entries.first().personId)
        return if (scored.size == 1) {
            val entry = scored.single()
            "RAPID3 ${LabNumbers.format(entry.rapid3!!)} (${band(entry.rapid3!!)}) on ${entry.date}"
        } else {
            buildString {
                append("RAPID3 ${LabNumbers.format(scored.first().rapid3!!)} → ${LabNumbers.format(scored.last().rapid3!!)} (${band(scored.last().rapid3!!)})")
                append(" · ${scored.size} entries")
                if (flares.isNotEmpty()) {
                    append(" · ${flares.size} flare period${if (flares.size == 1) "" else "s"}")
                }
            }
        }
    }

    fun rapid3Band(score: Double): Rapid3Band = when {
        score <= 3.0 -> Rapid3Band.NEAR_REMISSION
        score <= 6.0 -> Rapid3Band.LOW
        score <= 12.0 -> Rapid3Band.MODERATE
        else -> Rapid3Band.HIGH
    }

    fun das28Trend(entries: List<SymptomEntry>, labs: List<LabResult>): String? {
        if (entries.isEmpty()) return null
        val personId = entries.first().personId
        val scored = entries.mapNotNull { entry ->
            val date = runCatching { java.time.LocalDate.parse(entry.date) }.getOrNull() ?: return@mapNotNull null
            val crp = Das28.latestLabValue(labs, personId, "CRP", date)
            val esr = Das28.latestLabValue(labs, personId, "ESR", date)
            Das28.compute(entry, crp, esr)?.let { entry.date to it }
        }
        if (scored.isEmpty()) return null
        val latest = scored.maxBy { it.first }
        val score = latest.second
        return buildString {
            append("Latest DAS28-${score.variant.name} ${LabNumbers.format(score.value)} (${Das28.bandLabel(score.band)}) on ${latest.first}")
            if (scored.size > 1) append(" · ${scored.size} scored entries in period")
        }
    }
}
