package com.familyhealth.app.data.sync

import com.familyhealth.app.data.local.*
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import kotlinx.serialization.json.*

/**
 * Change-log entity types the repository logs for device-local settings, not family records. Each device keeps its own
 * copy (SharedPreferences stores or app_meta rows), so another device's value must never overwrite it:
 * AppMeta (selected / last-scoped person), LabRangeNotice (dismissed banner), ReminderPreference (per-person reminder
 * switch), Das28Feature and LargeText (feature flags), IapScheduleVerification (this device's schedule acknowledgement).
 */
private val deviceLocalTypes = setOf(
    "AppMeta",
    "LabRangeNotice",
    "ReminderPreference",
    "Das28Feature",
    "LargeText",
    "IapScheduleVerification",
)

/** The types the repository soft-deletes and logs as a DELETE (the DoseEvent undo tombstone is a different thing). */
private val softDeletedTypes = setOf(
    "Person", "Allergy", "Condition", "HealthEvent", "Document", "Extraction", "Doctor", "Facility", "LabTestAlias", "EmergencyContact",
    "LabCustomTest", "MedicineCatalogEntry",
)

/** The JSON key of the row's identity in a full-row patch: the code for a custom lab test, the id for every other type. */
private fun keyOf(entityType: String) = if (entityType == "LabCustomTest") "code" else "id"

/** Whether the type is a device-local setting that [ChangeLogApplier] deliberately never applies from another device. */
internal fun isDeviceLocalType(entityType: String): Boolean = entityType in deviceLocalTypes

/**
 * [documentSearch], when given, is told about every applied Document or Extraction change so `documents_fts` follows the rows
 * (documents that arrive through sync never pass through the repository's own index path). It runs inside the caller's
 * transaction. Left null, nothing is indexed on apply.
 */
internal class ChangeLogApplier(private val dao: HealthDao, private val documentSearch: DocumentSearchWriter? = null) {
    /**
     * The audit of the local row, or null where there is none. For the types the repository soft-deletes (and
     * DocumentPage) a soft-deleted row is included: its audit carries the delete (`deletedAt`, plus the `updatedAt` and
     * `updatedBy` of whoever deleted it), which the merge needs to order an incoming change against that delete.
     * The other types are never deleted, so their live-only lookups are complete. Vital, symptom, side-effect and fever
     * reading lookups are by id (with deleted rows), not scans of the capped lists.
     */
    suspend fun localAudit(entityType: String, entityId: String): AuditStamp? = when (entityType) {
        "Person" -> dao.personIncludingDeleted(entityId)?.audit?.domain()
        "Allergy" -> dao.allergyIncludingDeleted(entityId)?.audit?.domain()
        "Condition" -> dao.conditionIncludingDeleted(entityId)?.audit?.domain()
        "HealthEvent" -> dao.healthEventIncludingDeleted(entityId)?.audit?.domain()
        "Document" -> dao.documentIncludingDeleted(entityId)?.audit?.domain()
        "DocumentPage" -> dao.documentPageIncludingDeleted(entityId)?.audit?.domain()
        "Extraction" -> dao.extractionIncludingDeleted(entityId)?.audit?.domain()
        "Doctor" -> dao.doctorIncludingDeleted(entityId)?.audit?.domain()
        "Facility" -> dao.facilityIncludingDeleted(entityId)?.audit?.domain()
        "Visit" -> dao.visit(entityId)?.audit?.domain()
        "Appointment" -> dao.appointment(entityId)?.audit?.domain()
        "MedicalOrder" -> dao.order(entityId)?.audit?.domain()
        "StandingOrder" -> dao.standingOrder(entityId)?.audit?.domain()
        "LabReport" -> dao.labReport(entityId)?.audit?.domain()
        "LabResult" -> dao.labResult(entityId)?.audit?.domain()
        "Medicine" -> dao.medicine(entityId)?.audit?.domain()
        "Prescription" -> dao.prescription(entityId)?.audit?.domain()
        "PrescriptionItem" -> dao.prescriptionItem(entityId)?.audit?.domain()
        "MedicationPlan" -> dao.medicationPlan(entityId)?.audit?.domain()
        "InventoryItem" -> dao.inventoryItem(entityId)?.audit?.domain()
        // By id and including soft-deleted rows, never through the capped whole-table lists (see the DAO).
        "Vital" -> dao.vitalIncludingDeleted(entityId)?.audit?.domain()
        // The repository logs symptoms as "SymptomEntry"; "Symptom" is kept for bundles written with the older name.
        "SymptomEntry", "Symptom" -> dao.symptomIncludingDeleted(entityId)?.audit?.domain()
        "MedicationSideEffect" -> dao.medicationSideEffectIncludingDeleted(entityId)?.audit?.domain()
        "FeverEpisode" -> dao.feverEpisode(entityId)?.audit?.domain()
        "FeverReading" -> dao.feverReadingIncludingDeleted(entityId)?.audit?.domain()
        "Immunization" -> dao.immunization(entityId)?.audit?.domain()
        "Bill" -> dao.bill(entityId)?.audit?.domain()
        "BillLineItem" -> dao.billLineItem(entityId)?.audit?.domain()
        "EmergencyCardSettings" -> dao.emergencyCard(entityId)?.audit?.domain()
        "EmergencyContact" -> dao.emergencyContactIncludingDeleted(entityId)?.audit?.domain()
        "Reminder" -> dao.reminder(entityId)?.audit?.domain()
        "LabTestAlias" -> dao.labTestAliasIncludingDeleted(entityId)?.audit?.domain()
        "LabCustomTest" -> dao.labCustomTestIncludingDeleted(entityId)?.audit?.domain()
        "MedicineCatalogEntry" -> dao.medicineCatalogCustomIncludingDeleted(entityId)?.audit?.domain()
        else -> null
    }

    suspend fun localHasRecord(entityType: String, entityId: String): Boolean = when (entityType) {
        "DoseEvent" -> dao.doseEvent(entityId) != null
        "InventoryEvent" -> dao.inventoryEvent(entityId) != null
        else -> localAudit(entityType, entityId) != null
    }

    /** True when this device's change log already holds an undo (DELETE) for the dose, its own or an imported one. */
    suspend fun localHasDoseTombstone(entityId: String): Boolean = dao.doseUndoCount(entityId) > 0

    /**
     * True for a change that builds up to schema 23 logged as a record and that is derived state now: a full Reminder row of a
     * derived kind that is still SCHEDULED (the creation of a slot every phone materializes for itself). It is dropped, never
     * inserted: the slot may since have been regenerated away, and a ghost row would fire a ghost notification. From schema 24
     * on a SCHEDULED row is only logged by an undo that reopens a transition, which is applied.
     */
    fun isLegacyDerivedScheduledUpsert(change: SyncChangeRecord, bundleSchemaVersion: Int): Boolean {
        if (change.entityType != "Reminder" || change.operation != "UPSERT") return false
        if (bundleSchemaVersion > SyncFormat.LAST_SCHEMA_WITH_LOGGED_DERIVED_REMINDERS) return false
        val reminder = runCatching { change.fieldPatchJson.fromJson<Reminder>() }.getOrNull() ?: return false
        return DerivedReminders.isDerived(reminder.kind) && reminder.state == ReminderState.SCHEDULED
    }

    suspend fun apply(change: SyncChangeRecord): ApplyOutcome {
        if (change.entityType in deviceLocalTypes) return ApplyOutcome.Unsupported
        val outcome = when (change.operation) {
            "DELETE" -> if (change.entityType == "DoseEvent") removeUndoneDose(change.entityId) else applyDelete(change)
            "UPSERT" -> applyUpsert(change)
            else -> ApplyOutcome.Unsupported
        }
        if (outcome == ApplyOutcome.Applied) refreshDocumentSearch(change)
        return outcome
    }

    /**
     * Re-indexes the document a Document change is about, or that an Extraction belongs to (its JSON is part of the indexed
     * text). A deleted or merged-away document loses its row. The lookup includes soft-deleted extractions, which still name
     * their document.
     */
    private suspend fun refreshDocumentSearch(change: SyncChangeRecord) {
        val writer = documentSearch ?: return
        val documentId = when (change.entityType) {
            "Document" -> change.entityId
            "Extraction" -> dao.extractionIncludingDeleted(change.entityId)?.documentId
            else -> null
        } ?: return
        writer.refresh(documentId)
    }

    /**
     * An undo on the logging device (R-1) removes the dose everywhere. Its stock effect needs nothing here:
     * the compensating ADJUST InventoryEvent travels as its own change, and applying it recomputes the stock.
     * The reminder reopens through its own Reminder change as well.
     * Where the dose never arrived there is nothing to remove, but the outcome is still Applied so the caller
     * records the DELETE in the change log: that row is the tombstone that stops a later UPSERT resurrecting the dose.
     */
    private suspend fun removeUndoneDose(doseEventId: String): ApplyOutcome {
        // If the removed dose held a key two events contest, the next one in the election order takes it, as on the undoing phone.
        DoseEventElection.remove(dao, doseEventId)
        return ApplyOutcome.Applied
    }

    /**
     * Logs an applied remote change under its original device, lamport and time. [originSequence] is the sequence the
     * origin device gave the row; it is what [HealthDao.hasOrigin] later matches. It never equals an own row's origin
     * sequence, because own rows carry this device's id and imported rows carry the origin's.
     */
    suspend fun recordImported(change: SyncChangeRecord, originSequence: Long) {
        dao.appendChange(
            ChangeLogEntity(
                deviceId = change.deviceId,
                deviceDisplayName = change.deviceDisplayName,
                entityType = change.entityType,
                entityId = change.entityId,
                operation = change.operation,
                fieldPatchJson = change.fieldPatchJson,
                at = change.at,
                lamport = change.lamport,
                originSequence = originSequence,
            ),
        )
    }

    /**
     * Applies a DELETE the way the repository wrote it. Every type below is soft-deleted locally (audit.deletedAt set,
     * row kept), so the applier does the same; DoseEvent, the one hard delete, is handled in [removeUndoneDose].
     * Schema 25 logs the whole removed row (a merge adds `"mergedInto"`), applied like a full-row UPSERT. Schema 24 and older
     * logged `{"deletedAt":ms}` everywhere except a near-duplicate merge, which logged `{"mergedInto":id}` for
     * the Document it folded away; the merge time is then the change's own `at`. Both bare forms are still applied.
     * The row is looked up including soft-deleted ones: a delete the merge found newer than the stored one re-stamps it,
     * so every device ends on the latest delete whatever order the deletes arrive in.
     */
    private suspend fun applyDelete(change: SyncChangeRecord): ApplyOutcome {
        val patch = runCatching { Json.parseToJsonElement(change.fieldPatchJson).jsonObject }.getOrNull()
            ?: return ApplyOutcome.Unsupported
        // From schema 25 a removal carries the whole row, soft-deleted: it is applied exactly like a full-row UPSERT, so the
        // removed row holds the same content on every phone whatever order the edits and the removal arrive in, and a phone
        // that never saw the row stores it already removed. A patch without an "id" is a schema 24 (or older) bare removal.
        if (change.entityType in softDeletedTypes && patch[keyOf(change.entityType)] != null) {
            val row = runCatching { fullRowJson(change, patch) }.getOrNull() ?: return ApplyOutcome.Unsupported
            return try {
                applyFullUpsert(change, change.versionedPatchJson(row))
            } catch (_: IllegalArgumentException) {
                ApplyOutcome.Unsupported
            }
        }
        val deletedAt = runCatching { patch["deletedAt"]?.jsonPrimitive?.longOrNull }.getOrNull()
            ?: change.at.takeIf { change.entityType == "Document" && patch["mergedInto"] != null }
            ?: return ApplyOutcome.Unsupported
        val id = change.entityId
        fun AuditStamp.removed() = copy(
            updatedAt = change.at,
            updatedBy = change.deviceId,
            updatedByName = change.deviceDisplayName,
            deletedAt = deletedAt,
            hlc = change.lamport,
            hlcDevice = change.deviceId,
        )
        val applied: Unit? = when (change.entityType) {
            "Person" -> dao.personIncludingDeleted(id)?.domain()?.let { dao.putPerson(it.copy(audit = it.audit.removed()).entity()) }
            "Allergy" -> dao.allergyIncludingDeleted(id)?.domain()?.let { dao.putAllergy(it.copy(audit = it.audit.removed()).entity()) }
            "Condition" -> dao.conditionIncludingDeleted(id)?.domain()?.let { dao.putCondition(it.copy(audit = it.audit.removed()).entity()) }
            "HealthEvent" -> dao.healthEventIncludingDeleted(id)?.domain()?.let { dao.putHealthEvent(it.copy(audit = it.audit.removed()).entity()) }
            "Document" -> dao.documentIncludingDeleted(id)?.domain()?.let { dao.putDocument(it.copy(audit = it.audit.removed()).entity()) }
            "Extraction" -> dao.extractionIncludingDeleted(id)?.domain()?.let { dao.putExtraction(it.copy(audit = it.audit.removed()).entity()) }
            "Doctor" -> dao.doctorIncludingDeleted(id)?.domain()?.let { dao.putDoctor(it.copy(audit = it.audit.removed()).entity()) }
            "Facility" -> dao.facilityIncludingDeleted(id)?.domain()?.let { dao.putFacility(it.copy(audit = it.audit.removed()).entity()) }
            "LabTestAlias" -> dao.labTestAliasIncludingDeleted(id)?.domain()?.let { dao.putLabTestAlias(it.copy(audit = it.audit.removed()).entity()) }
            "EmergencyContact" -> dao.emergencyContactIncludingDeleted(id)?.domain()?.let { dao.putEmergencyContact(it.copy(audit = it.audit.removed()).entity()) }
            "LabCustomTest" -> dao.labCustomTestIncludingDeleted(id)?.domain()?.let { dao.putLabCustomTest(it.copy(audit = it.audit.removed()).entity()) }
            "MedicineCatalogEntry" -> dao.medicineCatalogCustomIncludingDeleted(id)?.domain()?.let { dao.putMedicineCatalogCustom(it.copy(audit = it.audit.removed()).entity()) }
            // The repository never deletes any other type, so a DELETE for one is not something to invent.
            else -> return ApplyOutcome.Unsupported
        }
        return if (applied == null) ApplyOutcome.MissingLocal else ApplyOutcome.Applied
    }

    /**
     * The patch of a full-row removal with the row version set from the change and `audit.deletedAt` guaranteed (the
     * change's own time where the row lacks one), so the stored row is always soft-deleted. Extra keys such as `mergedInto`
     * are left in; decoding ignores them.
     */
    private fun fullRowJson(change: SyncChangeRecord, patch: JsonObject): String {
        val audit = patch["audit"] as? JsonObject ?: JsonObject(emptyMap())
        val deletedAt = (audit["deletedAt"] as? JsonPrimitive)?.longOrNull ?: change.at
        val removed = JsonObject(audit + mapOf("deletedAt" to JsonPrimitive(deletedAt)))
        return JsonObject(patch + ("audit" to removed)).toString()
    }

    private suspend fun applyUpsert(change: SyncChangeRecord): ApplyOutcome {
        // A dose event that cannot be stored is an error that must reach the caller, not something to retry as a partial patch
        // (which would park it as "unsupported"); only an undecodable patch falls through.
        if (change.entityType == "DoseEvent") {
            val event = runCatching { change.fieldPatchJson.fromJson<DoseEvent>() }.getOrNull() ?: return applyPartialPatch(change)
            return putDoseEvent(event, change)
        }
        return runCatching { applyFullUpsert(change) }.getOrElse { applyPartialPatch(change) }
    }

    private suspend fun applyFullUpsert(change: SyncChangeRecord): ApplyOutcome = applyFullUpsert(change, change.versionedPatchJson())

    private suspend fun applyFullUpsert(change: SyncChangeRecord, json: String): ApplyOutcome = when (change.entityType) {
        "Person" -> persist(json.fromJson<Person>()) { dao.putPerson(it.entity()) }
        "Allergy" -> persist(json.fromJson<Allergy>()) { dao.putAllergy(it.entity()) }
        "Condition" -> persist(json.fromJson<HealthCondition>()) { dao.putCondition(it.entity()) }
        "HealthEvent" -> persist(json.fromJson<HealthEvent>()) { dao.putHealthEvent(it.entity()) }
        // The paths of the files on this phone are device-local: another phone's value must never replace a working one.
        "Document" -> persist(json.fromJson<HealthDocument>()) { remote ->
            val local = dao.documentIncludingDeleted(remote.id)
            dao.putDocument(
                (if (local == null) remote else remote.copy(originalLocalPath = local.originalLocalPath, searchablePdfPath = local.searchablePdfPath)).entity(),
            )
        }
        // Pages are only ever upserted by the repository (it never deletes one).
        "DocumentPage" -> persist(json.fromJson<DocumentPage>()) { remote ->
            val local = dao.documentPageIncludingDeleted(remote.id)
            dao.putDocumentPage((if (local == null) remote else remote.copy(localPath = local.localPath)).entity())
        }
        "Extraction" -> persist(json.fromJson<Extraction>()) { dao.putExtraction(it.entity()) }
        "Doctor" -> persist(json.fromJson<Doctor>()) { dao.putDoctor(it.entity()) }
        "Facility" -> persist(json.fromJson<Facility>()) { dao.putFacility(it.entity()) }
        "Visit" -> persist(json.fromJson<Visit>()) { dao.putVisit(it.entity()) }
        "Appointment" -> persist(json.fromJson<Appointment>()) { dao.putAppointment(it.entity()) }
        "MedicalOrder" -> persist(json.fromJson<MedicalOrder>()) { dao.putOrder(it.entity()) }
        "StandingOrder" -> persist(json.fromJson<StandingOrder>()) { dao.putStandingOrder(it.entity()) }
        "LabReport" -> persist(json.fromJson<LabReport>()) { dao.putLabReport(it.entity()) }
        "LabResult" -> persist(json.fromJson<LabResult>()) { dao.putLabResults(listOf(it.entity())) }
        "Medicine" -> persist(json.fromJson<Medicine>()) { dao.putMedicine(it.entity()) }
        "Prescription" -> persist(json.fromJson<Prescription>()) { dao.putPrescription(it.entity()) }
        "PrescriptionItem" -> persist(json.fromJson<PrescriptionItem>()) { dao.putPrescriptionItems(listOf(it.entity())) }
        "MedicationPlan" -> persist(json.fromJson<MedicationPlan>()) { dao.putMedicationPlan(it.entity()) }
        // The incoming quantityOnHand is never trusted: this phone's own events decide it, on top of the winning opening balance.
        "InventoryItem" -> persist(json.fromJson<InventoryItem>()) {
            dao.putInventory(it.entity())
            dao.recomputeInventoryQuantity(it.id)
        }
        "Vital" -> persist(json.fromJson<Vital>()) { dao.putVital(it.entity()) }
        "SymptomEntry", "Symptom" -> persist(json.fromJson<SymptomEntry>()) { dao.putSymptom(it.entity()) }
        "MedicationSideEffect" -> putSideEffect(json.fromJson())
        "FeverEpisode" -> persist(json.fromJson<FeverEpisode>()) { dao.putFeverEpisode(it.entity()) }
        "FeverReading" -> persist(json.fromJson<FeverReading>()) { dao.putFeverReading(it.entity()) }
        "Immunization" -> persist(json.fromJson<Immunization>()) { dao.putImmunization(it.entity()) }
        "Bill" -> persist(json.fromJson<Bill>()) { dao.putBill(it.entity()) }
        "BillLineItem" -> persist(json.fromJson<BillLineItem>()) { dao.putBillLineItems(listOf(it.entity())) }
        "EmergencyCardSettings" -> persist(json.fromJson<EmergencyCardSettings>()) { dao.putEmergencyCard(it.entity()) }
        "EmergencyContact" -> persist(json.fromJson<EmergencyContact>()) { dao.putEmergencyContact(it.entity()) }
        // A missing row is inserted whole: a transition for a slot this phone never materialized (a past one) must not wait.
        "Reminder" -> persist(json.fromJson<Reminder>()) { dao.putReminder(it.entity()) }
        "LabTestAlias" -> persist(json.fromJson<LabTestAlias>()) { dao.putLabTestAlias(it.entity()) }
        "LabCustomTest" -> persist(json.fromJson<LabCustomTest>()) { dao.putLabCustomTest(it.entity()) }
        "MedicineCatalogEntry" -> persist(json.fromJson<MedicineCatalogEntry>()) { dao.putMedicineCatalogCustom(it.entity()) }
        "DoseEvent" -> putDoseEvent(json.fromJson(), change)
        "InventoryEvent" -> putInventoryEvent(change)
        else -> error("Unsupported entity type ${change.entityType}")
    }

    /**
     * The repository logs some changes as a bare field patch rather than the whole record: Document status, error code,
     * searchable-PDF path and drive state; Extraction status; Reminder state and fire time; InventoryEvent.
     * An unknown enum value or malformed number makes the change Unsupported instead of failing the whole import.
     */
    private suspend fun applyPartialPatch(change: SyncChangeRecord): ApplyOutcome {
        val patch = runCatching { Json.parseToJsonElement(change.fieldPatchJson).jsonObject }.getOrNull()
            ?: return ApplyOutcome.Unsupported
        return try {
            when (change.entityType) {
                "Document" -> patchDocument(change, patch)
                "Extraction" -> patchExtraction(change, patch)
                "Reminder" -> patchReminder(change, patch)
                "InventoryEvent" -> putInventoryEvent(change)
                else -> ApplyOutcome.Unsupported
            }
        } catch (_: IllegalArgumentException) {
            ApplyOutcome.Unsupported
        }
    }

    /** What the repository's own `writtenAudit` records for a local edit, taken from the change that is replayed. */
    private fun AuditStamp.patchedBy(change: SyncChangeRecord) = copy(
        updatedAt = change.at,
        updatedBy = change.deviceId,
        updatedByName = change.deviceDisplayName,
        hlc = change.lamport,
        hlcDevice = change.deviceId,
    )

    private suspend fun patchDocument(change: SyncChangeRecord, patch: JsonObject): ApplyOutcome {
        val current = dao.document(change.entityId)?.domain() ?: return ApplyOutcome.MissingLocal
        // Bare field patches are what builds up to schema 21 logged; this build logs the whole Document row instead.
        // "ocrTextChanged" in the searchable-PDF patch only says the OCR text changed; the text itself is not in the
        // patch, so it stays local, and so does the searchable PDF path (a file on the phone that ran OCR).
        dao.putDocument(
            current.copy(
                status = patch["status"]?.jsonPrimitive?.contentOrNull?.let(DocumentStatus::valueOf) ?: current.status,
                lastErrorCode = patch["errorCode"]?.jsonPrimitive?.contentOrNull ?: current.lastErrorCode,
                driveState = patch["driveState"]?.jsonPrimitive?.contentOrNull?.let(DriveState::valueOf) ?: current.driveState,
                audit = current.audit.patchedBy(change),
            ).entity(),
        )
        return ApplyOutcome.Applied
    }

    private suspend fun patchExtraction(change: SyncChangeRecord, patch: JsonObject): ApplyOutcome {
        val current = dao.extraction(change.entityId)?.domain() ?: return ApplyOutcome.MissingLocal
        val status = patch["status"]?.jsonPrimitive?.contentOrNull?.let(ExtractionStatus::valueOf) ?: current.status
        dao.putExtraction(current.copy(status = status, audit = current.audit.patchedBy(change)).entity())
        return ApplyOutcome.Applied
    }

    /**
     * A bare `{state}` or `{state, fireAt}` patch is what builds up to schema 23 logged. It can move a row this phone holds;
     * it can never create one, and it must not wait for one: past slots are never materialized on a phone that was not
     * running then, so a parked patch would wait forever. Without the row it is dropped.
     */
    private suspend fun patchReminder(change: SyncChangeRecord, patch: JsonObject): ApplyOutcome {
        val current = dao.reminder(change.entityId)?.domain() ?: return ApplyOutcome.Dropped
        dao.putReminder(
            current.copy(
                state = patch["state"]?.jsonPrimitive?.contentOrNull?.let(ReminderState::valueOf) ?: current.state,
                fireAt = patch["fireAt"]?.jsonPrimitive?.long ?: current.fireAt,
                audit = current.audit.patchedBy(change),
            ).entity(),
        )
        return ApplyOutcome.Applied
    }

    /**
     * DoseEvent is append-only and keyed by id, so an event whose id is present is a repeat. A different event for the same
     * idempotency key or the same terminal slot (two phones logged one slot) is kept as well: [DoseEventElection] decides who
     * holds the unique keys by the events' immutable `(loggedAt, id)`, so every phone ends with the same keys.
     */
    private suspend fun putDoseEvent(event: DoseEvent, change: SyncChangeRecord): ApplyOutcome {
        if (dao.doseEvent(event.id) != null) return ApplyOutcome.AlreadyPresent
        DoseEventElection.insert(dao, event)
        DoseReminderCompletion.reconcileImportedDose(dao, event, change)
        return ApplyOutcome.Applied
    }

    /**
     * InventoryEvent is append-only. The repository logs it as a bare patch (item, delta, reason, optional note and
     * bill and, for a dose, the dose it belongs to), so the event is rebuilt with the change's own id and time: replaying
     * the same change always produces the same row. Once stored, the item's stock is recomputed from its events.
     */
    private suspend fun putInventoryEvent(change: SyncChangeRecord): ApplyOutcome {
        val raw = change.fieldPatchJson
        val event = runCatching { raw.fromJson<InventoryEvent>() }.getOrNull() ?: run {
            val patch = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return ApplyOutcome.Unsupported
            val itemId = patch["inventoryItemId"]?.jsonPrimitive?.contentOrNull ?: return ApplyOutcome.Unsupported
            val delta = patch["delta"]?.jsonPrimitive?.doubleOrNull ?: return ApplyOutcome.Unsupported
            val reason = patch["reason"]?.jsonPrimitive?.contentOrNull ?: "ADJUST"
            InventoryEvent(
                id = change.entityId,
                inventoryItemId = itemId,
                at = change.at,
                delta = delta,
                reason = InventoryEventReason.entries.firstOrNull { it.name == reason } ?: return ApplyOutcome.Unsupported,
                note = patch["note"]?.jsonPrimitive?.contentOrNull,
                doseEventId = patch["doseEventId"]?.jsonPrimitive?.contentOrNull,
                billId = patch["billId"]?.jsonPrimitive?.contentOrNull,
            )
        }
        if (dao.inventoryEvent(event.id) != null) return ApplyOutcome.AlreadyPresent
        // doseEventId is a unique index and the insert replaces on conflict: a second event for the same dose must not
        // delete the first one.
        if (event.doseEventId != null && dao.inventoryEventForDose(event.doseEventId) != null) return ApplyOutcome.AlreadyPresent
        dao.putInventoryEvent(event.entity())
        dao.recomputeInventoryQuantity(event.inventoryItemId)
        return ApplyOutcome.Applied
    }

    /** Side effects are insert-only in the DAO (ABORT on conflict), so a replayed one is skipped, not re-written. */
    private suspend fun putSideEffect(value: MedicationSideEffect): ApplyOutcome {
        // Including a soft-deleted row and past the list cap: an ABORT insert over an existing id would fail the whole import.
        if (dao.medicationSideEffectIncludingDeleted(value.id) != null) return ApplyOutcome.AlreadyPresent
        dao.putMedicationSideEffect(value.entity())
        return ApplyOutcome.Applied
    }

    /**
     * The change's patch with the row version set from the change itself: `audit.hlc` is its lamport and `audit.hlcDevice`
     * its device, whatever the JSON says, so the stored version is always the one the merger compared. A patch without an
     * `audit` object (a bare field patch, an append-only row) is returned unchanged.
     */
    private fun SyncChangeRecord.versionedPatchJson(json: String = fieldPatchJson): String {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return json
        val audit = root["audit"] as? JsonObject ?: return json
        val stamped = JsonObject(audit + mapOf("hlc" to JsonPrimitive(lamport), "hlcDevice" to JsonPrimitive(deviceId)))
        return JsonObject(root + ("audit" to stamped)).toString()
    }

    private suspend fun <T> persist(value: T, block: suspend (T) -> Unit): ApplyOutcome {
        block(value)
        return ApplyOutcome.Applied
    }
}

enum class ApplyOutcome {
    Applied,
    AlreadyPresent,
    MissingLocal,
    Unsupported,

    /** Deliberately not applied and never to be retried: a derived-reminder patch for a row this phone does not hold. */
    Dropped,
}
