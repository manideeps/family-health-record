package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person
import com.familyhealth.app.domain.repository.ConfirmationPayload

/** Selective per-person CSV regeneration after human-confirmed review (spec §6.4 R7). */
object PersonCsvOnConfirm {
    enum class Kind { LABS, MEDICINES, VITALS }

    fun kinds(payload: ConfirmationPayload): Set<Kind> = buildSet {
        if (payload.labReport != null || payload.labResults.isNotEmpty()) add(Kind.LABS)
        if (
            payload.medicines.isNotEmpty() ||
            payload.plans.isNotEmpty() ||
            payload.prescription != null ||
            payload.prescriptionItems.isNotEmpty()
        ) {
            add(Kind.MEDICINES)
        }
        if (payload.vitals.isNotEmpty()) add(Kind.VITALS)
    }

    fun files(state: HealthState, person: Person, kinds: Set<Kind>): List<Pair<String, String>> =
        kinds.map { kind ->
            when (kind) {
                Kind.LABS -> NamedPersonCsvExport.labsFileName(person.name) to NamedPersonCsvExport.labsCsv(state, person.id)
                Kind.MEDICINES -> NamedPersonCsvExport.medicinesFileName(person.name) to NamedPersonCsvExport.medicinesCsv(state, person.id)
                Kind.VITALS -> NamedPersonCsvExport.vitalsFileName(person.name) to NamedPersonCsvExport.vitalsCsv(state, person.id)
            }
        }
}
