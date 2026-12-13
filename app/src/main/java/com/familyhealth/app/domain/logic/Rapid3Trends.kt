package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.SymptomEntry
import java.time.LocalDate

data class Rapid3TrendPoint(
    val date: LocalDate,
    val score: Double,
    val band: Rapid3Band,
    val entry: SymptomEntry,
)

data class FlarePeriod(
    val start: LocalDate,
    val end: LocalDate,
) {
    val dayCount: Int get() = (end.toEpochDay() - start.toEpochDay() + 1).toInt()
}

data class Rapid3BandRegion(
    val lowInclusive: Double,
    val highInclusive: Double,
    val band: Rapid3Band,
)

/** RAPID3 trend and flare grouping from explicit diary entries only. */
object Rapid3Trends {
    const val MAX_SCORE = 30.0

    val bandRegions = listOf(
        Rapid3BandRegion(0.0, 3.0, Rapid3Band.NEAR_REMISSION),
        Rapid3BandRegion(3.0, 6.0, Rapid3Band.LOW),
        Rapid3BandRegion(6.0, 12.0, Rapid3Band.MODERATE),
        Rapid3BandRegion(12.0, MAX_SCORE, Rapid3Band.HIGH),
    )

    fun series(symptoms: List<SymptomEntry>, personId: String): List<Rapid3TrendPoint> =
        symptoms.filter { it.personId == personId && it.audit.deletedAt == null && it.rapid3 != null }
            .mapNotNull { entry ->
                val date = runCatching { LocalDate.parse(entry.date) }.getOrNull() ?: return@mapNotNull null
                val score = entry.rapid3 ?: return@mapNotNull null
                val band = entry.mdhaqFunctionRaw?.let { Rapid3.calculate(it, entry.painScore, entry.patientGlobal).band }
                    ?: bandForScore(score)
                Rapid3TrendPoint(date, score, band, entry)
            }
            .sortedWith(compareBy<Rapid3TrendPoint> { it.date }.thenBy { it.entry.id })

    fun groupFlares(symptoms: List<SymptomEntry>, personId: String): List<FlarePeriod> {
        val dates = symptoms.filter { it.personId == personId && it.flare && it.audit.deletedAt == null }
            .mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
            .distinct()
            .sorted()
        if (dates.isEmpty()) return emptyList()
        val periods = mutableListOf<FlarePeriod>()
        var start = dates.first()
        var previous = dates.first()
        dates.drop(1).forEach { day ->
            if (day.toEpochDay() - previous.toEpochDay() == 1L) {
                previous = day
            } else {
                periods += FlarePeriod(start, previous)
                start = day
                previous = day
            }
        }
        periods += FlarePeriod(start, previous)
        return periods
    }

    fun periodsInRange(periods: List<FlarePeriod>, first: LocalDate, last: LocalDate): List<FlarePeriod> =
        periods.filter { it.end >= first && it.start <= last }

    fun formatFlarePeriod(period: FlarePeriod): String =
        if (period.start == period.end) {
            period.start.toString()
        } else {
            "${period.start} to ${period.end} (${period.dayCount} days)"
        }

    fun bandForScore(score: Double): Rapid3Band = when {
        score <= 3.0 -> Rapid3Band.NEAR_REMISSION
        score <= 6.0 -> Rapid3Band.LOW
        score <= 12.0 -> Rapid3Band.MODERATE
        else -> Rapid3Band.HIGH
    }
}
