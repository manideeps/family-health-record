package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.*
import com.familyhealth.app.integration.drive.DrivePath

/** Per-person Drive CSVs from spec §6.4 R7 and §6.17 layout. */
object NamedPersonCsvExport {
    fun labsFileName(personName: String): String = "labs_${DrivePath.personFolder(personName).lowercase()}.csv"

    fun medicinesFileName(personName: String): String = "medicines_${DrivePath.personFolder(personName).lowercase()}.csv"

    fun vitalsFileName(personName: String): String = "vitals_${DrivePath.personFolder(personName).lowercase()}.csv"

    fun labsCsv(state: HealthState, personId: EntityId): String {
        val person = requirePerson(state, personId)
        val reports = state.labReports.associateBy { it.id }
        val documents = state.documents.associateBy { it.id }
        val rows = state.recentLabs
            .filter { it.personId == person.id && it.audit.deletedAt == null }
            .sortedWith(compareBy({ it.sampleDate }, { it.code }))
            .map { result ->
                val report = reports[result.labReportId]
                val document = report?.documentId?.let { documents[it] }
                val facility = report?.facilityId?.let { id -> state.facilities.firstOrNull { it.id == id } }
                val labName = facility?.name ?: report?.orderedBy.orEmpty()
                val range = listOfNotNull(result.referenceLow, result.referenceHigh).joinToString("-").ifBlank { null }
                listOf(
                    result.sampleDate,
                    result.code,
                    result.valueNumber ?: result.valueText,
                    result.unitAsPrinted ?: result.unitCanonical,
                    range,
                    result.flag.name,
                    labName,
                    document?.title.orEmpty(),
                )
            }
        return ExportCsv.table(
            listOf("date", "test", "value", "unit", "range", "flag", "lab", "document"),
            rows,
        )
    }

    fun medicinesCsv(state: HealthState, personId: EntityId): String {
        val person = requirePerson(state, personId)
        val rows = state.allPlans
            .filter { it.personId == person.id && it.audit.deletedAt == null }
            .sortedWith(compareBy({ it.startDate }, { it.label }))
            .map { plan ->
                listOf(
                    plan.startDate,
                    plan.endDate,
                    plan.label,
                    plan.doseAmount,
                    plan.doseUnit,
                    plan.scheduleType.name,
                    plan.times.joinToString(";"),
                    plan.daysOfWeek.joinToString(";"),
                    plan.active,
                )
            }
        return ExportCsv.table(
            listOf("start", "end", "medicine", "dose", "unit", "schedule", "times", "weekdays", "active"),
            rows,
        )
    }

    fun vitalsCsv(state: HealthState, personId: EntityId): String {
        val person = requirePerson(state, personId)
        val rows = state.recentVitals
            .filter { it.personId == person.id && it.audit.deletedAt == null }
            .sortedBy { it.at }
            .map { vital ->
                listOf(
                    vital.at,
                    vital.type.name,
                    vital.value1,
                    vital.value2,
                    vital.unit,
                    vital.glucoseContext?.name,
                )
            }
        return ExportCsv.table(
            listOf("timestamp", "type", "value", "value2", "unit", "glucose_context"),
            rows,
        )
    }

    private fun requirePerson(state: HealthState, personId: EntityId): Person =
        requireNotNull(state.people.firstOrNull { it.id == personId && it.audit.deletedAt == null }) {
            "Person $personId is not available."
        }
}
