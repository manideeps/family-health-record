package com.familyhealth.app.domain.model

import kotlinx.serialization.Serializable

typealias EntityId = String

@Serializable
data class AuditStamp(
    val createdAt: Long,
    val updatedAt: Long,
    val updatedBy: String,
    val updatedByName: String = "",
    val deletedAt: Long? = null,
    /** The row's version: the lamport of the change that last wrote it, and the device that logged it. Compared by the sync merger. */
    val hlc: Long = 0,
    val hlcDevice: String = "",
)

@Serializable enum class Sex { FEMALE, MALE, OTHER, UNSPECIFIED }
@Serializable enum class TemperatureUnit { CELSIUS, FAHRENHEIT }
@Serializable enum class LengthHeightPosture { AUTO, LENGTH, HEIGHT }
@Serializable enum class HouseholdRelationship { NOT_RECORDED, SELF, SPOUSE, PARENT, CHILD, SIBLING, OTHER }

@Serializable
data class Person(
    val id: EntityId,
    val name: String,
    val nickname: String = "",
    val dateOfBirth: String,
    val sex: Sex = Sex.UNSPECIFIED,
    val bloodGroup: String? = null,
    val photoPath: String? = null,
    val isChildOverride: Boolean? = null,
    val notes: String = "",
    val colorArgb: Long,
    val heightUnit: String = "cm",
    val weightUnit: String = "kg",
    val temperatureUnit: TemperatureUnit = TemperatureUnit.FAHRENHEIT,
    val lengthHeightPosture: LengthHeightPosture = LengthHeightPosture.AUTO,
    val householdRelationship: HouseholdRelationship = HouseholdRelationship.NOT_RECORDED,
    val relatedPersonId: EntityId? = null,
    val audit: AuditStamp,
) {
    val initial: String get() = name.trim().firstOrNull()?.uppercase() ?: "?"
}

@Serializable enum class AllergySeverity { MILD, MODERATE, SEVERE }
@Serializable enum class AllergySource { STATED, DOCTOR }
@Serializable
data class Allergy(
    val id: EntityId,
    val personId: EntityId,
    val substance: String,
    val reaction: String? = null,
    val severity: AllergySeverity = AllergySeverity.MILD,
    val source: AllergySource = AllergySource.STATED,
    val notes: String = "",
    val audit: AuditStamp,
)

@Serializable enum class ConditionStatus { ACTIVE, RESOLVED }
@Serializable
data class HealthCondition(
    val id: EntityId,
    val personId: EntityId,
    val name: String,
    val sinceDate: String? = null,
    val status: ConditionStatus = ConditionStatus.ACTIVE,
    val notes: String = "",
    val audit: AuditStamp,
)

@Serializable
data class EmergencyCardSettings(
    val personId: EntityId,
    val showBloodGroup: Boolean = true,
    val insuranceProvider: String = "",
    val insuranceNumber: String = "",
    val extraNotes: String = "",
    val audit: AuditStamp,
)

@Serializable
data class EmergencyContact(
    val id: EntityId,
    val personId: EntityId,
    val name: String,
    val phone: String,
    val relationship: String = "",
    val sortOrder: Int = 0,
    val audit: AuditStamp,
)

@Serializable
data class CaptureMode(val personId: EntityId? = null, val isBackfill: Boolean = false, val episodeId: EntityId? = null)

@Serializable enum class HealthEventType { SURGERY, DELIVERY, BIRTH, HOSPITAL_STAY, OTHER }
@Serializable
data class HealthEvent(
    val id: EntityId,
    val personId: EntityId,
    val title: String,
    val type: HealthEventType,
    val startDate: String,
    val endDate: String? = null,
    val dateApproximate: Boolean = false,
    val doctorId: EntityId? = null,
    val facilityId: EntityId? = null,
    val hospitalName: String = "",
    val doctorName: String = "",
    val notes: String = "",
    val relatedEventId: EntityId? = null,
    val audit: AuditStamp,
)

@Serializable enum class DocumentType {
    PRESCRIPTION, LAB_REPORT, VISIT_SHEET, GROWTH_SHEET, VACCINE_CARD,
    IMAGING_REPORT, DISCHARGE_SUMMARY, BILL, OTHER,
}
@Serializable enum class DocumentSource { CAMERA, SHARE_SHEET, FILE_PICKER, DRIVE_IMPORT }
@Serializable enum class DocumentStatus { CAPTURED, EXTRACTING, NEEDS_REVIEW, CONFIRMED, FAILED }
@Serializable enum class DatePrecision { DAY, MONTH, YEAR }
@Serializable enum class DriveState { PENDING, UPLOADED, INBOX, FILED }

@Serializable
data class HealthDocument(
    val id: EntityId,
    val personId: EntityId,
    val type: DocumentType,
    val title: String,
    val documentDate: String,
    val documentDateApproximate: Boolean = false,
    val datePrecision: DatePrecision = DatePrecision.DAY,
    val doctorId: EntityId? = null,
    val facilityId: EntityId? = null,
    val visitId: EntityId? = null,
    val episodeId: EntityId? = null,
    val source: DocumentSource,
    val isBackfill: Boolean,
    val status: DocumentStatus,
    val contentHash: String,
    val pageCount: Int,
    val originalMimeType: String,
    val originalLocalPath: String,
    val searchablePdfPath: String? = null,
    val ocrText: String? = null,
    val driveFileId: String? = null,
    val drivePath: String? = null,
    val driveState: DriveState = DriveState.PENDING,
    val tags: List<String> = emptyList(),
    val audit: AuditStamp,
    /**
     * Why the last AI read failed (`ExtractionWorker` codes such as "configuration" or "transient_network"). Device-local
     * state: it is not part of the synced JSON, and it is only kept while [status] is [DocumentStatus.FAILED].
     */
    @kotlinx.serialization.Transient val lastErrorCode: String? = null,
)

@Serializable
data class DocumentPage(
    val id: EntityId,
    val documentId: EntityId,
    val pageIndex: Int,
    val localPath: String,
    val width: Int,
    val height: Int,
    val rotation: Int = 0,
    val audit: AuditStamp,
)

@Serializable enum class ExtractionStatus { DRAFT, ACCEPTED, REJECTED }
@Serializable
data class Extraction(
    val id: EntityId,
    val documentId: EntityId,
    val model: String,
    val modelVersion: String? = null,
    val promptVersion: String,
    val runAt: Long,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val costMicros: Long? = null,
    val rawJson: String,
    val correctedJson: String? = null,
    val fieldConfidence: Map<String, Double> = emptyMap(),
    val status: ExtractionStatus = ExtractionStatus.DRAFT,
    val secondOpinionJson: String? = null,
    val disagreements: List<String> = emptyList(),
    val audit: AuditStamp,
)

@Serializable
data class DoctorUsualTest(
    val kind: OrderKind = OrderKind.LAB_TEST,
    val labTestCode: String? = null,
    val freeText: String,
    val fasting: Boolean = false,
    val turnaroundDays: Int = 0,
)

@Serializable
data class Doctor(
    val id: EntityId,
    val name: String,
    val specialty: String = "",
    val phone: String? = null,
    val facilityId: EntityId? = null,
    val notes: String = "",
    val defaultLeadDaysForTests: Int = 7,
    val usualTests: List<DoctorUsualTest> = emptyList(),
    val audit: AuditStamp,
)

@Serializable enum class FacilityType { HOSPITAL, CLINIC, LAB, PHARMACY, IMAGING, OTHER }
@Serializable
data class Facility(
    val id: EntityId,
    val name: String,
    val type: FacilityType,
    val address: String? = null,
    val phone: String? = null,
    val mapsUrl: String? = null,
    val audit: AuditStamp,
)

@Serializable
data class Visit(
    val id: EntityId,
    val personId: EntityId,
    val doctorId: EntityId? = null,
    val facilityId: EntityId? = null,
    val date: String,
    val reason: String? = null,
    val complaint: String? = null,
    val doctorNotes: String? = null,
    val findings: String = "",
    val prescriptionId: EntityId? = null,
    val nextAppointmentId: EntityId? = null,
    val documentIds: List<EntityId> = emptyList(),
    val episodeId: EntityId? = null,
    val audit: AuditStamp,
    val diagnoses: List<String> = emptyList(),
    val procedures: List<String> = emptyList(),
)

@Serializable enum class AppointmentStatus { PLANNED, BOOKED, DONE, CANCELLED }
@Serializable
data class Appointment(
    val id: EntityId,
    val personId: EntityId,
    val doctorId: EntityId? = null,
    val date: String,
    val dateApproximate: Boolean = false,
    val status: AppointmentStatus = AppointmentStatus.PLANNED,
    val sourceVisitId: EntityId? = null,
    val leadDaysForTests: Int = 7,
    val notes: String = "",
    val audit: AuditStamp,
    val questions: List<String> = emptyList(),
)

@Serializable enum class OrderKind { LAB_TEST, IMAGING, BRING_DOCUMENT, NOTE }
@Serializable enum class OrderStatus { PENDING, BOOKED, DONE, SKIPPED }
@Serializable
data class MedicalOrder(
    val id: EntityId,
    val appointmentId: EntityId,
    val personId: EntityId,
    val kind: OrderKind,
    val labTestCode: String? = null,
    val freeText: String,
    val fasting: Boolean = false,
    val turnaroundDays: Int = 0,
    val status: OrderStatus = OrderStatus.PENDING,
    val bookedFor: String? = null,
    val fulfilledByDocumentId: EntityId? = null,
    val fulfilledAt: Long? = null,
    val sourceDocumentId: EntityId? = null,
    val audit: AuditStamp,
    val skipReason: String? = null,
)

@Serializable enum class StandingOrderStatus { SUGGESTED, ACTIVE, DISMISSED }
@Serializable
data class StandingOrder(
    val id: EntityId,
    val personId: EntityId,
    val planId: EntityId,
    val labTestCode: String? = null,
    val freeText: String,
    val everyDays: Int,
    val suggestedEveryDays: Int,
    val lastDoneAt: Long? = null,
    val status: StandingOrderStatus = StandingOrderStatus.SUGGESTED,
    val audit: AuditStamp,
)

@Serializable enum class LabValueType { NUMBER, TEXT, RATIO }
@Serializable data class UnitConversion(val unit: String, val factorToCanonical: Double, val offsetToCanonical: Double = 0.0)
@Serializable
data class LabTest(
    val code: String,
    val loinc: String? = null,
    val displayName: String,
    val category: String,
    val canonicalUnit: String? = null,
    val alternateUnits: List<UnitConversion> = emptyList(),
    val valueType: LabValueType = LabValueType.NUMBER,
    val isPanel: Boolean = false,
    val panelMembers: List<String> = emptyList(),
    val defaultTurnaroundDays: Int = 0,
    val fastingRequired: Boolean = false,
    val chartable: Boolean = true,
)

@Serializable
data class LabTestAlias(
    val id: EntityId,
    val facilityId: EntityId? = null,
    val aliasText: String,
    val code: String,
    val unitAsPrinted: String? = null,
    val audit: AuditStamp,
)

/**
 * A lab test the household added to the catalog (spec 5.4 "user additions"). Keyed by its code, which is also its sync
 * identity. [panelCode] only groups it under a built-in panel's name; it never changes that panel's member list.
 */
@Serializable
data class LabCustomTest(
    val code: String,
    val displayName: String,
    val canonicalUnit: String? = null,
    val valueType: LabValueType = LabValueType.NUMBER,
    val panelCode: String? = null,
    val audit: AuditStamp,
)

/**
 * A medicine the household added to the medicine catalog (spec 6.3 "add to catalog"): the brand as entered and the salt it
 * stands for. Keyed by [id], because brand names are not unique; [brandKey] is the normalized brand the review step matches on
 * (see `MedicineCatalogRules.brandKey`). The catalog only suggests a salt; it never holds a strength.
 */
@Serializable
data class MedicineCatalogEntry(
    val id: EntityId,
    val brand: String,
    val brandKey: String,
    val salt: String,
    val form: String? = null,
    val notes: String? = null,
    val audit: AuditStamp,
)

@Serializable
data class LabReport(
    val id: EntityId,
    val personId: EntityId,
    val documentId: EntityId,
    val facilityId: EntityId? = null,
    val sampleDate: String,
    val reportDate: String? = null,
    val orderedBy: String? = null,
    val labReferenceNumber: String? = null,
    val audit: AuditStamp,
)

@Serializable enum class LabFlag { LOW, NORMAL, HIGH, ABNORMAL_TEXT, UNKNOWN }
@Serializable
data class LabResult(
    val id: EntityId,
    val labReportId: EntityId,
    val personId: EntityId,
    val code: String,
    val valueNumber: Double? = null,
    val valueText: String? = null,
    val unitAsPrinted: String? = null,
    val valueCanonical: Double? = null,
    val unitCanonical: String? = null,
    val referenceLow: Double? = null,
    val referenceHigh: Double? = null,
    val referenceText: String? = null,
    val flag: LabFlag = LabFlag.UNKNOWN,
    val sampleDate: String,
    val confidence: Double = 1.0,
    val verified: Boolean = false,
    val audit: AuditStamp,
)

@Serializable enum class MedicineForm { TABLET, CAPSULE, SYRUP, DROPS, INHALER, INJECTION, CREAM, SACHET, OTHER }
@Serializable
data class Medicine(
    val id: EntityId,
    val brandName: String? = null,
    val salt: String,
    val strength: String,
    val form: MedicineForm,
    val unitPerDose: String,
    val notes: String = "",
    val audit: AuditStamp,
)

@Serializable
data class Prescription(
    val id: EntityId,
    val personId: EntityId,
    val visitId: EntityId? = null,
    val documentId: EntityId,
    val doctorId: EntityId? = null,
    val date: String,
    val notes: String = "",
    val audit: AuditStamp,
)

@Serializable enum class FrequencyCode { OD, BD, TDS, QID, HS, SOS, WEEKLY, CUSTOM }
@Serializable
data class PrescriptionItem(
    val id: EntityId,
    val prescriptionId: EntityId,
    val medicineId: EntityId? = null,
    val nameAsWritten: String,
    val salt: String? = null,
    val strength: String? = null,
    val form: MedicineForm? = null,
    val doseAmount: Double? = null,
    val doseUnit: String? = null,
    val frequencyCode: FrequencyCode? = null,
    val timesOfDay: List<String> = emptyList(),
    val daysOfWeek: List<Int> = emptyList(),
    val everyNDays: Int? = null,
    val timingRelativeToFood: FoodTiming = FoodTiming.ANY,
    val durationDays: Int? = null,
    val taperSteps: List<TaperStep> = emptyList(),
    val instructions: String = "",
    val isLongTerm: Boolean = false,
    val confidence: Double = 1.0,
    val audit: AuditStamp,
)

@Serializable enum class ScheduleType { DAILY, WEEKLY, EVERY_N_DAYS, TAPER, COURSE, AS_NEEDED }
@Serializable enum class FoodTiming { BEFORE, AFTER, WITH, ANY }
@Serializable data class TaperStep(val fromDate: String, val doseAmount: Double, val days: Int)
@Serializable
data class MedicationPlan(
    val id: EntityId,
    val personId: EntityId,
    val prescriptionItemId: EntityId? = null,
    val medicineId: EntityId,
    val label: String,
    val doseAmount: Double,
    val doseUnit: String,
    val scheduleType: ScheduleType,
    val times: List<String> = emptyList(),
    val daysOfWeek: List<Int> = emptyList(),
    val everyNDays: Int? = null,
    val startDate: String,
    val endDate: String? = null,
    val effectiveTime: String? = null,
    val taperSteps: List<TaperStep> = emptyList(),
    val timingRelativeToFood: FoodTiming = FoodTiming.ANY,
    val instructions: String = "",
    val active: Boolean = true,
    val replacedByPlanId: EntityId? = null,
    val inventoryItemId: EntityId? = null,
    val doseMgPerKg: Double? = null,
    val concentrationMgPerMl: Double? = null,
    val weightDoseDoctorName: String? = null,
    val weightDoseNoteDate: String? = null,
    val audit: AuditStamp,
)

@Serializable enum class DoseAction { TAKEN, SKIPPED, SNOOZED }
@Serializable
data class DoseEvent(
    val id: EntityId,
    val planId: EntityId,
    val personId: EntityId,
    val scheduledAt: Long? = null,
    val loggedAt: Long,
    val action: DoseAction,
    val amount: Double? = null,
    val loggedByDeviceId: String,
    val loggedByUser: String,
    val note: String? = null,
    val idempotencyKey: String,
)

@Serializable enum class InventoryUnit { TABLET, ML, PUFF, DROP, SACHET }
@Serializable
data class InventoryItem(
    val id: EntityId,
    val personId: EntityId,
    val medicineId: EntityId,
    val planId: EntityId? = null,
    val unit: InventoryUnit,
    /**
     * The raw stock: [openingBalance] plus the sum of this item's [InventoryEvent] deltas, recomputed after every local
     * write and every sync apply. It can be negative (two phones each spent the last tablet), so anything that shows it
     * or reasons about days left reads [displayQuantity].
     */
    val quantityOnHand: Double,
    val packSize: Double,
    val expiryDate: String? = null,
    val lowStockDays: Int = 7,
    val lastRefillAt: Long? = null,
    val deviceCounterPuffs: Double? = null,
    val deviceCounterAt: Long? = null,
    /** The starting count that the events add to. Last-writer-wins, rewritten by an absolute stock set. */
    val openingBalance: Double = 0.0,
    val audit: AuditStamp,
) {
    /** What the app shows and counts days from: never below zero, whatever the raw sum is. */
    val displayQuantity: Double get() = if (quantityOnHand > 0.0) quantityOnHand else 0.0
}

@Serializable enum class InventoryEventReason { REFILL, DOSE, ADJUST, EXPIRED, DISCARD }
@Serializable
data class InventoryEvent(
    val id: EntityId,
    val inventoryItemId: EntityId,
    val at: Long,
    val delta: Double,
    val reason: InventoryEventReason,
    val note: String? = null,
    val doseEventId: EntityId? = null,
    val billId: EntityId? = null,
)

@Serializable enum class VitalType { BP, WEIGHT, HEIGHT, TEMP, SPO2, PULSE, GLUCOSE, HEAD_CIRC, MUAC }
@Serializable enum class VitalSource { MANUAL, VISIT_SHEET, DEVICE }
/** When a glucose reading was taken relative to food (spec 6.8). Only meaningful on a GLUCOSE vital. */
@Serializable enum class GlucoseContext { FASTING, POST_MEAL, RANDOM }
@Serializable
data class Vital(
    val id: EntityId,
    val personId: EntityId,
    val at: Long,
    val type: VitalType,
    val value1: Double,
    val value2: Double? = null,
    val unit: String,
    val source: VitalSource = VitalSource.MANUAL,
    val visitId: EntityId? = null,
    val documentId: EntityId? = null,
    val note: String? = null,
    val glucoseContext: GlucoseContext? = null,
    val audit: AuditStamp,
)

@Serializable
data class SymptomEntry(
    val id: EntityId,
    val personId: EntityId,
    val date: String,
    val painScore: Double,
    val morningStiffnessMinutes: Int,
    val fatigue: Double,
    val patientGlobal: Double,
    val mdhaqFunctionRaw: Double? = null,
    val rapid3: Double? = null,
    val tenderJointCount: Int? = null,
    val swollenJointCount: Int? = null,
    val flare: Boolean = false,
    val notes: String = "",
    val sideEffects: Map<EntityId, String> = emptyMap(),
    val audit: AuditStamp,
)

@Serializable
data class FeverEpisode(
    val id: EntityId,
    val personId: EntityId,
    val startedAt: Long,
    val endedAt: Long? = null,
    val notes: String = "",
    val audit: AuditStamp,
)

@Serializable
data class FeverReading(
    val id: EntityId,
    val episodeId: EntityId,
    val personId: EntityId,
    val at: Long,
    val temperature: Double,
    val unit: TemperatureUnit,
    val medicinePlanId: EntityId? = null,
    val medicineFreeText: String? = null,
    val doseGiven: Double? = null,
    val notes: String = "",
    val audit: AuditStamp,
)

@Serializable
data class MedicationSideEffect(
    val id: EntityId,
    val planId: EntityId,
    val personId: EntityId,
    val loggedAt: Long,
    val text: String,
    val audit: AuditStamp,
)

@Serializable enum class ImmunizationStatus { DUE, GIVEN, SKIPPED, OVERDUE }

/** Bundled IAP (ACVIP) reference row; editable in future releases. */
@Serializable
data class VaccineScheduleEntry(
    val code: String,
    val displayName: String,
    val doseNumber: Int,
    val dueAgeDays: Int,
    val dueAgeDaysMax: Int? = null,
    val ageLabel: String,
    val aliases: List<String> = emptyList(),
)

@Serializable
data class Immunization(
    val id: EntityId,
    val personId: EntityId,
    val code: String,
    val doseNumber: Int,
    val dateGiven: String? = null,
    val dueDate: String,
    val status: ImmunizationStatus,
    val brand: String? = null,
    val batchNumber: String? = null,
    val site: String? = null,
    val facilityId: EntityId? = null,
    val documentId: EntityId? = null,
    val reactionNotes: String? = null,
    val skipReason: String? = null,
    val audit: AuditStamp,
)

@Serializable enum class BillCategory { CONSULT, LAB, PHARMACY, IMAGING, HOSPITAL, OTHER }
@Serializable enum class ClaimStatus { NONE, TO_CLAIM, SUBMITTED, SETTLED }
@Serializable
data class Bill(
    val id: EntityId,
    val personId: EntityId,
    val documentId: EntityId,
    val date: String,
    val facilityId: EntityId? = null,
    val amount: Double,
    val currency: String = "INR",
    val category: BillCategory,
    val episodeId: EntityId? = null,
    val insuranceClaimStatus: ClaimStatus = ClaimStatus.NONE,
    val audit: AuditStamp,
)

@Serializable
data class BillLineItem(
    val id: EntityId,
    val billId: EntityId,
    val lineIndex: Int,
    val description: String,
    val amount: Double? = null,
    val audit: AuditStamp,
)

@Serializable enum class ReminderKind { DOSE, ORDER_BOOK, ORDER_FASTING, ORDER_PENDING, VISIT_TOMORROW, VACCINE_DUE, STOCK_LOW, EXPIRY, TEST_DUE_STANDING }
@Serializable enum class ReminderState { SCHEDULED, FIRED, DONE, SNOOZED, DISMISSED }
@Serializable
data class Reminder(
    val id: EntityId,
    val personId: EntityId,
    val kind: ReminderKind,
    val refId: EntityId,
    val fireAt: Long,
    val originalFireAt: Long = fireAt,
    val state: ReminderState = ReminderState.SCHEDULED,
    val message: String,
    val audit: AuditStamp,
)

@Serializable
data class AuditEntry(
    val sequence: Long,
    val entityType: String,
    val entityId: EntityId,
    val operation: String,
    val fieldPatchJson: String,
    val at: Long,
    val deviceId: String,
    val deviceDisplayName: String,
    val originSequence: Long? = null,
)

@Serializable
data class ReviewDraft(
    val document: HealthDocument,
    val extraction: Extraction,
    val correctedJson: String = extraction.correctedJson ?: extraction.rawJson,
)

@Serializable
data class CoverageMonth(
    val year: Int,
    val month: Int?,
    val countsByType: Map<DocumentType, Int>,
)

@Serializable
data class HealthState(
    val people: List<Person> = emptyList(),
    val allergies: List<Allergy> = emptyList(),
    val conditions: List<HealthCondition> = emptyList(),
    val events: List<HealthEvent> = emptyList(),
    val selectedPersonId: EntityId? = null,
    /** Last person used on a person-only screen; only consulted while the scope is Everyone. */
    val lastScopedPersonId: EntityId? = null,
    val documents: List<HealthDocument> = emptyList(),
    val documentPages: List<DocumentPage> = emptyList(),
    val extractions: List<Extraction> = emptyList(),
    val reviewQueue: List<ReviewDraft> = emptyList(),
    val pendingReviewCount: Int = 0,
    val visits: List<Visit> = emptyList(),
    val medicines: List<Medicine> = emptyList(),
    val prescriptions: List<Prescription> = emptyList(),
    val prescriptionItems: List<PrescriptionItem> = emptyList(),
    val allPlans: List<MedicationPlan> = emptyList(),
    val activePlans: List<MedicationPlan> = emptyList(),
    val recentDoseEvents: List<DoseEvent> = emptyList(),
    val inventory: List<InventoryItem> = emptyList(),
    val inventoryEvents: List<InventoryEvent> = emptyList(),
    val upcomingAppointments: List<Appointment> = emptyList(),
    val appointments: List<Appointment> = emptyList(),
    val pendingOrders: List<MedicalOrder> = emptyList(),
    val recentLabs: List<LabResult> = emptyList(),
    val labCatalog: List<LabTest> = emptyList(),
    val labTestAliases: List<LabTestAlias> = emptyList(),
    /** The household's own lab tests (live rows only). Already part of [labCatalog]; kept here for the editor and the export. */
    val labCustomTests: List<LabCustomTest> = emptyList(),
    /** The household's own medicine catalog additions (live rows only); the bundled seed is not here. */
    val medicineCatalogCustom: List<MedicineCatalogEntry> = emptyList(),
    val labReports: List<LabReport> = emptyList(),
    val recentVitals: List<Vital> = emptyList(),
    val symptoms: List<SymptomEntry> = emptyList(),
    val medicationSideEffects: List<MedicationSideEffect> = emptyList(),
    val standingOrders: List<StandingOrder> = emptyList(),
    val feverEpisodes: List<FeverEpisode> = emptyList(),
    val feverReadings: List<FeverReading> = emptyList(),
    val immunizations: List<Immunization> = emptyList(),
    val bills: List<Bill> = emptyList(),
    val billLineItems: List<BillLineItem> = emptyList(),
    val doctors: List<Doctor> = emptyList(),
    val facilities: List<Facility> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val auditEntries: List<AuditEntry> = emptyList(),
    val coverage: List<CoverageMonth> = emptyList(),
    val isDemoDataVisible: Boolean = false,
    val demoLabel: String? = null,
    /** Pending in-app banners after lab confirm; keyed by person id. Never mirrored to push reminders. */
    val labRangeNoticeCounts: Map<EntityId, Int> = emptyMap(),
    val iapScheduleVersion: String = "",
    val iapScheduleVersionLabel: String = "",
    /** Child person ids that still need an explicit IAP schedule version acknowledgement. */
    val iapScheduleVerificationPendingPersonIds: Set<EntityId> = emptySet(),
    /** Per-phone reminder toggles; default true for each person until explicitly changed in Settings. */
    val reminderPersonPreferences: Map<EntityId, Boolean> = emptyMap(),
    /** Off until Settings explicitly enables DAS28 after clinician formula confirmation. */
    val das28FeatureEnabled: Boolean = false,
    /** Off until Settings enables doctor-friendly large text (~130% clinical typography). */
    val largeTextEnabled: Boolean = false,
    val emergencyCards: List<EmergencyCardSettings> = emptyList(),
    val emergencyContacts: List<EmergencyContact> = emptyList(),
) {
    val selectedPerson: Person? get() = people.firstOrNull { it.id == selectedPersonId }
}
