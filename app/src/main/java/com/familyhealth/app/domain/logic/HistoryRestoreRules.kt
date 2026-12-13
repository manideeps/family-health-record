package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditEntry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** The outcome of "Restore this version". A refusal carries a plain sentence for the person to read. */
sealed interface HistoryRestoreResult {
    /** The old values were written back as a new, logged and synced edit. */
    data object Restored : HistoryRestoreResult

    /** The chosen version already matches the current values, so nothing was written. */
    data object AlreadyCurrent : HistoryRestoreResult

    data class Refused(val message: String) : HistoryRestoreResult
}

/**
 * Which History entries may be restored, and the sentences used when one may not. Pure: the repository does the writing
 * (through each type's normal upsert, with a fresh version), the History sheet only asks whether to offer the button.
 *
 * A type is restorable only when its UPSERT entries hold the whole row and its upsert is a plain write of that row. These are not,
 * and so are never offered: AppMeta, LabRangeNotice, InventoryEvent, DoseEvent (event records, not editable rows), InventoryItem
 * (the quantity is derived from its events), Reminder (regenerated), MedicationPlan (dose history cannot be rewritten in place),
 * Document (device-local paths and drive/review state), and any DELETE entry.
 */
object HistoryRestoreRules {
    val restorableTypes: Set<String> = setOf(
        "Vital", "LabResult", "LabReport", "MedicalOrder", "Allergy", "Condition", "Doctor", "Facility",
        "HealthEvent", "Visit", "Bill", "Person", "Immunization", "SymptomEntry",
    )

    const val UPSERT = "UPSERT"

    const val NOT_RESTORABLE_TYPE = "This kind of record cannot be restored from its history."
    const val NOT_AN_EDIT = "Only a saved edit can be restored, not a removal."
    const val PARTIAL_CHANGE = "That change did not keep the whole record, so it cannot be restored."
    const val VERSION_NOT_FOUND = "That version could not be found."
    const val UNREADABLE_VERSION = "That version was saved in a form this app can no longer read, so it cannot be restored."
    const val RECORD_REMOVED = "This record has been removed, so an earlier version cannot be restored."
    const val OTHER_PERSON = "That version belongs to a different person, so it cannot be restored."
    const val GENERIC_FAILURE = "That version could not be restored."

    fun isRestorableType(entityType: String): Boolean = entityType in restorableTypes

    fun parentRemoved(label: String): String = "That version points to $label that has since been removed, so it cannot be restored."

    fun changedLink(label: String): String = "That version belongs to a different $label, so it cannot be restored."

    /** Whether [patch] is a whole row (it has its id and its audit stamp) and not a partial field patch. */
    fun isWholeRow(patch: String): Boolean {
        val element = runCatching { Json.parseToJsonElement(patch) }.getOrNull() as? JsonObject ?: return false
        return element.containsKey("id") && element["audit"] is JsonObject
    }

    /** Why an entry of this kind can never be restored, or null where it can. The first check, before anything is read or written. */
    fun refusalFor(entityType: String, operation: String, patch: String): String? = when {
        !isRestorableType(entityType) -> NOT_RESTORABLE_TYPE
        operation != UPSERT -> NOT_AN_EDIT
        !isWholeRow(patch) -> PARTIAL_CHANGE
        else -> null
    }

    /**
     * Whether the History sheet offers Restore on [entry], given the newest entry of the same record ([latest]). The newest version
     * is the current one, and when it is a removal the record is gone, so nothing is offered then.
     */
    fun isOffered(entry: AuditEntry, latest: AuditEntry?): Boolean =
        latest != null &&
            latest.operation == UPSERT &&
            entry.sequence != latest.sequence &&
            refusalFor(entry.entityType, entry.operation, entry.fieldPatchJson) == null
}
