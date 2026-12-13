package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Rapid3TrendsTest {
    private val audit = AuditStamp(1, 1, "test")

    private fun entry(date: String, rapid3: Double?, flare: Boolean = false, mdhaq: Double? = 6.0) = SymptomEntry(
        id = "s-$date",
        personId = "p",
        date = date,
        painScore = 4.0,
        morningStiffnessMinutes = 20,
        fatigue = 3.0,
        patientGlobal = 4.0,
        mdhaqFunctionRaw = mdhaq,
        rapid3 = rapid3,
        flare = flare,
        audit = audit,
    )

    @Test fun seriesIncludesOnlyStoredRapid3Rows() {
        val points = Rapid3Trends.series(
            listOf(entry("2026-09-01", 8.0), entry("2026-09-02", null, mdhaq = null), entry("2026-09-03", 5.0)),
            "p",
        )
        assertEquals(2, points.size)
        assertEquals(Rapid3Band.MODERATE, points.first().band)
    }

    @Test fun groupFlaresMergesConsecutiveDays() {
        val periods = Rapid3Trends.groupFlares(
            listOf(
                entry("2026-09-01", 4.0, flare = true),
                entry("2026-09-02", 4.0, flare = true),
                entry("2026-09-05", 4.0, flare = true),
            ),
            "p",
        )
        assertEquals(2, periods.size)
        assertEquals(2, periods.first().dayCount)
        assertEquals(1, periods.last().dayCount)
    }

    @Test fun periodsInRangeClipsToChartWindow() {
        val periods = listOf(FlarePeriod(LocalDate.parse("2026-09-01"), LocalDate.parse("2026-09-04")))
        val clipped = Rapid3Trends.periodsInRange(periods, LocalDate.parse("2026-09-03"), LocalDate.parse("2026-09-10"))
        assertEquals(1, clipped.size)
    }
}
