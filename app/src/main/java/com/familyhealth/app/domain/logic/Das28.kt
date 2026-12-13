package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.LabResult
import com.familyhealth.app.domain.model.SymptomEntry
import java.time.LocalDate
import kotlin.math.ln
import kotlin.math.sqrt

enum class Das28Band { REMISSION, LOW, MODERATE, HIGH }

enum class Das28Variant { CRP, ESR }

data class Das28Score(val value: Double, val band: Das28Band, val variant: Das28Variant)

/** DAS28 formulas from spec §6.9 R3; enable only after clinician verification (feature flag). */
object Das28 {
    const val MAX_JOINTS = 28

    fun generalHealth100(patientGlobal10: Double): Double {
        require(patientGlobal10 in 0.0..10.0) { "Patient global must be between 0 and 10" }
        return patientGlobal10 * 10.0
    }

    fun fromCrp(tjc: Int, sjc: Int, crpMgL: Double, patientGlobal10: Double): Das28Score {
        validateJoints(tjc, sjc)
        require(crpMgL >= 0.0 && crpMgL.isFinite()) { "CRP must be a finite non-negative value" }
        val gh = generalHealth100(patientGlobal10)
        val value = 0.56 * sqrt(tjc.toDouble()) +
            0.28 * sqrt(sjc.toDouble()) +
            0.36 * ln(crpMgL + 1.0) +
            0.014 * gh +
            0.96
        return Das28Score(value, band(value), Das28Variant.CRP)
    }

    fun fromEsr(tjc: Int, sjc: Int, esr: Double, patientGlobal10: Double): Das28Score {
        validateJoints(tjc, sjc)
        require(esr > 0.0 && esr.isFinite()) { "ESR must be a finite positive value" }
        val gh = generalHealth100(patientGlobal10)
        val value = 0.56 * sqrt(tjc.toDouble()) +
            0.28 * sqrt(sjc.toDouble()) +
            0.70 * ln(esr) +
            0.014 * gh
        return Das28Score(value, band(value), Das28Variant.ESR)
    }

    fun compute(entry: SymptomEntry, crpMgL: Double?, esr: Double?): Das28Score? {
        val tjc = entry.tenderJointCount ?: return null
        val sjc = entry.swollenJointCount ?: return null
        val crp = crpMgL?.takeIf { it.isFinite() && it >= 0.0 }
        val esrValue = esr?.takeIf { it.isFinite() && it > 0.0 }
        return when {
            crp != null -> fromCrp(tjc, sjc, crp, entry.patientGlobal)
            esrValue != null -> fromEsr(tjc, sjc, esrValue, entry.patientGlobal)
            else -> null
        }
    }

    fun latestLabValue(results: List<LabResult>, personId: String, code: String, onOrBefore: LocalDate): Double? =
        results.asSequence()
            .filter { result ->
                result.personId == personId &&
                    result.verified &&
                    result.audit.deletedAt == null &&
                    result.code.equals(code, ignoreCase = true) &&
                    runCatching { LocalDate.parse(result.sampleDate) }.getOrNull()?.let { !it.isAfter(onOrBefore) } == true
            }
            .sortedWith(compareByDescending<LabResult> { it.sampleDate }.thenByDescending { it.id })
            .firstNotNullOfOrNull { it.valueNumber?.takeIf(Double::isFinite) }

    fun bandLabel(band: Das28Band): String = when (band) {
        Das28Band.REMISSION -> "Remission"
        Das28Band.LOW -> "Low activity"
        Das28Band.MODERATE -> "Moderate activity"
        Das28Band.HIGH -> "High activity"
    }

    private fun validateJoints(tjc: Int, sjc: Int) {
        require(tjc in 0..MAX_JOINTS && sjc in 0..MAX_JOINTS) {
            "Joint counts must be between 0 and $MAX_JOINTS"
        }
    }

    private fun band(value: Double): Das28Band = when {
        value < 2.6 -> Das28Band.REMISSION
        value <= 3.2 -> Das28Band.LOW
        value <= 5.1 -> Das28Band.MODERATE
        else -> Das28Band.HIGH
    }
}
