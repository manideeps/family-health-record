package com.familyhealth.app.data.local

import androidx.room.*

data class AuditColumns(
    val createdAt: Long,
    val updatedAt: Long,
    val updatedBy: String,
    val updatedByName: String,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val hlc: Long = 0,
    @ColumnInfo(defaultValue = "''") val hlcDevice: String = "",
)

@Entity(tableName = "people")
data class PersonEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nickname: String,
    val dateOfBirth: String,
    val sex: String,
    val bloodGroup: String?,
    val photoPath: String?,
    val isChildOverride: Boolean?,
    val notes: String,
    val colorArgb: Long,
    val heightUnit: String,
    val weightUnit: String,
    val temperatureUnit: String,
    val lengthHeightPosture: String,
    val householdRelationship: String,
    val relatedPersonId: String?,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "allergies", indices = [Index("personId")])
data class AllergyEntity(@PrimaryKey val id: String, val personId: String, val substance: String, val reaction: String?, val severity: String, val source: String, val notes: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "conditions", indices = [Index("personId"), Index("status")])
data class ConditionEntity(@PrimaryKey val id: String, val personId: String, val name: String, val sinceDate: String?, val status: String, val notes: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "health_events", indices = [Index("personId"), Index("startDate"), Index("relatedEventId")])
data class HealthEventEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val title: String,
    val type: String,
    val startDate: String,
    val endDate: String?,
    val dateApproximate: Boolean,
    val doctorId: String?,
    val facilityId: String?,
    val hospitalName: String,
    val doctorName: String,
    val notes: String,
    val relatedEventId: String?,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "documents", indices = [Index("personId"), Index("contentHash"), Index("status")])
data class DocumentEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val type: String,
    val title: String,
    val documentDate: String,
    val documentDateApproximate: Boolean,
    val datePrecision: String,
    val doctorId: String?,
    val facilityId: String?,
    val visitId: String?,
    val episodeId: String?,
    val source: String,
    val isBackfill: Boolean,
    val status: String,
    val contentHash: String,
    val pageCount: Int,
    val originalMimeType: String,
    val originalLocalPath: String,
    val searchablePdfPath: String?,
    val ocrText: String?,
    val driveFileId: String?,
    val drivePath: String?,
    val driveState: String,
    val tagsJson: String,
    val lastErrorCode: String? = null,
    @Embedded val audit: AuditColumns,
)

@Entity(
    tableName = "document_pages",
    indices = [Index("documentId"), Index(value = ["documentId", "pageIndex"], unique = true)],
)
data class DocumentPageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val pageIndex: Int,
    val localPath: String,
    val width: Int,
    val height: Int,
    val rotation: Int,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "extractions", indices = [Index("documentId"), Index("status")])
data class ExtractionEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val model: String,
    val modelVersion: String?,
    val promptVersion: String,
    val runAt: Long,
    val inputTokens: Int,
    val outputTokens: Int,
    val costMicros: Long?,
    val rawJson: String,
    val correctedJson: String?,
    val fieldConfidenceJson: String,
    val status: String,
    val secondOpinionJson: String?,
    val disagreementsJson: String,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "doctors")
data class DoctorEntity(
    @PrimaryKey val id: String,
    val name: String,
    val specialty: String,
    val phone: String?,
    val facilityId: String?,
    val notes: String,
    val defaultLeadDaysForTests: Int,
    @ColumnInfo(defaultValue = "'[]'") val usualTestsJson: String,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "facilities")
data class FacilityEntity(@PrimaryKey val id: String, val name: String, val type: String, val address: String?, val phone: String?, val mapsUrl: String?, @Embedded val audit: AuditColumns)

@Entity(tableName = "visits", indices = [Index("personId"), Index("date")])
data class VisitEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val doctorId: String?,
    val facilityId: String?,
    val date: String,
    val reason: String?,
    val complaint: String?,
    val doctorNotes: String?,
    val findings: String,
    val prescriptionId: String?,
    val nextAppointmentId: String?,
    val documentIdsJson: String,
    val episodeId: String?,
    @Embedded val audit: AuditColumns,
    @ColumnInfo(defaultValue = "'[]'") val diagnosesJson: String,
    @ColumnInfo(defaultValue = "'[]'") val proceduresJson: String,
)

@Entity(tableName = "appointments", indices = [Index("personId"), Index("date")])
data class AppointmentEntity(@PrimaryKey val id: String, val personId: String, val doctorId: String?, val date: String, val dateApproximate: Boolean, val status: String, val sourceVisitId: String?, val leadDaysForTests: Int, val notes: String, @ColumnInfo(defaultValue = "'[]'") val questionsJson: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "medical_orders", indices = [Index("appointmentId"), Index("personId"), Index("status")])
data class MedicalOrderEntity(@PrimaryKey val id: String, val appointmentId: String, val personId: String, val kind: String, val labTestCode: String?, val freeText: String, val fasting: Boolean, val turnaroundDays: Int, val status: String, val bookedFor: String?, val fulfilledByDocumentId: String?, val fulfilledAt: Long?, val sourceDocumentId: String?, val skipReason: String?, @Embedded val audit: AuditColumns)

@Entity(tableName = "standing_orders", indices = [Index("personId"), Index("planId"), Index("status")])
data class StandingOrderEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val planId: String,
    val labTestCode: String?,
    val freeText: String,
    val everyDays: Int,
    val suggestedEveryDays: Int,
    val lastDoneAt: Long?,
    val status: String,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "lab_catalog")
data class LabTestEntity(@PrimaryKey val code: String, val loinc: String?, val displayName: String, val category: String, val canonicalUnit: String?, val alternateUnitsJson: String, val valueType: String, val isPanel: Boolean, val panelMembersJson: String, val defaultTurnaroundDays: Int, val fastingRequired: Boolean, val chartable: Boolean)

@Entity(
    tableName = "lab_test_aliases",
    indices = [Index("facilityId"), Index(value = ["facilityId", "aliasText"], unique = true)],
)
data class LabTestAliasEntity(
    @PrimaryKey val id: String,
    val facilityId: String?,
    val aliasText: String,
    val code: String,
    val unitAsPrinted: String?,
    @Embedded val audit: AuditColumns,
)

/** A lab test the household added to the catalog. Synced; the built-in catalog (`lab_catalog`) is not. The code is the key. */
@Entity(tableName = "lab_test_custom")
data class LabCustomTestEntity(
    @PrimaryKey val code: String,
    val displayName: String,
    val canonicalUnit: String?,
    val valueType: String,
    val panelCode: String?,
    @Embedded val audit: AuditColumns,
)

/** A medicine the household added to the medicine catalog. Synced; the bundled seed is an asset, not a table. Keyed by id; `brandKey` is indexed, not unique. */
@Entity(tableName = "medicine_catalog_custom", indices = [Index("brandKey")])
data class MedicineCatalogEntity(
    @PrimaryKey val id: String,
    val brand: String,
    val brandKey: String,
    val salt: String,
    val form: String?,
    val notes: String?,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "lab_reports", indices = [Index("personId"), Index(value = ["documentId"], unique = true), Index("sampleDate")])
data class LabReportEntity(@PrimaryKey val id: String, val personId: String, val documentId: String, val facilityId: String?, val sampleDate: String, val reportDate: String?, val orderedBy: String?, val labReferenceNumber: String?, @Embedded val audit: AuditColumns)

@Entity(tableName = "lab_results", indices = [Index("labReportId"), Index(value = ["personId", "code", "sampleDate"])])
data class LabResultEntity(@PrimaryKey val id: String, val labReportId: String, val personId: String, val code: String, val valueNumber: Double?, val valueText: String?, val unitAsPrinted: String?, val valueCanonical: Double?, val unitCanonical: String?, val referenceLow: Double?, val referenceHigh: Double?, val referenceText: String?, val flag: String, val sampleDate: String, val confidence: Double, val verified: Boolean, @Embedded val audit: AuditColumns)

@Entity(tableName = "medicines")
data class MedicineEntity(@PrimaryKey val id: String, val brandName: String?, val salt: String, val strength: String, val form: String, val unitPerDose: String, val notes: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "prescriptions", indices = [Index("personId"), Index("documentId")])
data class PrescriptionEntity(@PrimaryKey val id: String, val personId: String, val visitId: String?, val documentId: String, val doctorId: String?, val date: String, val payloadJson: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "prescription_items", indices = [Index("prescriptionId"), Index("medicineId")])
data class PrescriptionItemEntity(@PrimaryKey val id: String, val prescriptionId: String, val medicineId: String?, val nameAsWritten: String, val salt: String?, val strength: String?, val form: String?, val doseAmount: Double?, val doseUnit: String?, val frequencyCode: String?, val scheduleJson: String, val instructions: String, val isLongTerm: Boolean, val confidence: Double, @Embedded val audit: AuditColumns)

@Entity(tableName = "medication_plans", indices = [Index("personId"), Index("medicineId"), Index("active")])
data class MedicationPlanEntity(@PrimaryKey val id: String, val personId: String, val prescriptionItemId: String?, val medicineId: String, val label: String, val doseAmount: Double, val doseUnit: String, val scheduleType: String, val timesJson: String, val daysOfWeekJson: String, val everyNDays: Int?, val startDate: String, val endDate: String?, val effectiveTime: String?, val taperStepsJson: String, val timingRelativeToFood: String, val instructions: String, val active: Boolean, val replacedByPlanId: String?, val inventoryItemId: String?, val doseMgPerKg: Double? = null, val concentrationMgPerMl: Double? = null, val weightDoseDoctorName: String? = null, val weightDoseNoteDate: String? = null, @Embedded val audit: AuditColumns)

@Entity(tableName = "dose_events", indices = [Index("planId"), Index("personId"), Index(value = ["idempotencyKey"], unique = true), Index(value = ["terminalSlotKey"], unique = true)])
data class DoseEventEntity(@PrimaryKey val id: String, val planId: String, val personId: String, val scheduledAt: Long?, val loggedAt: Long, val action: String, val amount: Double?, val loggedByDeviceId: String, val loggedByUser: String, val note: String?, val idempotencyKey: String, val terminalSlotKey: String?)

@Entity(tableName = "inventory_items", indices = [Index("personId"), Index("medicineId"), Index("planId")])
data class InventoryItemEntity(@PrimaryKey val id: String, val personId: String, val medicineId: String, val planId: String?, val unit: String, val quantityOnHand: Double, val packSize: Double, val expiryDate: String?, val lowStockDays: Int, val lastRefillAt: Long?, val deviceCounterPuffs: Double? = null, val deviceCounterAt: Long? = null, @ColumnInfo(defaultValue = "0") val openingBalance: Double = 0.0, @Embedded val audit: AuditColumns)

@Entity(tableName = "inventory_events", indices = [Index("inventoryItemId"), Index("billId"), Index(value = ["doseEventId"], unique = true)])
data class InventoryEventEntity(@PrimaryKey val id: String, val inventoryItemId: String, val at: Long, val delta: Double, val reason: String, val note: String?, val doseEventId: String? = null, val billId: String? = null)

@Entity(tableName = "vitals", indices = [Index("personId"), Index(value = ["personId", "type", "at"])])
data class VitalEntity(@PrimaryKey val id: String, val personId: String, val at: Long, val type: String, val value1: Double, val value2: Double?, val unit: String, val source: String, val visitId: String?, val documentId: String?, val note: String?, val glucoseContext: String?, @Embedded val audit: AuditColumns)

@Entity(tableName = "symptoms", indices = [Index(value = ["personId", "date"], unique = true)])
data class SymptomEntity(@PrimaryKey val id: String, val personId: String, val date: String, val painScore: Double, val morningStiffnessMinutes: Int, val fatigue: Double, val patientGlobal: Double, val mdhaqFunctionRaw: Double?, val rapid3: Double?, val tenderJointCount: Int?, val swollenJointCount: Int?, val flare: Boolean, val notes: String, val sideEffectsJson: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "medication_side_effects", indices = [Index("planId"), Index("personId"), Index("loggedAt")])
data class MedicationSideEffectEntity(
    @PrimaryKey val id: String,
    val planId: String,
    val personId: String,
    val loggedAt: Long,
    val text: String,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "fever_episodes", indices = [Index("personId"), Index("startedAt")])
data class FeverEpisodeEntity(@PrimaryKey val id: String, val personId: String, val startedAt: Long, val endedAt: Long?, val notes: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "fever_readings", indices = [Index("episodeId"), Index("personId"), Index("at")])
data class FeverReadingEntity(@PrimaryKey val id: String, val episodeId: String, val personId: String, val at: Long, val temperature: Double, val unit: String, val medicinePlanId: String?, val medicineFreeText: String?, val doseGiven: Double?, val notes: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "immunizations", indices = [Index("personId"), Index(value = ["personId", "code", "doseNumber"], unique = true)])
data class ImmunizationEntity(@PrimaryKey val id: String, val personId: String, val code: String, val doseNumber: Int, val dateGiven: String?, val dueDate: String, val status: String, val brand: String?, val batchNumber: String?, val site: String?, val facilityId: String?, val documentId: String?, val reactionNotes: String?, val skipReason: String?, @Embedded val audit: AuditColumns)

@Entity(tableName = "bills", indices = [Index("personId"), Index("documentId"), Index("date")])
data class BillEntity(@PrimaryKey val id: String, val personId: String, val documentId: String, val date: String, val facilityId: String?, val amount: Double, val currency: String, val category: String, val episodeId: String?, val insuranceClaimStatus: String, @Embedded val audit: AuditColumns)

@Entity(tableName = "bill_line_items", indices = [Index("billId"), Index(value = ["billId", "lineIndex"], unique = true)])
data class BillLineItemEntity(
    @PrimaryKey val id: String,
    val billId: String,
    val lineIndex: Int,
    val description: String,
    val amount: Double?,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "emergency_cards")
data class EmergencyCardEntity(
    @PrimaryKey val personId: String,
    val showBloodGroup: Boolean,
    val insuranceProvider: String,
    val insuranceNumber: String,
    val extraNotes: String,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "emergency_contacts", indices = [Index("personId"), Index(value = ["personId", "sortOrder"])])
data class EmergencyContactEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val name: String,
    val phone: String,
    val relationship: String,
    val sortOrder: Int,
    @Embedded val audit: AuditColumns,
)

@Entity(tableName = "reminders", indices = [Index("personId"), Index(value = ["kind", "refId", "fireAt"], unique = true), Index("state")])
data class ReminderEntity(@PrimaryKey val id: String, val personId: String, val kind: String, val refId: String, val fireAt: Long, val originalFireAt: Long, val state: String, val message: String, @Embedded val audit: AuditColumns)

/**
 * [sequence] is this database's own autoincrement key. [originSequence] is the sequence number the writing device gave the row:
 * null where it is not known yet (rows written here before v21; the runtime backfill sets it from [sequence] for this device's own rows).
 */
@Entity(tableName = "change_log", indices = [Index(value = ["entityType", "entityId"]), Index("at"), Index(value = ["deviceId", "originSequence"])])
data class ChangeLogEntity(@PrimaryKey(autoGenerate = true) val sequence: Long = 0, val deviceId: String, val deviceDisplayName: String, val entityType: String, val entityId: String, val operation: String, val fieldPatchJson: String, val at: Long, val lamport: Long, val originSequence: Long? = null)

/** A remote change that could not be applied yet (for example a patch that arrived before its create). Retried; never skipped. */
@Entity(tableName = "sync_parked", primaryKeys = ["originDeviceId", "originSequence"])
data class SyncParkedEntity(
    val originDeviceId: String,
    val originSequence: Long,
    val entityType: String,
    val entityId: String,
    val operation: String,
    val fieldPatchJson: String,
    val lamport: Long,
    val at: Long,
    val deviceDisplayName: String?,
    val reason: String,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0,
    val firstSeenAt: Long,
)

@Entity(tableName = "app_meta")
data class AppMetaEntity(@PrimaryKey val key: String, val value: String)
