package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.model.TemperatureUnit
import com.familyhealth.app.domain.model.Visit
import com.familyhealth.app.domain.model.Vital
import com.familyhealth.app.domain.model.VitalType

object VitalRules {
    /** How many recent visits, and how many recent documents, the "Link to" choice offers. */
    const val LINK_CHOICE_LIMIT = 6

    /**
     * A manual vital's optional link to a visit or document. [visit] and [document] are what the repository found for
     * `vital.visitId` / `vital.documentId` (null when none was found): a link is accepted only when its target exists,
     * is not soft-deleted and belongs to the same person. Kept apart from [preparedForUpsert] because a reviewed visit
     * sheet saves its vitals in the same transaction as the visit they link to, before that visit can be looked up.
     */
    fun requireValidLinks(vital: Vital, visit: Visit?, document: HealthDocument?) {
        vital.visitId?.let { id ->
            require(visit != null && visit.id == id && visit.audit.deletedAt == null) { "The linked visit no longer exists" }
            require(visit.personId == vital.personId) { "The linked visit belongs to someone else" }
        }
        vital.documentId?.let { id ->
            require(document != null && document.id == id && document.audit.deletedAt == null) { "The linked document no longer exists" }
            require(document.personId == vital.personId) { "The linked document belongs to someone else" }
        }
    }

    fun preparedForUpsert(vital: Vital, person: Person? = null): Vital {
        require(vital.value1.isFinite() && vital.value1 > 0.0) { "Vital value must be positive" }
        require(vital.value2 == null || (vital.value2.isFinite() && vital.value2 > 0.0)) { "Secondary value must be positive" }
        val unit = vital.unit.trim().ifBlank { defaultUnit(vital.type, person) }
        val normalized = vital.copy(
            unit = unit,
            note = vital.note?.trim()?.takeIf(String::isNotEmpty),
            // A fasting / after-meal / random context only means something on a glucose reading: any other type drops it.
            glucoseContext = vital.glucoseContext.takeIf { vital.type == VitalType.GLUCOSE },
        )
        when (normalized.type) {
            VitalType.TEMP -> {
                val tempUnit = if (unit.contains("c", ignoreCase = true)) TemperatureUnit.CELSIUS else TemperatureUnit.FAHRENHEIT
                validateTemperature(normalized.value1, tempUnit)
            }
            VitalType.SPO2 -> require(normalized.value1 <= 100.0) { "SpO2 cannot exceed 100%" }
            VitalType.BP -> {
                val diastolic = requireNotNull(normalized.value2) { "Blood pressure needs systolic and diastolic values" }
                require(normalized.value1 >= diastolic) { "Systolic must be greater than or equal to diastolic" }
            }
            VitalType.PULSE -> require(normalized.value1 in 20.0..250.0) { "Pulse is outside the supported range" }
            VitalType.GLUCOSE -> require(normalized.value1 in 20.0..600.0) { "Glucose is outside the supported range" }
            VitalType.MUAC -> require(normalized.value1 in 5.0..40.0) { "MUAC is outside the supported range" }
            VitalType.HEAD_CIRC -> require(normalized.value1 in 20.0..70.0) { "Head circumference is outside the supported range" }
            VitalType.WEIGHT -> require(normalized.value1 in 0.5..300.0) { "Weight is outside the supported range" }
            VitalType.HEIGHT -> require(normalized.value1 in 30.0..250.0) { "Height is outside the supported range" }
        }
        return normalized
    }

    /** This person's newest non-deleted visits (the "Link to" choices), newest first. */
    fun linkableVisits(visits: List<Visit>, personId: String, limit: Int = LINK_CHOICE_LIMIT): List<Visit> =
        visits.filter { it.personId == personId && it.audit.deletedAt == null }.sortedByDescending { it.date }.take(limit)

    /** This person's newest non-deleted documents (the "Link to" choices), newest first. */
    fun linkableDocuments(documents: List<HealthDocument>, personId: String, limit: Int = LINK_CHOICE_LIMIT): List<HealthDocument> =
        documents.filter { it.personId == personId && it.audit.deletedAt == null }.sortedByDescending { it.documentDate }.take(limit)

    fun defaultUnit(type: VitalType, person: Person? = null): String = when (type) {
        VitalType.BP -> "mmHg"
        VitalType.WEIGHT -> person?.weightUnit?.ifBlank { "kg" } ?: "kg"
        VitalType.HEIGHT, VitalType.HEAD_CIRC, VitalType.MUAC -> person?.heightUnit?.ifBlank { "cm" } ?: "cm"
        VitalType.TEMP -> when (person?.temperatureUnit ?: TemperatureUnit.FAHRENHEIT) {
            TemperatureUnit.CELSIUS -> "C"
            TemperatureUnit.FAHRENHEIT -> "F"
        }
        VitalType.SPO2 -> "%"
        VitalType.PULSE -> "bpm"
        VitalType.GLUCOSE -> "mg/dL"
    }

    fun formatSummary(vital: Vital): String = when (vital.type) {
        VitalType.BP -> "${LabNumbers.format(vital.value1)}/${LabNumbers.format(vital.value2 ?: 0.0)} ${vital.unit}"
        else -> "${LabNumbers.format(vital.value1)} ${vital.unit}"
    }

    fun typeLabel(type: VitalType): String = when (type) {
        VitalType.BP -> "Blood pressure"
        VitalType.WEIGHT -> "Weight"
        VitalType.HEIGHT -> "Height"
        VitalType.TEMP -> "Temperature"
        VitalType.SPO2 -> "SpO2"
        VitalType.PULSE -> "Pulse"
        VitalType.GLUCOSE -> "Glucose"
        VitalType.HEAD_CIRC -> "Head circumference"
        VitalType.MUAC -> "MUAC"
    }

    private fun validateTemperature(value: Double, unit: TemperatureUnit) {
        require(value.isFinite())
        when (unit) {
            TemperatureUnit.CELSIUS -> require(value in 25.0..50.0) { "Temperature is outside the supported Celsius range" }
            TemperatureUnit.FAHRENHEIT -> require(value in 77.0..122.0) { "Temperature is outside the supported Fahrenheit range" }
        }
    }
}
