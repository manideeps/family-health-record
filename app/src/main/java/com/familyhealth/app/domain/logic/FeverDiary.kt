package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object FeverDiary {
    data class EpisodeSummary(
        val episode: FeverEpisode,
        val readings: List<FeverReading>,
        val maxTemperature: Double,
        val displayUnit: TemperatureUnit,
        val doseLines: List<String>,
    ) {
        val endedAt: Long? get() = episode.endedAt
        val startedAt: Long get() = episode.startedAt
        val readingCount: Int get() = readings.size
        val doseCount: Int get() = doseLines.size
    }

    fun activeEpisode(personId: EntityId, episodes: List<FeverEpisode>): FeverEpisode? =
        episodes.filter { it.personId == personId && it.audit.deletedAt == null && it.endedAt == null }
            .maxByOrNull { it.startedAt }

    fun readingsFor(episodeId: EntityId, readings: List<FeverReading>): List<FeverReading> =
        readings.filter { it.episodeId == episodeId && it.audit.deletedAt == null }.sortedByDescending { it.at }

    fun summarize(
        episode: FeverEpisode,
        readings: List<FeverReading>,
        plans: List<MedicationPlan>,
        displayUnit: TemperatureUnit,
    ): EpisodeSummary {
        val episodeReadings = readings.filter { it.episodeId == episode.id && it.audit.deletedAt == null }
        val maxReading = episodeReadings.maxByOrNull { toCelsius(it.temperature, it.unit) }
        val maxTemperature = maxReading?.let { convert(it.temperature, it.unit, displayUnit) }
            ?: convert(0.0, displayUnit, displayUnit)
        val doseLines = episodeReadings.mapNotNull { reading -> doseLine(reading, plans) }
        return EpisodeSummary(
            episode = episode,
            readings = episodeReadings.sortedByDescending { it.at },
            maxTemperature = if (maxReading == null) 0.0 else maxTemperature,
            displayUnit = displayUnit,
            doseLines = doseLines,
        )
    }

    fun formatVisitSummaryLine(summary: EpisodeSummary, zoneId: ZoneId): String {
        val start = formatInstant(summary.startedAt, zoneId)
        val end = summary.endedAt?.let { formatInstant(it, zoneId) } ?: "ongoing"
        val max = if (summary.readingCount == 0) "no readings yet" else "max ${formatTemperature(summary.maxTemperature, summary.displayUnit)}"
        val doses = when (summary.doseCount) {
            0 -> "no medicine recorded"
            1 -> "1 dose (${summary.doseLines.single()})"
            else -> "${summary.doseCount} doses (${summary.doseLines.joinToString("; ")})"
        }
        return "$start to $end · $max · ${summary.readingCount} reading${if (summary.readingCount == 1) "" else "s"} · $doses"
    }

    fun formatReadingLine(
        reading: FeverReading,
        plans: List<MedicationPlan>,
        zoneId: ZoneId,
    ): String = buildString {
        append(formatInstant(reading.at, zoneId))
        append(" · ")
        append(formatTemperature(reading.temperature, reading.unit))
        doseLine(reading, plans)?.let { append(" · ").append(it) }
        if (reading.notes.isNotBlank()) append(" · ").append(reading.notes)
    }

    fun episodeOverlapsPeriod(
        episode: FeverEpisode,
        readings: List<FeverReading>,
        periodStart: java.time.LocalDate?,
        periodEnd: java.time.LocalDate,
        zoneId: ZoneId,
    ): Boolean {
        fun inPeriod(instant: Long): Boolean {
            val date = Instant.ofEpochMilli(instant).atZone(zoneId).toLocalDate()
            return date <= periodEnd && (periodStart == null || date >= periodStart)
        }
        if (inPeriod(episode.startedAt)) return true
        if (episode.endedAt != null && inPeriod(episode.endedAt)) return true
        return readings.any { it.episodeId == episode.id && it.audit.deletedAt == null && inPeriod(it.at) }
    }

    private fun doseLine(reading: FeverReading, plans: List<MedicationPlan>): String? {
        val dose = reading.doseGiven ?: return null
        val medicine = reading.medicinePlanId?.let { id -> plans.firstOrNull { it.id == id }?.label }
            ?: reading.medicineFreeText?.trim()?.takeIf(String::isNotEmpty)
            ?: return null
        return "$medicine ${LabNumbers.format(dose)}"
    }

    fun formatTemperature(value: Double, unit: TemperatureUnit): String = when (unit) {
        TemperatureUnit.CELSIUS -> "${LabNumbers.format(value)} °C"
        TemperatureUnit.FAHRENHEIT -> "${LabNumbers.format(value)} °F"
    }

    fun toCelsius(value: Double, unit: TemperatureUnit): Double = when (unit) {
        TemperatureUnit.CELSIUS -> value
        TemperatureUnit.FAHRENHEIT -> (value - 32.0) * 5.0 / 9.0
    }

    fun convert(value: Double, from: TemperatureUnit, to: TemperatureUnit): Double = when {
        from == to -> value
        from == TemperatureUnit.CELSIUS -> value * 9.0 / 5.0 + 32.0
        else -> (value - 32.0) * 5.0 / 9.0
    }

    private fun formatInstant(millis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(millis).atZone(zoneId).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US))
}
