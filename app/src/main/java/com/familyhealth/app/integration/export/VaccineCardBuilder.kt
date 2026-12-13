package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.logic.IapSchedule
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.ImmunizationStatus
import java.time.LocalDate

/** Select by explicit patient, never by whichever person is currently selected in UI. */
object VaccineCardBuilder {
    fun build(state: HealthState, personId: String, today: LocalDate = LocalDate.now()): VaccineCardExport {
        val person = requireNotNull(state.people.firstOrNull { it.id == personId && it.audit.deletedAt == null }) {
            "Person is no longer available"
        }
        val doses = state.immunizations
            .filter { it.personId == personId && it.audit.deletedAt == null && it.status == ImmunizationStatus.GIVEN }
            .mapNotNull { immunization ->
                val dateGiven = immunization.dateGiven?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
                val scheduleEntry = IapSchedule.matchScheduleEntry(immunization.code, immunization.doseNumber)
                VaccineCardDose(
                    vaccineName = scheduleEntry?.displayName ?: immunization.code,
                    doseNumber = immunization.doseNumber,
                    dateGiven = dateGiven,
                    brand = immunization.brand?.trim()?.takeIf(String::isNotEmpty),
                    batchNumber = immunization.batchNumber?.trim()?.takeIf(String::isNotEmpty),
                    site = immunization.site?.trim()?.takeIf(String::isNotEmpty),
                )
            }
            .sortedWith(compareBy({ it.dateGiven }, { it.vaccineName.lowercase() }, { it.doseNumber }))
        require(doses.isNotEmpty()) { "No confirmed vaccine doses to export yet." }
        return VaccineCardExport(
            personName = person.name,
            dateOfBirth = person.dateOfBirth,
            generatedDate = today.toString(),
            doses = doses,
            shortId = person.id.take(8),
            isSample = state.isDemoDataVisible,
        )
    }
}
