package com.familyhealth.app.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthDao {
    // Reminders are watched too: this phone materializes its own reminder rows without logging them, and the screens must still refresh.
    // The `external_revision` meta row is watched as well: a checkpoint restore writes rows without logging them, then bumps it
    // (RoomHealthRepository.notifyExternalDataChange), so the screens and the reminder reconciler see the new data.
    @Query(
        "SELECT COALESCE(MAX(sequence), 0) + COALESCE((SELECT MAX(rowid) FROM reminders), 0) + " +
            "COALESCE((SELECT CAST(value AS INTEGER) FROM app_meta WHERE `key` = 'external_revision'), 0) FROM change_log",
    ) fun observeRevision(): Flow<Long>
    @Query("SELECT COUNT(*) FROM people WHERE deletedAt IS NULL") suspend fun personCount(): Int
    @Query("SELECT * FROM people WHERE deletedAt IS NULL ORDER BY name") suspend fun people(): List<PersonEntity>
    @Query("SELECT * FROM allergies WHERE deletedAt IS NULL ORDER BY substance") suspend fun allergies(): List<AllergyEntity>
    @Query("SELECT * FROM conditions WHERE deletedAt IS NULL ORDER BY name") suspend fun conditions(): List<ConditionEntity>
    @Query("SELECT * FROM health_events WHERE deletedAt IS NULL ORDER BY startDate DESC") suspend fun healthEvents(): List<HealthEventEntity>
    @Query("SELECT * FROM documents WHERE deletedAt IS NULL ORDER BY documentDate DESC, createdAt DESC") suspend fun documents(): List<DocumentEntity>
    @Query("SELECT id FROM documents WHERE deletedAt IS NULL AND isBackfill = 1 AND status = 'CAPTURED' ORDER BY documentDate DESC, createdAt DESC") suspend fun backfillCapturedDocumentIds(): List<String>
    @Query("SELECT * FROM extractions WHERE deletedAt IS NULL ORDER BY runAt DESC") suspend fun extractions(): List<ExtractionEntity>
    @Query("SELECT * FROM doctors WHERE deletedAt IS NULL ORDER BY name") suspend fun doctors(): List<DoctorEntity>
    @Query("SELECT * FROM doctors WHERE id = :id LIMIT 1") suspend fun doctor(id: String): DoctorEntity?
    @Query("SELECT * FROM facilities WHERE deletedAt IS NULL ORDER BY name") suspend fun facilities(): List<FacilityEntity>
    @Query("SELECT * FROM facilities WHERE id = :id LIMIT 1") suspend fun facility(id: String): FacilityEntity?
    @Query("SELECT * FROM visits WHERE deletedAt IS NULL ORDER BY date DESC") suspend fun visits(): List<VisitEntity>
    @Query("SELECT * FROM appointments WHERE deletedAt IS NULL ORDER BY date") suspend fun appointments(): List<AppointmentEntity>
    @Query("SELECT * FROM medical_orders WHERE deletedAt IS NULL") suspend fun orders(): List<MedicalOrderEntity>
    @Query("SELECT * FROM medical_orders WHERE appointmentId = :appointmentId AND deletedAt IS NULL") suspend fun ordersForAppointment(appointmentId: String): List<MedicalOrderEntity>
    @Query("SELECT * FROM medical_orders WHERE appointmentId IN (:appointmentIds) AND deletedAt IS NULL") suspend fun ordersForAppointments(appointmentIds: Collection<String>): List<MedicalOrderEntity>
    @Query("SELECT * FROM lab_catalog ORDER BY code") suspend fun labCatalog(): List<LabTestEntity>
    /** The household's own lab tests that are not removed. The catalog every read uses is `labCatalog()` plus these (see the repository). */
    @Query("SELECT * FROM lab_test_custom WHERE deletedAt IS NULL ORDER BY code") suspend fun labCustomTests(): List<LabCustomTestEntity>
    @Query("SELECT * FROM lab_test_custom WHERE code = :code LIMIT 1") suspend fun labCustomTestIncludingDeleted(code: String): LabCustomTestEntity?
    @Query("SELECT COUNT(*) FROM lab_results WHERE deletedAt IS NULL AND UPPER(code) = :code") suspend fun liveLabResultCountForCode(code: String): Int
    @Query("SELECT COUNT(*) FROM lab_test_aliases WHERE deletedAt IS NULL AND UPPER(code) = :code") suspend fun liveLabAliasCountForCode(code: String): Int
    /** The household's own medicine catalog additions that are not removed. */
    @Query("SELECT * FROM medicine_catalog_custom WHERE deletedAt IS NULL ORDER BY brand COLLATE NOCASE, id") suspend fun medicineCatalogCustom(): List<MedicineCatalogEntity>
    @Query("SELECT * FROM medicine_catalog_custom WHERE id = :id LIMIT 1") suspend fun medicineCatalogCustomIncludingDeleted(id: String): MedicineCatalogEntity?
    @Query("SELECT * FROM lab_test_aliases WHERE deletedAt IS NULL ORDER BY aliasText") suspend fun labTestAliases(): List<LabTestAliasEntity>
    @Query("SELECT * FROM lab_test_aliases WHERE id = :id LIMIT 1") suspend fun labTestAlias(id: String): LabTestAliasEntity?
    @Query("SELECT * FROM lab_reports WHERE deletedAt IS NULL ORDER BY sampleDate DESC") suspend fun labReports(): List<LabReportEntity>
    @Query("SELECT * FROM lab_results WHERE deletedAt IS NULL ORDER BY sampleDate DESC") suspend fun labResults(): List<LabResultEntity>
    /** Documents whose live lab report has at least one live result flagged LOW, HIGH or ABNORMAL_TEXT (search "abnormal only"). */
    @Query(
        "SELECT DISTINCT r.documentId FROM lab_reports r INNER JOIN lab_results x ON x.labReportId = r.id " +
            "WHERE r.deletedAt IS NULL AND x.deletedAt IS NULL AND x.flag IN ('LOW','HIGH','ABNORMAL_TEXT')",
    )
    suspend fun documentIdsWithAbnormalResults(): List<String>
    @Query("SELECT * FROM medicines WHERE deletedAt IS NULL ORDER BY salt") suspend fun medicines(): List<MedicineEntity>
    @Query("SELECT * FROM prescriptions WHERE deletedAt IS NULL ORDER BY date DESC") suspend fun prescriptions(): List<PrescriptionEntity>
    @Query("SELECT * FROM prescription_items WHERE deletedAt IS NULL") suspend fun prescriptionItems(): List<PrescriptionItemEntity>
    @Query("SELECT * FROM medication_plans WHERE deletedAt IS NULL ORDER BY startDate DESC") suspend fun medicationPlans(): List<MedicationPlanEntity>
    @Query("SELECT * FROM dose_events ORDER BY loggedAt DESC") suspend fun doseEvents(): List<DoseEventEntity>
    @Query("SELECT * FROM inventory_items WHERE deletedAt IS NULL") suspend fun inventory(): List<InventoryItemEntity>
    @Query("SELECT * FROM vitals WHERE deletedAt IS NULL ORDER BY at DESC LIMIT 500") suspend fun vitals(): List<VitalEntity>
    @Query("SELECT * FROM symptoms WHERE deletedAt IS NULL ORDER BY date DESC LIMIT 500") suspend fun symptoms(): List<SymptomEntity>
    @Query("SELECT * FROM medication_side_effects WHERE deletedAt IS NULL ORDER BY loggedAt DESC LIMIT 500") suspend fun medicationSideEffects(): List<MedicationSideEffectEntity>
    @Query("SELECT * FROM standing_orders WHERE deletedAt IS NULL ORDER BY updatedAt DESC") suspend fun standingOrders(): List<StandingOrderEntity>
    @Query("SELECT * FROM fever_episodes WHERE deletedAt IS NULL ORDER BY startedAt DESC") suspend fun feverEpisodes(): List<FeverEpisodeEntity>
    @Query("SELECT * FROM fever_readings WHERE deletedAt IS NULL ORDER BY at DESC LIMIT 1000") suspend fun feverReadings(): List<FeverReadingEntity>
    @Query("SELECT * FROM immunizations WHERE deletedAt IS NULL ORDER BY dueDate") suspend fun immunizations(): List<ImmunizationEntity>
    @Query("SELECT * FROM immunizations WHERE id = :id LIMIT 1") suspend fun immunization(id: String): ImmunizationEntity?
    @Query("SELECT * FROM bills WHERE deletedAt IS NULL ORDER BY date DESC") suspend fun bills(): List<BillEntity>
    @Query("SELECT * FROM bill_line_items WHERE deletedAt IS NULL ORDER BY billId, lineIndex") suspend fun billLineItems(): List<BillLineItemEntity>
    @Query("SELECT * FROM reminders WHERE deletedAt IS NULL ORDER BY fireAt") suspend fun reminders(): List<ReminderEntity>
    @Query("SELECT * FROM change_log ORDER BY sequence DESC LIMIT 200") suspend fun auditEntries(): List<ChangeLogEntity>
    /** One record's whole history, newest first and with no cap (the list above is the latest 200 of the whole household). */
    @Query("SELECT * FROM change_log WHERE entityType = :entityType AND entityId = :entityId ORDER BY sequence DESC")
    suspend fun changesForEntity(entityType: String, entityId: String): List<ChangeLogEntity>
    @Query("SELECT * FROM change_log WHERE sequence = :sequence") suspend fun changeBySequence(sequence: Long): ChangeLogEntity?
    @Query("SELECT COALESCE(MAX(sequence), 0) FROM change_log") suspend fun maxChangeSequence(): Long
    @Query("SELECT * FROM change_log WHERE sequence > :afterSequence ORDER BY sequence ASC") suspend fun changesAfter(afterSequence: Long): List<ChangeLogEntity>
    /** Rows this device wrote itself, in the order it wrote them. These are the only rows a push or export may carry. */
    @Query("SELECT * FROM change_log WHERE deviceId = :deviceId AND sequence > :afterSequence ORDER BY sequence ASC")
    suspend fun ownChangesAfter(deviceId: String, afterSequence: Long): List<ChangeLogEntity>
    /** The same rows, at most [limit] of them: one chunk's worth for the Drive push. */
    @Query("SELECT * FROM change_log WHERE deviceId = :deviceId AND sequence > :afterSequence ORDER BY sequence ASC LIMIT :limit")
    suspend fun ownChangesAfterLimited(deviceId: String, afterSequence: Long, limit: Int): List<ChangeLogEntity>
    /** Whether a row from [originDeviceId] with that origin sequence is already in the log (it was applied here). */
    @Query("SELECT EXISTS(SELECT 1 FROM change_log WHERE deviceId = :originDeviceId AND originSequence = :originSequence)")
    suspend fun hasOrigin(originDeviceId: String, originSequence: Long): Boolean
    /** Gives this device's own rows from before v21 their origin sequence (the migration does not know the device id). */
    @Query("UPDATE change_log SET originSequence = sequence WHERE deviceId = :deviceId AND originSequence IS NULL")
    suspend fun backfillOwnOriginSequence(deviceId: String): Int
    /** Marks a freshly appended own row as its own origin: for a row this device wrote, the origin sequence is the row's sequence. */
    @Query("UPDATE change_log SET originSequence = sequence WHERE sequence = :sequence")
    suspend fun markOwnOrigin(sequence: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertParked(row: SyncParkedEntity): Long
    @Query("SELECT * FROM sync_parked ORDER BY lamport ASC, originDeviceId ASC, originSequence ASC") suspend fun parkedChanges(): List<SyncParkedEntity>
    @Query("DELETE FROM sync_parked WHERE originDeviceId = :originDeviceId AND originSequence = :originSequence")
    suspend fun deleteParked(originDeviceId: String, originSequence: Long)
    @Query("UPDATE sync_parked SET attempts = attempts + 1, reason = :reason WHERE originDeviceId = :originDeviceId AND originSequence = :originSequence")
    suspend fun bumpParkedAttempts(originDeviceId: String, originSequence: Long, reason: String)
    @Query("SELECT value FROM app_meta WHERE `key` = :key") suspend fun meta(key: String): String?
    /** The highest lamport in the change log, or null where it is empty. One of the floors the sync clock is seeded from. */
    @Query("SELECT MAX(lamport) FROM change_log") suspend fun maxChangeLogLamport(): Long?
    @Query("SELECT MAX(lamport) FROM sync_parked") suspend fun maxParkedLamport(): Long?
    /** The highest row version (`hlc`) over every audited table, or null where there are no rows. */
    @Query(
        "SELECT MAX(v) FROM (" +
            "SELECT MAX(hlc) AS v FROM people UNION ALL SELECT MAX(hlc) AS v FROM allergies UNION ALL SELECT MAX(hlc) AS v FROM conditions" +
            " UNION ALL SELECT MAX(hlc) AS v FROM health_events UNION ALL SELECT MAX(hlc) AS v FROM documents UNION ALL SELECT MAX(hlc) AS v FROM document_pages" +
            " UNION ALL SELECT MAX(hlc) AS v FROM extractions UNION ALL SELECT MAX(hlc) AS v FROM doctors UNION ALL SELECT MAX(hlc) AS v FROM facilities" +
            " UNION ALL SELECT MAX(hlc) AS v FROM visits UNION ALL SELECT MAX(hlc) AS v FROM appointments UNION ALL SELECT MAX(hlc) AS v FROM medical_orders" +
            " UNION ALL SELECT MAX(hlc) AS v FROM standing_orders UNION ALL SELECT MAX(hlc) AS v FROM lab_test_aliases" +
            " UNION ALL SELECT MAX(hlc) AS v FROM lab_reports UNION ALL SELECT MAX(hlc) AS v FROM lab_results UNION ALL SELECT MAX(hlc) AS v FROM medicines" +
            " UNION ALL SELECT MAX(hlc) AS v FROM prescriptions UNION ALL SELECT MAX(hlc) AS v FROM prescription_items" +
            " UNION ALL SELECT MAX(hlc) AS v FROM medication_plans UNION ALL SELECT MAX(hlc) AS v FROM inventory_items UNION ALL SELECT MAX(hlc) AS v FROM vitals" +
            " UNION ALL SELECT MAX(hlc) AS v FROM symptoms UNION ALL SELECT MAX(hlc) AS v FROM medication_side_effects" +
            " UNION ALL SELECT MAX(hlc) AS v FROM fever_episodes UNION ALL SELECT MAX(hlc) AS v FROM fever_readings" +
            " UNION ALL SELECT MAX(hlc) AS v FROM immunizations UNION ALL SELECT MAX(hlc) AS v FROM bills UNION ALL SELECT MAX(hlc) AS v FROM bill_line_items" +
            " UNION ALL SELECT MAX(hlc) AS v FROM emergency_cards UNION ALL SELECT MAX(hlc) AS v FROM emergency_contacts" +
            " UNION ALL SELECT MAX(hlc) AS v FROM reminders" +
            ")",
    )
    suspend fun maxRowVersion(): Long?

    @Query("SELECT * FROM documents WHERE id = :id AND deletedAt IS NULL") suspend fun document(id: String): DocumentEntity?
    @Query("SELECT * FROM document_pages WHERE documentId = :documentId AND deletedAt IS NULL ORDER BY pageIndex") suspend fun documentPages(documentId: String): List<DocumentPageEntity>
    @Query("SELECT * FROM document_pages WHERE deletedAt IS NULL ORDER BY documentId, pageIndex") suspend fun allDocumentPages(): List<DocumentPageEntity>
    @Query("SELECT * FROM documents WHERE contentHash = :hash AND deletedAt IS NULL ORDER BY createdAt LIMIT 1") suspend fun documentByHash(hash: String): DocumentEntity?
    @Query("SELECT * FROM documents WHERE deletedAt IS NULL AND driveState IN ('PENDING', 'INBOX') ORDER BY createdAt LIMIT :limit") suspend fun documentsPendingDriveUpload(limit: Int): List<DocumentEntity>
    // 21 = length of 'Family Health/_Trash/'. substr, not LIKE, because "_" is a LIKE wildcard.
    @Query("SELECT * FROM documents WHERE deletedAt IS NOT NULL AND (drivePath IS NULL OR substr(drivePath, 1, 21) <> 'Family Health/_Trash/') ORDER BY createdAt LIMIT :limit") suspend fun deletedDocumentsAwaitingDriveTrash(limit: Int): List<DocumentEntity>
    @Query("SELECT * FROM extractions WHERE id = :id AND deletedAt IS NULL") suspend fun extraction(id: String): ExtractionEntity?
    @Query("SELECT * FROM extractions WHERE documentId = :documentId AND status = 'DRAFT' AND deletedAt IS NULL ORDER BY runAt DESC LIMIT 1") suspend fun draftExtraction(documentId: String): ExtractionEntity?
    @Query("SELECT * FROM people WHERE id = :id AND deletedAt IS NULL") suspend fun person(id: String): PersonEntity?
    @Query("SELECT * FROM allergies WHERE id = :id AND deletedAt IS NULL") suspend fun allergy(id: String): AllergyEntity?
    @Query("SELECT * FROM conditions WHERE id = :id AND deletedAt IS NULL") suspend fun condition(id: String): ConditionEntity?
    @Query("SELECT * FROM health_events WHERE id = :id AND deletedAt IS NULL") suspend fun healthEvent(id: String): HealthEventEntity?
    @Query("SELECT (SELECT COUNT(*) FROM documents WHERE episodeId = :eventId AND deletedAt IS NULL) + (SELECT COUNT(*) FROM visits WHERE episodeId = :eventId AND deletedAt IS NULL) + (SELECT COUNT(*) FROM bills WHERE episodeId = :eventId AND deletedAt IS NULL) + (SELECT COUNT(*) FROM health_events WHERE deletedAt IS NULL AND (relatedEventId = :eventId OR (id = :eventId AND relatedEventId IS NOT NULL)))") suspend fun healthEventReferenceCount(eventId: String): Int
    @Query("SELECT * FROM medication_plans WHERE id = :id AND deletedAt IS NULL") suspend fun medicationPlan(id: String): MedicationPlanEntity?
    @Query("SELECT * FROM medicines WHERE id = :id AND deletedAt IS NULL") suspend fun medicine(id: String): MedicineEntity?
    @Query("SELECT p.* FROM medication_plans p WHERE p.personId = :personId AND p.active = 1 AND p.deletedAt IS NULL AND (p.endDate IS NULL OR p.endDate >= :today) AND p.id != :excludeId AND (p.medicineId = :medicineId OR LOWER((SELECT salt FROM medicines WHERE id = p.medicineId)) = LOWER((SELECT salt FROM medicines WHERE id = :medicineId))) LIMIT 1")
    suspend fun activePlanForMedicineOrSalt(personId: String, medicineId: String, excludeId: String, today: String): MedicationPlanEntity?
    @Query("SELECT * FROM appointments WHERE id = :id AND deletedAt IS NULL") suspend fun appointment(id: String): AppointmentEntity?
    @Query("SELECT * FROM medical_orders WHERE id = :id AND deletedAt IS NULL") suspend fun order(id: String): MedicalOrderEntity?
    @Query("SELECT * FROM standing_orders WHERE id = :id AND deletedAt IS NULL") suspend fun standingOrder(id: String): StandingOrderEntity?
    @Query("SELECT * FROM visits WHERE id = :id AND deletedAt IS NULL") suspend fun visit(id: String): VisitEntity?
    @Query("SELECT * FROM bills WHERE id = :id AND deletedAt IS NULL") suspend fun bill(id: String): BillEntity?
    @Query("SELECT * FROM inventory_items WHERE id = :id AND deletedAt IS NULL") suspend fun inventoryItem(id: String): InventoryItemEntity?
    @Query("SELECT * FROM inventory_items WHERE planId = :planId AND deletedAt IS NULL ORDER BY updatedAt DESC LIMIT 1") suspend fun inventoryForPlan(planId: String): InventoryItemEntity?
    @Query("SELECT * FROM fever_episodes WHERE id = :id AND deletedAt IS NULL") suspend fun feverEpisode(id: String): FeverEpisodeEntity?
    @Query("SELECT * FROM dose_events WHERE idempotencyKey = :key LIMIT 1") suspend fun doseEventByKey(key: String): DoseEventEntity?
    @Query("SELECT * FROM dose_events WHERE terminalSlotKey = :slotKey LIMIT 1") suspend fun terminalDoseEvent(slotKey: String): DoseEventEntity?
    @Query("SELECT * FROM dose_events WHERE id = :id LIMIT 1") suspend fun doseEvent(id: String): DoseEventEntity?
    @Query("DELETE FROM dose_events WHERE id = :id") suspend fun deleteDoseEvent(id: String)
    // Key election (DoseSlotKeys): who holds a key is stored, and is rewritten without logging; every phone derives the same holder.
    @Query("UPDATE dose_events SET idempotencyKey = :key WHERE id = :id") suspend fun setDoseIdempotencyKey(id: String, key: String)
    @Query("UPDATE dose_events SET terminalSlotKey = :slotKey WHERE id = :id") suspend fun setDoseTerminalSlotKey(id: String, slotKey: String?)
    @Query("SELECT * FROM dose_events WHERE idempotencyKey LIKE :pattern ESCAPE '\\'") suspend fun doseEventsWithKeyLike(pattern: String): List<DoseEventEntity>
    /** The taken or skipped events of a scheduled slot, whichever of them holds the terminal slot key. */
    @Query("SELECT * FROM dose_events WHERE planId = :planId AND scheduledAt = :scheduledAt AND action != 'SNOOZED'") suspend fun terminalDoseCandidates(planId: String, scheduledAt: Long): List<DoseEventEntity>
    /** When a dose row was first written on [deviceId]. `loggedAt` is the time the dose happened, which may be earlier. */
    @Query("SELECT at FROM change_log WHERE entityType = 'DoseEvent' AND entityId = :id AND operation = 'UPSERT' AND deviceId = :deviceId ORDER BY sequence ASC LIMIT 1")
    suspend fun doseEventWrittenAt(id: String, deviceId: String): Long?
    /** Undo tombstone: an undone dose leaves a DELETE row in the change log (own or imported), which is kept for good. */
    @Query("SELECT COUNT(*) FROM change_log WHERE entityType = 'DoseEvent' AND entityId = :id AND operation = 'DELETE'")
    suspend fun doseUndoCount(id: String): Int
    @Query("SELECT COUNT(*) FROM dose_events WHERE planId = :planId AND scheduledAt = :scheduledAt AND action = 'SNOOZED'") suspend fun snoozeEventCount(planId: String, scheduledAt: Long): Int
    @Query("SELECT * FROM inventory_events WHERE doseEventId = :doseEventId LIMIT 1") suspend fun inventoryEventForDose(doseEventId: String): InventoryEventEntity?
    @Query("SELECT * FROM inventory_events WHERE id = :id LIMIT 1") suspend fun inventoryEvent(id: String): InventoryEventEntity?
    // By-id forms of the whole-table scans the applier used for these types (same rows: live ones, no limit). A checkpoint restore
    // applies every row of a vault, and a scan per row would read each table once for every row in it.
    @Query("SELECT * FROM lab_reports WHERE id = :id AND deletedAt IS NULL") suspend fun labReport(id: String): LabReportEntity?
    @Query("SELECT * FROM lab_results WHERE id = :id AND deletedAt IS NULL") suspend fun labResult(id: String): LabResultEntity?
    @Query("SELECT * FROM prescriptions WHERE id = :id AND deletedAt IS NULL") suspend fun prescription(id: String): PrescriptionEntity?
    @Query("SELECT * FROM prescription_items WHERE id = :id AND deletedAt IS NULL") suspend fun prescriptionItem(id: String): PrescriptionItemEntity?
    @Query("SELECT * FROM bill_line_items WHERE id = :id AND deletedAt IS NULL") suspend fun billLineItem(id: String): BillLineItemEntity?
    @Query("SELECT * FROM reminders WHERE id = :id AND deletedAt IS NULL") suspend fun reminder(id: String): ReminderEntity?
    @Query("SELECT * FROM reminders WHERE deletedAt IS NULL AND state IN ('SCHEDULED', 'SNOOZED') AND fireAt >= :fromInclusive AND fireAt < :toExclusive ORDER BY fireAt") suspend fun remindersInRange(fromInclusive: Long, toExclusive: Long): List<ReminderEntity>
    @Query("DELETE FROM reminders WHERE kind = :kind AND refId = :refId AND state = 'SCHEDULED'") suspend fun deleteScheduledReminders(kind: String, refId: String)
    /** SCHEDULED rows that carry a real version (an undo reopened them), which a regeneration must not lose. */
    @Query("SELECT * FROM reminders WHERE kind = :kind AND refId = :refId AND state = 'SCHEDULED' AND hlc > 0") suspend fun versionedScheduledReminders(kind: String, refId: String): List<ReminderEntity>
    @Query("SELECT * FROM reminders WHERE refId = :refId AND kind IN ('ORDER_BOOK', 'ORDER_FASTING', 'ORDER_PENDING', 'VISIT_TOMORROW') AND state IN ('SCHEDULED', 'SNOOZED') AND deletedAt IS NULL") suspend fun activeAppointmentReminders(refId: String): List<ReminderEntity>
    @Query("SELECT * FROM reminders WHERE refId = :planId AND kind = 'DOSE' AND state IN ('SCHEDULED', 'FIRED', 'SNOOZED') AND deletedAt IS NULL") suspend fun activeDoseReminders(planId: String): List<ReminderEntity>
    @Query("SELECT * FROM emergency_cards WHERE deletedAt IS NULL") suspend fun emergencyCards(): List<EmergencyCardEntity>
    @Query("SELECT * FROM emergency_cards WHERE personId = :personId AND deletedAt IS NULL LIMIT 1") suspend fun emergencyCard(personId: String): EmergencyCardEntity?
    @Query("SELECT * FROM emergency_contacts WHERE deletedAt IS NULL ORDER BY personId, sortOrder, name") suspend fun emergencyContacts(): List<EmergencyContactEntity>
    @Query("SELECT * FROM emergency_contacts WHERE id = :id AND deletedAt IS NULL") suspend fun emergencyContact(id: String): EmergencyContactEntity?

    // Sync only: per-id lookups that also return soft-deleted rows. The merge compares an incoming change against the
    // local row's audit, and a soft-deleted row carries the delete (deletedAt, updatedAt, updatedBy). The live-only
    // getters above would hide it, so an out-of-order UPSERT could resurrect a deleted record. One entry per type
    // the repository soft-deletes, plus DocumentPage (the applier looks a page up by id).
    @Query("SELECT * FROM people WHERE id = :id LIMIT 1") suspend fun personIncludingDeleted(id: String): PersonEntity?
    @Query("SELECT * FROM allergies WHERE id = :id LIMIT 1") suspend fun allergyIncludingDeleted(id: String): AllergyEntity?
    @Query("SELECT * FROM conditions WHERE id = :id LIMIT 1") suspend fun conditionIncludingDeleted(id: String): ConditionEntity?
    @Query("SELECT * FROM health_events WHERE id = :id LIMIT 1") suspend fun healthEventIncludingDeleted(id: String): HealthEventEntity?
    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1") suspend fun documentIncludingDeleted(id: String): DocumentEntity?
    @Query("SELECT * FROM document_pages WHERE id = :id LIMIT 1") suspend fun documentPageIncludingDeleted(id: String): DocumentPageEntity?
    @Query("SELECT * FROM extractions WHERE id = :id LIMIT 1") suspend fun extractionIncludingDeleted(id: String): ExtractionEntity?
    @Query("SELECT * FROM doctors WHERE id = :id LIMIT 1") suspend fun doctorIncludingDeleted(id: String): DoctorEntity?
    @Query("SELECT * FROM facilities WHERE id = :id LIMIT 1") suspend fun facilityIncludingDeleted(id: String): FacilityEntity?
    @Query("SELECT * FROM lab_test_aliases WHERE id = :id LIMIT 1") suspend fun labTestAliasIncludingDeleted(id: String): LabTestAliasEntity?
    @Query("SELECT * FROM emergency_contacts WHERE id = :id LIMIT 1") suspend fun emergencyContactIncludingDeleted(id: String): EmergencyContactEntity?
    // The capped lists (vitals, symptoms, side effects, fever readings: LIMIT 500/1000, live rows only) must never stand in
    // for a lookup: a row past the cap looked missing, so an older remote version could overwrite a newer local one.
    @Query("SELECT * FROM vitals WHERE id = :id LIMIT 1") suspend fun vitalIncludingDeleted(id: String): VitalEntity?
    @Query("SELECT * FROM symptoms WHERE id = :id LIMIT 1") suspend fun symptomIncludingDeleted(id: String): SymptomEntity?
    @Query("SELECT * FROM medication_side_effects WHERE id = :id LIMIT 1") suspend fun medicationSideEffectIncludingDeleted(id: String): MedicationSideEffectEntity?
    @Query("SELECT * FROM fever_readings WHERE id = :id LIMIT 1") suspend fun feverReadingIncludingDeleted(id: String): FeverReadingEntity?

    // Checkpoint reads (sync only): every row of a synced table, soft-deleted ones included, one keyset page at a time so a
    // checkpoint never holds a whole table of entities at once. `after` is the last key of the previous page ("" for the first).
    @Query("SELECT * FROM people WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pagePeople(after: String, limit: Int): List<PersonEntity>
    @Query("SELECT * FROM allergies WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageAllergies(after: String, limit: Int): List<AllergyEntity>
    @Query("SELECT * FROM conditions WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageConditions(after: String, limit: Int): List<ConditionEntity>
    @Query("SELECT * FROM health_events WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageHealthEvents(after: String, limit: Int): List<HealthEventEntity>
    @Query("SELECT * FROM documents WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageDocuments(after: String, limit: Int): List<DocumentEntity>
    @Query("SELECT * FROM document_pages WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageDocumentPages(after: String, limit: Int): List<DocumentPageEntity>
    @Query("SELECT * FROM extractions WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageExtractions(after: String, limit: Int): List<ExtractionEntity>
    @Query("SELECT * FROM doctors WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageDoctors(after: String, limit: Int): List<DoctorEntity>
    @Query("SELECT * FROM facilities WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageFacilities(after: String, limit: Int): List<FacilityEntity>
    @Query("SELECT * FROM visits WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageVisits(after: String, limit: Int): List<VisitEntity>
    @Query("SELECT * FROM appointments WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageAppointments(after: String, limit: Int): List<AppointmentEntity>
    @Query("SELECT * FROM medical_orders WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageOrders(after: String, limit: Int): List<MedicalOrderEntity>
    @Query("SELECT * FROM standing_orders WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageStandingOrders(after: String, limit: Int): List<StandingOrderEntity>
    @Query("SELECT * FROM lab_test_aliases WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageLabTestAliases(after: String, limit: Int): List<LabTestAliasEntity>
    @Query("SELECT * FROM lab_test_custom WHERE code > :after ORDER BY code LIMIT :limit") suspend fun pageLabCustomTests(after: String, limit: Int): List<LabCustomTestEntity>
    @Query("SELECT * FROM medicine_catalog_custom WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageMedicineCatalogCustom(after: String, limit: Int): List<MedicineCatalogEntity>
    @Query("SELECT * FROM lab_reports WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageLabReports(after: String, limit: Int): List<LabReportEntity>
    @Query("SELECT * FROM lab_results WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageLabResults(after: String, limit: Int): List<LabResultEntity>
    @Query("SELECT * FROM medicines WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageMedicines(after: String, limit: Int): List<MedicineEntity>
    @Query("SELECT * FROM prescriptions WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pagePrescriptions(after: String, limit: Int): List<PrescriptionEntity>
    @Query("SELECT * FROM prescription_items WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pagePrescriptionItems(after: String, limit: Int): List<PrescriptionItemEntity>
    @Query("SELECT * FROM medication_plans WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageMedicationPlans(after: String, limit: Int): List<MedicationPlanEntity>
    @Query("SELECT * FROM inventory_items WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageInventoryItems(after: String, limit: Int): List<InventoryItemEntity>
    @Query("SELECT * FROM vitals WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageVitals(after: String, limit: Int): List<VitalEntity>
    @Query("SELECT * FROM symptoms WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageSymptoms(after: String, limit: Int): List<SymptomEntity>
    @Query("SELECT * FROM medication_side_effects WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageMedicationSideEffects(after: String, limit: Int): List<MedicationSideEffectEntity>
    @Query("SELECT * FROM fever_episodes WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageFeverEpisodes(after: String, limit: Int): List<FeverEpisodeEntity>
    @Query("SELECT * FROM fever_readings WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageFeverReadings(after: String, limit: Int): List<FeverReadingEntity>
    @Query("SELECT * FROM immunizations WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageImmunizations(after: String, limit: Int): List<ImmunizationEntity>
    @Query("SELECT * FROM bills WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageBills(after: String, limit: Int): List<BillEntity>
    @Query("SELECT * FROM bill_line_items WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageBillLineItems(after: String, limit: Int): List<BillLineItemEntity>
    @Query("SELECT * FROM emergency_cards WHERE personId > :after ORDER BY personId LIMIT :limit") suspend fun pageEmergencyCards(after: String, limit: Int): List<EmergencyCardEntity>
    @Query("SELECT * FROM emergency_contacts WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageEmergencyContacts(after: String, limit: Int): List<EmergencyContactEntity>
    @Query("SELECT * FROM reminders WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageReminders(after: String, limit: Int): List<ReminderEntity>
    @Query("SELECT * FROM dose_events WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageDoseEvents(after: String, limit: Int): List<DoseEventEntity>
    @Query("SELECT * FROM inventory_events WHERE id > :after ORDER BY id LIMIT :limit") suspend fun pageInventoryEvents(after: String, limit: Int): List<InventoryEventEntity>
    /** The version stamps of the newest logged UPSERT of each of [entityIds]: what an append-only event carries into a checkpoint. */
    @Query("SELECT entityId, deviceId, deviceDisplayName, lamport, `at` FROM change_log WHERE entityType = :entityType AND operation = 'UPSERT' AND entityId IN (:entityIds) ORDER BY sequence ASC")
    suspend fun upsertStamps(entityType: String, entityIds: List<String>): List<ChangeStamp>
    /** Every undo tombstone (own and imported), oldest first. */
    @Query("SELECT * FROM change_log WHERE entityType = 'DoseEvent' AND operation = 'DELETE' ORDER BY sequence ASC")
    suspend fun doseUndoTombstones(): List<ChangeLogEntity>
    /** The highest origin sequence among rows this device wrote (a row without one is its own origin, so its own sequence counts). */
    @Query("SELECT COALESCE(MAX(COALESCE(originSequence, sequence)), 0) FROM change_log WHERE deviceId = :deviceId")
    suspend fun maxOriginSequence(deviceId: String): Long
    @Query("SELECT COUNT(*) FROM change_log WHERE entityType = :entityType AND entityId = :entityId")
    suspend fun changeCountForEntity(entityType: String, entityId: String): Int
    /** Every row, soft-deleted ones included, that points at a person through a `personId` column. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM allergies WHERE personId = :personId) + (SELECT COUNT(*) FROM conditions WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM health_events WHERE personId = :personId) + (SELECT COUNT(*) FROM documents WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM visits WHERE personId = :personId) + (SELECT COUNT(*) FROM appointments WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM medical_orders WHERE personId = :personId) + (SELECT COUNT(*) FROM standing_orders WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM lab_reports WHERE personId = :personId) + (SELECT COUNT(*) FROM lab_results WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM prescriptions WHERE personId = :personId) + (SELECT COUNT(*) FROM medication_plans WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM dose_events WHERE personId = :personId) + (SELECT COUNT(*) FROM inventory_items WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM vitals WHERE personId = :personId) + (SELECT COUNT(*) FROM symptoms WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM medication_side_effects WHERE personId = :personId) + (SELECT COUNT(*) FROM fever_episodes WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM fever_readings WHERE personId = :personId) + (SELECT COUNT(*) FROM immunizations WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM bills WHERE personId = :personId) + (SELECT COUNT(*) FROM emergency_cards WHERE personId = :personId)" +
            " + (SELECT COUNT(*) FROM emergency_contacts WHERE personId = :personId) + (SELECT COUNT(*) FROM reminders WHERE personId = :personId)",
    )
    suspend fun rowsReferencingPerson(personId: String): Int
    /** Every person row, soft-deleted ones included. */
    @Query("SELECT * FROM people") suspend fun allPeopleRows(): List<PersonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPeople(rows: List<PersonEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPerson(row: PersonEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAllergy(row: AllergyEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCondition(row: ConditionEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putHealthEvent(row: HealthEventEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDocument(row: DocumentEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDocumentPages(rows: List<DocumentPageEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDocumentPage(row: DocumentPageEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putExtraction(row: ExtractionEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDoctor(row: DoctorEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFacility(row: FacilityEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putVisit(row: VisitEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAppointment(row: AppointmentEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putOrders(rows: List<MedicalOrderEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putOrder(row: MedicalOrderEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putLabCatalog(rows: List<LabTestEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putLabTestAlias(row: LabTestAliasEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putLabCustomTest(row: LabCustomTestEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMedicineCatalogCustom(row: MedicineCatalogEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putLabReport(row: LabReportEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putLabResults(rows: List<LabResultEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMedicine(row: MedicineEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPrescription(row: PrescriptionEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPrescriptionItems(rows: List<PrescriptionItemEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMedicationPlan(row: MedicationPlanEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putInventory(row: InventoryItemEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertDoseEvent(row: DoseEventEntity): Long
    @Query("SELECT * FROM inventory_events ORDER BY at DESC") suspend fun inventoryEvents(): List<InventoryEventEntity>
    /** The raw sum of an item's event deltas (0 with no events), the part of the stock that is computed, not copied. */
    @Query("SELECT COALESCE(SUM(delta), 0.0) FROM inventory_events WHERE inventoryItemId = :itemId") suspend fun inventoryEventSum(itemId: String): Double
    /** Writes only the derived count: the row's audit and version stay as the last real edit left them. */
    @Query("UPDATE inventory_items SET quantityOnHand = :quantity WHERE id = :itemId") suspend fun setInventoryQuantity(itemId: String, quantity: Double)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putInventoryEvent(row: InventoryEventEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putVital(row: VitalEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSymptom(row: SymptomEntity)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun putMedicationSideEffect(row: MedicationSideEffectEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFeverEpisode(row: FeverEpisodeEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putFeverReading(row: FeverReadingEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putImmunization(row: ImmunizationEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putStandingOrder(row: StandingOrderEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBill(row: BillEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBillLineItems(rows: List<BillLineItemEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putReminder(row: ReminderEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putEmergencyCard(row: EmergencyCardEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putEmergencyContact(row: EmergencyContactEntity)
    @Insert suspend fun appendChange(row: ChangeLogEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMeta(row: AppMetaEntity)
}

/** What the change log holds about one logged change: its writer, clock and time. */
data class ChangeStamp(val entityId: String, val deviceId: String, val deviceDisplayName: String, val lamport: Long, val at: Long)

/**
 * Restores the stock invariant for one item: `quantityOnHand = openingBalance + sum(events)`, the raw sum (it can go
 * below zero; the UI clamps it for display). Call it inside the transaction that wrote an event, an opening balance or a
 * synced item. Returns the stored row, or null where the item does not exist (here yet).
 */
internal suspend fun HealthDao.recomputeInventoryQuantity(itemId: String): InventoryItemEntity? {
    val item = inventoryItem(itemId) ?: return null
    val quantity = item.openingBalance + inventoryEventSum(itemId)
    if (quantity == item.quantityOnHand) return item
    setInventoryQuantity(itemId, quantity)
    return item.copy(quantityOnHand = quantity)
}
