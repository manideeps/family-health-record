package com.familyhealth.app.integration.export

import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthState
import java.io.File

/** Builds a scoped insurance claim bundle from human-confirmed event records only. */
object ClaimBundleBuilder {
    val claimDocumentTypes = setOf(
        DocumentType.BILL,
        DocumentType.PRESCRIPTION,
        DocumentType.LAB_REPORT,
        DocumentType.IMAGING_REPORT,
        DocumentType.DISCHARGE_SUMMARY,
        DocumentType.VISIT_SHEET,
    )

    fun build(state: HealthState, eventId: String, generatedAt: Long = System.currentTimeMillis()): ClaimBundleExport {
        val event = requireNotNull(state.events.find { it.id == eventId }) { "This event is no longer available." }
        val person = requireNotNull(state.people.find { it.id == event.personId && it.audit.deletedAt == null }) {
            "This person is no longer available."
        }
        val visits = state.visits.filter { it.personId == person.id && it.episodeId == eventId }
        val bills = state.bills.filter { it.personId == person.id && it.episodeId == eventId }
            .sortedWith(compareBy({ it.date }, { it.id }))
        val linkedDocumentIds = visits.flatMap { it.documentIds }.toSet() + bills.mapNotNull { it.documentId }
        require(linkedDocumentIds.all { id -> state.documents.any { it.id == id && it.personId == person.id } }) {
            "Some linked source documents are unavailable. Restore them before building the claim PDF."
        }
        val scoped = state.documents.filter { document ->
            document.personId == person.id &&
                (document.episodeId == eventId || document.id in linkedDocumentIds)
        }
        val claimScoped = scoped.filter { it.type in claimDocumentTypes }
        val unconfirmed = claimScoped.filter { it.status != DocumentStatus.CONFIRMED }
        require(unconfirmed.isEmpty()) {
            "Review and confirm every bill, prescription and report before merging the claim PDF."
        }
        val entries = claimScoped
            .filter { it.status == DocumentStatus.CONFIRMED }
            .sortedWith(compareBy({ it.documentDate }, { it.title }, { it.id }))
            .map { document ->
                ClaimBundleDocumentEntry(
                    document = document,
                    bill = bills.firstOrNull { it.documentId == document.id },
                )
            }
        require(entries.isNotEmpty()) {
            "No confirmed bills, prescriptions or reports are linked to this event yet."
        }
        require(entries.all { File(it.document.originalLocalPath).isFile }) {
            "Some originals are unavailable on this phone. Download them before merging the claim PDF."
        }
        return ClaimBundleExport(
            event = event,
            person = person,
            entries = entries,
            bills = bills,
            generatedAt = generatedAt,
            isSample = state.isDemoDataVisible,
            facilities = state.facilities,
            billLineItems = state.billLineItems.filter { line -> bills.any { it.id == line.billId } },
        )
    }

    fun billsCsv(export: ClaimBundleExport): String =
        BillsCsv.table(export.bills, listOf(export.person), export.facilities, export.billLineItems)
}
