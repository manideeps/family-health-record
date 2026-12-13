package com.familyhealth.app.domain.repository

import com.familyhealth.app.domain.logic.HistoryRestoreResult
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.sync.SyncExportSummary
import com.familyhealth.app.domain.sync.SyncImportSummary
import kotlinx.coroutines.flow.Flow
import java.io.File

enum class DuplicatePolicy { REJECT, KEEP_BOTH }

data class DocumentImport(
    val personId: EntityId,
    val type: DocumentType,
    val title: String,
    val documentDate: String,
    val documentDateApproximate: Boolean = false,
    val datePrecision: DatePrecision = DatePrecision.DAY,
    val source: DocumentSource,
    val isBackfill: Boolean,
    val originalMimeType: String,
    val originalBytes: ByteArray,
    val pageCount: Int = 1,
    val tags: List<String> = emptyList(),
    val duplicatePolicy: DuplicatePolicy = DuplicatePolicy.REJECT,
    val episodeId: EntityId? = null,
)

data class DocumentMetadataUpdate(
    val title: String,
    val type: DocumentType,
    val documentDate: String,
    val documentDateApproximate: Boolean,
    val datePrecision: DatePrecision,
    val tags: List<String>,
    val episodeId: EntityId?,
)

data class DocumentPageImport(
    val originalBytes: ByteArray,
    val originalMimeType: String,
)

sealed interface DocumentImportResult {
    data class Imported(val document: HealthDocument) : DocumentImportResult
    data class Duplicate(val existing: HealthDocument, val sha256: String) : DocumentImportResult
}

data class ConfirmationPayload(
    val visit: Visit? = null,
    val appointment: Appointment? = null,
    val orders: List<MedicalOrder> = emptyList(),
    /** Existing pending/booked orders marked done and linked to the confirming lab document. */
    val fulfilledOrders: List<MedicalOrder> = emptyList(),
    val labReport: LabReport? = null,
    val labResults: List<LabResult> = emptyList(),
    val medicines: List<Medicine> = emptyList(),
    val prescription: Prescription? = null,
    val prescriptionItems: List<PrescriptionItem> = emptyList(),
    val plans: List<MedicationPlan> = emptyList(),
    /** New plan id -> currently active plan id; replacement is applied atomically on confirm. */
    val planReplacements: Map<EntityId, EntityId> = emptyMap(),
    val inventory: List<InventoryItem> = emptyList(),
    val vitals: List<Vital> = emptyList(),
    val immunizations: List<Immunization> = emptyList(),
    val bill: Bill? = null,
    val billLineItems: List<BillLineItem> = emptyList(),
)

data class ConfirmExtraction(
    val documentId: EntityId,
    val extractionId: EntityId,
    val correctedJson: String,
    val payload: ConfirmationPayload = ConfirmationPayload(),
    val correctedDocumentDate: String? = null,
)

data class LogDose(
    val planId: EntityId,
    val scheduledAt: Long? = null,
    val loggedAt: Long,
    val action: DoseAction,
    val amount: Double? = null,
    val loggedByUser: String,
    val note: String? = null,
    val idempotencyKey: String,
)

/** How long after logging a dose it can still be undone (DESIGN-V3 R-1). */
const val UNDO_DOSE_WINDOW_MILLIS: Long = 10 * 60_000L

interface HealthRepository {
    val healthState: Flow<HealthState>

    suspend fun initialize()
    suspend fun selectPerson(personId: EntityId?)
    /** Remembers the person last used on a person-only screen. Unknown or deleted people are ignored. Never changes the scope. */
    suspend fun rememberScopedPerson(personId: EntityId)
    suspend fun upsertPerson(person: Person)
    suspend fun softDeletePerson(personId: EntityId)
    suspend fun upsertAllergy(allergy: Allergy)
    suspend fun softDeleteAllergy(allergyId: EntityId)
    suspend fun upsertCondition(condition: HealthCondition)
    suspend fun softDeleteCondition(conditionId: EntityId)
    suspend fun upsertEmergencyCardSettings(settings: EmergencyCardSettings)
    suspend fun upsertEmergencyContact(contact: EmergencyContact)
    suspend fun softDeleteEmergencyContact(contactId: EntityId)
    suspend fun upsertHealthEvent(event: HealthEvent)
    suspend fun archiveHealthEvent(eventId: EntityId)
    suspend fun linkDocumentToEvent(documentId: EntityId, eventId: EntityId?)
    suspend fun linkVisitToEvent(visitId: EntityId, eventId: EntityId?)
    suspend fun linkBillToEvent(billId: EntityId, eventId: EntityId?)
    suspend fun associateFollowUpAppointment(visitId: EntityId, appointmentId: EntityId)
    suspend fun clearFollowUpAppointment(visitId: EntityId)
    suspend fun createFollowUpAppointment(visitId: EntityId, date: String, notes: String = ""): Appointment
    suspend fun importDocument(request: DocumentImport): DocumentImportResult
    suspend fun documentPages(documentId: EntityId): List<DocumentPage>
    suspend fun reorderDocumentPages(documentId: EntityId, orderedPageIds: List<EntityId>)
    suspend fun addDocumentPages(documentId: EntityId, pages: List<DocumentPageImport>)
    suspend fun splitDocumentPages(documentId: EntityId, pageIds: List<EntityId>, newTitle: String): HealthDocument
    suspend fun searchDocuments(
        query: String,
        personId: EntityId? = null,
        filters: com.familyhealth.app.domain.logic.DocumentSearchRules.DocumentSearchFilters =
            com.familyhealth.app.domain.logic.DocumentSearchRules.DocumentSearchFilters(),
        limit: Int = 50,
    ): List<HealthDocument>
    suspend fun findNearDuplicates(documentId: EntityId): List<com.familyhealth.app.domain.logic.NearDuplicateRules.Match>
    suspend fun mergeNearDuplicateDocuments(keepDocumentId: EntityId, mergeDocumentId: EntityId)
    suspend fun updateDocumentMetadata(documentId: EntityId, update: DocumentMetadataUpdate)
    /**
     * Files a document that is not yet confirmed under another person (Review "Change owner"). Refuses a CONFIRMED
     * document (its records were already filed for the old person), an unknown or removed person or document, and a
     * document already linked to a visit. A linked health event of another person is unlinked. The original file is
     * untouched; the change is audited and written to the change log like any other document edit.
     */
    suspend fun reassignDocumentOwner(documentId: EntityId, personId: EntityId)
    suspend fun softDeleteDocument(documentId: EntityId)
    suspend fun getReviewDraft(documentId: EntityId): ReviewDraft?
    suspend fun saveReviewCorrection(extractionId: EntityId, correctedJson: String)
    suspend fun confirmExtraction(command: ConfirmExtraction)
    suspend fun rejectExtraction(extractionId: EntityId)
    suspend fun dismissLabRangeNotice(personId: EntityId)
    suspend fun acknowledgeIapScheduleVerification(personId: EntityId, confirmed: Boolean, note: String? = null)
    suspend fun setReminderPersonEnabled(personId: EntityId, enabled: Boolean)
    suspend fun setDas28FeatureEnabled(enabled: Boolean, practiceFormulasConfirmed: Boolean = false)
    suspend fun setLargeTextEnabled(enabled: Boolean)

    suspend fun upsertDoctor(doctor: Doctor)
    suspend fun softDeleteDoctor(doctorId: EntityId)
    suspend fun updateDoctorDefaults(
        doctorId: EntityId,
        defaultLeadDaysForTests: Int,
        notes: String,
        usualTests: List<DoctorUsualTest>,
    )
    suspend fun learnDoctorUsualTestsFromHistory(doctorId: EntityId): Int
    suspend fun applyDoctorUsualTestsToAppointment(appointmentId: EntityId): Int
    suspend fun applyLabPanelSuggestionToAppointment(appointmentId: EntityId, panelCode: String): Int
    suspend fun upsertFacility(facility: Facility)
    suspend fun softDeleteFacility(facilityId: EntityId)
    suspend fun upsertVisit(visit: Visit)
    suspend fun upsertAppointment(appointment: Appointment)
    suspend fun upsertOrder(order: MedicalOrder)
    suspend fun rescheduleAppointment(appointmentId: EntityId, date: String, dateApproximate: Boolean = false)
    suspend fun saveAppointmentQuestions(appointmentId: EntityId, questions: List<String>)
    suspend fun copyPreviousAppointmentOrders(appointmentId: EntityId): Int
    suspend fun setOrderStatus(orderId: EntityId, status: OrderStatus, bookedFor: String? = null, skipReason: String? = null)
    suspend fun upsertLabReport(report: LabReport, results: List<LabResult>)
    suspend fun upsertMedicine(medicine: Medicine)
    suspend fun upsertMedicationPlan(plan: MedicationPlan)
    suspend fun replaceMedicationPlan(previousPlanId: EntityId, replacement: MedicationPlan)
    suspend fun stopMedicationPlan(planId: EntityId, endDate: String)
    suspend fun upsertInventoryItem(item: InventoryItem)
    suspend fun adjustMedicationStock(planId: EntityId, delta: Double, expiryDate: String? = null, billId: EntityId? = null): InventoryItem
    suspend fun reconcileInhaler(planId: EntityId, deviceCounterPuffs: Double, syncAppStock: Boolean = false): InventoryItem
    suspend fun logDose(command: LogDose): DoseEvent
    /**
     * Reverses a one-tap Taken or Skip (DESIGN-V3 R-1). Only a taken or skipped dose logged on this device
     * within [UNDO_DOSE_WINDOW_MILLIS] can be undone, and only once: the dose event is removed, the stock it
     * took is given back through a compensating stock event, and the dose reminder it completed is reopened.
     * Every step is written to the change log. Anything else fails with an [IllegalArgumentException].
     */
    suspend fun undoDoseEvent(eventId: EntityId)
    suspend fun logMedicationSideEffect(planId: EntityId, text: String): MedicationSideEffect
    suspend fun confirmMonitoringStandingOrders(planId: EntityId, everyDays: Int)
    suspend fun dismissMonitoringStandingOrders(planId: EntityId)
    suspend fun attachDueStandingOrdersToAppointment(appointmentId: EntityId): Int
    suspend fun snoozeReminder(reminderId: EntityId, newFireAt: Long)
    suspend fun upsertVital(vital: Vital)
    suspend fun upsertLabTestAlias(alias: LabTestAlias)
    suspend fun softDeleteLabTestAlias(aliasId: EntityId)

    /** Adds ([isNew]) or edits one of the household's own lab tests; it joins the catalog every lab read uses. Rules: `LabCustomTestRules`. */
    suspend fun upsertLabCustomTest(test: LabCustomTest, isNew: Boolean = false)

    /** Removes an own test. Refused, with the reason as the message, while a live lab result or alias still uses its code. */
    suspend fun softDeleteLabCustomTest(code: String)

    /**
     * Adds or edits one of the household's own medicine catalog entries (brand to salt; never a strength). A blank id adds one.
     * Rules: `MedicineCatalogRules`. The review step only suggests from the catalog; saving here never changes any medicine.
     */
    suspend fun upsertMedicineCatalogEntry(entry: MedicineCatalogEntry)

    /** Removes an own catalog entry (soft delete, synced). Medicines already saved keep their salt. */
    suspend fun softDeleteMedicineCatalogEntry(id: EntityId)
    suspend fun buildPersonCsvAfterConfirm(personId: EntityId, payload: ConfirmationPayload): List<Pair<String, String>>
    suspend fun upsertSymptom(entry: SymptomEntry)
    suspend fun upsertFeverEpisode(episode: FeverEpisode)
    suspend fun upsertFeverReading(reading: FeverReading)
    suspend fun upsertImmunization(immunization: Immunization)
    suspend fun skipImmunization(immunizationId: EntityId, reason: String)
    suspend fun upsertBill(bill: Bill)
    suspend fun updateBillClaimStatus(billId: EntityId, status: ClaimStatus)
    suspend fun updateBillFacility(billId: EntityId, facilityId: EntityId?)

    /**
     * Writes the values of one earlier saved version of a record back as a new edit: a fresh version through the type's normal
     * upsert, logged and synced like any edit. The record's creation time is kept and nothing linked to it is changed. A version
     * that cannot be restored is [HistoryRestoreResult.Refused] with a sentence to show; nothing is written then.
     */
    suspend fun restoreHistoryVersion(entityType: String, entityId: EntityId, changeSequence: Long): HistoryRestoreResult

    suspend fun exportSyncBundle(passphrase: CharArray, destination: File): SyncExportSummary
    suspend fun importSyncBundle(source: File, passphrase: CharArray): SyncImportSummary
    suspend fun deleteEverything(options: DeleteEverythingOptions): DeleteEverythingResult
}

data class DeleteEverythingOptions(
    val typedPhrase: String,
    val acknowledged: Boolean,
    val wipeDrive: Boolean,
)

data class DeleteEverythingResult(
    val driveItemsTrashed: Int = 0,
)

data class ExtractionJobInput(
    val document: HealthDocument,
    val person: Person,
    val knownMedicines: List<Medicine>,
    /** The household's own medicine catalog entries, sent as brand-to-salt hints ahead of [knownMedicines]. */
    val customMedicines: List<MedicineCatalogEntry> = emptyList(),
    val labCatalog: List<LabTest>,
    val labAliases: List<LabTestAlias> = emptyList(),
    val facilityId: EntityId? = null,
)

data class ExtractionDraftInput(
    val documentId: EntityId,
    val model: String,
    val modelVersion: String? = null,
    val promptVersion: String,
    val rawJson: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val costMicros: Long? = null,
    val fieldConfidence: Map<String, Double> = emptyMap(),
    val secondOpinionJson: String? = null,
    val disagreements: List<String> = emptyList(),
)

interface IntegrationRepository {
    suspend fun loadExtractionJob(documentId: EntityId): ExtractionJobInput?
    suspend fun markExtracting(documentId: EntityId)
    suspend fun storeExtractionDraft(input: ExtractionDraftInput): Extraction
    suspend fun markExtractionFailed(documentId: EntityId, errorCode: String)
    suspend fun backfillCapturedDocumentIdsNewestFirst(): List<EntityId>
    suspend fun updateSearchablePdf(documentId: EntityId, searchablePdfPath: String, ocrText: String)
    suspend fun documentsPendingDriveUpload(limit: Int = 20): List<HealthDocument>

    /**
     * Deleted documents whose Drive file has not been filed under `Family Health/_Trash/` yet (`drivePath` does not start
     * with it). Includes a deleted document that was never uploaded: the sweep marks it done without touching Drive.
     */
    suspend fun deletedDocumentsAwaitingDriveTrash(limit: Int = 200): List<HealthDocument>

    suspend fun getReminder(reminderId: EntityId): Reminder?
    suspend fun recordDoseAction(reminderId: EntityId, action: DoseAction, at: Long, loggedByUser: String): DoseEvent
    suspend fun recordOrderReminderBooked(reminderId: EntityId): Int
    suspend fun recordOrderReminderDone(reminderId: EntityId): Int
    suspend fun recordVaccineReminderGiven(reminderId: EntityId): Immunization
    suspend fun snoozeReminder(reminderId: EntityId, newFireAt: Long)
    suspend fun remindersToSchedule(fromInclusive: Long, toExclusive: Long): List<Reminder>
    suspend fun updateDriveState(documentId: EntityId, fileId: String?, path: String?, state: DriveState)
}
