package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.SymptomEntry
import java.time.LocalDate

/** RA diary rows are created only through explicit Diary UI; review/backfill never set them. */
object SymptomDiaryRules {
    val sideEffectQuickPicks = listOf("Nausea", "Headache", "Rash", "Stomach upset")
    val stiffnessQuickMinutes = listOf(0, 15, 30, 60, 120)

    fun entryForDate(entries: List<SymptomEntry>, personId: String, date: String): SymptomEntry? =
        entries.firstOrNull { it.personId == personId && it.date == date && it.audit.deletedAt == null }

    fun preparedEntry(entry: SymptomEntry, today: LocalDate = LocalDate.now()): SymptomEntry {
        require(entry.painScore in 0.0..10.0 && entry.fatigue in 0.0..10.0 && entry.patientGlobal in 0.0..10.0) {
            "Symptom scores must be between 0 and 10"
        }
        require(entry.morningStiffnessMinutes >= 0) { "Morning stiffness must be zero or more minutes" }
        require(entry.mdhaqFunctionRaw == null || entry.mdhaqFunctionRaw in 0.0..30.0) {
            "Function score must be between 0 and 30"
        }
        require((entry.tenderJointCount ?: 0) in 0..Das28.MAX_JOINTS && (entry.swollenJointCount ?: 0) in 0..Das28.MAX_JOINTS) {
            "Joint counts must be between 0 and ${Das28.MAX_JOINTS}"
        }
        val parsedDate = LocalDate.parse(entry.date)
        require(!parsedDate.isAfter(today)) { "Diary entries cannot use a future date" }
        entry.sideEffects.values.forEach { note ->
            require(note.trim().isNotBlank()) { "Side-effect notes cannot be blank" }
            require(note.trim().length <= 500) { "Keep side-effect notes under 500 characters" }
        }
        val rapid = entry.mdhaqFunctionRaw?.let { Rapid3.calculate(it, entry.painScore, entry.patientGlobal).score }
        return entry.copy(
            notes = entry.notes.trim(),
            sideEffects = entry.sideEffects.mapValues { (_, value) -> value.trim() },
            rapid3 = rapid,
        )
    }

    fun rapid3Preview(mdhaqFunctionRaw: Double?, pain: Double, patientGlobal: Double): Rapid3Score? =
        mdhaqFunctionRaw?.let { Rapid3.calculate(it, pain, patientGlobal) }

    fun bandLabel(band: Rapid3Band): String = when (band) {
        Rapid3Band.NEAR_REMISSION -> "Near remission"
        Rapid3Band.LOW -> "Low activity"
        Rapid3Band.MODERATE -> "Moderate activity"
        Rapid3Band.HIGH -> "High activity"
    }

    fun summaryLine(entry: SymptomEntry): String = buildString {
        append("Pain ${LabNumbers.format(entry.painScore)}/10")
        append(" · fatigue ${LabNumbers.format(entry.fatigue)}/10")
        append(" · stiffness ${entry.morningStiffnessMinutes} min")
        entry.rapid3?.let { append(" · RAPID3 ${LabNumbers.format(it)}") }
    }
}
