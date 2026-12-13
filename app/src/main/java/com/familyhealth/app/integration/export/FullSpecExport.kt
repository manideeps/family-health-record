package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.integration.drive.DrivePath
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class FullSpecExportResult(
    val exportDate: String,
    val exportKey: String,
    val folderRelativePath: String,
    val zipFile: File? = null,
    val exportDirectory: File? = null,
)

/** Full-spec export: FHIR-like JSON, aggregate and per-person CSVs, originals. */
object FullSpecExport {
    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun createZip(state: HealthState, outputZip: File, exportDate: LocalDate = LocalDate.now()): FullSpecExportResult {
        val tempRoot = File(outputZip.parentFile, "full-spec-staging-${System.currentTimeMillis()}").apply {
            deleteRecursively()
            mkdirs()
        }
        val result = writeDirectory(state, tempRoot, exportDate)
        outputZip.parentFile?.mkdirs()
        zipDirectory(File(tempRoot, result.folderRelativePath), outputZip, result.folderRelativePath)
        tempRoot.deleteRecursively()
        return result.copy(zipFile = outputZip)
    }

    fun writeDirectory(state: HealthState, baseDir: File, exportDate: LocalDate = LocalDate.now()): FullSpecExportResult {
        val date = exportDate.format(dateFormatter)
        val exportKey = "$date-${state.people.count { it.audit.deletedAt == null }}"
        val folderRelativePath = "_Exports/$date"
        val folderDir = File(baseDir, folderRelativePath).apply { mkdirs() }
        fun write(relative: String, body: String) {
            val file = File(folderDir, relative)
            file.parentFile?.mkdirs()
            file.writeText(body, Charsets.UTF_8)
        }
        write("README.txt", readme(date, state.isDemoDataVisible))
        write("Patient.json", FhirLikeExport.patientBundle(state.people))
        write("Observation.json", FhirLikeExport.observationBundle(state))
        write("MedicationRequest.json", FhirLikeExport.medicationRequestBundle(state.allPlans))
        write("MedicationStatement.json", FhirLikeExport.medicationStatementBundle(state.recentDoseEvents))
        write("Immunization.json", FhirLikeExport.immunizationBundle(state.immunizations))
        write("DocumentReference.json", FhirLikeExport.documentReferenceBundle(state.documents))
        write("Appointment.json", FhirLikeExport.appointmentBundle(state.appointments))
        write("ServiceRequest.json", FhirLikeExport.serviceRequestBundle(state.pendingOrders))
        write("records.json", Json { prettyPrint = true }.encodeToString(state))
        write("people.csv", aggregatePeople(state))
        write("labs.csv", aggregateLabs(state))
        write("medicines.csv", aggregateMedicines(state))
        write("vitals.csv", aggregateVitals(state))
        write("doses.csv", aggregateDoses(state))
        write("bills.csv", aggregateBills(state))
        write("custom-lab-tests.csv", aggregateCustomLabTests(state))
        write("medicine-catalog.csv", aggregateMedicineCatalog(state))
        state.people.filter { it.audit.deletedAt == null }.forEach { person ->
            val personFolder = DrivePath.personFolder(person.name)
            write("$personFolder/${NamedPersonCsvExport.labsFileName(person.name)}", NamedPersonCsvExport.labsCsv(state, person.id))
            write("$personFolder/${NamedPersonCsvExport.medicinesFileName(person.name)}", NamedPersonCsvExport.medicinesCsv(state, person.id))
            write("$personFolder/${NamedPersonCsvExport.vitalsFileName(person.name)}", NamedPersonCsvExport.vitalsCsv(state, person.id))
        }
        val missing = mutableListOf<String>()
        state.documents.filter { it.audit.deletedAt == null }.forEach { document ->
            val source = File(document.originalLocalPath)
            if (source.isFile) {
                val target = File(folderDir, "originals/${document.id}.${source.extension.ifBlank { "bin" }}")
                target.parentFile?.mkdirs()
                source.inputStream().buffered().use { input -> target.outputStream().buffered().use { output -> input.copyTo(output) } }
            } else missing += document.id
        }
        if (missing.isNotEmpty()) write("missing-originals.txt", "These originals were unavailable locally:\n${missing.joinToString("\n")}")
        return FullSpecExportResult(date, exportKey, folderRelativePath, exportDirectory = folderDir)
    }

    private fun readme(date: String, sample: Boolean) = buildString {
        appendLine("Family Health Record export — $date")
        appendLine("JSON files use FHIR-inspired shapes; they are not validated FHIR bundles.")
        appendLine("Per-person labs_, medicines_, and vitals_ CSVs can be opened without the app.")
        appendLine("bills.csv lists every bill with its facility, category, claim status and line items.")
        appendLine("custom-lab-tests.csv lists the lab tests the household added to the catalog; the codes in labs.csv refer to them.")
        appendLine("medicine-catalog.csv lists the brand-to-salt entries the household added to the medicine catalog (salts only, no strengths).")
        appendLine("Original document bytes are unchanged. Unconfirmed AI drafts are not verified clinical data.")
        if (sample) appendLine("SAMPLE DATA — not real medical records.")
    }

    private fun zipDirectory(sourceDir: File, outputZip: File, zipPrefix: String) {
        ZipOutputStream(outputZip.outputStream().buffered()).use { zip ->
            sourceDir.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = "$zipPrefix/${file.relativeTo(sourceDir).path.replace('\\', '/')}"
                zip.putNextEntry(ZipEntry(relative))
                file.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun aggregatePeople(state: HealthState) = ExportCsv.table(
        listOf("id", "name", "date_of_birth", "blood_group"),
        state.people.filter { it.audit.deletedAt == null }.map { listOf(it.id, it.name, it.dateOfBirth, it.bloodGroup) },
    )

    private fun aggregateCustomLabTests(state: HealthState) = ExportCsv.table(
        listOf("code", "name", "unit", "result_kind", "panel"),
        state.labCustomTests.filter { it.audit.deletedAt == null }.map {
            listOf(it.code, it.displayName, it.canonicalUnit, it.valueType.name, it.panelCode)
        },
    )

    private fun aggregateMedicineCatalog(state: HealthState) = ExportCsv.table(
        listOf("brand", "salt", "form", "notes"),
        state.medicineCatalogCustom.filter { it.audit.deletedAt == null }.map { listOf(it.brand, it.salt, it.form, it.notes) },
    )

    private fun aggregateBills(state: HealthState): String {
        val people = state.people.filter { it.audit.deletedAt == null }
        val peopleIds = people.map { it.id }.toSet()
        return BillsCsv.table(state.bills.filter { it.personId in peopleIds }, people, state.facilities, state.billLineItems)
    }

    private fun aggregateLabs(state: HealthState) = ExportCsv.table(
        listOf("person_id", "sample_date", "test", "value", "unit", "flag", "verified"),
        state.recentLabs.filter { it.audit.deletedAt == null }.map {
            listOf(it.personId, it.sampleDate, it.code, it.valueNumber ?: it.valueText, it.unitAsPrinted, it.flag.name, it.verified)
        },
    )

    private fun aggregateMedicines(state: HealthState) = ExportCsv.table(
        listOf("person_id", "medicine", "dose", "unit", "schedule", "start", "end", "active"),
        state.allPlans.filter { it.audit.deletedAt == null }.map {
            listOf(it.personId, it.label, it.doseAmount, it.doseUnit, it.scheduleType.name, it.startDate, it.endDate, it.active)
        },
    )

    private fun aggregateVitals(state: HealthState) = ExportCsv.table(
        listOf("person_id", "timestamp", "type", "value", "value2", "unit", "glucose_context"),
        state.recentVitals.filter { it.audit.deletedAt == null }.map {
            listOf(it.personId, it.at, it.type.name, it.value1, it.value2, it.unit, it.glucoseContext?.name)
        },
    )

    private fun aggregateDoses(state: HealthState) = ExportCsv.table(
        listOf("person_id", "plan_id", "scheduled_at", "logged_at", "action", "amount"),
        state.recentDoseEvents.map {
            listOf(it.personId, it.planId, it.scheduledAt, it.loggedAt, it.action.name, it.amount)
        },
    )
}
