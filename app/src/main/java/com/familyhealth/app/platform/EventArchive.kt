package com.familyhealth.app.platform

import com.familyhealth.app.domain.model.*
import com.familyhealth.app.integration.export.BillsCsv
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A deliberately scoped event bundle: never includes another person's related-event records. */
object EventArchive {
    @Serializable
    data class Manifest(
        val event: HealthEvent,
        val person: Person,
        val documents: List<HealthDocument>,
        val visits: List<Visit>,
        val bills: List<Bill>,
        val prescriptions: List<Prescription>,
        val prescriptionItems: List<PrescriptionItem>,
        val labReports: List<LabReport>,
        val labResults: List<LabResult>,
        val files: Map<String, String>,
        val exportedAt: Long = System.currentTimeMillis(),
    )

    fun create(state: HealthState, eventId: String, output: File): File {
        val event = requireNotNull(state.events.find { it.id == eventId }) { "This event is no longer available." }
        val person = requireNotNull(state.people.find { it.id == event.personId })
        val visits = state.visits.filter { it.personId == person.id && it.episodeId == eventId }
        val bills = state.bills.filter { it.personId == person.id && it.episodeId == eventId }
        val linkedIds = visits.flatMap { it.documentIds }.toSet() + bills.map { it.documentId }
        require(linkedIds.all { id -> state.documents.any { it.id == id && it.personId == person.id } }) { "Some linked source documents are unavailable. Restore them before sharing the complete event." }
        val documents = state.documents.filter { it.personId == person.id && (it.episodeId == eventId || it.id in linkedIds) }
            .sortedWith(compareBy({ it.documentDate }, { it.title }, { it.id }))
        require(documents.all { File(it.originalLocalPath).isFile }) { "Some originals are unavailable on this phone. Download them before sharing the complete event." }
        val documentIds = documents.map { it.id }.toSet()
        val prescriptions = state.prescriptions.filter { it.personId == person.id && it.documentId in documentIds }
        val reports = state.labReports.filter { it.personId == person.id && it.documentId in documentIds }
        val fileNames = documents.mapIndexed { index, doc -> doc.id to "originals/${(index + 1).toString().padStart(3, '0')}-${doc.documentDate}.${when (doc.originalMimeType) { "application/pdf" -> "pdf"; "image/png" -> "png"; "image/jpeg" -> "jpg"; else -> "bin" }}" }.toMap()
        val manifest = Manifest(event, person, documents, visits, bills, prescriptions,
            state.prescriptionItems.filter { item -> prescriptions.any { it.id == item.prescriptionId } }, reports,
            state.recentLabs.filter { lab -> lab.personId == person.id && reports.any { it.id == lab.labReportId } }, fileNames)
        output.parentFile?.mkdirs()
        val partial = File(output.parentFile, "${output.name}.partial")
        try {
            ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                fun text(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray(Charsets.UTF_8)); zip.closeEntry()
                }
                text("event.json", Json { prettyPrint = true }.encodeToString(manifest))
                text("README.txt", buildString {
                    appendLine(event.title); appendLine("Patient: ${person.name}")
                    appendLine("Dates: ${event.startDate}${event.endDate?.let { " to $it" }.orEmpty()}${if (event.dateApproximate) " (approximate)" else ""}")
                    appendLine("Hospital: ${event.hospitalName}"); appendLine("Doctor: ${event.doctorName}"); appendLine(event.notes)
                    appendLine("\nRecords in date order:")
                    documents.forEach { appendLine("${it.documentDate} — ${it.title} [${it.status.name}] — ${fileNames[it.id]}") }
                    appendLine("\nOriginals are unchanged. Draft/unreviewed records are not verified clinical data. Related events for other family members are not included. No active medicine schedules are created by this bundle.")
                })
                text("bills.csv", BillsCsv.table(bills, listOf(person), state.facilities, state.billLineItems.filter { line -> bills.any { it.id == line.billId } }))
                documents.forEach { document ->
                    zip.putNextEntry(ZipEntry(fileNames.getValue(document.id)))
                    File(document.originalLocalPath).inputStream().buffered().use { it.copyTo(zip) }; zip.closeEntry()
                }
            }
            check(partial.renameTo(output)) { "Could not finish the event bundle." }
            return output
        } catch (error: Exception) { partial.delete(); throw error }
    }
}
