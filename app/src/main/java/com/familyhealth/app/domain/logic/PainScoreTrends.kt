package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.LabFlag
import com.familyhealth.app.domain.model.LabResult
import com.familyhealth.app.domain.model.SymptomEntry
import java.time.LocalDate

data class PainTrendPoint(val date: LocalDate, val score: Double, val entry: SymptomEntry)

/** Pain score (0–10) trend from explicit diary entries for lab compare charts. */
object PainScoreTrends {
    const val CODE = "PAIN"
    const val MAX_SCORE = 10.0

    fun series(symptoms: List<SymptomEntry>, personId: String): List<PainTrendPoint> =
        symptoms
            .asSequence()
            .filter { it.personId == personId && it.audit.deletedAt == null }
            .mapNotNull { entry ->
                val date = runCatching { LocalDate.parse(entry.date) }.getOrNull() ?: return@mapNotNull null
                val score = entry.painScore.takeIf { it.isFinite() && it in 0.0..MAX_SCORE } ?: return@mapNotNull null
                PainTrendPoint(date, score, entry)
            }
            .sortedWith(compareBy<PainTrendPoint> { it.date }.thenBy { it.entry.id })
            .toList()

    fun asLabTrendSeries(points: List<PainTrendPoint>, personId: String): LabTrendSeries? {
        if (points.isEmpty()) return null
        return LabTrendSeries(
            code = CODE,
            name = "Pain score (diary)",
            unit = "/10",
            points = points.map { point ->
                LabTrendPoint(
                    result = LabResult(
                        id = "pain-${point.entry.id}",
                        labReportId = "pain-diary",
                        personId = personId,
                        code = CODE,
                        valueNumber = point.score,
                        sampleDate = point.date.toString(),
                        flag = LabFlag.UNKNOWN,
                        audit = point.entry.audit,
                    ),
                    date = point.date,
                    value = point.score,
                    low = null,
                    high = null,
                )
            },
        )
    }
}
