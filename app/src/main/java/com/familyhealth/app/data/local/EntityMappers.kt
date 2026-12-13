package com.familyhealth.app.data.local

import com.familyhealth.app.domain.model.*
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable

internal val databaseJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
internal inline fun <reified T> T.asJson(): String = databaseJson.encodeToString(this)
internal inline fun <reified T> String.fromJson(): T = databaseJson.decodeFromString(this)

internal fun AuditStamp.entity() = AuditColumns(createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice)
internal fun AuditColumns.domain() = AuditStamp(createdAt, updatedAt, updatedBy, updatedByName, deletedAt, hlc, hlcDevice)

internal fun Person.entity() = PersonEntity(id, name, nickname, dateOfBirth, sex.name, bloodGroup, photoPath, isChildOverride, notes, colorArgb, heightUnit, weightUnit, temperatureUnit.name, lengthHeightPosture.name, householdRelationship.name, relatedPersonId, audit.entity())
internal fun PersonEntity.domain() = Person(id, name, nickname, dateOfBirth, Sex.valueOf(sex), bloodGroup, photoPath, isChildOverride, notes, colorArgb, heightUnit, weightUnit, TemperatureUnit.valueOf(temperatureUnit), LengthHeightPosture.valueOf(lengthHeightPosture), HouseholdRelationship.valueOf(householdRelationship), relatedPersonId, audit.domain())
internal fun Allergy.entity() = AllergyEntity(id, personId, substance, reaction, severity.name, source.name, notes, audit.entity())
internal fun AllergyEntity.domain() = Allergy(id, personId, substance, reaction, AllergySeverity.valueOf(severity), AllergySource.valueOf(source), notes, audit.domain())
internal fun HealthCondition.entity() = ConditionEntity(id, personId, name, sinceDate, status.name, notes, audit.entity())
internal fun ConditionEntity.domain() = HealthCondition(id, personId, name, sinceDate, ConditionStatus.valueOf(status), notes, audit.domain())
internal fun HealthEvent.entity() = HealthEventEntity(id, personId, title, type.name, startDate, endDate, dateApproximate, doctorId, facilityId, hospitalName, doctorName, notes, relatedEventId, audit.entity())
internal fun HealthEventEntity.domain() = HealthEvent(id, personId, title, HealthEventType.valueOf(type), startDate, endDate, dateApproximate, doctorId, facilityId, hospitalName, doctorName, notes, relatedEventId, audit.domain())

/** The failure code is kept only while the document is FAILED, so a retry, a draft or a confirmation never leaves a stale reason behind. */
internal fun HealthDocument.entity() = DocumentEntity(id, personId, type.name, title, documentDate, documentDateApproximate, datePrecision.name, doctorId, facilityId, visitId, episodeId, source.name, isBackfill, status.name, contentHash, pageCount, originalMimeType, originalLocalPath, searchablePdfPath, ocrText, driveFileId, drivePath, driveState.name, tags.asJson(), lastErrorCode.takeIf { status == DocumentStatus.FAILED }, audit.entity())
internal fun DocumentEntity.domain() = HealthDocument(id, personId, DocumentType.valueOf(type), title, documentDate, documentDateApproximate, DatePrecision.valueOf(datePrecision), doctorId, facilityId, visitId, episodeId, DocumentSource.valueOf(source), isBackfill, DocumentStatus.valueOf(status), contentHash, pageCount, originalMimeType, originalLocalPath, searchablePdfPath, ocrText, driveFileId, drivePath, DriveState.valueOf(driveState), tagsJson.fromJson(), audit.domain(), lastErrorCode)

internal fun DocumentPage.entity() = DocumentPageEntity(id, documentId, pageIndex, localPath, width, height, rotation, audit.entity())
internal fun DocumentPageEntity.domain() = DocumentPage(id, documentId, pageIndex, localPath, width, height, rotation, audit.domain())

internal fun Extraction.entity() = ExtractionEntity(id, documentId, model, modelVersion, promptVersion, runAt, inputTokens, outputTokens, costMicros, rawJson, correctedJson, fieldConfidence.asJson(), status.name, secondOpinionJson, disagreements.asJson(), audit.entity())
internal fun ExtractionEntity.domain() = Extraction(id, documentId, model, modelVersion, promptVersion, runAt, inputTokens, outputTokens, costMicros, rawJson, correctedJson, fieldConfidenceJson.fromJson(), ExtractionStatus.valueOf(status), secondOpinionJson, disagreementsJson.fromJson(), audit.domain())

internal fun Doctor.entity() = DoctorEntity(id, name, specialty, phone, facilityId, notes, defaultLeadDaysForTests, usualTests.asJson(), audit.entity())
internal fun DoctorEntity.domain() = Doctor(id, name, specialty, phone, facilityId, notes, defaultLeadDaysForTests, usualTestsJson.fromJson(), audit.domain())
internal fun Facility.entity() = FacilityEntity(id, name, type.name, address, phone, mapsUrl, audit.entity())
internal fun FacilityEntity.domain() = Facility(id, name, FacilityType.valueOf(type), address, phone, mapsUrl, audit.domain())
internal fun Visit.entity() = VisitEntity(
    id, personId, doctorId, facilityId, date, reason, complaint, doctorNotes, findings,
    prescriptionId, nextAppointmentId, documentIds.asJson(), episodeId, audit.entity(),
    diagnoses.asJson(), procedures.asJson(),
)
internal fun VisitEntity.domain() = Visit(
    id, personId, doctorId, facilityId, date, reason, complaint, doctorNotes, findings,
    prescriptionId, nextAppointmentId, documentIdsJson.fromJson(), episodeId, audit.domain(),
    diagnosesJson.fromJson(), proceduresJson.fromJson(),
)
internal fun Appointment.entity() = AppointmentEntity(id, personId, doctorId, date, dateApproximate, status.name, sourceVisitId, leadDaysForTests, notes, questions.asJson(), audit.entity())
internal fun AppointmentEntity.domain() = Appointment(id, personId, doctorId, date, dateApproximate, AppointmentStatus.valueOf(status), sourceVisitId, leadDaysForTests, notes, audit.domain(), questionsJson.fromJson())
internal fun MedicalOrder.entity() = MedicalOrderEntity(id, appointmentId, personId, kind.name, labTestCode, freeText, fasting, turnaroundDays, status.name, bookedFor, fulfilledByDocumentId, fulfilledAt, sourceDocumentId, skipReason, audit.entity())
internal fun MedicalOrderEntity.domain() = MedicalOrder(id, appointmentId, personId, OrderKind.valueOf(kind), labTestCode, freeText, fasting, turnaroundDays, OrderStatus.valueOf(status), bookedFor, fulfilledByDocumentId, fulfilledAt, sourceDocumentId, audit.domain(), skipReason)
internal fun StandingOrder.entity() = StandingOrderEntity(id, personId, planId, labTestCode, freeText, everyDays, suggestedEveryDays, lastDoneAt, status.name, audit.entity())
internal fun StandingOrderEntity.domain() = StandingOrder(id, personId, planId, labTestCode, freeText, everyDays, suggestedEveryDays, lastDoneAt, StandingOrderStatus.valueOf(status), audit.domain())

internal fun LabTest.entity() = LabTestEntity(code, loinc, displayName, category, canonicalUnit, alternateUnits.asJson(), valueType.name, isPanel, panelMembers.asJson(), defaultTurnaroundDays, fastingRequired, chartable)
internal fun LabTestEntity.domain() = LabTest(code, loinc, displayName, category, canonicalUnit, alternateUnitsJson.fromJson(), LabValueType.valueOf(valueType), isPanel, panelMembersJson.fromJson(), defaultTurnaroundDays, fastingRequired, chartable)
internal fun LabTestAlias.entity() = LabTestAliasEntity(id, facilityId, aliasText, code, unitAsPrinted, audit.entity())
internal fun LabTestAliasEntity.domain() = LabTestAlias(id, facilityId, aliasText, code, unitAsPrinted, audit.domain())
internal fun LabCustomTest.entity() = LabCustomTestEntity(code, displayName, canonicalUnit, valueType.name, panelCode, audit.entity())
internal fun LabCustomTestEntity.domain() = LabCustomTest(code, displayName, canonicalUnit, LabValueType.valueOf(valueType), panelCode, audit.domain())
internal fun MedicineCatalogEntry.entity() = MedicineCatalogEntity(id, brand, brandKey, salt, form, notes, audit.entity())
internal fun MedicineCatalogEntity.domain() = MedicineCatalogEntry(id, brand, brandKey, salt, form, notes, audit.domain())
internal fun LabReport.entity() = LabReportEntity(id, personId, documentId, facilityId, sampleDate, reportDate, orderedBy, labReferenceNumber, audit.entity())
internal fun LabReportEntity.domain() = LabReport(id, personId, documentId, facilityId, sampleDate, reportDate, orderedBy, labReferenceNumber, audit.domain())
internal fun LabResult.entity() = LabResultEntity(id, labReportId, personId, code, valueNumber, valueText, unitAsPrinted, valueCanonical, unitCanonical, referenceLow, referenceHigh, referenceText, flag.name, sampleDate, confidence, verified, audit.entity())
internal fun LabResultEntity.domain() = LabResult(id, labReportId, personId, code, valueNumber, valueText, unitAsPrinted, valueCanonical, unitCanonical, referenceLow, referenceHigh, referenceText, LabFlag.valueOf(flag), sampleDate, confidence, verified, audit.domain())
internal fun MedicineEntity.domain() = Medicine(id, brandName, salt, strength, MedicineForm.valueOf(form), unitPerDose, notes, audit.domain())
internal fun Medicine.entity() = MedicineEntity(id, brandName, salt, strength, form.name, unitPerDose, notes, audit.entity())

@Serializable
private data class PrescriptionItemSchedule(
    val timesOfDay: List<String>,
    val daysOfWeek: List<Int>,
    val everyNDays: Int?,
    val timingRelativeToFood: FoodTiming,
    val durationDays: Int?,
    val taperSteps: List<TaperStep>,
)

internal fun Prescription.entity() = PrescriptionEntity(id, personId, visitId, documentId, doctorId, date, notes.asJson(), audit.entity())
internal fun PrescriptionEntity.domain() = Prescription(id, personId, visitId, documentId, doctorId, date, payloadJson.fromJson<String>(), audit.domain())
internal fun PrescriptionItem.entity() = PrescriptionItemEntity(
    id, prescriptionId, medicineId, nameAsWritten, salt, strength, form?.name, doseAmount, doseUnit, frequencyCode?.name,
    PrescriptionItemSchedule(timesOfDay, daysOfWeek, everyNDays, timingRelativeToFood, durationDays, taperSteps).asJson(),
    instructions, isLongTerm, confidence, audit.entity(),
)
internal fun PrescriptionItemEntity.domain(): PrescriptionItem {
    val schedule = scheduleJson.fromJson<PrescriptionItemSchedule>()
    return PrescriptionItem(id, prescriptionId, medicineId, nameAsWritten, salt, strength, form?.let(MedicineForm::valueOf), doseAmount, doseUnit, frequencyCode?.let(FrequencyCode::valueOf), schedule.timesOfDay, schedule.daysOfWeek, schedule.everyNDays, schedule.timingRelativeToFood, schedule.durationDays, schedule.taperSteps, instructions, isLongTerm, confidence, audit.domain())
}

internal fun MedicationPlan.entity() = MedicationPlanEntity(id, personId, prescriptionItemId, medicineId, label, doseAmount, doseUnit, scheduleType.name, times.asJson(), daysOfWeek.asJson(), everyNDays, startDate, endDate, effectiveTime, taperSteps.asJson(), timingRelativeToFood.name, instructions, active, replacedByPlanId, inventoryItemId, doseMgPerKg, concentrationMgPerMl, weightDoseDoctorName, weightDoseNoteDate, audit.entity())
internal fun MedicationPlanEntity.domain() = MedicationPlan(id, personId, prescriptionItemId, medicineId, label, doseAmount, doseUnit, ScheduleType.valueOf(scheduleType), timesJson.fromJson(), daysOfWeekJson.fromJson(), everyNDays, startDate, endDate, effectiveTime, taperStepsJson.fromJson(), FoodTiming.valueOf(timingRelativeToFood), instructions, active, replacedByPlanId, inventoryItemId, doseMgPerKg, concentrationMgPerMl, weightDoseDoctorName, weightDoseNoteDate, audit.domain())
internal fun DoseEvent.entity() = DoseEventEntity(id, planId, personId, scheduledAt, loggedAt, action.name, amount, loggedByDeviceId, loggedByUser, note, idempotencyKey, scheduledAt?.takeIf { action != DoseAction.SNOOZED }?.let { "$planId:$it" })
internal fun DoseEventEntity.domain() = DoseEvent(id, planId, personId, scheduledAt, loggedAt, DoseAction.valueOf(action), amount, loggedByDeviceId, loggedByUser, note, idempotencyKey)
internal fun InventoryItem.entity() = InventoryItemEntity(id, personId, medicineId, planId, unit.name, quantityOnHand, packSize, expiryDate, lowStockDays, lastRefillAt, deviceCounterPuffs, deviceCounterAt, openingBalance, audit.entity())
internal fun InventoryItemEntity.domain() = InventoryItem(id, personId, medicineId, planId, InventoryUnit.valueOf(unit), quantityOnHand, packSize, expiryDate, lowStockDays, lastRefillAt, deviceCounterPuffs, deviceCounterAt, openingBalance, audit.domain())
internal fun InventoryEvent.entity() = InventoryEventEntity(id, inventoryItemId, at, delta, reason.name, note, doseEventId, billId)
internal fun InventoryEventEntity.domain() = InventoryEvent(id, inventoryItemId, at, delta, InventoryEventReason.valueOf(reason), note, doseEventId, billId)
internal fun Vital.entity() = VitalEntity(id, personId, at, type.name, value1, value2, unit, source.name, visitId, documentId, note, glucoseContext?.name, audit.entity())
internal fun VitalEntity.domain() = Vital(id, personId, at, VitalType.valueOf(type), value1, value2, unit, VitalSource.valueOf(source), visitId, documentId, note, glucoseContext?.let { runCatching { GlucoseContext.valueOf(it) }.getOrNull() }, audit.domain())
internal fun SymptomEntry.entity() = SymptomEntity(id, personId, date, painScore, morningStiffnessMinutes, fatigue, patientGlobal, mdhaqFunctionRaw, rapid3, tenderJointCount, swollenJointCount, flare, notes, sideEffects.asJson(), audit.entity())
internal fun SymptomEntity.domain() = SymptomEntry(id, personId, date, painScore, morningStiffnessMinutes, fatigue, patientGlobal, mdhaqFunctionRaw, rapid3, tenderJointCount, swollenJointCount, flare, notes, sideEffectsJson.fromJson(), audit.domain())
internal fun MedicationSideEffect.entity() = MedicationSideEffectEntity(id, planId, personId, loggedAt, text, audit.entity())
internal fun MedicationSideEffectEntity.domain() = MedicationSideEffect(id, planId, personId, loggedAt, text, audit.domain())
internal fun FeverEpisode.entity() = FeverEpisodeEntity(id, personId, startedAt, endedAt, notes, audit.entity())
internal fun FeverEpisodeEntity.domain() = FeverEpisode(id, personId, startedAt, endedAt, notes, audit.domain())
internal fun FeverReading.entity() = FeverReadingEntity(id, episodeId, personId, at, temperature, unit.name, medicinePlanId, medicineFreeText, doseGiven, notes, audit.entity())
internal fun FeverReadingEntity.domain() = FeverReading(id, episodeId, personId, at, temperature, TemperatureUnit.valueOf(unit), medicinePlanId, medicineFreeText, doseGiven, notes, audit.domain())
internal fun Immunization.entity() = ImmunizationEntity(id, personId, code, doseNumber, dateGiven, dueDate, status.name, brand, batchNumber, site, facilityId, documentId, reactionNotes, skipReason, audit.entity())
internal fun ImmunizationEntity.domain() = Immunization(id, personId, code, doseNumber, dateGiven, dueDate, ImmunizationStatus.valueOf(status), brand, batchNumber, site, facilityId, documentId, reactionNotes, skipReason, audit.domain())
internal fun Bill.entity() = BillEntity(id, personId, documentId, date, facilityId, amount, currency, category.name, episodeId, insuranceClaimStatus.name, audit.entity())
internal fun BillEntity.domain() = Bill(id, personId, documentId, date, facilityId, amount, currency, BillCategory.valueOf(category), episodeId, ClaimStatus.valueOf(insuranceClaimStatus), audit.domain())
internal fun BillLineItem.entity() = BillLineItemEntity(id, billId, lineIndex, description, amount, audit.entity())
internal fun BillLineItemEntity.domain() = BillLineItem(id, billId, lineIndex, description, amount, audit.domain())
internal fun EmergencyCardSettings.entity() = EmergencyCardEntity(personId, showBloodGroup, insuranceProvider, insuranceNumber, extraNotes, audit.entity())
internal fun EmergencyCardEntity.domain() = EmergencyCardSettings(personId, showBloodGroup, insuranceProvider, insuranceNumber, extraNotes, audit.domain())
internal fun EmergencyContact.entity() = EmergencyContactEntity(id, personId, name, phone, relationship, sortOrder, audit.entity())
internal fun EmergencyContactEntity.domain() = EmergencyContact(id, personId, name, phone, relationship, sortOrder, audit.domain())
internal fun Reminder.entity() = ReminderEntity(id, personId, kind.name, refId, fireAt, originalFireAt, state.name, message, audit.entity())
internal fun ReminderEntity.domain() = Reminder(id, personId, ReminderKind.valueOf(kind), refId, fireAt, originalFireAt, ReminderState.valueOf(state), message, audit.domain())
internal fun ChangeLogEntity.domain() = AuditEntry(sequence, entityType, entityId, operation, fieldPatchJson, at, deviceId, deviceDisplayName, originSequence)
