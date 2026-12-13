package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.SymptomEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PainScoreTrendsTest {
    private val audit = AuditStamp(1, 1, "device")

    @Test
    fun buildsPainSeriesFromDiary() {
        val points = PainScoreTrends.series(
            listOf(
                SymptomEntry("s1", "person", "2026-01-10", painScore = 4.0, morningStiffnessMinutes = 0, fatigue = 0.0, patientGlobal = 0.0, audit = audit),
                SymptomEntry("s2", "person", "2026-01-12", painScore = 6.0, morningStiffnessMinutes = 0, fatigue = 0.0, patientGlobal = 0.0, audit = audit),
            ),
            personId = "person",
        )
        assertEquals(2, points.size)
        assertEquals(4.0, points.first().score, 0.001)
    }

    @Test
    fun convertsToCompareLabSeries() {
        val points = PainScoreTrends.series(
            listOf(SymptomEntry("s1", "person", "2026-01-10", painScore = 5.0, morningStiffnessMinutes = 0, fatigue = 0.0, patientGlobal = 0.0, audit = audit)),
            personId = "person",
        )
        val series = PainScoreTrends.asLabTrendSeries(points, "person")
        assertNotNull(series)
        assertEquals(PainScoreTrends.CODE, series?.code)
    }
}
