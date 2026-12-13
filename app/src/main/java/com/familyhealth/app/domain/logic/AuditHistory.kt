package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Read-only presentation helpers for persisted change-log rows. Never mutates records. */
object AuditHistory {
    data class Row(
        val sequence: Long,
        val whenLabel: String,
        val actorLabel: String,
        val operationLabel: String,
        val detail: String?,
        val dualEditNotice: Boolean,
        /** The household sheet and a record's newest version leave this off; see [HistoryRestoreRules.isOffered]. */
        val restorable: Boolean = false,
    )

    private val timestampFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault())

    fun forEntity(
        entries: List<AuditEntry>,
        entityType: String,
        entityId: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Row> {
        val own = entries
            .filter { it.entityType == entityType && it.entityId == entityId }
            .sortedByDescending { it.sequence }
        val latest = own.firstOrNull()
        return own.mapIndexed { index, entry ->
            // Newest first, so the entry just after this one in the list is the one before it in time.
            val previous = own.getOrNull(index + 1)
            toRow(entry, previous, zone).copy(restorable = HistoryRestoreRules.isOffered(entry, latest))
        }
    }

    fun recentHousehold(
        entries: List<AuditEntry>,
        limit: Int = 50,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Row> = entries
        .sortedByDescending { it.sequence }
        .take(limit)
        .map { entry ->
            val previous = entries
                .filter { it.entityType == entry.entityType && it.entityId == entry.entityId && it.sequence < entry.sequence }
                .maxByOrNull { it.sequence }
            toRow(entry, previous, zone)
        }

    fun dualEditNotice(current: AuditEntry, previousOnEntity: AuditEntry?): Boolean {
        if (previousOnEntity == null) return false
        val sameMinute = abs(current.at - previousOnEntity.at) <= 60_000
        return sameMinute && current.deviceId != previousOnEntity.deviceId
    }

    fun entityTypeLabel(entityType: String): String = when (entityType) {
        "Person" -> "Person"
        "Document" -> "Document"
        "Extraction" -> "Review draft"
        "HealthEvent" -> "Health event"
        "MedicationPlan" -> "Medicine plan"
        "Medicine" -> "Medicine"
        "Bill" -> "Bill"
        "BillLineItem" -> "Bill line item"
        "Allergy" -> "Allergy"
        "Condition" -> "Condition"
        "Appointment" -> "Visit appointment"
        "MedicalOrder" -> "Test or order"
        "Immunization" -> "Vaccine dose"
        "InventoryItem" -> "Medicine stock"
        "InventoryEvent" -> "Stock change"
        "DoseEvent" -> "Dose log"
        "Reminder" -> "Reminder"
        "Doctor" -> "Doctor"
        "Facility" -> "Facility"
        "Visit" -> "Visit"
        "Vital" -> "Vital"
        "LabReport", "LabResult" -> "Lab result"
        "Prescription", "PrescriptionItem" -> "Prescription"
        "FeverEpisode", "FeverReading" -> "Fever diary"
        "MedicationSideEffect" -> "Side effect note"
        "StandingOrder" -> "Monitoring order"
        "LabRangeNotice" -> "Lab range notice"
        else -> entityType.replace(Regex("([a-z])([A-Z])"), "$1 $2")
    }

    fun operationLabel(operation: String, entityType: String): String = when (operation) {
        "DELETE" -> when (entityType) {
            "HealthEvent" -> "Archived"
            "Person", "Document", "Allergy", "Condition", "Doctor", "Facility" -> "Removed"
            else -> "Deleted"
        }
        else -> "Updated"
    }

    fun summarizePatch(operation: String, patch: String): String? {
        if (operation == "DELETE") {
            // A merged-away document logs its whole row (which holds "deletedAt") plus `mergedInto`; it keeps the plain label.
            if (patch.contains("\"mergedInto\"")) return "Deleted"
            return if (patch.contains("deletedAt")) "Removed from active lists" else "Deleted"
        }
        val trimmed = patch.trim()
        if (trimmed.isEmpty()) return null
        return when {
            trimmed.contains("\"status\":\"CONFIRMED\"") -> "Confirmed after review"
            trimmed.contains("\"status\":\"NEEDS_REVIEW\"") -> "Sent to review queue"
            trimmed.contains("\"status\":\"FAILED\"") -> "Processing failed"
            trimmed.contains("\"episodeId\"") -> "Health event link changed"
            trimmed.contains("\"relatedEventId\"") -> "Related event changed"
            trimmed.contains("\"insuranceClaimStatus\"") || trimmed.contains("\"claimStatus\"") -> "Claim status changed"
            trimmed.contains("\"facilityId\"") -> "Facility mapping changed"
            trimmed.contains("\"searchablePdfPath\"") -> "Searchable PDF added"
            trimmed.contains("\"driveState\"") -> "Drive upload state changed"
            trimmed.contains("\"ocrTextChanged\"") -> "OCR text layer updated"
            trimmed.contains("\"state\":\"SNOOZED\"") -> "Reminder snoozed"
            trimmed.contains("\"state\":\"DONE\"") -> "Reminder completed"
            trimmed.contains("\"reason\":\"DOSE\"") -> "Stock reduced after dose"
            trimmed.contains("\"reason\":\"REFILL\"") -> "Stock refilled"
            trimmed.contains("\"reason\":\"ADJUST\"") -> "Stock adjusted"
            trimmed.length <= 80 -> "Saved changes"
            else -> "Record saved"
        }
    }

    private fun toRow(entry: AuditEntry, previousOnEntity: AuditEntry?, zone: ZoneId): Row {
        val actor = entry.deviceDisplayName.ifBlank { entry.deviceId }.ifBlank { "This device" }
        val whenLabel = Instant.ofEpochMilli(entry.at).atZone(zone).format(timestampFormatter)
        val operation = operationLabel(entry.operation, entry.entityType)
        val detail = summarizePatch(entry.operation, entry.fieldPatchJson)
        val dual = dualEditNotice(entry, previousOnEntity)
        return Row(
            sequence = entry.sequence,
            whenLabel = whenLabel,
            actorLabel = actor,
            operationLabel = operation,
            detail = detail,
            dualEditNotice = dual,
        )
    }
}
