package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Allergy
import com.familyhealth.app.domain.model.AllergySource
import com.familyhealth.app.domain.model.HealthCondition
import com.familyhealth.app.domain.model.ConditionStatus
import java.time.LocalDate

object ClinicalProfileRules {
    fun preparedAllergy(allergy: Allergy, existing: Allergy? = null): Allergy {
        val substance = allergy.substance.trim()
        require(substance.isNotEmpty()) { "Allergy substance is required" }
        val source = when {
            existing?.source == AllergySource.DOCTOR -> existing.source
            else -> AllergySource.STATED
        }
        return allergy.copy(substance = substance, reaction = allergy.reaction?.trim()?.takeIf(String::isNotEmpty), source = source)
    }

    fun preparedCondition(condition: HealthCondition, today: LocalDate = LocalDate.now()): HealthCondition {
        val name = condition.name.trim()
        require(name.isNotEmpty()) { "Condition name is required" }
        condition.sinceDate?.trim()?.takeIf(String::isNotEmpty)?.let { since ->
            val parsed = LocalDate.parse(since)
            require(!parsed.isAfter(today)) { "Since date cannot be in the future" }
        }
        return condition.copy(name = name)
    }

    fun allergyLine(allergy: Allergy): String = buildString {
        append(allergy.substance)
        allergy.reaction?.takeIf(String::isNotBlank)?.let { append(" · ").append(it) }
        append(" · ").append(allergy.severity.name.lowercase())
        if (allergy.source == AllergySource.DOCTOR) append(" · clinician noted")
    }

    fun conditionLine(condition: HealthCondition): String = buildString {
        append(condition.name)
        condition.sinceDate?.takeIf(String::isNotBlank)?.let { append(" · since ").append(it) }
        if (condition.status == ConditionStatus.RESOLVED) append(" · resolved")
        if (condition.notes.isNotBlank()) append(" · ").append(condition.notes)
    }

    fun duplicateAllergy(candidate: Allergy, existing: List<Allergy>): Boolean =
        existing.any {
            it.id != candidate.id &&
                it.personId == candidate.personId &&
                it.audit.deletedAt == null &&
                it.substance.trim().equals(candidate.substance.trim(), ignoreCase = true)
        }

    fun duplicateCondition(candidate: HealthCondition, existing: List<HealthCondition>): Boolean =
        existing.any {
            it.id != candidate.id &&
                it.personId == candidate.personId &&
                it.audit.deletedAt == null &&
                it.name.trim().equals(candidate.name.trim(), ignoreCase = true)
        }
}
