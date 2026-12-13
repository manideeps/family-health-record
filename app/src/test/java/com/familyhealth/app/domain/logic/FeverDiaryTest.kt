package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class FeverDiaryTest {
    private val audit = AuditStamp(1, 1, "device")
    private val child = Person("child", "Anaya", dateOfBirth = "2024-06-01", isChildOverride = true, temperatureUnit = TemperatureUnit.FAHRENHEIT, colorArgb = 1, audit = audit)
    private val zone = ZoneOffset.UTC
    private val started = LocalDate.of(2026, 9, 10).atStartOfDay(zone).toInstant().toEpochMilli()
    private val ended = LocalDate.of(2026, 9, 12).atStartOfDay(zone).toInstant().toEpochMilli()
    private val episode = FeverEpisode("ep", child.id, started, ended, audit = audit)
    private val prn = MedicationPlan("plan", child.id, medicineId = "med", label = "Paracetamol", doseAmount = 5.0, doseUnit = "ml",
        scheduleType = ScheduleType.AS_NEEDED, startDate = "2026-01-01", audit = audit)

    @Test fun summarizesMaxTemperatureDosesAndDuration() {
        val readings = listOf(
            FeverReading("r1", episode.id, child.id, started + 3_600_000L, 100.4, TemperatureUnit.FAHRENHEIT, medicinePlanId = prn.id, doseGiven = 5.0, audit = audit),
            FeverReading("r2", episode.id, child.id, started + 7_200_000L, 101.2, TemperatureUnit.FAHRENHEIT, medicineFreeText = "Ibuprofen", doseGiven = 2.5, audit = audit),
        )
        val summary = FeverDiary.summarize(episode, readings, listOf(prn), TemperatureUnit.FAHRENHEIT)
        assertEquals(101.2, summary.maxTemperature, 0.01)
        assertEquals(2, summary.doseCount)
        assertTrue(summary.doseLines.any { it.contains("Paracetamol") })
        assertTrue(summary.doseLines.any { it.contains("Ibuprofen") })
        val line = FeverDiary.formatVisitSummaryLine(summary, zone)
        assertTrue(line.contains("101.2 °F"))
        assertTrue(line.contains("2 doses"))
    }

    @Test fun activeEpisodeRequiresOpenEndedRow() {
        val open = episode.copy(endedAt = null)
        val closed = episode
        assertEquals(open.id, FeverDiary.activeEpisode(child.id, listOf(open, closed))?.id)
    }

    @Test fun episodeOverlapsVisitPeriodWhenReadingFallsInside() {
        val reading = FeverReading("r1", episode.id, child.id, LocalDate.of(2026, 9, 11).atStartOfDay(zone).toInstant().toEpochMilli(),
            38.5, TemperatureUnit.CELSIUS, audit = audit)
        assertTrue(FeverDiary.episodeOverlapsPeriod(episode, listOf(reading), LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 16), zone))
        assertFalse(FeverDiary.episodeOverlapsPeriod(episode, listOf(reading), LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31), zone))
    }
}
