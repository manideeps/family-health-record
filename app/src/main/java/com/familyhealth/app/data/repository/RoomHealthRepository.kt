package com.familyhealth.app.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.familyhealth.app.data.local.*
import com.familyhealth.app.domain.logic.AppointmentReminders
import com.familyhealth.app.domain.logic.OrderFulfilment
import com.familyhealth.app.domain.logic.OrderFulfilmentContext
import com.familyhealth.app.domain.logic.BillClaimRules
import com.familyhealth.app.domain.logic.BillFacilityRules
import com.familyhealth.app.domain.logic.ClinicalProfileRules
import com.familyhealth.app.domain.logic.HistoryRestoreResult
import com.familyhealth.app.domain.logic.HistoryRestoreRules
import com.familyhealth.app.domain.logic.PersonRules
import com.familyhealth.app.domain.logic.LabPanelSuggestions
import com.familyhealth.app.domain.logic.DirectoryEntryRules
import com.familyhealth.app.domain.logic.DoctorDefaults
import com.familyhealth.app.domain.logic.Coverage
import com.familyhealth.app.domain.logic.DeleteEverythingRules
import com.familyhealth.app.domain.logic.DocumentMetadataRules
import com.familyhealth.app.domain.logic.EmergencyCardRules
import com.familyhealth.app.domain.logic.DocumentPageRules
import com.familyhealth.app.domain.logic.DocumentSearchRules
import com.familyhealth.app.domain.logic.NearDuplicateRules
import com.familyhealth.app.domain.logic.EventCaptureDateRules
import com.familyhealth.app.domain.logic.HealthEventFollowUpRules
import com.familyhealth.app.domain.logic.HealthEventRelationRules
import com.familyhealth.app.domain.logic.ImmunizationRules
import com.familyhealth.app.domain.logic.IapSchedule
import com.familyhealth.app.domain.logic.IapScheduleVerification
import com.familyhealth.app.domain.logic.Das28FeatureFlag
import com.familyhealth.app.domain.logic.VaccineKey
import com.familyhealth.app.domain.logic.StockReminders
import com.familyhealth.app.domain.logic.ReminderNotificationActions
import com.familyhealth.app.domain.logic.VaccineReminders
import com.familyhealth.app.domain.logic.VitalRules
import com.familyhealth.app.domain.logic.LabAliasRules
import com.familyhealth.app.domain.logic.LabAliasResolver
import com.familyhealth.app.domain.logic.LabCustomTestRules
import com.familyhealth.app.domain.logic.MedicineCatalogRules
import com.familyhealth.app.domain.logic.LabCalculations
import com.familyhealth.app.domain.logic.LabRangeNotices
import com.familyhealth.app.domain.logic.MedicationSchedule
import com.familyhealth.app.domain.logic.InhalerReconciliation
import com.familyhealth.app.domain.logic.PlanRepairRules
import com.familyhealth.app.domain.logic.PlanRevisionRules
import com.familyhealth.app.domain.logic.SymptomDiaryRules
import com.familyhealth.app.domain.logic.RefillBillLinking
import com.familyhealth.app.domain.logic.ReminderPersonPreferences
import com.familyhealth.app.domain.logic.ReminderDraft
import com.familyhealth.app.domain.logic.SideEffectRules
import com.familyhealth.app.domain.logic.MonitoringStandingOrders
import com.familyhealth.app.domain.logic.StandingOrderFulfilment
import com.familyhealth.app.domain.logic.StandingOrderReminders
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.*
import com.familyhealth.app.platform.DemoSeedData
import com.familyhealth.app.platform.IapScheduleLoader
import com.familyhealth.app.platform.MonitoringScheduleLoader
import com.familyhealth.app.platform.Das28FeatureFlagStore
import com.familyhealth.app.platform.LargeTextPreferencesStore
import com.familyhealth.app.platform.IapScheduleVerificationStore
import com.familyhealth.app.platform.LabRangeNoticeStore
import com.familyhealth.app.platform.ReminderPersonPreferencesStore
import com.familyhealth.app.data.sync.ChangeLogApplier
import com.familyhealth.app.data.sync.DerivedReminders
import com.familyhealth.app.data.sync.DocumentLocalFiles
import com.familyhealth.app.data.sync.DocumentSearchSync
import com.familyhealth.app.data.sync.DoseEventElection
import com.familyhealth.app.integration.documents.DocumentLocalPathStore
import com.familyhealth.app.data.sync.DoseReminderCompletion
import com.familyhealth.app.data.sync.ApplyOutcome
import com.familyhealth.app.data.sync.SyncClock
import com.familyhealth.app.data.sync.SyncStateStore
import com.familyhealth.app.data.sync.isDeviceLocalType
import com.familyhealth.app.domain.sync.SyncCompatibility
import com.familyhealth.app.domain.sync.ChangeLogMerger
import com.familyhealth.app.domain.sync.MergeDecision
import com.familyhealth.app.domain.sync.SyncBundle
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncExportSummary
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.domain.sync.SyncImportSummary
import com.familyhealth.app.integration.documents.DocumentPageCompositor
import com.familyhealth.app.integration.documents.DocumentSearchIndex
import com.familyhealth.app.integration.drive.DriveRestClient
import com.familyhealth.app.integration.drive.DriveWipeService
import com.familyhealth.app.integration.drive.KeystoreDriveTokenProvider
import com.familyhealth.app.integration.export.PersonCsvOnConfirm
import com.familyhealth.app.platform.LocalDataWiper
import com.familyhealth.app.integration.sync.ChangeLogSyncCodec
import com.familyhealth.app.integration.sync.checkpoint.CheckpointBuilder
import com.familyhealth.app.integration.sync.checkpoint.CheckpointRestorePlan
import com.familyhealth.app.integration.sync.checkpoint.CheckpointRestoreSummary
import com.familyhealth.app.integration.sync.checkpoint.SyncCheckpoint
import com.familyhealth.app.data.sync.RepositoryCheckpointSource
import com.familyhealth.app.data.sync.StarterPeople
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.WeakHashMap

class RoomHealthRepository(
    private val context: Context,
    private val database: HealthDatabase,
    private val deviceId: String,
    private val deviceDisplayName: String,
    private val labRangeNoticeStore: LabRangeNoticeStore = LabRangeNoticeStore(context),
    private val iapScheduleVerificationStore: IapScheduleVerificationStore = IapScheduleVerificationStore(context),
    private val reminderPersonPreferencesStore: ReminderPersonPreferencesStore = ReminderPersonPreferencesStore(context),
    private val das28FeatureFlagStore: Das28FeatureFlagStore = Das28FeatureFlagStore(context),
    private val largeTextPreferencesStore: LargeTextPreferencesStore = LargeTextPreferencesStore(context),
    private val syncStateStore: SyncStateStore = SyncStateStore(context),
    private val syncCodec: ChangeLogSyncCodec = ChangeLogSyncCodec(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: Clock = Clock.systemUTC(),
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : HealthRepository, IntegrationRepository {
    private val dao = database.healthDao()
    private val pageCompositor by lazy { DocumentPageCompositor(context.filesDir) }

    /**
     * The hybrid logical clock behind every row version and change lamport. It starts at the wall clock and is seeded from
     * persisted state by [ensureClockSeeded] (called by [initialize], imports and parked retries).
     */
    private val syncClock = SyncClock(clock.millis())
    @Volatile private var clockSeeded = false

    init {
        IapScheduleLoader.installFromAssets(context)
        MonitoringScheduleLoader.installFromAssets(context)
    }

    override val healthState: Flow<HealthState> = dao.observeRevision().map { loadState() }

    override suspend fun initialize() = withContext(ioDispatcher) {
        ensureClockSeeded()
        // Recorded once, before this launch writes anything: every lamport at or below it was logged by a build that still
        // logged derived SCHEDULED reminders (see [isLegacyDerivedScheduled]).
        if (dao.meta(DERIVED_REMINDER_LOG_SINCE) == null) dao.putMeta(AppMetaEntity(DERIVED_REMINDER_LOG_SINCE, syncClock.current().toString()))
        // Rows written before database v21 have no origin sequence. Idempotent: it only fills rows still empty.
        dao.backfillOwnOriginSequence(deviceId)
        database.withTransaction {
            if (dao.personCount() == 0) {
                val now = clock.millis()
                val people = DemoSeedData.blankStarterPeople(now, deviceId, deviceDisplayName) { idGenerator() }
                    .map { it.copy(audit = writtenAudit(it.audit)) }
                dao.putPeople(people.map(Person::entity))
                people.forEach { appendChange("Person", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
                dao.putMeta(AppMetaEntity(SELECTED_PERSON, ""))
            }
            if (dao.labCatalog().isEmpty()) dao.putLabCatalog(ReferenceSeeds.labCatalog())
            repairReplacedPlanFlags()
            convergeInventoryOpeningBalances()
        }
    }

    /**
     * One-time, after the upgrade that made stock an opening balance plus events. Each phone worked its opening balance out
     * from its own count, and phones whose counts had drifted apart got different ones. Logging every item once, with a
     * fresh version, lets the later upgrader's balance win on every phone, so they end on one count. The flag keeps it
     * from running again; a vault with no items just sets it.
     */
    private suspend fun convergeInventoryOpeningBalances() {
        if (dao.meta(INVENTORY_OPENING) == "1") return
        dao.putMeta(AppMetaEntity(INVENTORY_OPENING, "1"))
        dao.inventory().forEach { row ->
            val item = requireNotNull(dao.recomputeInventoryQuantity(row.id)).domain().let { it.copy(audit = writtenAudit(it.audit)) }
            dao.putInventory(item.entity())
            appendChange("InventoryItem", item.id, "UPSERT", item.asJson(), item.audit.hlc)
        }
    }

    /** Idempotent fix for `active` flags written inverted by the pre-a3b8db1 replacement bug. */
    /**
     * One-time repair of rows written while `endReplacedPlan` inverted `active` (fixed 2026-11-02). It runs
     * once per vault: later, a user stopping a plan the day before its future replacement starts looks
     * like the damaged pattern and must not be re-activated. Expired plans no longer block new ones because
     * `activePlanForMedicineOrSalt` is date-aware, so no recurring repair is needed.
     */
    private suspend fun repairReplacedPlanFlags() {
        if (dao.meta(PLAN_FLAG_REPAIR) == "1") return
        dao.putMeta(AppMetaEntity(PLAN_FLAG_REPAIR, "1"))
        val plans = dao.medicationPlans().map(MedicationPlanEntity::domain)
        PlanRepairRules.repairs(plans, today()).forEach { repair ->
            val plan = plans.first { it.id == repair.planId }
            val fixed = plan.copy(active = repair.active, audit = writtenAudit(plan.audit))
            dao.putMedicationPlan(fixed.entity())
            if (!repair.active) dismissDoseReminders(fixed.id)
            appendChange("MedicationPlan", fixed.id, "UPSERT", fixed.asJson(), fixed.audit.hlc)
        }
    }

    override suspend fun selectPerson(personId: EntityId?) = mutate("AppMeta", SELECTED_PERSON, "UPSERT", "{\"selectedPersonId\":${personId?.let { "\"$it\"" } ?: "null"}}", nextTick()) {
        if (personId != null) requireNotNull(dao.person(personId)) { "Unknown person $personId" }
        dao.putMeta(AppMetaEntity(SELECTED_PERSON, personId.orEmpty()))
    }

    override suspend fun rememberScopedPerson(personId: EntityId) {
        database.withTransaction {
            if (dao.person(personId) == null || dao.meta(LAST_SCOPED_PERSON) == personId) return@withTransaction
            dao.putMeta(AppMetaEntity(LAST_SCOPED_PERSON, personId))
            appendChange("AppMeta", LAST_SCOPED_PERSON, "UPSERT", "{\"lastScopedPersonId\":\"$personId\"}", nextTick())
        }
    }

    override suspend fun upsertPerson(person: Person) {
        val household = dao.people().map(PersonEntity::domain)
        val row = PersonRules.prepared(person, household, java.time.LocalDate.now(clock)).copy(audit = writtenAudit(person.audit))
        mutate("Person", row.id, "UPSERT", row.asJson(), row.audit.hlc) { dao.putPerson(row.entity()) }
    }

    override suspend fun softDeletePerson(personId: EntityId) = database.withTransaction {
        val household = dao.people().map(PersonEntity::domain)
        require(PersonRules.canDelete(household.size)) { PersonRules.LAST_PERSON_MESSAGE }
        val existing = requireNotNull(dao.person(personId)) { "Unknown person $personId" }.domain()
        val deleted = existing.copy(audit = writtenAudit(existing.audit).copy(deletedAt = clock.millis()))
        dao.putPerson(deleted.entity())
        appendChange("Person", personId, "DELETE", deleted.asJson(), deleted.audit.hlc)
        household.filter { it.id != personId && it.relatedPersonId == personId }.forEach { related ->
            val cleared = PersonRules.prepared(
                related.copy(relatedPersonId = null, audit = writtenAudit(related.audit)),
                household.filter { it.id != personId },
                java.time.LocalDate.now(clock),
            )
            dao.putPerson(cleared.entity())
            appendChange("Person", cleared.id, "UPSERT", cleared.asJson(), cleared.audit.hlc)
        }
        if (dao.meta(SELECTED_PERSON) == personId) {
            val next = household.first { it.id != personId }
            dao.putMeta(AppMetaEntity(SELECTED_PERSON, next.id))
            appendChange("AppMeta", SELECTED_PERSON, "UPSERT", "{\"selectedPersonId\":\"${next.id}\"}", nextTick())
        }
    }

    override suspend fun upsertAllergy(allergy: Allergy) = database.withTransaction {
        requireNotNull(dao.person(allergy.personId)) { "Unknown person ${allergy.personId}" }
        val existing = dao.allergy(allergy.id)?.domain()
        val value = ClinicalProfileRules.preparedAllergy(allergy.copy(audit = writtenAudit(allergy.audit)), existing)
        val duplicates = dao.allergies().map(AllergyEntity::domain).filter { it.personId == value.personId && it.audit.deletedAt == null }
        require(!ClinicalProfileRules.duplicateAllergy(value, duplicates)) { "This allergy is already recorded" }
        dao.putAllergy(value.entity())
        appendChange("Allergy", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteAllergy(allergyId: EntityId) = database.withTransaction {
        val current = requireNotNull(dao.allergy(allergyId)) { "Unknown allergy $allergyId" }.domain()
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putAllergy(deleted.entity())
        appendChange("Allergy", allergyId, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    override suspend fun upsertCondition(condition: HealthCondition) = database.withTransaction {
        requireNotNull(dao.person(condition.personId)) { "Unknown person ${condition.personId}" }
        val today = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()
        val value = ClinicalProfileRules.preparedCondition(condition.copy(audit = writtenAudit(condition.audit)), today)
        val duplicates = dao.conditions().map(ConditionEntity::domain).filter { it.personId == value.personId && it.audit.deletedAt == null }
        require(!ClinicalProfileRules.duplicateCondition(value, duplicates)) { "This condition is already recorded" }
        dao.putCondition(value.entity())
        appendChange("Condition", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteCondition(conditionId: EntityId) = database.withTransaction {
        val current = requireNotNull(dao.condition(conditionId)) { "Unknown condition $conditionId" }.domain()
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putCondition(deleted.entity())
        appendChange("Condition", conditionId, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    override suspend fun upsertEmergencyCardSettings(settings: EmergencyCardSettings) = database.withTransaction {
        requireNotNull(dao.person(settings.personId)) { "Unknown person ${settings.personId}" }
        EmergencyCardRules.validateSettings(settings)
        val existing = dao.emergencyCard(settings.personId)?.domain()
        val value = settings.copy(audit = writtenAudit(existing?.audit))
        dao.putEmergencyCard(value.entity())
        appendChange("EmergencyCardSettings", value.personId, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun upsertEmergencyContact(contact: EmergencyContact) = database.withTransaction {
        requireNotNull(dao.person(contact.personId)) { "Unknown person ${contact.personId}" }
        EmergencyCardRules.validateContact(contact)
        val existing = dao.emergencyContact(contact.id)?.domain()
        val value = contact.copy(audit = writtenAudit(existing?.audit))
        dao.putEmergencyContact(value.entity())
        appendChange("EmergencyContact", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteEmergencyContact(contactId: EntityId) = database.withTransaction {
        val current = requireNotNull(dao.emergencyContact(contactId)) { "Unknown emergency contact $contactId" }.domain()
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putEmergencyContact(deleted.entity())
        appendChange("EmergencyContact", contactId, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    override suspend fun upsertHealthEvent(event: HealthEvent) = database.withTransaction {
        require(event.title.isNotBlank()) { "Health event title is required" }
        requireNotNull(dao.person(event.personId)) { "Unknown person ${event.personId}" }
        val start = java.time.LocalDate.parse(event.startDate)
        val end = event.endDate?.let(java.time.LocalDate::parse)
        require(end == null || !end.isBefore(start)) { "Health event end date cannot precede start date" }
        HealthEventRelationRules.validateRelation(
            event,
            event.relatedEventId,
            dao.healthEvents().map { it.domain() },
        )
        dao.healthEvent(event.id)?.domain()?.let { existing ->
            if (existing.personId != event.personId) {
                require(dao.healthEventReferenceCount(event.id) == 0) { "A linked health event cannot change person" }
            }
        }
        val value = event.copy(title = event.title.trim(), audit = writtenAudit(event.audit))
        dao.putHealthEvent(value.entity())
        appendChange("HealthEvent", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun archiveHealthEvent(eventId: EntityId) = database.withTransaction {
        val existing = requireNotNull(dao.healthEvent(eventId)) { "Unknown health event $eventId" }.domain()
        dao.documents().map { it.domain() }.filter { it.episodeId == eventId && it.audit.deletedAt == null }.forEach { document ->
            val updated = document.copy(episodeId = null, audit = writtenAudit(document.audit))
            dao.putDocument(updated.entity())
            appendChange("Document", document.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        }
        dao.visits().map { it.domain() }.filter { it.episodeId == eventId && it.audit.deletedAt == null }.forEach { visit ->
            val updated = visit.copy(episodeId = null, audit = writtenAudit(visit.audit))
            dao.putVisit(updated.entity())
            appendChange("Visit", visit.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        }
        dao.bills().map { it.domain() }.filter { it.episodeId == eventId && it.audit.deletedAt == null }.forEach { bill ->
            val updated = bill.copy(episodeId = null, audit = writtenAudit(bill.audit))
            dao.putBill(updated.entity())
            appendChange("Bill", bill.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        }
        dao.healthEvents().map { it.domain() }.filter { it.relatedEventId == eventId && it.audit.deletedAt == null }.forEach { related ->
            val updated = related.copy(relatedEventId = null, audit = writtenAudit(related.audit))
            dao.putHealthEvent(updated.entity())
            appendChange("HealthEvent", related.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        }
        val deletedAt = clock.millis()
        val deleted = existing.copy(audit = writtenAudit(existing.audit).copy(deletedAt = deletedAt))
        dao.putHealthEvent(deleted.entity())
        appendChange("HealthEvent", eventId, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    override suspend fun linkDocumentToEvent(documentId: EntityId, eventId: EntityId?) = database.withTransaction {
        val document = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        validateEventOwner(eventId, document.personId)
        val updated = document.copy(episodeId = eventId, audit = writtenAudit(document.audit))
        dao.putDocument(updated.entity())
        appendChange("Document", documentId, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun linkVisitToEvent(visitId: EntityId, eventId: EntityId?) = database.withTransaction {
        val visit = requireNotNull(dao.visit(visitId)) { "Unknown visit $visitId" }.domain()
        validateEventOwner(eventId, visit.personId)
        val updated = visit.copy(episodeId = eventId, audit = writtenAudit(visit.audit))
        dao.putVisit(updated.entity())
        appendChange("Visit", visitId, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun linkBillToEvent(billId: EntityId, eventId: EntityId?) = database.withTransaction {
        val bill = requireNotNull(dao.bill(billId)) { "Unknown bill $billId" }.domain()
        validateEventOwner(eventId, bill.personId)
        val updated = bill.copy(episodeId = eventId, audit = writtenAudit(bill.audit))
        dao.putBill(updated.entity())
        appendChange("Bill", billId, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun associateFollowUpAppointment(visitId: EntityId, appointmentId: EntityId) = database.withTransaction {
        linkFollowUpAppointment(visitId, appointmentId)
    }

    override suspend fun clearFollowUpAppointment(visitId: EntityId) = database.withTransaction {
        unlinkFollowUpAppointment(visitId)
    }

    override suspend fun createFollowUpAppointment(visitId: EntityId, date: String, notes: String): Appointment = database.withTransaction {
        val visit = requireNotNull(dao.visit(visitId)) { "Unknown visit $visitId" }.domain()
        require(visit.audit.deletedAt == null) { "Cannot create a follow-up for a removed visit" }
        val event = visit.episodeId?.let { dao.healthEvent(it)?.domain()?.takeIf { healthEvent -> healthEvent.audit.deletedAt == null } }
        HealthEventFollowUpRules.validateNewFollowUpDate(visit, event, date)
        val appointment = Appointment(
            id = idGenerator(),
            personId = visit.personId,
            date = date.trim(),
            notes = notes.trim(),
            audit = writtenAudit(null),
        )
        validateAppointment(appointment)
        dao.putAppointment(appointment.entity())
        materializeAppointmentReminders(appointment)
        appendChange("Appointment", appointment.id, "UPSERT", appointment.asJson(), appointment.audit.hlc)
        linkFollowUpAppointment(visitId, appointment.id)
        appointment.copy(sourceVisitId = visitId)
    }

    private suspend fun linkFollowUpAppointment(visitId: EntityId, appointmentId: EntityId) {
        val visit = requireNotNull(dao.visit(visitId)) { "Unknown visit $visitId" }.domain()
        require(visit.audit.deletedAt == null) { "Cannot link a follow-up to a removed visit" }
        val appointment = requireNotNull(dao.appointment(appointmentId)) { "Unknown appointment $appointmentId" }.domain()
        require(appointment.audit.deletedAt == null) { "Cannot link a removed appointment" }
        val event = visit.episodeId?.let { eventId ->
            dao.healthEvent(eventId)?.domain()?.takeIf { healthEvent -> healthEvent.audit.deletedAt == null }
        }
        HealthEventFollowUpRules.validateAssociation(visit, appointment, event)

        dao.appointments().map { it.domain() }
            .filter { it.sourceVisitId == visitId && it.id != appointmentId && it.audit.deletedAt == null }
            .forEach { clearAppointmentSourceVisit(it) }
        visit.nextAppointmentId?.takeIf { it != appointmentId }?.let { oldId ->
            dao.appointment(oldId)?.domain()?.takeIf { it.sourceVisitId == visitId }?.let { clearAppointmentSourceVisit(it) }
        }
        appointment.sourceVisitId?.takeIf { it != visitId }?.let { oldVisitId ->
            dao.visit(oldVisitId)?.domain()?.takeIf { it.nextAppointmentId == appointmentId }?.let { clearVisitNextAppointment(it) }
        }
        if (appointment.sourceVisitId != null && appointment.sourceVisitId != visitId) {
            clearAppointmentSourceVisit(appointment)
        }
        dao.visits().map { it.domain() }
            .filter { it.nextAppointmentId == appointmentId && it.id != visitId && it.audit.deletedAt == null }
            .forEach { clearVisitNextAppointment(it) }

        val freshVisit = requireNotNull(dao.visit(visitId)).domain()
        val freshAppointment = requireNotNull(dao.appointment(appointmentId)).domain()
        val linkedAppointment = freshAppointment.copy(sourceVisitId = visitId, audit = writtenAudit(freshAppointment.audit))
        validateAppointment(linkedAppointment)
        dao.putAppointment(linkedAppointment.entity())
        materializeAppointmentReminders(linkedAppointment)
        appendChange("Appointment", linkedAppointment.id, "UPSERT", linkedAppointment.asJson(), linkedAppointment.audit.hlc)

        val linkedVisit = freshVisit.copy(nextAppointmentId = appointmentId, audit = writtenAudit(freshVisit.audit))
        dao.putVisit(linkedVisit.entity())
        appendChange("Visit", linkedVisit.id, "UPSERT", linkedVisit.asJson(), linkedVisit.audit.hlc)
    }

    private suspend fun unlinkFollowUpAppointment(visitId: EntityId) {
        val visit = requireNotNull(dao.visit(visitId)) { "Unknown visit $visitId" }.domain()
        val appointment = visit.nextAppointmentId?.let { dao.appointment(it)?.domain() }
            ?: dao.appointments().map { it.domain() }.firstOrNull { it.sourceVisitId == visitId && it.audit.deletedAt == null }
        if (appointment != null && appointment.sourceVisitId == visitId) {
            clearAppointmentSourceVisit(appointment)
        }
        clearVisitNextAppointment(visit)
    }

    private suspend fun clearAppointmentSourceVisit(appointment: Appointment) {
        if (appointment.sourceVisitId == null) return
        val cleared = appointment.copy(sourceVisitId = null, audit = writtenAudit(appointment.audit))
        validateAppointment(cleared)
        dao.putAppointment(cleared.entity())
        materializeAppointmentReminders(cleared)
        appendChange("Appointment", cleared.id, "UPSERT", cleared.asJson(), cleared.audit.hlc)
    }

    private suspend fun clearVisitNextAppointment(visit: Visit) {
        if (visit.nextAppointmentId == null) return
        val cleared = visit.copy(nextAppointmentId = null, audit = writtenAudit(visit.audit))
        dao.putVisit(cleared.entity())
        appendChange("Visit", cleared.id, "UPSERT", cleared.asJson(), cleared.audit.hlc)
    }

    override suspend fun importDocument(request: DocumentImport): DocumentImportResult = withContext(ioDispatcher) {
        require(request.originalBytes.isNotEmpty()) { "Document is empty" }
        require(request.originalBytes.size <= MAX_IMPORT_BYTES) { "Document exceeds 30 MiB" }
        requireNotNull(dao.person(request.personId)) { "Unknown person ${request.personId}" }
        validateEventOwner(request.episodeId, request.personId)
        val normalizedDate = EventCaptureDateRules.normalize(
            rawDate = request.documentDate,
            approximate = request.documentDateApproximate,
            precision = request.datePrecision,
            eventScoped = request.episodeId != null,
        )
        val hash = request.originalBytes.sha256()
        val duplicate = dao.documentByHash(hash)?.domain()
        if (duplicate != null && request.duplicatePolicy == DuplicatePolicy.REJECT) return@withContext DocumentImportResult.Duplicate(duplicate, hash)

        val id = idGenerator()
        val original = writeOriginalAtomically(id, request.originalMimeType, request.originalBytes)
        val document = HealthDocument(
            id = id,
            personId = request.personId,
            type = request.type,
            title = request.title,
            documentDate = normalizedDate.documentDate,
            documentDateApproximate = normalizedDate.documentDateApproximate,
            datePrecision = normalizedDate.datePrecision,
            episodeId = request.episodeId,
            source = request.source,
            isBackfill = request.isBackfill,
            status = DocumentStatus.CAPTURED,
            contentHash = hash,
            pageCount = request.pageCount,
            originalMimeType = request.originalMimeType,
            originalLocalPath = original.absolutePath,
            driveState = if (request.isBackfill) DriveState.INBOX else DriveState.PENDING,
            tags = request.tags.distinct(),
            audit = writtenAudit(null),
        )
        database.withTransaction {
            dao.putDocument(document.entity())
            appendChange("Document", id, "UPSERT", document.asJson(), document.audit.hlc)
            val pages = pageCompositor.initializeFromOriginal(
                id,
                original,
                request.originalMimeType,
                idGenerator,
            ) { writtenAudit(null) }
            dao.putDocumentPages(pages.map { it.entity() })
            pages.forEach { page -> appendChange("DocumentPage", page.id, "UPSERT", page.asJson(), page.audit.hlc) }
        }
        syncSearchIndex(id)
        DocumentImportResult.Imported(document)
    }

    override suspend fun searchDocuments(
        query: String,
        personId: EntityId?,
        filters: DocumentSearchRules.DocumentSearchFilters,
        limit: Int,
    ): List<HealthDocument> {
        val bounded = limit.coerceIn(1, 100)
        val match = DocumentSearchRules.normalizeQuery(query)
        if (match == null && !filters.isActive()) return emptyList()
        val candidates = if (match != null) {
            searchDocumentIds(match, bounded * 4)
                .mapNotNull { documentId -> dao.document(documentId)?.domain() }
        } else {
            dao.documents().map { it.domain() }
        }
        val visitDoctors = dao.visits().associate { it.id to it.doctorId }
        val abnormalDocumentIds = if (filters.abnormalOnly) dao.documentIdsWithAbnormalResults().toSet() else null
        return candidates
            .filter { document -> document.audit.deletedAt == null }
            .filter { document -> personId == null || document.personId == personId }
            .filter { document -> abnormalDocumentIds == null || document.id in abnormalDocumentIds }
            .filter { document ->
                DocumentSearchRules.matchesFilters(
                    document,
                    filters,
                    document.visitId?.let { visitDoctors[it] },
                )
            }
            .sortedByDescending { it.audit.updatedAt }
            .take(bounded)
    }

    override suspend fun findNearDuplicates(documentId: EntityId): List<NearDuplicateRules.Match> = database.withTransaction {
        val document = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        val sourceExtraction = currentDraftForDocument(documentId)
            ?: dao.extractions().map { it.domain() }.filter { it.documentId == documentId }.maxByOrNull { it.runAt }
        val candidates = dao.documents().map { it.domain() }.filter { doc ->
            doc.id != documentId && doc.audit.deletedAt == null &&
                (doc.status == DocumentStatus.CONFIRMED || doc.status == DocumentStatus.NEEDS_REVIEW)
        }
        val extractions = dao.extractions().map { it.domain() }.groupBy { it.documentId }
            .mapValues { (_, rows) -> rows.maxBy { it.runAt } }
        NearDuplicateRules.findMatches(document, sourceExtraction, candidates, extractions)
    }

    override suspend fun mergeNearDuplicateDocuments(keepDocumentId: EntityId, mergeDocumentId: EntityId) = database.withTransaction {
        require(keepDocumentId != mergeDocumentId) { "Choose two different documents." }
        val keep = requireNotNull(dao.document(keepDocumentId)) { "Unknown document $keepDocumentId" }.domain()
        val merge = requireNotNull(dao.document(mergeDocumentId)) { "Unknown document $mergeDocumentId" }.domain()
        val keepExtraction = dao.extractions().map { it.domain() }.filter { it.documentId == keepDocumentId }.maxByOrNull { it.runAt }
        val mergeExtraction = currentDraftForDocument(mergeDocumentId)
            ?: dao.extractions().map { it.domain() }.filter { it.documentId == mergeDocumentId }.maxByOrNull { it.runAt }
        val matches = NearDuplicateRules.findMatches(
            keep,
            keepExtraction,
            listOf(merge),
            mapOf(mergeDocumentId to mergeExtraction).filterValues { it != null }.mapValues { it.value!! },
        )
        NearDuplicateRules.validateMerge(keep, merge, matches)
        val deleted = merge.copy(audit = writtenAudit(merge.audit).copy(deletedAt = clock.millis()))
        dao.putDocument(deleted.entity())
        // The whole removed row, plus the document it was folded into: `mergedInto` is not part of the Document, so the applier
        // ignores it when it rebuilds the row (`ignoreUnknownKeys`), but it labels the history line and marks the merge.
        val mergedRow = kotlinx.serialization.json.JsonObject(
            databaseJson.parseToJsonElement(deleted.asJson()).jsonObject +("mergedInto" to kotlinx.serialization.json.JsonPrimitive(keepDocumentId)),
        )
        appendChange("Document", mergeDocumentId, "DELETE", mergedRow.toString(), deleted.audit.hlc)
        syncSearchIndex(mergeDocumentId)
        syncSearchIndex(keepDocumentId)
    }

    private suspend fun syncSearchIndex(documentId: EntityId) {
        // Including a soft-deleted row: its index entry has to be removed, which the early return below would skip.
        val document = dao.documentIncludingDeleted(documentId)?.domain() ?: return
        val db = database.openHelper.writableDatabase
        db.execSQL("DELETE FROM documents_fts WHERE documentId = ?", arrayOf(documentId))
        if (document.audit.deletedAt != null) return
        val extraction = dao.extractions().map { it.domain() }
            .filter { it.documentId == documentId }
            .maxByOrNull { it.runAt }
        val body = DocumentSearchIndex.bodyText(document, extraction)
        db.execSQL(
            "INSERT INTO documents_fts(documentId, title, body) VALUES (?, ?, ?)",
            arrayOf(documentId, document.title, body),
        )
    }

    private suspend fun searchDocumentIds(matchQuery: String, limit: Int): List<String> {
        return database.openHelper.readableDatabase.query(
            "SELECT documentId FROM documents_fts WHERE documents_fts MATCH ? LIMIT ?",
            arrayOf(matchQuery, limit.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
    }

    override suspend fun documentPages(documentId: EntityId): List<DocumentPage> = database.withTransaction {
        val document = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        ensureDocumentPages(document)
    }

    override suspend fun reorderDocumentPages(documentId: EntityId, orderedPageIds: List<EntityId>) = database.withTransaction {
        val document = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        DocumentPageRules.requireEditable(document)
        val pages = ensureDocumentPages(document)
        val reordered = DocumentPageRules.orderedPages(pages, orderedPageIds).map { page ->
            page.copy(audit = writtenAudit(page.audit))
        }
        persistPageMutation(document, reordered)
    }

    override suspend fun addDocumentPages(documentId: EntityId, pages: List<DocumentPageImport>) = database.withTransaction {
        val document = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        DocumentPageRules.validateAddPages(document, pages.size)
        val existing = ensureDocumentPages(document)
        val added = pages.mapIndexed { offset, import ->
            pageCompositor.storeIncomingPage(
                documentId,
                existing.size + offset,
                import.originalBytes,
                import.originalMimeType,
                idGenerator,
            ) { writtenAudit(null) }
        }
        persistPageMutation(document, existing + added)
    }

    override suspend fun splitDocumentPages(documentId: EntityId, pageIds: List<EntityId>, newTitle: String): HealthDocument =
        database.withTransaction {
            val document = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
            DocumentPageRules.requireEditable(document)
            val pages = ensureDocumentPages(document)
            DocumentPageRules.validateSplit(pages, pageIds, newTitle)
            val movingIds = pageIds.toSet()
            val moving = pages.filter { it.id in movingIds }
            val remaining = pages.filter { it.id !in movingIds }.mapIndexed { index, page ->
                page.copy(pageIndex = index, audit = writtenAudit(page.audit))
            }
            val newId = idGenerator()
            val newOriginal = File(context.filesDir, "documents/$newId/original.pdf")
            newOriginal.parentFile?.mkdirs()
            val movedPages = moving.mapIndexed { index, page ->
                pageCompositor.copyPageToDocument(page, newId, index, idGenerator) { writtenAudit(null) }
            }
            val rebuiltNew = pageCompositor.rebuildOriginal(newId, movedPages, newOriginal)
            val newDocument = document.copy(
                id = newId,
                title = newTitle.trim(),
                pageCount = rebuiltNew.pageCount,
                originalMimeType = rebuiltNew.mimeType,
                originalLocalPath = newOriginal.absolutePath,
                contentHash = rebuiltNew.bytes.sha256(),
                searchablePdfPath = null,
                ocrText = null,
                status = DocumentStatus.CAPTURED,
                audit = writtenAudit(null),
            )
            dao.putDocument(newDocument.entity())
            appendChange("Document", newId, "UPSERT", newDocument.asJson(), newDocument.audit.hlc)
            dao.putDocumentPages(movedPages.map { it.entity() })
            movedPages.forEach { page -> appendChange("DocumentPage", page.id, "UPSERT", page.asJson(), page.audit.hlc) }
            persistPageMutation(document, remaining)
            newDocument
        }

    private suspend fun ensureDocumentPages(document: HealthDocument): List<DocumentPage> {
        val existing = dao.documentPages(document.id).map { it.domain() }
        if (existing.isNotEmpty()) return existing
        val original = File(document.originalLocalPath)
        require(original.isFile) { "Original file is missing for ${document.title}" }
        val initialized = pageCompositor.initializeFromOriginal(
            document.id,
            original,
            document.originalMimeType,
            idGenerator,
        ) { writtenAudit(null) }
        dao.putDocumentPages(initialized.map { it.entity() })
        initialized.forEach { page -> appendChange("DocumentPage", page.id, "UPSERT", page.asJson(), page.audit.hlc) }
        return initialized
    }

    private suspend fun persistPageMutation(document: HealthDocument, pages: List<DocumentPage>) {
        val target = File(document.originalLocalPath)
        val rebuilt = pageCompositor.rebuildOriginal(document.id, pages, target)
        val updatedDocument = document.copy(
            pageCount = rebuilt.pageCount,
            originalMimeType = rebuilt.mimeType,
            contentHash = rebuilt.bytes.sha256(),
            searchablePdfPath = null,
            ocrText = null,
            audit = writtenAudit(document.audit),
        )
        dao.putDocumentPages(pages.map { it.entity() })
        dao.putDocument(updatedDocument.entity())
        appendChange("Document", document.id, "UPSERT", updatedDocument.asJson(), updatedDocument.audit.hlc)
        pages.forEach { page -> appendChange("DocumentPage", page.id, "UPSERT", page.asJson(), page.audit.hlc) }
        invalidateDraftExtractions(document.id)
        syncSearchIndex(document.id)
    }

    /** Soft-deletes the document's draft extractions, logging each removal as a whole-row DELETE. The document row is left alone. */
    private suspend fun removeDraftExtractions(documentId: EntityId) {
        dao.extractions()
            .filter { row -> row.documentId == documentId && row.status == ExtractionStatus.DRAFT.name && row.audit.deletedAt == null }
            .forEach { row ->
                val deleted = row.domain().copy(audit = writtenAudit(row.domain().audit).copy(deletedAt = clock.millis()))
                dao.putExtraction(deleted.entity())
                appendChange("Extraction", deleted.id, "DELETE", deleted.asJson(), deleted.audit.hlc)
            }
    }

    private suspend fun invalidateDraftExtractions(documentId: EntityId) {
        removeDraftExtractions(documentId)
        val current = dao.document(documentId)?.domain() ?: return
        if (current.status == DocumentStatus.NEEDS_REVIEW) {
            val reset = current.copy(status = DocumentStatus.CAPTURED, audit = writtenAudit(current.audit))
            dao.putDocument(reset.entity())
            appendChange("Document", documentId, "UPSERT", reset.asJson(), reset.audit.hlc)
        }
    }

    override suspend fun updateDocumentMetadata(documentId: EntityId, update: DocumentMetadataUpdate) = database.withTransaction {
        val existing = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        require(existing.audit.deletedAt == null) { "Cannot edit a removed document" }
        val parsed = DocumentMetadataRules.prepare(update, existing, dao.healthEvents().map { it.domain() })
        val value = DocumentMetadataRules.apply(existing, parsed).copy(audit = writtenAudit(existing.audit))
        dao.putDocument(value.entity())
        appendChange("Document", documentId, "UPSERT", value.asJson(), value.audit.hlc)
        syncSearchIndex(documentId)
    }

    override suspend fun reassignDocumentOwner(documentId: EntityId, personId: EntityId) = database.withTransaction {
        val existing = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        require(existing.status != DocumentStatus.CONFIRMED) {
            "This document is already confirmed and filed. Its owner can no longer be changed here."
        }
        requireNotNull(dao.person(personId)) { "That person is not in the household any more." }
        if (existing.personId == personId) return@withTransaction
        require(existing.visitId == null) { "This document is already linked to a visit, so its owner cannot be changed." }
        // A health event belongs to one person (validateEventOwner); the old person's event must not follow the document.
        val keepEpisode = existing.episodeId?.let { dao.healthEvent(it)?.personId == personId } ?: false
        val value = existing.copy(
            personId = personId,
            episodeId = existing.episodeId.takeIf { keepEpisode },
            audit = writtenAudit(existing.audit),
        )
        // Pages and extraction drafts carry no personId (they hang off documentId), and nothing is filed for an
        // unconfirmed document, so the document row is the only place the owner is stored.
        dao.putDocument(value.entity())
        appendChange("Document", documentId, "UPSERT", value.asJson(), value.audit.hlc)
        syncSearchIndex(documentId)
    }

    override suspend fun softDeleteDocument(documentId: EntityId) = database.withTransaction {
        val existing = requireNotNull(dao.document(documentId)) { "Unknown document $documentId" }.domain()
        val deleted = existing.copy(audit = writtenAudit(existing.audit).copy(deletedAt = clock.millis()))
        dao.putDocument(deleted.entity())
        appendChange("Document", documentId, "DELETE", deleted.asJson(), deleted.audit.hlc)
        // A deleted document must leave the review queue on both phones: its draft is removed too. The status stays as it
        // was, and the pages and every record confirmed from the document are left alone.
        removeDraftExtractions(documentId)
        syncSearchIndex(documentId)
    }

    override suspend fun getReviewDraft(documentId: EntityId): ReviewDraft? = database.withTransaction {
        val document = dao.document(documentId)?.domain() ?: return@withTransaction null
        if (document.status != DocumentStatus.NEEDS_REVIEW) return@withTransaction null
        val extraction = currentDraftForDocument(documentId) ?: return@withTransaction null
        ReviewDraft(document, extraction)
    }

    override suspend fun saveReviewCorrection(extractionId: EntityId, correctedJson: String) = database.withTransaction {
        require(correctedJson.isNotBlank())
        require(databaseJson.parseToJsonElement(correctedJson) is kotlinx.serialization.json.JsonObject) { "Corrected extraction must be a JSON object" }
        val (_, current) = requireCurrentReviewDraft(extractionId)
        val updated = current.copy(correctedJson = correctedJson, audit = writtenAudit(current.audit))
        dao.putExtraction(updated.entity())
        appendChange("Extraction", extractionId, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun rejectExtraction(extractionId: EntityId) = database.withTransaction {
        val (currentDocument, current) = requireCurrentReviewDraft(extractionId)
        val extraction = current.copy(status = ExtractionStatus.REJECTED, audit = writtenAudit(current.audit))
        val document = currentDocument.copy(status = DocumentStatus.CAPTURED, audit = writtenAudit(currentDocument.audit))
        dao.putExtraction(extraction.entity())
        dao.putDocument(document.entity())
        appendChange("Extraction", extractionId, "UPSERT", extraction.asJson(), extraction.audit.hlc)
        appendChange("Document", document.id, "UPSERT", document.asJson(), document.audit.hlc)
    }

    override suspend fun dismissLabRangeNotice(personId: EntityId) = mutate("LabRangeNotice", personId, "DISMISS", "{}", nextTick()) {
        requireNotNull(dao.person(personId)) { "Unknown person $personId" }
        labRangeNoticeStore.dismiss(personId)
    }

    override suspend fun acknowledgeIapScheduleVerification(personId: EntityId, confirmed: Boolean, note: String?) =
        mutate("IapScheduleVerification", personId, "UPSERT", "{\"version\":${IapSchedule.version.asJson()}}", nextTick()) {
            val person = requireNotNull(dao.person(personId)) { "Unknown person $personId" }.domain()
            IapScheduleVerification.validateAcknowledgement(confirmed, note)
            require(IapScheduleVerification.eligible(person)) { "Schedule verification applies to children with a date of birth" }
            iapScheduleVerificationStore.acknowledge(personId, IapSchedule.version, note)
        }

    override suspend fun setReminderPersonEnabled(personId: EntityId, enabled: Boolean) =
        mutate("ReminderPreference", personId, "UPSERT", "{\"enabled\":$enabled}", nextTick()) {
            requireNotNull(dao.person(personId)) { "Unknown person $personId" }
            reminderPersonPreferencesStore.setEnabled(personId, enabled)
        }

    override suspend fun setDas28FeatureEnabled(enabled: Boolean, practiceFormulasConfirmed: Boolean) =
        mutate("Das28Feature", "app", "UPSERT", "{\"enabled\":$enabled}", nextTick()) {
            if (enabled) Das28FeatureFlag.validateEnable(practiceFormulasConfirmed)
            das28FeatureFlagStore.setEnabled(enabled)
        }

    override suspend fun setLargeTextEnabled(enabled: Boolean) =
        mutate("LargeText", "app", "UPSERT", "{\"enabled\":$enabled}", nextTick()) {
            largeTextPreferencesStore.setEnabled(enabled)
        }

    override suspend fun confirmExtraction(command: ConfirmExtraction) = database.withTransaction {
        require(command.correctedJson.isNotBlank()) { "Corrected extraction is required" }
        require(databaseJson.parseToJsonElement(command.correctedJson) is kotlinx.serialization.json.JsonObject) {
            "Corrected extraction must be a JSON object"
        }
        val (document, extraction) = requireCurrentReviewDraft(command.extractionId)
        require(command.documentId == document.id) { "Extraction does not belong to document" }
        validateConfirmation(document, command.payload)

        val person = requireNotNull(dao.person(document.personId)).domain()
        val existingImmunizations = dao.immunizations().map(ImmunizationEntity::domain).filter { it.personId == person.id }
        val today = java.time.LocalDate.now(clock.withZone(ZoneId.systemDefault()))
        val immunizationAudit = writtenAudit(null)
        val resolvedImmunizations = IapSchedule.resolveIncoming(
            person,
            document,
            command.payload.immunizations,
            existingImmunizations,
            today,
            immunizationAudit,
        )
        val scheduleImmunizations = if (
            !document.isBackfill &&
            IapSchedule.eligible(person) &&
            document.type in setOf(DocumentType.VACCINE_CARD, DocumentType.GROWTH_SHEET) &&
            command.payload.immunizations.isNotEmpty()
        ) {
            IapSchedule.ensureScheduleRows(person, existingImmunizations, resolvedImmunizations, today, immunizationAudit)
        } else {
            emptyList()
        }
        val immunizationsToPersist = (resolvedImmunizations + scheduleImmunizations).distinctBy { it.id }

        val confirmedVisit = command.payload.visit?.let {
            it.copy(episodeId = it.episodeId ?: document.episodeId, audit = writtenAudit(it.audit))
        }
        confirmedVisit?.let {
            validateEventOwner(it.episodeId, it.personId)
            dao.putVisit(it.entity())
        }
        // Each row is stamped once and the same stamped row is stored and logged, so its hlc is the change's lamport.
        val confirmedMedicines = command.payload.medicines.map { it.copy(audit = writtenAudit(it.audit)) }
        confirmedMedicines.forEach { dao.putMedicine(it.entity()) }
        var confirmedAppointment: Appointment? = null
        var confirmedOrders: List<MedicalOrder> = emptyList()
        val confirmedPlans = mutableListOf<MedicationPlan>()
        var confirmedInventory: List<InventoryItem> = emptyList()
        if (!document.isBackfill) {
            confirmedAppointment = command.payload.appointment?.let {
                val withDoctorDefaults = it.doctorId?.let { doctorId ->
                    dao.doctors().firstOrNull { doctor -> doctor.id == doctorId }?.domain()?.let { doctor ->
                        DoctorDefaults.inheritLeadDays(it, doctor)
                    }
                } ?: it
                validateAppointment(withDoctorDefaults)
                withDoctorDefaults.copy(questions = normalizeQuestions(withDoctorDefaults.questions), audit = writtenAudit(withDoctorDefaults.audit))
            }
            confirmedAppointment?.let { dao.putAppointment(it.entity()) }
            confirmedOrders = command.payload.orders.map { prepareOrder(it, isNew = dao.order(it.id) == null).copy(audit = writtenAudit(it.audit)) }
            if (confirmedOrders.isNotEmpty()) dao.putOrders(confirmedOrders.map(MedicalOrder::entity))
            confirmedAppointment?.let { materializeAppointmentReminders(it) }
            command.payload.plans.forEach {
                val plan = it.copy(audit = writtenAudit(it.audit))
                requireNotNull(dao.medicine(plan.medicineId)) { "Unknown medicine ${plan.medicineId}" }
                val active = dao.activePlanForMedicineOrSalt(plan.personId, plan.medicineId, plan.id, today().toString())?.domain()
                val replacementTarget = command.payload.planReplacements[plan.id]
                if (active != null) {
                    require(replacementTarget == active.id) { "An active plan already exists for ${plan.label}; choose replace explicitly" }
                    performMedicationReplacement(active, plan)
                } else {
                    require(replacementTarget == null) { "Replacement target is not active" }
                    dao.putMedicationPlan(plan.entity())
                    regenerateDoseReminders(plan)
                    confirmedPlans += plan
                }
            }
            // The reviewed count is the target: the opening balance makes the stored stock equal it on top of any events.
            confirmedInventory = command.payload.inventory.map {
                val events = dao.inventoryEventSum(it.id)
                it.copy(openingBalance = it.quantityOnHand - events, audit = writtenAudit(it.audit))
            }
            confirmedInventory.forEach { dao.putInventory(it.entity()) }
        }
        var confirmedLabReport: LabReport? = null
        var confirmedLabResults: List<LabResult> = emptyList()
        command.payload.labReport?.let { report ->
            val stampedReport = report.copy(audit = writtenAudit(report.audit))
            confirmedLabReport = stampedReport
            dao.putLabReport(stampedReport.entity())
            val catalog = fullLabCatalog().associateBy { it.code }
            val normalizedResults = command.payload.labResults.map { result ->
                normalizeLabResult(result, catalog[result.code]).copy(audit = writtenAudit(result.audit))
            }
            confirmedLabResults = normalizedResults
            dao.putLabResults(normalizedResults.map(LabResult::entity))
            val outOfRangeCount = LabRangeNotices.confirmedOutOfRangeCount(normalizedResults)
            if (outOfRangeCount > 0) {
                labRangeNoticeStore.setNotice(document.personId, outOfRangeCount)
                appendChange("LabRangeNotice", document.personId, "UPSERT", "{\"count\":$outOfRangeCount}", nextTick())
            }
        }
        val confirmedFulfilledOrders = mutableListOf<MedicalOrder>()
        if (!document.isBackfill) {
            command.payload.fulfilledOrders.forEach { fulfilled ->
                val existing = requireNotNull(dao.order(fulfilled.id)?.domain()) { "Unknown fulfilled order ${fulfilled.id}" }
                val updated = prepareOrder(fulfilled.copy(audit = writtenAudit(existing.audit)), isNew = false)
                dao.putOrder(updated.entity())
                confirmedFulfilledOrders += updated
                if (updated.status == OrderStatus.DONE) maybeRecordStandingOrderFulfilment(updated)
                materializeAppointmentReminders(requireNotNull(dao.appointment(updated.appointmentId)).domain())
            }
        }
        val confirmedPrescription = command.payload.prescription?.let { it.copy(audit = writtenAudit(it.audit)) }
        confirmedPrescription?.let { dao.putPrescription(it.entity()) }
        val confirmedPrescriptionItems = command.payload.prescriptionItems.map { it.copy(audit = writtenAudit(it.audit)) }
        if (confirmedPrescriptionItems.isNotEmpty()) {
            dao.putPrescriptionItems(confirmedPrescriptionItems.map { it.entity() })
        }
        val confirmedVitals = command.payload.vitals.map { it.copy(audit = writtenAudit(it.audit)) }
        confirmedVitals.forEach { dao.putVital(it.entity()) }
        val confirmedImmunizations = immunizationsToPersist.map { it.copy(audit = writtenAudit(it.audit)) }
        confirmedImmunizations.forEach { dao.putImmunization(it.entity()) }
        if (!document.isBackfill && IapSchedule.eligible(person) && immunizationsToPersist.isNotEmpty()) {
            regenerateIapVaccineReminders(
                person,
                dao.immunizations().map(ImmunizationEntity::domain).filter { it.personId == person.id },
            )
        }
        val confirmedBill = command.payload.bill?.let {
            it.copy(episodeId = it.episodeId ?: document.episodeId, audit = writtenAudit(it.audit))
        }
        confirmedBill?.let {
            validateEventOwner(it.episodeId, it.personId)
            it.facilityId?.let { facilityId ->
                val facility = requireNotNull(dao.facility(facilityId)) { "Unknown facility $facilityId" }
                require(facility.audit.deletedAt == null) { "Facility is no longer available" }
            }
            dao.putBill(it.entity())
        }
        val confirmedBillLineItems = command.payload.billLineItems.map { item -> item.copy(audit = writtenAudit(item.audit)) }
        if (confirmedBillLineItems.isNotEmpty()) {
            dao.putBillLineItems(confirmedBillLineItems.map { it.entity() })
        }

        val accepted = extraction.copy(correctedJson = command.correctedJson, status = ExtractionStatus.ACCEPTED, audit = writtenAudit(extraction.audit))
        val correctedDocumentDate = command.correctedDocumentDate ?: runCatching {
            databaseJson.parseToJsonElement(command.correctedJson).jsonObject["documentDate"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        correctedDocumentDate?.let(java.time.LocalDate::parse)
        val confirmed = document.copy(
            documentDate = correctedDocumentDate ?: document.documentDate,
            status = DocumentStatus.CONFIRMED,
            audit = writtenAudit(document.audit),
        )
        dao.putExtraction(accepted.entity())
        dao.putDocument(confirmed.entity())
        appendChange("Extraction", accepted.id, "UPSERT", accepted.asJson(), accepted.audit.hlc)
        appendChange("Document", confirmed.id, "UPSERT", confirmed.asJson(), confirmed.audit.hlc)
        confirmedVisit?.let { appendChange("Visit", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedLabReport?.let { appendChange("LabReport", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedLabResults.forEach { appendChange("LabResult", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedMedicines.forEach { appendChange("Medicine", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedPrescription?.let { appendChange("Prescription", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedPrescriptionItems.forEach { appendChange("PrescriptionItem", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedVitals.forEach { appendChange("Vital", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedImmunizations.forEach { appendChange("Immunization", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedBill?.let { appendChange("Bill", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        confirmedBillLineItems.forEach { appendChange("BillLineItem", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        if (!document.isBackfill) {
            confirmedAppointment?.let { appendChange("Appointment", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
            confirmedOrders.forEach { appendChange("MedicalOrder", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
            confirmedFulfilledOrders.forEach { appendChange("MedicalOrder", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
            confirmedPlans.forEach { appendChange("MedicationPlan", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
            confirmedInventory.forEach { appendChange("InventoryItem", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
        }
        syncSearchIndex(confirmed.id)
    }

    override suspend fun buildPersonCsvAfterConfirm(
        personId: EntityId,
        payload: ConfirmationPayload,
    ): List<Pair<String, String>> {
        val kinds = PersonCsvOnConfirm.kinds(payload)
        if (kinds.isEmpty()) return emptyList()
        val state = loadState()
        val person = state.people.firstOrNull { it.id == personId && it.audit.deletedAt == null } ?: return emptyList()
        return PersonCsvOnConfirm.files(state, person, kinds)
    }

    override suspend fun deleteEverything(options: DeleteEverythingOptions): DeleteEverythingResult = withContext(ioDispatcher) {
        val driveConnected = context.getSharedPreferences("drive", Context.MODE_PRIVATE).getString("root_id", null) != null
        DeleteEverythingRules.validate(
            DeleteEverythingRules.Request(options.typedPhrase, options.acknowledged, options.wipeDrive),
            driveConnected,
        )
        var driveItemsTrashed = 0
        if (options.wipeDrive && driveConnected) {
            driveItemsTrashed = runCatching {
                val rootId = context.getSharedPreferences("drive", Context.MODE_PRIVATE).getString("root_id", null)
                    ?: error("Drive is not connected")
                val drive = DriveRestClient(KeystoreDriveTokenProvider(context))
                DriveWipeService(drive, rootId).wipeFamilyHealthFolder()
            }.getOrElse { throw IllegalStateException(it.message ?: "Drive wipe failed") }
        }
        LocalDataWiper.wipe(context, database)
        DeleteEverythingResult(driveItemsTrashed = driveItemsTrashed)
    }

    override suspend fun upsertDoctor(doctor: Doctor) = database.withTransaction {
        val existing = dao.doctor(doctor.id)?.domain()
        val value = DirectoryEntryRules.preparedDoctorContact(doctor, existing)
            .copy(audit = writtenAudit(doctor.audit))
        value.facilityId?.let { facilityId ->
            val facility = requireNotNull(dao.facility(facilityId)) { "Unknown facility $facilityId" }
            require(facility.audit.deletedAt == null) { "Facility is no longer available" }
        }
        dao.putDoctor(value.entity())
        appendChange("Doctor", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteDoctor(doctorId: EntityId) = database.withTransaction {
        val current = requireNotNull(dao.doctor(doctorId)) { "Unknown doctor $doctorId" }.domain()
        require(current.audit.deletedAt == null) { "Doctor is already removed" }
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putDoctor(deleted.entity())
        appendChange("Doctor", doctorId, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    override suspend fun updateDoctorDefaults(
        doctorId: EntityId,
        defaultLeadDaysForTests: Int,
        notes: String,
        usualTests: List<DoctorUsualTest>,
    ) = database.withTransaction {
        val current = requireNotNull(dao.doctors().firstOrNull { it.id == doctorId }) { "Unknown doctor $doctorId" }.domain()
        val updated = DoctorDefaults.preparedDoctor(current, defaultLeadDaysForTests, notes, usualTests)
            .copy(audit = writtenAudit(current.audit))
        dao.putDoctor(updated.entity())
        appendChange("Doctor", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun learnDoctorUsualTestsFromHistory(doctorId: EntityId): Int = database.withTransaction {
        val current = requireNotNull(dao.doctors().firstOrNull { it.id == doctorId }) { "Unknown doctor $doctorId" }.domain()
        val appointmentIds = dao.appointments().map(AppointmentEntity::domain)
            .filter { it.doctorId == doctorId && it.status != AppointmentStatus.CANCELLED }
            .map { it.id }
            .toSet()
        if (appointmentIds.isEmpty()) return@withTransaction 0
        val orders = dao.ordersForAppointments(appointmentIds).map(MedicalOrderEntity::domain)
        val merged = DoctorDefaults.learnFromOrders(current.usualTests, orders)
        val added = merged.size - current.usualTests.size
        if (added > 0) {
            val updated = current.copy(usualTests = merged, audit = writtenAudit(current.audit))
            dao.putDoctor(updated.entity())
            appendChange("Doctor", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        }
        added
    }

    override suspend fun applyDoctorUsualTestsToAppointment(appointmentId: EntityId): Int = database.withTransaction {
        val appointment = requireMutableAppointment(appointmentId)
        val doctor = appointment.doctorId?.let { id ->
            dao.doctors().firstOrNull { it.id == id }?.domain()
        } ?: return@withTransaction 0
        val catalog = fullLabCatalog()
        val existingOrders = dao.ordersForAppointment(appointmentId).map(MedicalOrderEntity::domain)
        val proposals = DoctorDefaults.applyProposals(appointment, doctor, existingOrders, catalog)
        var attached = 0
        proposals.forEach { proposal ->
            val order = prepareOrder(
                MedicalOrder(
                    id = proposal.orderId,
                    appointmentId = appointmentId,
                    personId = appointment.personId,
                    kind = proposal.kind,
                    labTestCode = proposal.labTestCode,
                    freeText = proposal.freeText,
                    fasting = proposal.fasting,
                    turnaroundDays = proposal.turnaroundDays,
                    status = OrderStatus.PENDING,
                    audit = writtenAudit(null),
                ),
                isNew = true,
            )
            dao.putOrder(order.entity())
            appendChange("MedicalOrder", order.id, "UPSERT", order.asJson(), order.audit.hlc)
            attached++
        }
        if (attached > 0) materializeAppointmentReminders(appointment)
        attached
    }

    override suspend fun applyLabPanelSuggestionToAppointment(appointmentId: EntityId, panelCode: String): Int = database.withTransaction {
        val appointment = requireMutableAppointment(appointmentId)
        val catalog = fullLabCatalog()
        val existingOrders = dao.ordersForAppointment(appointmentId).map(MedicalOrderEntity::domain)
        val proposal = LabPanelSuggestions.proposals(appointmentId, existingOrders, catalog)
            .firstOrNull { it.panelCode.equals(panelCode, ignoreCase = true) }
            ?: return@withTransaction 0
        if (existingOrders.any { it.id == proposal.orderId }) return@withTransaction 0
        val panel = catalog.first { it.code.equals(panelCode, ignoreCase = true) }
        val order = prepareOrder(
            MedicalOrder(
                id = proposal.orderId,
                appointmentId = appointmentId,
                personId = appointment.personId,
                kind = OrderKind.LAB_TEST,
                labTestCode = panel.code,
                freeText = panel.displayName,
                fasting = panel.fastingRequired,
                turnaroundDays = panel.defaultTurnaroundDays,
                status = OrderStatus.PENDING,
                audit = writtenAudit(null),
            ),
            isNew = true,
        )
        dao.putOrder(order.entity())
        appendChange("MedicalOrder", order.id, "UPSERT", order.asJson(), order.audit.hlc)
        materializeAppointmentReminders(appointment)
        1
    }

    override suspend fun upsertFacility(facility: Facility) = database.withTransaction {
        val value = DirectoryEntryRules.preparedFacility(facility.copy(audit = writtenAudit(facility.audit)))
        dao.putFacility(value.entity())
        appendChange("Facility", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteFacility(facilityId: EntityId) = database.withTransaction {
        val current = requireNotNull(dao.facility(facilityId)) { "Unknown facility $facilityId" }.domain()
        require(current.audit.deletedAt == null) { "Facility is already removed" }
        val linkedDoctors = dao.doctors().map(DoctorEntity::domain).count { it.facilityId == facilityId && it.audit.deletedAt == null }
        require(linkedDoctors == 0) { "Remove or reassign doctors linked to this facility first" }
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putFacility(deleted.entity())
        appendChange("Facility", facilityId, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }
    override suspend fun upsertVisit(visit: Visit) = database.withTransaction {
        requireNotNull(dao.person(visit.personId)) { "Unknown person ${visit.personId}" }
        validateEventOwner(visit.episodeId, visit.personId)
        val value = visit.copy(audit = writtenAudit(visit.audit))
        dao.putVisit(value.entity())
        appendChange("Visit", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun upsertAppointment(appointment: Appointment) = database.withTransaction {
        val existing = dao.appointment(appointment.id)
        val withDoctorDefaults = if (existing == null && appointment.doctorId != null) {
            val doctor = dao.doctors().firstOrNull { it.id == appointment.doctorId }?.domain()
            DoctorDefaults.inheritLeadDays(appointment, doctor)
        } else {
            appointment
        }
        validateAppointment(withDoctorDefaults)
        existing?.let { require(it.personId == withDoctorDefaults.personId) { "An appointment cannot change patient" } }
        val value = withDoctorDefaults.copy(questions = normalizeQuestions(withDoctorDefaults.questions), audit = writtenAudit(withDoctorDefaults.audit))
        dao.putAppointment(value.entity())
        materializeAppointmentReminders(value)
        appendChange("Appointment", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun upsertOrder(order: MedicalOrder) = database.withTransaction {
        val existing = dao.order(order.id)?.domain()
        existing?.let {
            require(it.personId == order.personId && it.appointmentId == order.appointmentId) { "An order cannot change patient or appointment" }
        }
        val value = prepareOrder(order, isNew = existing == null).copy(audit = writtenAudit(order.audit))
        dao.putOrder(value.entity())
        materializeAppointmentReminders(requireNotNull(dao.appointment(value.appointmentId)).domain())
        appendChange("MedicalOrder", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun rescheduleAppointment(appointmentId: EntityId, date: String, dateApproximate: Boolean) = database.withTransaction {
        java.time.LocalDate.parse(date)
        val current = requireMutableAppointment(appointmentId)
        val updated = current.copy(date = date, dateApproximate = dateApproximate, audit = writtenAudit(current.audit))
        dao.putAppointment(updated.entity())
        materializeAppointmentReminders(updated)
        appendChange("Appointment", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun saveAppointmentQuestions(appointmentId: EntityId, questions: List<String>) = database.withTransaction {
        val current = requireMutableAppointment(appointmentId)
        val updated = current.copy(questions = normalizeQuestions(questions), audit = writtenAudit(current.audit))
        dao.putAppointment(updated.entity())
        appendChange("Appointment", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun copyPreviousAppointmentOrders(appointmentId: EntityId): Int = database.withTransaction {
        val target = requireMutableAppointment(appointmentId)
        val candidates = dao.appointments().map(AppointmentEntity::domain)
            .filter { it.id != target.id && it.personId == target.personId && it.status != AppointmentStatus.CANCELLED && it.date < target.date }
            .filter { target.doctorId == null || it.doctorId == target.doctorId }
            .sortedWith(compareByDescending<Appointment> { it.date }.thenByDescending { it.audit.updatedAt }.thenByDescending { it.id })
        var previous: Appointment? = null
        var sourceOrders: List<MedicalOrder> = emptyList()
        for (candidate in candidates) {
            val orders = dao.ordersForAppointment(candidate.id).map(MedicalOrderEntity::domain)
            if (orders.isNotEmpty()) {
                previous = candidate
                sourceOrders = orders
                break
            }
        }
        if (previous == null) return@withTransaction 0
        val existingKeys = dao.ordersForAppointment(target.id).map(MedicalOrderEntity::domain).flatMap(::orderMatchKeys).toMutableSet()
        var copied = 0
        sourceOrders.forEach { source ->
            val sourceKeys = orderMatchKeys(source)
            if (sourceKeys.any(existingKeys::contains)) return@forEach
            existingKeys += sourceKeys
            val value = prepareOrder(
                source.copy(
                    id = freshOrderId(), appointmentId = target.id, personId = target.personId,
                    status = OrderStatus.PENDING, bookedFor = null, fulfilledByDocumentId = null,
                    fulfilledAt = null, skipReason = null, audit = writtenAudit(null),
                ),
                isNew = true,
            )
            dao.putOrder(value.entity())
            appendChange("MedicalOrder", value.id, "UPSERT", value.asJson(), value.audit.hlc)
            copied++
        }
        if (copied > 0) materializeAppointmentReminders(target)
        copied
    }

    override suspend fun setOrderStatus(orderId: EntityId, status: OrderStatus, bookedFor: String?, skipReason: String?) = database.withTransaction {
        val current = requireNotNull(dao.order(orderId)) { "Unknown order $orderId" }.domain()
        val appointment = requireMutableAppointment(current.appointmentId)
        require(appointment.personId == current.personId) { "Order and appointment must belong to the same patient" }
        val normalizedReason = skipReason?.trim()?.takeIf(String::isNotEmpty)
        val updated = when (status) {
            OrderStatus.PENDING -> current.copy(status = status, bookedFor = null, fulfilledByDocumentId = null, fulfilledAt = null, skipReason = null)
            OrderStatus.BOOKED -> current.copy(status = status, bookedFor = requireNotNull(bookedFor) { "Booked date is required" }.also { java.time.LocalDate.parse(it) }, fulfilledByDocumentId = null, fulfilledAt = null, skipReason = null)
            OrderStatus.DONE -> current.copy(status = status, bookedFor = bookedFor?.also { java.time.LocalDate.parse(it) } ?: current.bookedFor, fulfilledAt = current.fulfilledAt ?: clock.millis(), skipReason = null)
            OrderStatus.SKIPPED -> current.copy(status = status, bookedFor = null, fulfilledByDocumentId = null, fulfilledAt = null, skipReason = requireNotNull(normalizedReason) { "Skip reason is required" })
        }.copy(audit = writtenAudit(current.audit))
        dao.putOrder(updated.entity())
        if (updated.status == OrderStatus.DONE) maybeRecordStandingOrderFulfilment(updated)
        materializeAppointmentReminders(appointment)
        appendChange("MedicalOrder", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun upsertLabReport(report: LabReport, results: List<LabResult>) = database.withTransaction {
        val value = report.copy(audit = writtenAudit(report.audit))
        require(results.all { it.labReportId == report.id && it.personId == report.personId })
        val catalog = fullLabCatalog().associateBy { it.code }
        dao.putLabReport(value.entity())
        val stampedResults = results.map { normalizeLabResult(it, catalog[it.code]).copy(audit = writtenAudit(it.audit)) }
        dao.putLabResults(stampedResults.map { it.entity() })
        appendChange("LabReport", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        stampedResults.forEach { appendChange("LabResult", it.id, "UPSERT", it.asJson(), it.audit.hlc) }
    }

    override suspend fun upsertMedicine(medicine: Medicine) {
        require(medicine.salt.isNotBlank() || !medicine.brandName.isNullOrBlank()) { "Medicine name or salt is required" }
        val value = medicine.copy(audit = writtenAudit(medicine.audit))
        put("Medicine", value.id, value.asJson(), value.audit.hlc, value.entity(), HealthDao::putMedicine)
    }

    override suspend fun upsertMedicationPlan(plan: MedicationPlan) = database.withTransaction {
        val requested = plan.copy(audit = writtenAudit(plan.audit))
        validatePlan(requested)
        requireNotNull(dao.medicine(requested.medicineId)) { "Unknown medicine ${requested.medicineId}" }
        val existing = dao.medicationPlan(requested.id)?.domain()
        existing?.let {
            require(it.sameTreatmentAs(requested)) { "Dose and schedule history cannot be rewritten in place; replace the plan" }
            require(requested.inventoryItemId == null || requested.inventoryItemId == it.inventoryItemId) { "Inventory link must be changed through stock adjustment" }
        }
        val value = requested.copy(inventoryItemId = requested.inventoryItemId ?: existing?.inventoryItemId)
        if (value.active) require(dao.activePlanForMedicineOrSalt(value.personId, value.medicineId, value.id, today().toString()) == null) { "An active plan for this medicine or salt already exists; use replaceMedicationPlan" }
        dao.putMedicationPlan(value.entity())
        regenerateDoseReminders(value)
        appendChange("MedicationPlan", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        val linkedInventory = inventoryLinkedToPlan(value)
        if (linkedInventory != null) syncInventoryReminders(linkedInventory)
        maybeSuggestMonitoringStandingOrders(value)
    }

    override suspend fun replaceMedicationPlan(previousPlanId: EntityId, replacement: MedicationPlan) = database.withTransaction {
        val previous = requireNotNull(dao.medicationPlan(previousPlanId)) { "Unknown medication plan $previousPlanId" }.domain()
        performMedicationReplacement(previous, replacement)
    }

    private suspend fun performMedicationReplacement(previous: MedicationPlan, replacement: MedicationPlan) {
        require(previous.active) { "Only an active plan can be replaced" }
        require(replacement.id != previous.id && dao.medicationPlan(replacement.id) == null) { "Replacement needs a new unused plan id" }
        require(replacement.active && replacement.replacedByPlanId == null) { "Replacement must be a new active plan" }
        val previousSalt = dao.medicine(previous.medicineId)?.salt
        val replacementSalt = dao.medicine(replacement.medicineId)?.salt
        require(previous.personId == replacement.personId && (previous.medicineId == replacement.medicineId || previousSalt?.equals(replacementSalt, ignoreCase = true) == true)) { "Replacement must be for the same person and medicine salt" }
        val effectiveDate = java.time.LocalDate.parse(replacement.startDate)
        val timing = PlanRevisionRules.timing(effectiveDate, today())
        PlanRevisionRules.validateEffectiveDate(previous, effectiveDate, today())
        val previousInventory = (previous.inventoryItemId?.let { dao.inventoryItem(it) } ?: dao.inventoryForPlan(previous.id))?.domain()
        previousInventory?.let {
            require(it.personId == previous.personId && it.medicineId == previous.medicineId && (it.planId == null || it.planId == previous.id)) { "Existing inventory does not belong to the previous plan" }
        }
        val transferredInventory = previousInventory?.takeIf {
            previous.medicineId == replacement.medicineId && PlanRevisionRules.transferInventoryImmediately(timing)
        }
        transferredInventory?.let { require(it.unit == inventoryUnit(replacement.doseUnit)) { "Existing inventory unit is incompatible with the replacement plan" } }
        replacement.inventoryItemId?.let { requestedId ->
            require(transferredInventory?.id == requestedId) { "Replacement cannot attach unrelated inventory" }
        }
        val value = replacement.copy(inventoryItemId = transferredInventory?.id, audit = writtenAudit(replacement.audit))
        validatePlan(value)
        require(dao.activePlanForMedicineOrSalt(value.personId, value.medicineId, previous.id, today().toString()) == null) { "Another active plan already exists for this medicine or salt" }
        val previousWithStockLink = if (transferredInventory == null && previousInventory != null) previous.copy(inventoryItemId = previousInventory.id) else previous
        endReplacedPlan(previousWithStockLink, value, clearInventoryLink = transferredInventory != null, timing = timing)
        dao.putMedicationPlan(value.entity())
        transferredInventory?.let {
            val transferred = it.copy(planId = value.id, audit = writtenAudit(it.audit))
            dao.putInventory(transferred.entity())
            appendChange("InventoryItem", transferred.id, "UPSERT", transferred.asJson(), transferred.audit.hlc)
            syncInventoryReminders(transferred)
        }
        regenerateDoseReminders(value)
        appendChange("MedicationPlan", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        maybeSuggestMonitoringStandingOrders(value)
    }

    override suspend fun stopMedicationPlan(planId: EntityId, endDate: String) = database.withTransaction {
        val current = requireNotNull(dao.medicationPlan(planId)) { "Unknown medication plan $planId" }.domain()
        requireNotNull(dao.person(current.personId)) { "Medication plan owner no longer exists" }
        require(current.isCurrentOn(today())) { "Only a current medication plan can be stopped" }
        val end = java.time.LocalDate.parse(endDate)
        require(!end.isBefore(java.time.LocalDate.parse(current.startDate))) { "Stop date cannot be before the plan started" }
        require(!end.isAfter(today())) { "Future stop dates are not supported" }
        current.endDate?.let { require(!end.isAfter(java.time.LocalDate.parse(it))) { "Stop date cannot extend the existing plan end" } }
        val stopped = current.copy(active = false, endDate = end.toString(), audit = writtenAudit(current.audit))
        dao.putMedicationPlan(stopped.entity())
        dismissDoseReminders(current.id)
        deactivateStandingOrdersForPlan(current.id)
        appendChange("MedicationPlan", stopped.id, "UPSERT", stopped.asJson(), stopped.audit.hlc)
        val linkedInventory = inventoryLinkedToPlan(stopped)
        if (linkedInventory != null) syncInventoryReminders(linkedInventory)
    }

    override suspend fun confirmMonitoringStandingOrders(planId: EntityId, everyDays: Int) = database.withTransaction {
        MonitoringStandingOrders.validateEveryDays(everyDays)
        val plan = requireNotNull(dao.medicationPlan(planId)) { "Unknown medication plan $planId" }.domain()
        requireNotNull(dao.person(plan.personId)) { "Medication plan owner no longer exists" }
        val planStart = java.time.LocalDate.parse(plan.startDate)
        val suggested = dao.standingOrders().map(StandingOrderEntity::domain).filter { it.planId == planId && it.status == StandingOrderStatus.SUGGESTED }
        require(suggested.isNotEmpty()) { "No suggested monitoring for this plan" }
        suggested.forEach { order ->
            val confirmed = MonitoringStandingOrders.confirm(order, everyDays).copy(audit = writtenAudit(order.audit))
            dao.putStandingOrder(confirmed.entity())
            appendChange("StandingOrder", confirmed.id, "UPSERT", confirmed.asJson(), confirmed.audit.hlc)
            syncStandingOrderReminders(confirmed, planStart)
        }
    }

    override suspend fun dismissMonitoringStandingOrders(planId: EntityId) = database.withTransaction {
        requireNotNull(dao.medicationPlan(planId)) { "Unknown medication plan $planId" }
        val suggested = dao.standingOrders().map(StandingOrderEntity::domain).filter { it.planId == planId && it.status == StandingOrderStatus.SUGGESTED }
        require(suggested.isNotEmpty()) { "No suggested monitoring for this plan" }
        suggested.forEach { order ->
            val dismissed = MonitoringStandingOrders.dismiss(order).copy(audit = writtenAudit(order.audit))
            dao.putStandingOrder(dismissed.entity())
            appendChange("StandingOrder", dismissed.id, "UPSERT", dismissed.asJson(), dismissed.audit.hlc)
        }
    }

    override suspend fun attachDueStandingOrdersToAppointment(appointmentId: EntityId): Int = database.withTransaction {
        val appointment = requireMutableAppointment(appointmentId)
        val plans = dao.medicationPlans().map(MedicationPlanEntity::domain).associateBy { it.id }
        val catalog = fullLabCatalog()
        val standingOrders = dao.standingOrders().map(StandingOrderEntity::domain)
        val existingOrders = dao.ordersForAppointment(appointmentId).map(MedicalOrderEntity::domain)
        val proposals = StandingOrderFulfilment.proposals(
            appointment = appointment,
            standingOrders = standingOrders,
            plans = plans,
            existingOrders = existingOrders,
            catalog = catalog,
            zoneId = ZoneId.systemDefault(),
            today = today(),
        )
        var attached = 0
        proposals.forEach { proposal ->
            val order = prepareOrder(
                MedicalOrder(
                    id = proposal.orderId,
                    appointmentId = appointmentId,
                    personId = appointment.personId,
                    kind = proposal.kind,
                    labTestCode = proposal.labTestCode,
                    freeText = proposal.freeText,
                    fasting = proposal.fasting,
                    turnaroundDays = proposal.turnaroundDays,
                    status = OrderStatus.PENDING,
                    audit = writtenAudit(null),
                ),
                isNew = true,
            )
            dao.putOrder(order.entity())
            appendChange("MedicalOrder", order.id, "UPSERT", order.asJson(), order.audit.hlc)
            attached++
        }
        if (attached > 0) materializeAppointmentReminders(appointment)
        attached
    }

    override suspend fun upsertInventoryItem(item: InventoryItem) = database.withTransaction {
        require(item.quantityOnHand.isFinite() && item.quantityOnHand >= 0.0) { "Stock quantity must be finite and non-negative" }
        require(item.packSize.isFinite() && item.packSize > 0.0) { "Pack size must be finite and positive" }
        require(item.lowStockDays >= 0) { "Low-stock days cannot be negative" }
        requireNotNull(dao.person(item.personId)) { "Unknown person ${item.personId}" }
        requireNotNull(dao.medicine(item.medicineId)) { "Unknown medicine ${item.medicineId}" }
        item.planId?.let { planId ->
            dao.medicationPlan(planId)?.domain()?.let { plan ->
                require(plan.personId == item.personId && plan.medicineId == item.medicineId) { "Inventory must belong to the plan's person and medicine" }
                require(item.unit == inventoryUnit(plan.doseUnit)) { "Inventory unit must match the plan dose unit" }
            }
        }
        // `quantityOnHand` is the target count, not a stored value: it is an absolute set, so it rewrites the opening
        // balance (a last-writer-wins field on the item) and counts no event. Saving other fields at the count the screen
        // already shows keeps the stored balance, and with it a raw sum that is below zero.
        val existing = dao.inventoryItem(item.id)?.domain()
        val eventSum = dao.inventoryEventSum(item.id)
        val opening = if (existing != null && kotlin.math.abs(item.quantityOnHand - existing.displayQuantity) < STOCK_EPSILON) existing.openingBalance
        else item.quantityOnHand - eventSum
        val value = item.copy(openingBalance = opening, quantityOnHand = opening + eventSum, audit = writtenAudit(item.audit))
        dao.putInventory(value.entity())
        item.planId?.let { planId ->
            dao.medicationPlan(planId)?.domain()?.let { plan ->
                if (plan.inventoryItemId != item.id) {
                    val linked = plan.copy(inventoryItemId = item.id, audit = writtenAudit(plan.audit))
                    dao.putMedicationPlan(linked.entity())
                    appendChange("MedicationPlan", linked.id, "UPSERT", linked.asJson(), linked.audit.hlc)
                }
            }
        }
        appendChange("InventoryItem", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        syncInventoryReminders(value)
    }

    override suspend fun adjustMedicationStock(planId: EntityId, delta: Double, expiryDate: String?, billId: EntityId?): InventoryItem = database.withTransaction {
        require(delta.isFinite() && delta != 0.0) { "Stock adjustment must be a finite non-zero number" }
        require(billId == null || delta > 0.0) { "Only refills can link a pharmacy bill" }
        val plan = requireNotNull(dao.medicationPlan(planId)) { "Unknown medication plan $planId" }.domain()
        requireNotNull(dao.person(plan.personId)) { "Medication plan owner no longer exists" }
        requireNotNull(dao.medicine(plan.medicineId)) { "Medication plan medicine no longer exists" }
        val linkedBill = billId?.let { id ->
            val bill = requireNotNull(dao.bill(id)) { "Unknown bill $id" }.domain()
            require(bill.personId == plan.personId) { "Bill belongs to another patient" }
            RefillBillLinking.validateBillLink(delta, id, bill)
            bill
        }
        val parsedExpiry = expiryDate?.trim()?.takeIf(String::isNotEmpty)?.also { java.time.LocalDate.parse(it) }
        val current = (plan.inventoryItemId?.let { dao.inventoryItem(it) } ?: dao.inventoryForPlan(plan.id))?.domain()
        current?.let {
            require(it.personId == plan.personId && it.medicineId == plan.medicineId && (it.planId == null || it.planId == plan.id)) { "Inventory does not belong to this medication plan" }
            require(it.unit == inventoryUnit(plan.doseUnit)) { "Inventory unit must match the plan dose unit" }
        }
        val newQuantity = (current?.quantityOnHand ?: 0.0) + delta
        require(newQuantity.isFinite() && newQuantity >= 0.0) { "Stock adjustment cannot make quantity negative" }
        val nowMillis = clock.millis()
        val reason = RefillBillLinking.eventReason(delta)
        // A delta is an event: the stock is recomputed from it below, and the opening balance stays as it was (0 for a new
        // item). The item row itself is only written, versioned and logged when a field other than the count changed
        // (refill time, expiry, plan link). A bare count change must not re-send the row, because its stale opening
        // balance would overwrite another phone's later absolute set.
        val revised = current?.copy(
            planId = plan.id,
            expiryDate = parsedExpiry ?: current.expiryDate,
            lastRefillAt = if (reason == InventoryEventReason.REFILL) nowMillis else current.lastRefillAt,
        )
        val itemChanged = current == null || revised != current
        val updated = when {
            current == null -> InventoryItem(
                id = idGenerator(), personId = plan.personId, medicineId = plan.medicineId, planId = plan.id,
                unit = inventoryUnit(plan.doseUnit), quantityOnHand = newQuantity, packSize = maxOf(delta, 1.0),
                expiryDate = parsedExpiry, lastRefillAt = if (reason == InventoryEventReason.REFILL) nowMillis else null,
                openingBalance = 0.0, audit = writtenAudit(null),
            )
            itemChanged -> requireNotNull(revised).copy(audit = writtenAudit(current.audit))
            else -> current
        }
        if (itemChanged) dao.putInventory(updated.entity())
        if (plan.inventoryItemId != updated.id) {
            val linked = plan.copy(inventoryItemId = updated.id, audit = writtenAudit(plan.audit))
            dao.putMedicationPlan(linked.entity())
            appendChange("MedicationPlan", linked.id, "UPSERT", linked.asJson(), linked.audit.hlc)
        }
        val event = InventoryEventEntity(
            idGenerator(),
            updated.id,
            nowMillis,
            delta,
            reason.name,
            null,
            null,
            linkedBill?.id,
        )
        dao.putInventoryEvent(event)
        val stocked = requireNotNull(dao.recomputeInventoryQuantity(updated.id)).domain()
        if (itemChanged) appendChange("InventoryItem", updated.id, "UPSERT", stocked.asJson(), updated.audit.hlc)
        appendChange(
            "InventoryEvent",
            event.id,
            "UPSERT",
            buildString {
                append("{\"inventoryItemId\":")
                append(updated.id.asJson())
                append(",\"delta\":")
                append(delta)
                append(",\"reason\":\"")
                append(reason.name)
                append("\"")
                linkedBill?.id?.let { append(",\"billId\":${it.asJson()}") }
                append("}")
            },
            nextTick(),
        )
        syncInventoryReminders(stocked)
        stocked
    }

    override suspend fun reconcileInhaler(planId: EntityId, deviceCounterPuffs: Double, syncAppStock: Boolean): InventoryItem = database.withTransaction {
        InhalerReconciliation.validateDeviceCounter(deviceCounterPuffs)
        val plan = requireNotNull(dao.medicationPlan(planId)) { "Unknown medication plan $planId" }.domain()
        requireNotNull(dao.person(plan.personId)) { "Medication plan owner no longer exists" }
        val current = requireNotNull(plan.inventoryItemId?.let { dao.inventoryItem(it) } ?: dao.inventoryForPlan(plan.id)) { "Add inhaler stock before recording the device counter" }.domain()
        require(InhalerReconciliation.eligible(current, plan)) { "Only puff-count inhaler stock can be reconciled" }
        val nowMillis = clock.millis()
        // Syncing the app count to the device is an absolute set: the opening balance moves so the stored stock equals the
        // counter on top of this phone's events, and the set travels with the item row. The history entry is an event
        // that counts nothing (delta 0); the change is in its note.
        val shown = current.displayQuantity
        val delta = if (syncAppStock) InhalerReconciliation.syncDelta(shown, deviceCounterPuffs) else 0.0
        if (syncAppStock) {
            require(shown + delta >= 0.0) { "Device counter cannot make stock negative" }
        }
        val eventSum = dao.inventoryEventSum(current.id)
        val opening = if (syncAppStock) deviceCounterPuffs - eventSum else current.openingBalance
        val updated = current.copy(
            openingBalance = opening,
            quantityOnHand = opening + eventSum,
            deviceCounterPuffs = deviceCounterPuffs,
            deviceCounterAt = nowMillis,
            audit = writtenAudit(current.audit),
        )
        dao.putInventory(updated.entity())
        if (syncAppStock && delta != 0.0) {
            val counterText = if (deviceCounterPuffs % 1.0 == 0.0) deviceCounterPuffs.toLong().toString() else deviceCounterPuffs.toString()
            val note = "Inhaler device counter reconciliation: set to $counterText puffs"
            val event = InventoryEventEntity(
                idGenerator(),
                updated.id,
                nowMillis,
                0.0,
                InventoryEventReason.ADJUST.name,
                note,
                null,
                null,
            )
            dao.putInventoryEvent(event)
            appendChange(
                "InventoryEvent",
                event.id,
                "UPSERT",
                "{\"inventoryItemId\":${updated.id.asJson()},\"delta\":0.0,\"reason\":\"ADJUST\",\"note\":${note.asJson()}}",
                nextTick(),
            )
        }
        appendChange("InventoryItem", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        syncInventoryReminders(updated)
        updated
    }

    override suspend fun logDose(command: LogDose): DoseEvent = database.withTransaction {
        val plan = requireNotNull(dao.medicationPlan(command.planId)) { "Unknown medication plan ${command.planId}" }.domain()
        requireNotNull(dao.person(plan.personId)) { "Medication plan owner no longer exists" }
        dao.doseEventByKey(command.idempotencyKey)?.domain()?.let {
            require(it.planId == plan.id && it.personId == plan.personId) { "Idempotency key belongs to another dose" }
            return@withTransaction it
        }
        require(plan.isCurrentOn(today())) { "Inactive, future, or ended medication plans cannot accept new dose logs" }
        require(command.loggedAt <= clock.millis()) { "Dose log time cannot be in the future" }
        val loggedDate = Instant.ofEpochMilli(command.loggedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        require(!loggedDate.isBefore(java.time.LocalDate.parse(plan.startDate)) && (plan.endDate == null || !loggedDate.isAfter(java.time.LocalDate.parse(plan.endDate)))) { "Dose log date is outside the medication plan" }
        if (command.action != DoseAction.SNOOZED && command.scheduledAt != null) {
            dao.terminalDoseEvent("${plan.id}:${command.scheduledAt}")?.domain()?.let { return@withTransaction it }
        }
        val expected = command.scheduledAt?.let { scheduledAt ->
            require(plan.scheduleType != ScheduleType.AS_NEEDED) { "As-needed doses do not have scheduled occurrences" }
            val instant = Instant.ofEpochMilli(scheduledAt)
            MedicationSchedule.occurrences(plan, instant, instant.plusMillis(1), ZoneId.systemDefault()).singleOrNull()
                ?: error("Dose does not match a scheduled occurrence")
        }
        val amount = command.amount ?: expected?.amount ?: plan.doseAmount
        require(amount.isFinite() && amount >= 0.0) { "Dose amount must be a finite non-negative number" }
        if (command.action == DoseAction.TAKEN) require(amount > 0.0) { "Taken dose must be positive" }
        expected?.let { require(command.action == DoseAction.SNOOZED || amount == it.amount) { "Amount must match the scheduled dose" } }
        val event = DoseEvent(idGenerator(), plan.id, plan.personId, command.scheduledAt, command.loggedAt, command.action, amount, deviceId, command.loggedByUser, command.note, command.idempotencyKey)
        if (dao.insertDoseEvent(event.entity()) == -1L) return@withTransaction requireNotNull(dao.doseEventByKey(command.idempotencyKey)).domain()
        if (command.action == DoseAction.TAKEN) {
            (plan.inventoryItemId?.let { dao.inventoryItem(it) } ?: dao.inventoryForPlan(plan.id))?.domain()?.let { item ->
                require(item.personId == plan.personId && item.medicineId == plan.medicineId && (item.planId == null || item.planId == plan.id)) { "Inventory does not belong to this medication plan" }
                require(item.unit == inventoryUnit(plan.doseUnit)) { "Inventory unit must match the plan dose unit" }
                // The event records what this phone actually took off: the dose, but never more than the stock it can see
                // (the count reads zero, not below). Only the event travels; the item row is not re-sent, because its
                // opening balance is another phone's to set. Each phone recomputes the stock from the events it holds.
                val applied = minOf(amount, maxOf(item.quantityOnHand, 0.0))
                val inventoryEvent = InventoryEventEntity(idGenerator(), item.id, command.loggedAt, 0.0 - applied, InventoryEventReason.DOSE.name, command.note, event.id, null)
                dao.putInventoryEvent(inventoryEvent)
                val updated = requireNotNull(dao.recomputeInventoryQuantity(item.id)).domain()
                // The whole event, as a checkpoint carries it: `at` is the dose's loggedAt and `note` the dose's note, neither of which
                // the change's own time or a bare patch could give the other phones.
                appendChange("InventoryEvent", inventoryEvent.id, "UPSERT", inventoryEvent.domain().asJson(), nextTick())
                syncInventoryReminders(updated)
            }
        }
        appendChange("DoseEvent", event.id, "UPSERT", event.asJson(), nextTick())
        completeDoseReminderForEvent(event, plan, expected)
        event
    }

    override suspend fun undoDoseEvent(eventId: EntityId) = database.withTransaction {
        val event = requireNotNull(dao.doseEvent(eventId)?.domain()) { "This dose was already undone or no longer exists." }
        require(event.loggedByDeviceId == deviceId) { "Only the device that logged a dose can undo it." }
        require(event.action == DoseAction.TAKEN || event.action == DoseAction.SKIPPED) { "Only a taken or skipped dose can be undone." }
        val now = clock.millis()
        // The window runs from when the dose was written, not from `loggedAt`: a dose logged at a different, earlier
        // time ("taken at 8:05" entered at 9:30) must still be undoable for 10 minutes after the tap.
        // The change log's first UPSERT row for the dose holds that moment; `loggedAt` is the fallback.
        val writtenAt = dao.doseEventWrittenAt(event.id, deviceId) ?: event.loggedAt
        require(now - writtenAt <= UNDO_DOSE_WINDOW_MILLIS) { "A dose can only be undone within 10 minutes of logging it." }

        dao.inventoryEventForDose(event.id)?.domain()?.let { stockEvent ->
            dao.inventoryItem(stockEvent.inventoryItemId)?.domain()?.let { item ->
                // A compensating event, like the dose: only it travels, and the stock is recomputed on each phone.
                val compensation = InventoryEventEntity(idGenerator(), item.id, now, 0.0 - stockEvent.delta, InventoryEventReason.ADJUST.name, "Dose undone", null, null)
                dao.putInventoryEvent(compensation)
                val restored = requireNotNull(dao.recomputeInventoryQuantity(item.id)).domain()
                appendChange("InventoryEvent", compensation.id, "UPSERT", compensation.domain().asJson(), nextTick())
                syncInventoryReminders(restored)
            }
        }

        // Two phones can have logged the same slot (both events are kept): removing this one hands the keys it held to the other.
        DoseEventElection.remove(dao, event.id)

        event.scheduledAt?.let { scheduledAt ->
            val reminder = dao.reminder(DoseReminderCompletion.reminderId(event.planId, scheduledAt))?.domain()
            // The slot stays done while another phone's taken or skipped dose for it remains.
            if (reminder != null && reminder.state == ReminderState.DONE && dao.terminalDoseCandidates(event.planId, scheduledAt).isEmpty()) {
                // The state before the log is not stored. A reminder that was pushed back, or that has a snooze logged for it, was snoozed.
                val wasSnoozed = reminder.fireAt != reminder.originalFireAt || dao.snoozeEventCount(event.planId, scheduledAt) > 0
                // A slot of an earlier day is no longer on Today (its board only lists the current day), and a SCHEDULED row for a
                // past slot is one that nothing regenerates or clears on the other phones: it is closed (DISMISSED) instead of reopened.
                val reopened = when {
                    isBeforeToday(reminder.originalFireAt) -> ReminderState.DISMISSED
                    wasSnoozed -> ReminderState.SNOOZED
                    else -> ReminderState.SCHEDULED
                }
                transitionReminder(reminder) { it.copy(state = reopened) }
            }
        }

        appendChange("DoseEvent", event.id, "DELETE", "{\"deletedAt\":$now,\"reason\":\"UNDO\"}", nextTick())
    }

    /** Whether a slot falls on a local calendar day before today, the day boundary the Today board lists doses by. */
    private fun isBeforeToday(at: Long): Boolean =
        Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().isBefore(today())

    /**
     * Moves the dose reminder of the logged slot: DONE for a taken or skipped dose, SNOOZED for a snooze. A phone that holds no
     * row for the slot (it was not running when the slot was materialized, or pulled the plan after it) builds it the way the
     * materializer does and logs it, so the row exists on this phone as on the ones that import the dose. Only for taken and
     * skipped: a snooze for a slot with no row has nothing to move.
     */
    private suspend fun completeDoseReminderForEvent(event: DoseEvent, plan: MedicationPlan, expected: com.familyhealth.app.domain.logic.ScheduledDose?) {
        val scheduledAt = event.scheduledAt ?: return
        if (event.action !in setOf(DoseAction.TAKEN, DoseAction.SKIPPED, DoseAction.SNOOZED)) return
        val reminderId = DoseReminderCompletion.reminderId(event.planId, scheduledAt)
        val reminder = dao.reminder(reminderId)?.domain() ?: run {
            if (event.action == DoseAction.SNOOZED || expected == null) return
            transitionReminder(derivedDoseReminder(plan, expected)) { it.copy(state = ReminderState.DONE) }
            return
        }
        if (reminder.state in setOf(ReminderState.DONE, ReminderState.DISMISSED)) return
        val nextState = when (event.action) {
            DoseAction.TAKEN, DoseAction.SKIPPED -> ReminderState.DONE
            DoseAction.SNOOZED -> ReminderState.SNOOZED
            else -> return
        }
        if (reminder.state == nextState) return
        transitionReminder(reminder) { it.copy(state = nextState) }
    }

    override suspend fun logMedicationSideEffect(planId: EntityId, text: String): MedicationSideEffect = database.withTransaction {
        val plan = requireNotNull(dao.medicationPlan(planId)?.domain()) { "Unknown medication plan $planId" }
        requireNotNull(dao.person(plan.personId)) { "Medication plan owner no longer exists" }
        val value = SideEffectRules.prepared(plan, text, clock.millis(), idGenerator(), writtenAudit(null))
        dao.putMedicationSideEffect(value.entity())
        appendChange("MedicationSideEffect", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        value
    }

    override suspend fun upsertVital(vital: Vital) {
        val person = requireNotNull(dao.person(vital.personId)?.domain()) { "Unknown person ${vital.personId}" }
        // dao.visit / dao.document skip soft-deleted rows, so a deleted target arrives here as null and is rejected.
        val visit = vital.visitId?.let { dao.visit(it)?.domain() }
        val document = vital.documentId?.let { dao.document(it)?.domain() }
        VitalRules.requireValidLinks(vital, visit, document)
        val value = VitalRules.preparedForUpsert(vital, person).copy(audit = writtenAudit(vital.audit))
        put("Vital", value.id, value.asJson(), value.audit.hlc, value.entity(), HealthDao::putVital)
    }

    override suspend fun upsertLabTestAlias(alias: LabTestAlias) = database.withTransaction {
        val catalog = fullLabCatalog()
        val facilities = dao.facilities().map(FacilityEntity::domain)
        val existing = dao.labTestAliases().map(LabTestAliasEntity::domain)
        val value = LabAliasRules.preparedForUpsert(alias.copy(audit = writtenAudit(alias.audit)), catalog, facilities, existing)
        dao.putLabTestAlias(value.entity())
        appendChange("LabTestAlias", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteLabTestAlias(aliasId: EntityId) = database.withTransaction {
        val current = requireNotNull(dao.labTestAlias(aliasId)) { "Unknown alias $aliasId" }.domain()
        require(current.audit.deletedAt == null) { "Alias is already removed" }
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putLabTestAlias(deleted.entity())
        appendChange("LabTestAlias", aliasId, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    /**
     * The catalog every read uses: the bundled tests and panels, then the household's live custom tests. The one place that
     * joins them, so normalization, trends, review mapping, alias validation and orders all see the same list.
     */
    private suspend fun fullLabCatalog(): List<LabTest> {
        val builtIn = dao.labCatalog().map(LabTestEntity::domain)
        return LabCustomTestRules.merged(builtIn, dao.labCustomTests().map(LabCustomTestEntity::domain))
    }

    override suspend fun upsertLabCustomTest(test: LabCustomTest, isNew: Boolean) = database.withTransaction {
        val builtIn = dao.labCatalog().map(LabTestEntity::domain)
        val live = dao.labCustomTests().map(LabCustomTestEntity::domain)
        val prepared = LabCustomTestRules.preparedForUpsert(test, builtIn, live, isNew)
        // A removed test can be added again under its code: the row is revived, keeping its creation time.
        val previous = dao.labCustomTestIncludingDeleted(prepared.code)?.domain()?.audit
        val value = prepared.copy(audit = writtenAudit(previous ?: test.audit).copy(deletedAt = null))
        dao.putLabCustomTest(value.entity())
        appendChange("LabCustomTest", value.code, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteLabCustomTest(code: String) = database.withTransaction {
        val key = LabCustomTestRules.normalizedCode(code)
        val current = requireNotNull(dao.labCustomTestIncludingDeleted(key)) { "Unknown lab test $key" }.domain()
        require(current.audit.deletedAt == null) { "Lab test is already removed" }
        LabCustomTestRules.removalBlock(dao.liveLabResultCountForCode(key), dao.liveLabAliasCountForCode(key))
            ?.let { reason -> throw IllegalArgumentException(reason) }
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putLabCustomTest(deleted.entity())
        appendChange("LabCustomTest", key, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    override suspend fun upsertMedicineCatalogEntry(entry: MedicineCatalogEntry) = database.withTransaction {
        val prepared = MedicineCatalogRules.prepared(entry)
        val id = prepared.id.ifBlank { idGenerator() }
        // An edit keeps the entry's creation time; saving one that was removed revives it.
        val previous = dao.medicineCatalogCustomIncludingDeleted(id)?.domain()?.audit
        val value = prepared.copy(id = id, audit = writtenAudit(previous).copy(deletedAt = null))
        dao.putMedicineCatalogCustom(value.entity())
        appendChange("MedicineCatalogEntry", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun softDeleteMedicineCatalogEntry(id: EntityId) = database.withTransaction {
        val current = requireNotNull(dao.medicineCatalogCustomIncludingDeleted(id)) { "Unknown medicine catalog entry $id" }.domain()
        require(current.audit.deletedAt == null) { "Medicine catalog entry is already removed" }
        val deleted = current.copy(audit = writtenAudit(current.audit).copy(deletedAt = clock.millis()))
        dao.putMedicineCatalogCustom(deleted.entity())
        appendChange("MedicineCatalogEntry", id, "DELETE", deleted.asJson(), deleted.audit.hlc)
    }

    override suspend fun upsertSymptom(entry: SymptomEntry) {
        requireNotNull(dao.person(entry.personId)) { "Unknown person ${entry.personId}" }
        val prepared = SymptomDiaryRules.preparedEntry(entry, java.time.LocalDate.now())
        val existing = dao.symptoms().map(com.familyhealth.app.data.local.SymptomEntity::domain)
            .firstOrNull { it.personId == prepared.personId && it.date == prepared.date && it.audit.deletedAt == null }
        require(existing == null || existing.id == prepared.id) { "Only one diary entry is allowed per day" }
        val value = prepared.copy(audit = writtenAudit(prepared.audit))
        put("SymptomEntry", value.id, value.asJson(), value.audit.hlc, value.entity(), HealthDao::putSymptom)
    }

    override suspend fun upsertFeverEpisode(episode: FeverEpisode) = database.withTransaction {
        require(episode.startedAt > 0L && (episode.endedAt == null || episode.endedAt >= episode.startedAt))
        requireNotNull(dao.person(episode.personId)) { "Unknown person ${episode.personId}" }
        if (episode.endedAt == null) {
            val otherOpen = dao.feverEpisodes().map(FeverEpisodeEntity::domain).any {
                it.personId == episode.personId && it.id != episode.id && it.endedAt == null && it.audit.deletedAt == null
            }
            require(!otherOpen) { "End the current fever episode before starting another" }
        } else {
            val lastReading = dao.feverReadings().map(FeverReadingEntity::domain)
                .filter { it.episodeId == episode.id && it.audit.deletedAt == null }
                .maxOfOrNull { it.at } ?: episode.startedAt
            require(episode.endedAt >= lastReading) { "End time must be after the last reading" }
        }
        val value = episode.copy(audit = writtenAudit(episode.audit))
        dao.putFeverEpisode(value.entity())
        appendChange("FeverEpisode", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun upsertFeverReading(reading: FeverReading) = database.withTransaction {
        val episode = requireNotNull(dao.feverEpisode(reading.episodeId)) { "Unknown fever episode ${reading.episodeId}" }.domain()
        require(episode.endedAt == null) { "This fever episode has ended" }
        require(reading.personId == episode.personId && reading.at >= episode.startedAt)
        validateTemperature(reading.temperature, reading.unit)
        reading.medicinePlanId?.let { planId ->
            val plan = requireNotNull(dao.medicationPlan(planId)?.domain()) { "Unknown medicine plan $planId" }
            require(plan.personId == reading.personId && plan.scheduleType == ScheduleType.AS_NEEDED && plan.audit.deletedAt == null) {
                "Fever medicine must come from this person's as-needed plan"
            }
            require(reading.doseGiven != null && reading.doseGiven > 0.0) { "Enter the amount given" }
            require(reading.medicineFreeText.isNullOrBlank())
        } ?: reading.medicineFreeText?.trim()?.takeIf(String::isNotEmpty)?.let {
            require(reading.doseGiven != null && reading.doseGiven > 0.0) { "Enter the amount given" }
        } ?: require(reading.doseGiven == null) { "Amount is only recorded with a medicine" }
        val value = reading.copy(audit = writtenAudit(reading.audit))
        dao.putFeverReading(value.entity())
        appendChange("FeverReading", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun upsertImmunization(immunization: Immunization) = database.withTransaction {
        val person = requireNotNull(dao.person(immunization.personId)?.domain()) { "Unknown person ${immunization.personId}" }
        val existing = dao.immunization(immunization.id)?.domain()
        if (immunization.status == ImmunizationStatus.SKIPPED) {
            require(existing == null || existing.status in setOf(ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE)) {
                "Only due or overdue vaccines can be skipped"
            }
        }
        val value = ImmunizationRules.preparedForUpsert(
            immunization.copy(audit = writtenAudit(immunization.audit)),
            person.dateOfBirth,
            java.time.LocalDate.now(),
        )
        val duplicate = dao.immunizations().map(ImmunizationEntity::domain).firstOrNull {
            it.id != value.id && it.personId == value.personId && VaccineKey.of(it) == VaccineKey.of(value)
        }
        require(duplicate == null) { "This vaccine dose is already on ${person.name}'s record." }
        dao.putImmunization(value.entity())
        appendChange("Immunization", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        syncVaccineReminders(person, value)
    }

    override suspend fun skipImmunization(immunizationId: EntityId, reason: String) = database.withTransaction {
        val current = requireNotNull(dao.immunization(immunizationId)?.domain()) { "Unknown immunization $immunizationId" }
        require(current.status in setOf(ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE)) {
            "Only due or overdue vaccines can be skipped"
        }
        val person = requireNotNull(dao.person(current.personId)?.domain())
        val value = ImmunizationRules.preparedForUpsert(
            current.copy(status = ImmunizationStatus.SKIPPED, skipReason = reason, audit = writtenAudit(current.audit)),
            person.dateOfBirth,
            java.time.LocalDate.now(),
        )
        dao.putImmunization(value.entity())
        appendChange("Immunization", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        syncVaccineReminders(person, value)
    }
    override suspend fun upsertBill(bill: Bill) = database.withTransaction {
        require(bill.amount >= 0.0 && bill.amount.isFinite())
        requireNotNull(dao.person(bill.personId)) { "Unknown person ${bill.personId}" }
        validateEventOwner(bill.episodeId, bill.personId)
        bill.facilityId?.let { facilityId ->
            val facility = requireNotNull(dao.facility(facilityId)) { "Unknown facility $facilityId" }
            require(facility.audit.deletedAt == null) { "Facility is no longer available" }
        }
        val value = bill.copy(audit = writtenAudit(bill.audit))
        dao.putBill(value.entity())
        appendChange("Bill", value.id, "UPSERT", value.asJson(), value.audit.hlc)
    }

    override suspend fun updateBillClaimStatus(billId: EntityId, status: ClaimStatus) = database.withTransaction {
        val current = requireNotNull(dao.bill(billId)) { "Unknown bill $billId" }.domain()
        requireNotNull(dao.person(current.personId)) { "Unknown person ${current.personId}" }
        val document = dao.document(current.documentId)?.domain()
        require(com.familyhealth.app.domain.logic.BillClaimRules.canUpdateClaimStatus(document)) {
            com.familyhealth.app.domain.logic.BillClaimRules.blockedReason
        }
        val updated = current.copy(insuranceClaimStatus = status, audit = writtenAudit(current.audit))
        dao.putBill(updated.entity())
        appendChange("Bill", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun updateBillFacility(billId: EntityId, facilityId: EntityId?) = database.withTransaction {
        val current = requireNotNull(dao.bill(billId)) { "Unknown bill $billId" }.domain()
        requireNotNull(dao.person(current.personId)) { "Unknown person ${current.personId}" }
        val document = dao.document(current.documentId)?.domain()
        require(com.familyhealth.app.domain.logic.BillFacilityRules.canMapFacility(document)) {
            com.familyhealth.app.domain.logic.BillFacilityRules.blockedReason
        }
        facilityId?.let { id ->
            val facility = requireNotNull(dao.facility(id)) { "Unknown facility $id" }
            require(facility.audit.deletedAt == null) { "Facility is no longer available" }
        }
        val updated = current.copy(facilityId = facilityId, audit = writtenAudit(current.audit))
        dao.putBill(updated.entity())
        appendChange("Bill", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    override suspend fun restoreHistoryVersion(entityType: String, entityId: EntityId, changeSequence: Long): HistoryRestoreResult = try {
        database.withTransaction { restoreHistoryVersionInTransaction(entityType, entityId, changeSequence) }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: IllegalArgumentException) {
        // A rule of the type's own upsert said no (or the stored version would not decode); the transaction rolled back.
        HistoryRestoreResult.Refused(failure.message ?: HistoryRestoreRules.GENERIC_FAILURE)
    } catch (failure: IllegalStateException) {
        HistoryRestoreResult.Refused(failure.message ?: HistoryRestoreRules.GENERIC_FAILURE)
    }

    /**
     * The checks first, the write last, and the write is always the type's own upsert: a fresh version, a logged change, the
     * type's validation and its derived state (a lab result's flag, an order's reminders). The current row's audit goes in, so
     * `createdAt` is kept and a removed record is never brought back. Nothing linked to the record is touched.
     */
    private suspend fun restoreHistoryVersionInTransaction(entityType: String, entityId: EntityId, changeSequence: Long): HistoryRestoreResult {
        if (!HistoryRestoreRules.isRestorableType(entityType)) return HistoryRestoreResult.Refused(HistoryRestoreRules.NOT_RESTORABLE_TYPE)
        val entry = dao.changeBySequence(changeSequence)?.takeIf { it.entityType == entityType && it.entityId == entityId }
            ?: return HistoryRestoreResult.Refused(HistoryRestoreRules.VERSION_NOT_FOUND)
        HistoryRestoreRules.refusalFor(entityType, entry.operation, entry.fieldPatchJson)?.let { return HistoryRestoreResult.Refused(it) }
        val latest = dao.changesForEntity(entityType, entityId).firstOrNull()
        if (latest?.sequence == entry.sequence) return HistoryRestoreResult.AlreadyCurrent
        val patch = entry.fieldPatchJson
        return when (entityType) {
            "Vital" -> restoreWholeRow<Vital>(
                version = patch.fromJsonOrNull<Vital>()?.takeIf { it.id == entityId },
                current = dao.vitalIncludingDeleted(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    sameValue(restored.personId, now.personId, null)
                        ?: removedParent("the visit", restored.visitId) { dao.visit(it) != null }
                        ?: removedParent("the document", restored.documentId) { dao.document(it) != null }
                },
                write = { upsertVital(it) },
            )
            "LabResult" -> restoreWholeRow<LabResult>(
                version = patch.fromJsonOrNull<LabResult>()?.takeIf { it.id == entityId },
                current = dao.labResult(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    sameValue(restored.personId, now.personId, null)
                        ?: sameValue(restored.labReportId, now.labReportId, "lab report")
                        ?: removedParent("the lab report", restored.labReportId) { dao.labReport(it) != null }
                },
                // The same steps upsertLabReport takes for each result (range check, canonical value and flag, a fresh version),
                // without rewriting the report beside it.
                write = { restored ->
                    val test = fullLabCatalog().firstOrNull { it.code == restored.code }
                    val stamped = normalizeLabResult(restored, test).copy(audit = writtenAudit(restored.audit))
                    dao.putLabResults(listOf(stamped.entity()))
                    appendChange("LabResult", stamped.id, "UPSERT", stamped.asJson(), stamped.audit.hlc)
                },
            )
            "LabReport" -> restoreWholeRow<LabReport>(
                version = patch.fromJsonOrNull<LabReport>()?.takeIf { it.id == entityId },
                current = dao.labReport(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    sameValue(restored.personId, now.personId, null)
                        ?: sameValue(restored.documentId, now.documentId, "document")
                        ?: removedParent("the document", restored.documentId) { dao.document(it) != null }
                        ?: removedParent("the facility", restored.facilityId) { facilityIsLive(it) }
                },
                // The report alone: its results are separate records with their own history.
                write = { upsertLabReport(it, emptyList()) },
            )
            "MedicalOrder" -> restoreWholeRow<MedicalOrder>(
                version = patch.fromJsonOrNull<MedicalOrder>()?.takeIf { it.id == entityId },
                current = dao.order(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    sameValue(restored.personId, now.personId, null)
                        ?: sameValue(restored.appointmentId, now.appointmentId, "appointment")
                        ?: removedParent("the appointment", restored.appointmentId) { dao.appointment(it) != null }
                },
                write = { upsertOrder(it) },
            )
            "Allergy" -> restoreWholeRow<Allergy>(
                version = patch.fromJsonOrNull<Allergy>()?.takeIf { it.id == entityId },
                current = dao.allergy(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now -> sameValue(restored.personId, now.personId, null) },
                write = { upsertAllergy(it) },
            )
            "Condition" -> restoreWholeRow<HealthCondition>(
                version = patch.fromJsonOrNull<HealthCondition>()?.takeIf { it.id == entityId },
                current = dao.condition(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now -> sameValue(restored.personId, now.personId, null) },
                write = { upsertCondition(it) },
            )
            "Doctor" -> restoreWholeRow<Doctor>(
                version = patch.fromJsonOrNull<Doctor>()?.takeIf { it.id == entityId },
                current = dao.doctor(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, _ -> removedParent("the facility", restored.facilityId) { facilityIsLive(it) } },
                write = { upsertDoctor(it) },
            )
            "Facility" -> restoreWholeRow<Facility>(
                version = patch.fromJsonOrNull<Facility>()?.takeIf { it.id == entityId },
                current = dao.facility(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { _, _ -> null },
                write = { upsertFacility(it) },
            )
            "HealthEvent" -> restoreWholeRow<HealthEvent>(
                version = patch.fromJsonOrNull<HealthEvent>()?.takeIf { it.id == entityId },
                current = dao.healthEvent(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    sameValue(restored.personId, now.personId, null)
                        ?: removedParent("the doctor", restored.doctorId) { doctorIsLive(it) }
                        ?: removedParent("the facility", restored.facilityId) { facilityIsLive(it) }
                        ?: removedParent("the related health event", restored.relatedEventId) { dao.healthEvent(it) != null }
                },
                write = { upsertHealthEvent(it) },
            )
            "Visit" -> restoreWholeRow<Visit>(
                version = patch.fromJsonOrNull<Visit>()?.takeIf { it.id == entityId },
                current = dao.visit(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    sameValue(restored.personId, now.personId, null)
                        ?: removedParent("the doctor", restored.doctorId) { doctorIsLive(it) }
                        ?: removedParent("the facility", restored.facilityId) { facilityIsLive(it) }
                        ?: removedParent("the health event", restored.episodeId) { dao.healthEvent(it) != null }
                        ?: removedParent("the prescription", restored.prescriptionId) { dao.prescription(it) != null }
                        ?: removedParent("the next appointment", restored.nextAppointmentId) { dao.appointment(it) != null }
                        // Only a document the old version adds back: one the visit still lists is not this restore's doing.
                        ?: (restored.documentIds - now.documentIds.toSet()).firstOrNull { dao.document(it) == null }
                            ?.let { HistoryRestoreRules.parentRemoved("a document") }
                },
                write = { upsertVisit(it) },
            )
            "Bill" -> restoreWholeRow<Bill>(
                version = patch.fromJsonOrNull<Bill>()?.takeIf { it.id == entityId },
                current = dao.bill(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    val document = dao.document(now.documentId)?.domain()
                    sameValue(restored.personId, now.personId, null)
                        ?: sameValue(restored.documentId, now.documentId, "document")
                        ?: removedParent("the facility", restored.facilityId) { facilityIsLive(it) }
                        ?: removedParent("the health event", restored.episodeId) { dao.healthEvent(it) != null }
                        // The same gates the claim and facility edits have: an unreviewed bill's claim and facility are not changed here either.
                        ?: BillClaimRules.blockedReason.takeIf {
                            restored.insuranceClaimStatus != now.insuranceClaimStatus && !BillClaimRules.canUpdateClaimStatus(document)
                        }
                        ?: BillFacilityRules.blockedReason.takeIf {
                            restored.facilityId != now.facilityId && !BillFacilityRules.canMapFacility(document)
                        }
                },
                write = { upsertBill(it) },
            )
            "Person" -> restoreWholeRow<Person>(
                version = patch.fromJsonOrNull<Person>()?.takeIf { it.id == entityId },
                current = dao.person(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                // The photo is a file on one phone: an old version's path may name a file that is gone, so the current photo stays.
                adjust = { restored, now -> restored.copy(photoPath = now.photoPath) },
                refusal = { restored, _ -> removedParent("the related person", restored.relatedPersonId) { dao.person(it) != null } },
                write = { upsertPerson(it) },
            )
            "Immunization" -> restoreWholeRow<Immunization>(
                version = patch.fromJsonOrNull<Immunization>()?.takeIf { it.id == entityId },
                current = dao.immunization(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now ->
                    sameValue(restored.personId, now.personId, null)
                        ?: removedParent("the facility", restored.facilityId) { facilityIsLive(it) }
                        ?: removedParent("the document", restored.documentId) { dao.document(it) != null }
                },
                write = { upsertImmunization(it) },
            )
            "SymptomEntry" -> restoreWholeRow<SymptomEntry>(
                version = patch.fromJsonOrNull<SymptomEntry>()?.takeIf { it.id == entityId },
                current = dao.symptomIncludingDeleted(entityId)?.domain(),
                auditOf = { it.audit }, withAudit = { row, audit -> row.copy(audit = audit) },
                refusal = { restored, now -> sameValue(restored.personId, now.personId, null) },
                write = { upsertSymptom(it) },
            )
            else -> HistoryRestoreResult.Refused(HistoryRestoreRules.NOT_RESTORABLE_TYPE)
        }
    }

    /**
     * The shared shape of a restore: the current row must be there and not removed, the old row must have decoded, and the
     * old values go in under the current audit. A result equal to the current row is [HistoryRestoreResult.AlreadyCurrent].
     */
    private suspend fun <T : Any> restoreWholeRow(
        version: T?,
        current: T?,
        auditOf: (T) -> AuditStamp,
        withAudit: (T, AuditStamp) -> T,
        adjust: (restored: T, current: T) -> T = { restored, _ -> restored },
        refusal: suspend (restored: T, current: T) -> String?,
        write: suspend (T) -> Unit,
    ): HistoryRestoreResult {
        if (current == null || auditOf(current).deletedAt != null) return HistoryRestoreResult.Refused(HistoryRestoreRules.RECORD_REMOVED)
        if (version == null) return HistoryRestoreResult.Refused(HistoryRestoreRules.UNREADABLE_VERSION)
        val candidate = adjust(withAudit(version, auditOf(current)), current)
        if (candidate == current) return HistoryRestoreResult.AlreadyCurrent
        refusal(candidate, current)?.let { return HistoryRestoreResult.Refused(it) }
        write(candidate)
        return HistoryRestoreResult.Restored
    }

    /** A stored version, or null where it is not a row of this type (a field this app does not know, a value it cannot read). */
    private inline fun <reified T> String.fromJsonOrNull(): T? = try {
        fromJson<T>()
    } catch (_: IllegalArgumentException) {
        null // kotlinx.serialization's SerializationException is one
    }

    /** The refusal for a version that moved the record to another owner or another parent; null where [restored] and [current] agree. */
    private fun sameValue(restored: String, current: String, label: String?): String? = when {
        restored == current -> null
        label == null -> HistoryRestoreRules.OTHER_PERSON
        else -> HistoryRestoreRules.changedLink(label)
    }

    private suspend fun removedParent(label: String, id: String?, isLive: suspend (String) -> Boolean): String? =
        if (id == null || isLive(id)) null else HistoryRestoreRules.parentRemoved(label)

    private suspend fun doctorIsLive(id: String): Boolean = dao.doctor(id)?.let { it.audit.deletedAt == null } == true
    private suspend fun facilityIsLive(id: String): Boolean = dao.facility(id)?.let { it.audit.deletedAt == null } == true

    override suspend fun loadExtractionJob(documentId: EntityId): ExtractionJobInput? = database.withTransaction {
        val document = dao.document(documentId)?.domain() ?: return@withTransaction null
        val person = dao.person(document.personId)?.domain() ?: return@withTransaction null
        val aliases = dao.labTestAliases().map(LabTestAliasEntity::domain)
        ExtractionJobInput(
            document = document,
            person = person,
            knownMedicines = dao.medicines().map(MedicineEntity::domain),
            customMedicines = dao.medicineCatalogCustom().map(MedicineCatalogEntity::domain),
            labCatalog = fullLabCatalog(),
            labAliases = aliases,
        )
    }

    override suspend fun markExtracting(documentId: EntityId) = setDocumentStatus(documentId, DocumentStatus.EXTRACTING)

    override suspend fun storeExtractionDraft(input: ExtractionDraftInput): Extraction = database.withTransaction {
        val document = requireNotNull(dao.document(input.documentId)) { "Unknown document ${input.documentId}" }.domain()
        require(document.status == DocumentStatus.CAPTURED || document.status == DocumentStatus.EXTRACTING || document.status == DocumentStatus.FAILED)
        // A rerun can finish in the same clock millisecond. Keep runAt strictly increasing per
        // document so current-draft selection never depends on SQLite's tie ordering.
        val previousRunAt = currentDraftForDocument(document.id)?.runAt
        val now = previousRunAt?.let { maxOf(clock.millis(), it + 1) } ?: clock.millis()
        val extraction = Extraction(idGenerator(), document.id, input.model, input.modelVersion, input.promptVersion, now, input.inputTokens, input.outputTokens, input.costMicros, input.rawJson, fieldConfidence = input.fieldConfidence, secondOpinionJson = input.secondOpinionJson, disagreements = input.disagreements, audit = writtenAudit(null).copy(createdAt = now, updatedAt = now))
        val reviewed = document.copy(status = DocumentStatus.NEEDS_REVIEW, audit = writtenAudit(document.audit))
        dao.putExtraction(extraction.entity())
        dao.putDocument(reviewed.entity())
        // Full rows, not status patches: the second phone has neither row yet, and under whole-row last-writer-wins a
        // partial patch would let two phones that change different fields diverge.
        appendChange("Extraction", extraction.id, "UPSERT", extraction.asJson(), extraction.audit.hlc)
        appendChange("Document", document.id, "UPSERT", reviewed.asJson(), reviewed.audit.hlc)
        syncSearchIndex(document.id)
        extraction
    }

    override suspend fun markExtractionFailed(documentId: EntityId, errorCode: String) = database.withTransaction {
        val document = requireNotNull(dao.document(documentId)).domain()
        val failed = document.copy(status = DocumentStatus.FAILED, lastErrorCode = errorCode, audit = writtenAudit(document.audit))
        dao.putDocument(failed.entity())
        appendChange("Document", documentId, "UPSERT", failed.asJson(), failed.audit.hlc)
    }

    override suspend fun backfillCapturedDocumentIdsNewestFirst(): List<EntityId> =
        dao.backfillCapturedDocumentIds()

    override suspend fun updateSearchablePdf(documentId: EntityId, searchablePdfPath: String, ocrText: String) = database.withTransaction {
        require(searchablePdfPath.isNotBlank())
        val current = requireNotNull(dao.document(documentId)).domain()
        val updated = current.copy(searchablePdfPath = searchablePdfPath, ocrText = ocrText, audit = writtenAudit(current.audit))
        dao.putDocument(updated.entity())
        appendChange("Document", documentId, "UPSERT", updated.asJson(), updated.audit.hlc)
        syncSearchIndex(documentId)
    }

    override suspend fun documentsPendingDriveUpload(limit: Int): List<HealthDocument> {
        require(limit in 1..200)
        return dao.documentsPendingDriveUpload(limit).map(DocumentEntity::domain)
    }

    override suspend fun deletedDocumentsAwaitingDriveTrash(limit: Int): List<HealthDocument> {
        require(limit in 1..500)
        return dao.deletedDocumentsAwaitingDriveTrash(limit).map(DocumentEntity::domain)
    }

    override suspend fun getReminder(reminderId: EntityId): Reminder? = dao.reminder(reminderId)?.domain()

    override suspend fun recordDoseAction(reminderId: EntityId, action: DoseAction, at: Long, loggedByUser: String): DoseEvent {
        val reminder = requireNotNull(getReminder(reminderId)) { "Unknown reminder $reminderId" }
        require(reminder.kind == ReminderKind.DOSE)
        val event = logDose(LogDose(reminder.refId, reminder.originalFireAt, at, action, loggedByUser = loggedByUser, idempotencyKey = "dose:${reminder.refId}:${reminder.originalFireAt}:$action"))
        database.withTransaction {
            // logDose has already moved the reminder and logged its row; this only covers a dose that was logged before (its
            // reminder was left behind), so nothing is written twice.
            val current = requireNotNull(dao.reminder(reminderId)).domain()
            val target = if (action == DoseAction.SNOOZED) ReminderState.SNOOZED else ReminderState.DONE
            if (current.state != target) transitionReminder(current) { it.copy(state = target) }
        }
        return event
    }

    override suspend fun recordOrderReminderBooked(reminderId: EntityId): Int = database.withTransaction {
        val reminder = requireNotNull(getReminder(reminderId)) { "Unknown reminder $reminderId" }
        require(ReminderNotificationActions.supportsOrderBooked(reminder.kind)) { "This reminder does not support Booked" }
        val appointment = requireMutableAppointment(reminder.refId)
        require(appointment.personId == reminder.personId) { "Reminder and appointment must belong to the same patient" }
        val bookedFor = today().toString()
        val orders = ReminderNotificationActions.pendingOrdersToBook(
            dao.ordersForAppointment(appointment.id).map(MedicalOrderEntity::domain),
            appointment.id,
        )
        require(orders.isNotEmpty()) { "No pending preparations to book" }
        orders.forEach { order ->
            val updated = prepareOrder(
                order.copy(status = OrderStatus.BOOKED, bookedFor = bookedFor, audit = writtenAudit(order.audit)),
                isNew = false,
            )
            dao.putOrder(updated.entity())
            appendChange("MedicalOrder", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        }
        materializeAppointmentReminders(appointment)
        completeReminder(reminderId)
        orders.size
    }

    override suspend fun recordOrderReminderDone(reminderId: EntityId): Int = database.withTransaction {
        val reminder = requireNotNull(getReminder(reminderId)) { "Unknown reminder $reminderId" }
        require(ReminderNotificationActions.supportsOrderDone(reminder.kind)) { "This reminder does not support Done" }
        val appointment = requireMutableAppointment(reminder.refId)
        require(appointment.personId == reminder.personId) { "Reminder and appointment must belong to the same patient" }
        val orders = ReminderNotificationActions.unfinishedOrdersToComplete(
            dao.ordersForAppointment(appointment.id).map(MedicalOrderEntity::domain),
            appointment.id,
        )
        require(orders.isNotEmpty()) { "No preparations left to mark done" }
        val fulfilledAt = clock.millis()
        orders.forEach { order ->
            val updated = prepareOrder(
                order.copy(
                    status = OrderStatus.DONE,
                    bookedFor = order.bookedFor ?: today().toString(),
                    fulfilledAt = fulfilledAt,
                    audit = writtenAudit(order.audit),
                ),
                isNew = false,
            )
            dao.putOrder(updated.entity())
            appendChange("MedicalOrder", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
            maybeRecordStandingOrderFulfilment(updated)
        }
        materializeAppointmentReminders(appointment)
        completeReminder(reminderId)
        orders.size
    }

    override suspend fun recordVaccineReminderGiven(reminderId: EntityId): Immunization = database.withTransaction {
        val reminder = requireNotNull(getReminder(reminderId)) { "Unknown reminder $reminderId" }
        require(ReminderNotificationActions.supportsVaccineGiven(reminder.kind)) { "This reminder does not support Given" }
        val person = requireNotNull(dao.person(reminder.personId)?.domain()) { "Unknown person ${reminder.personId}" }
        val existing = requireNotNull(dao.immunization(reminder.refId)?.domain()) { "Unknown immunization ${reminder.refId}" }
        require(existing.personId == reminder.personId) { "Reminder and vaccine must belong to the same patient" }
        require(ReminderNotificationActions.canMarkVaccineGiven(existing)) { "This vaccine cannot be marked given from a reminder" }
        val value = ImmunizationRules.preparedForUpsert(
            existing.copy(status = ImmunizationStatus.GIVEN, dateGiven = today().toString(), audit = writtenAudit(existing.audit)),
        )
        dao.putImmunization(value.entity())
        appendChange("Immunization", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        syncVaccineReminders(person, value)
        completeReminder(reminderId)
        value
    }

    override suspend fun snoozeReminder(reminderId: EntityId, newFireAt: Long) = database.withTransaction {
        require(newFireAt > clock.millis())
        val current = requireNotNull(dao.reminder(reminderId)) { "Unknown reminder $reminderId" }.domain()
        require(current.kind == ReminderKind.DOSE) { "Only dose reminders can be snoozed" }
        require(current.state in setOf(ReminderState.SCHEDULED, ReminderState.FIRED, ReminderState.SNOOZED)) { "Completed or dismissed reminders cannot be snoozed" }
        transitionReminder(current) { it.copy(fireAt = newFireAt, state = ReminderState.SNOOZED) }
        Unit
    }

    override suspend fun remindersToSchedule(fromInclusive: Long, toExclusive: Long): List<Reminder> = database.withTransaction {
        require(toExclusive >= fromInclusive)
        val people = dao.people().map(PersonEntity::domain)
        val preferences = ReminderPersonPreferences.resolve(
            people.map { it.id },
            reminderPersonPreferencesStore.stored(people.map { it.id }),
        )
        dao.medicationPlans().map(MedicationPlanEntity::domain).filter { it.active }.forEach {
            materializeDoseReminders(it, Instant.ofEpochMilli(fromInclusive), Instant.ofEpochMilli(toExclusive))
        }
        ReminderPersonPreferences.filter(
            dao.remindersInRange(fromInclusive, toExclusive).map(ReminderEntity::domain),
            preferences,
        )
    }

    override suspend fun updateDriveState(documentId: EntityId, fileId: String?, path: String?, state: DriveState) = database.withTransaction {
        // An upload can finish after the user deleted the document: record where the file went, and keep the row deleted.
        val current = requireNotNull(dao.documentIncludingDeleted(documentId)) { "Unknown document $documentId" }.domain()
        val updated = current.copy(driveFileId = fileId, drivePath = path, driveState = state, audit = writtenAudit(current.audit))
        dao.putDocument(updated.entity())
        // A deleted row is logged as the whole-row DELETE (as softDeleteDocument does), never as an UPSERT, so the other phone
        // keeps it deleted whatever order the changes arrive in.
        val operation = if (updated.audit.deletedAt != null) "DELETE" else "UPSERT"
        appendChange("Document", documentId, operation, updated.asJson(), updated.audit.hlc)
    }

    override suspend fun exportSyncBundle(passphrase: CharArray, destination: File): SyncExportSummary = withContext(ioDispatcher) {
        require(passphrase.isNotEmpty()) { "Passphrase is required" }
        // Own rows only, everything after the acknowledged cursor. A manual export moves no cursor: the file may never
        // arrive, and sending a row twice is harmless because import skips rows it already holds.
        val marker = dao.meta(DERIVED_REMINDER_LOG_SINCE)?.toLongOrNull()
        val rows = dao.ownChangesAfter(deviceId, syncStateStore.acknowledgedExportSequence()).filterNot { it.isLegacyDerivedScheduled(marker) }
        require(rows.isNotEmpty()) { "No new changes to export" }
        val changes = rows.map { it.toSyncRecord() }
        val bundle = SyncBundle(
            schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION,
            deviceId = deviceId,
            deviceDisplayName = deviceDisplayName,
            exportedAt = clock.millis(),
            seqStart = changes.first().sequence,
            seqEnd = changes.last().sequence,
            changes = changes,
        )
        destination.parentFile?.mkdirs()
        destination.writeBytes(syncCodec.encode(bundle, passphrase.copyOf()))
        SyncExportSummary(
            changeCount = changes.size,
            seqStart = bundle.seqStart,
            seqEnd = bundle.seqEnd,
            outputFile = destination,
        )
    }

    override suspend fun importSyncBundle(source: File, passphrase: CharArray): SyncImportSummary = withContext(ioDispatcher) {
        require(passphrase.isNotEmpty()) { "Passphrase is required" }
        require(source.isFile) { "Sync bundle file is missing" }
        importSyncBundle(syncCodec.decode(source.readBytes(), passphrase.copyOf()))
    }

    /**
     * Applies one decoded bundle: the schema gate, the own-bundle check, the merge, parked retries, derived-reminder
     * regeneration and the applied-cursor update. It is what the manual file import and the Drive pull both run, one sync
     * operation at a time ([withSyncLock]). Safe to call again with the same rows or with chunks that overlap: rows at or below
     * the cursor are skipped, and [HealthDao.hasOrigin] stops a row the log already holds.
     */
    internal suspend fun importSyncBundle(bundle: SyncBundle): SyncImportSummary = withContext(ioDispatcher) {
        syncLock.withLock { importSyncBundleLocked(bundle) }
    }

    private suspend fun importSyncBundleLocked(bundle: SyncBundle): SyncImportSummary {
        val tally = ImportTally()
        fun summary(rejectedNewerSchema: Boolean = false, ownBundle: Boolean = false) = SyncImportSummary(
            sourceDeviceId = bundle.deviceId,
            sourceDeviceName = bundle.deviceDisplayName,
            applied = tally.applied,
            skippedAlreadyApplied = tally.alreadyApplied,
            skippedConflict = tally.conflict,
            skippedUnsupported = tally.unsupported,
            dualEditNotices = tally.dualEditNotices,
            parked = tally.parked,
            rejectedNewerSchema = rejectedNewerSchema,
            ownBundle = ownBundle,
        )
        // A bundle from a newer schema may carry changes this build would misread: change nothing until the app is updated.
        if (!SyncCompatibility.canApply(bundle.schemaVersion, SyncFormat.CURRENT_SCHEMA_VERSION)) {
            return summary(rejectedNewerSchema = true)
        }
        // This device's own rows coming back are never re-applied.
        if (bundle.deviceId == deviceId) return summary(ownBundle = true)

        ensureClockSeeded()
        val applier = syncApplier()
        val pending = ChangeLogMerger.pendingChanges(bundle, syncStateStore.lastAppliedByDevice(), selfDeviceId = deviceId)
        tally.unsupported += bundle.changes.count { it.deviceId != bundle.deviceId }
        val pendingSequences = pending.mapTo(HashSet()) { it.sequence }
        tally.alreadyApplied += bundle.changes.count { it.deviceId == bundle.deviceId && it.sequence !in pendingSequences }
        database.withTransaction {
            for (change in pending) {
                if (dao.hasOrigin(change.deviceId, change.sequence)) {
                    tally.alreadyApplied++
                    continue
                }
                val processed = processRemoteChange(applier, change, tally, bundle.schemaVersion)
                when (processed) {
                    is Processed.Applied -> tally.applied++
                    Processed.AlreadyPresent -> tally.alreadyApplied++
                    Processed.KeptLocal -> tally.conflict++
                    Processed.DeviceLocal -> tally.unsupported++
                    is Processed.Parked -> {
                        dao.insertParked(parkedRow(change, processed.reason))
                        tally.parked++
                    }
                }
                if (processed !is Processed.Parked) dao.deleteParked(change.deviceId, change.sequence)
            }
            retryParkedInTransaction(applier, tally)
            regenerateDerivedReminders(tally.derivation)
            // Changes that were neither logged nor parked (kept local, already present) are not in the database, so the
            // observed clock is stored explicitly: a restart must not forget how far ahead the sender's clock was.
            persistClock()
        }
        // Every pending change is now applied, deliberately ignored or parked, so the cursor may pass it. It is saved after
        // the commit; a crash in between only repeats the import, which skips rows already logged and re-parks the rest.
        ChangeLogMerger.processedThrough(pending).forEach { (origin, sequence) -> syncStateStore.markAppliedThrough(origin, sequence) }
        if (tally.dualEditNotices > 0) syncStateStore.addDualEditNotices(tally.dualEditNotices)
        return summary()
    }

    /**
     * Tries every parked change again, oldest first, until a pass resolves nothing. A change that applies (or is now
     * moot) leaves the parked table; one that still cannot apply stays and its attempt count goes up once.
     * Returns how many were resolved. Imports call this themselves; later stages call it after pulling chunks.
     * Runs under [withSyncLock], so it never overlaps an import or a checkpoint build.
     */
    suspend fun retryParkedChanges(): Int = withContext(ioDispatcher) {
        syncLock.withLock {
            val tally = ImportTally()
            ensureClockSeeded()
            database.withTransaction {
                retryParkedInTransaction(syncApplier(), tally)
                regenerateDerivedReminders(tally.derivation)
                persistClock()
            }
            if (tally.dualEditNotices > 0) syncStateStore.addDualEditNotices(tally.dualEditNotices)
            tally.parkedResolved
        }
    }

    /**
     * Runs [block] as the only sync operation on this database. Imports, parked retries and (later) the checkpoint build and
     * restore all take this lock, so a checkpoint never reads half of an import. It is not reentrant: [block] must not call
     * [importSyncBundle] or [retryParkedChanges], which would wait for the lock they are already inside.
     */
    suspend fun <T> withSyncLock(block: suspend () -> T): T = syncLock.withLock { block() }

    private val syncLock: Mutex get() = syncLockFor(database)

    /**
     * Makes [healthState] emit although no change-log row was written, for data that arrived another way (a checkpoint
     * restore writes rows without logging them). It bumps a counter that [HealthDao.observeRevision] reads.
     */
    /** The applier for remote changes; it also keeps `documents_fts` current for documents that arrive by sync. */
    private fun syncApplier() = ChangeLogApplier(dao, DocumentSearchSync(database))

    /** Records where this phone keeps a document file it fetched from Drive, without logging a change (device-local). */
    fun documentLocalFiles(): DocumentLocalPathStore = DocumentLocalFiles(dao)

    suspend fun notifyExternalDataChange() = withContext(ioDispatcher) {
        database.withTransaction {
            val next = (dao.meta(EXTERNAL_REVISION)?.toLongOrNull() ?: 0L) + 1
            dao.putMeta(AppMetaEntity(EXTERNAL_REVISION, next.toString()))
        }
    }

    /**
     * A full, logical snapshot of the synced vault as this phone holds it (see [RepositoryCheckpointSource] for what goes in).
     * Takes the sync lock itself, so do not call it from inside [withSyncLock]. Rows, events, undo tombstones, parked changes
     * and the per-origin vector are all read in one transaction, so they agree with each other and with an import that
     * finished before it or starts after it.
     */
    suspend fun buildCheckpoint(createdAt: Long): SyncCheckpoint = withContext(ioDispatcher) {
        syncLock.withLock {
            database.withTransaction {
                val source = RepositoryCheckpointSource.read(dao, deviceId, deviceDisplayName, syncStateStore.lastAppliedByDevice())
                if (source.unversionedRows > 0) {
                    android.util.Log.w("HealthCheckpoint", "${source.unversionedRows} rows had no version and were stamped from updatedAt/updatedBy")
                }
                CheckpointBuilder.build(source, createdAt)
            }
        }
    }

    /**
     * Applies a checkpoint to this phone without logging its rows (they have no origin sequence): versioned last-writer-wins for
     * rows, append-only for events, undo tombstones and parked changes through the normal remote-change path (those carry an
     * origin sequence and are recorded in the change log under it). Then derived reminders are regenerated, the applied cursors
     * move up to the checkpoint's vector (never this phone's own origin, never back) and the screens are told.
     * Runs under the sync lock in one transaction and is idempotent: restoring the same checkpoint again changes nothing, which
     * is what lets a restore that was cut short be run again. A checkpoint from a newer schema changes nothing.
     */
    suspend fun restoreFromCheckpoint(checkpoint: SyncCheckpoint): CheckpointRestoreSummary = withContext(ioDispatcher) {
        syncLock.withLock { restoreFromCheckpointLocked(checkpoint) }
    }

    private suspend fun restoreFromCheckpointLocked(checkpoint: SyncCheckpoint): CheckpointRestoreSummary {
        if (!SyncCompatibility.canApply(checkpoint.schemaVersion, SyncFormat.CURRENT_SCHEMA_VERSION)) {
            return CheckpointRestoreSummary(rejectedNewerSchema = true)
        }
        ensureClockSeeded()
        val applier = syncApplier()
        val plan = CheckpointRestorePlan.build(checkpoint, syncStateStore.lastAppliedByDevice())
        // The plan keeps the very objects of the checkpoint, so identity tells the parked changes apart from rows and events.
        val parkedEntries = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<SyncChangeRecord, Boolean>())
        parkedEntries.addAll(checkpoint.parked)
        val tally = ImportTally()
        var applied = 0
        var alreadyPresent = 0
        var keptLocal = 0
        var unsupported = 0
        var tombstones = 0
        var parked = 0
        var discarded = 0
        database.withTransaction {
            for (change in plan.changes) {
                val isParked = change in parkedEntries
                val isTombstone = !isParked && change.operation == SyncCheckpoint.OP_DELETE && change.entityType == "DoseEvent"
                // Tombstones and parked changes are origin changes: one this phone's log already holds is done.
                if ((isParked || isTombstone) && dao.hasOrigin(change.deviceId, change.sequence)) {
                    if (isParked) dao.deleteParked(change.deviceId, change.sequence)
                    alreadyPresent++
                    continue
                }
                val processed = processRemoteChange(applier, change, tally, checkpoint.schemaVersion, recordApplied = isParked || isTombstone)
                when (processed) {
                    is Processed.Applied -> {
                        applied++
                        if (isTombstone) tombstones++
                    }
                    Processed.AlreadyPresent -> alreadyPresent++
                    Processed.KeptLocal -> keptLocal++
                    Processed.DeviceLocal -> unsupported++
                    is Processed.Parked -> if (isParked) {
                        dao.insertParked(parkedRow(change, processed.reason))
                        parked++
                    } else {
                        unsupported++
                    }
                }
                if (isParked && processed !is Processed.Parked) dao.deleteParked(change.deviceId, change.sequence)
            }
            discarded = discardUntouchedStarterPeopleInTransaction()
            regenerateDerivedReminders(allDerivationInputs())
            // Entries that were not logged (rows, events) leave no trace of how far the checkpoint's clock was: store it.
            persistClock()
        }
        val raised = plan.cursorUpdates
            .filterKeys { it != deviceId }
            .filter { (origin, sequence) -> sequence > syncStateStore.lastAppliedSequence(origin) }
        syncStateStore.advanceAppliedCursors(raised)
        notifyExternalDataChange()
        return CheckpointRestoreSummary(
            applied = applied,
            alreadyPresent = alreadyPresent,
            keptLocal = keptLocal,
            unsupported = unsupported,
            tombstonesRecorded = tombstones,
            parked = parked,
            starterPeopleDiscarded = discarded,
            cursors = raised,
        )
    }

    /** Every record derived reminders are computed from, so a restore regenerates them all (nothing is logged). */
    private suspend fun allDerivationInputs(): DerivationInputs {
        val inputs = DerivationInputs()
        dao.medicationPlans().forEach { inputs.plans += it.id }
        dao.inventory().forEach { inputs.inventoryItems += it.id }
        dao.immunizations().forEach { inputs.immunizations += it.id }
        dao.standingOrders().forEach { inputs.standingOrders += it.id }
        dao.people().forEach { inputs.people += it.id }
        return inputs
    }

    /**
     * Soft-deletes the placeholder people this phone seeded on first run ("Me", "Family member", "Child") if nobody has touched
     * them (see [StarterPeople] for the exact rule), and returns how many it dropped. A phone that joins a family calls it so the
     * placeholders are not pushed into the family; a restore calls it after the family's people are in. The deletes are logged,
     * they are this phone's own rows. Takes the sync lock itself.
     */
    suspend fun discardUntouchedStarterPeople(): Int = withContext(ioDispatcher) {
        syncLock.withLock {
            ensureClockSeeded()
            database.withTransaction { discardUntouchedStarterPeopleInTransaction() }
        }
    }

    private suspend fun discardUntouchedStarterPeopleInTransaction(): Int {
        val people = dao.allPeopleRows().map(PersonEntity::domain)
        val live = people.filter { it.audit.deletedAt == null }
        val changeCounts = live.associate { it.id to dao.changeCountForEntity("Person", it.id) }
        val referenced = live.filter { dao.rowsReferencingPerson(it.id) > 0 }.mapTo(HashSet()) { it.id }
        val discard = StarterPeople.untouchedIds(people, deviceId, changeCounts, referenced)
        if (discard.isEmpty()) return 0
        for (person in live.filter { it.id in discard }) {
            val deleted = person.copy(audit = writtenAudit(person.audit).copy(deletedAt = clock.millis()))
            dao.putPerson(deleted.entity())
            appendChange("Person", person.id, "DELETE", deleted.asJson(), deleted.audit.hlc)
        }
        if (dao.meta(SELECTED_PERSON) in discard) dao.putMeta(AppMetaEntity(SELECTED_PERSON, ""))
        return discard.size
    }

    private suspend fun retryParkedInTransaction(applier: ChangeLogApplier, tally: ImportTally) {
        var remaining: Map<SyncParkedEntity, String> = emptyMap()
        do {
            var progressed = false
            val stillParked = linkedMapOf<SyncParkedEntity, String>()
            for (row in dao.parkedChanges()) {
                val change = row.toChange()
                if (dao.hasOrigin(row.originDeviceId, row.originSequence)) {
                    dao.deleteParked(row.originDeviceId, row.originSequence)
                    continue
                }
                when (val processed = processRemoteChange(applier, change, tally)) {
                    is Processed.Parked -> stillParked[row] = processed.reason
                    else -> {
                        if (processed is Processed.Applied) tally.applied++
                        dao.deleteParked(row.originDeviceId, row.originSequence)
                        tally.parkedResolved++
                        progressed = true
                    }
                }
            }
            remaining = stillParked
        } while (progressed && remaining.isNotEmpty())
        remaining.forEach { (row, reason) -> dao.bumpParkedAttempts(row.originDeviceId, row.originSequence, reason) }
    }

    /**
     * Decides and applies one remote change, using the existing merge rules. [Processed.Parked] means it could not be
     * applied yet and must be stored; every other result means the change is fully handled.
     * [recordApplied] writes an applied change into the change log under its origin sequence. A checkpoint restore turns it
     * off for rows and events, which have no origin sequence of their own, and keeps it on for undo tombstones and parked changes.
     */
    private suspend fun processRemoteChange(
        applier: ChangeLogApplier,
        change: SyncChangeRecord,
        tally: ImportTally,
        bundleSchemaVersion: Int = SyncFormat.CURRENT_SCHEMA_VERSION,
        recordApplied: Boolean = true,
    ): Processed {
        // Every remote change moves the clock, whatever becomes of it: a kept-local or already-present change still proves
        // the sender's clock was at least this far, and a later local edit must be ordered after it.
        syncClock.observe(change.lamport)
        if (isDeviceLocalType(change.entityType)) return Processed.DeviceLocal
        // A derived SCHEDULED reminder that an older build logged as a record is derived state: counted like a device-local
        // skip, never inserted.
        if (applier.isLegacyDerivedScheduledUpsert(change, bundleSchemaVersion)) return Processed.DeviceLocal
        val localAudit = applier.localAudit(change.entityType, change.entityId)
        val hasRecord = applier.localHasRecord(change.entityType, change.entityId)
        val doseTombstone = change.entityType == "DoseEvent" && applier.localHasDoseTombstone(change.entityId)
        return when (ChangeLogMerger.shouldApply(change, localAudit, hasRecord, doseTombstone)) {
            MergeDecision.Apply -> when (applier.apply(change)) {
                ApplyOutcome.Applied -> {
                    if (recordApplied) applier.recordImported(change, originSequence = change.sequence)
                    if (ChangeLogMerger.dualEditNotice(change, localAudit)) tally.dualEditNotices++
                    tally.derivation.note(change)
                    Processed.Applied
                }
                ApplyOutcome.Dropped -> Processed.DeviceLocal
                ApplyOutcome.AlreadyPresent -> Processed.AlreadyPresent
                // The local lookups include soft-deleted rows, so a delete of an already-deleted record is decided by the
                // merge (AlreadyPresent or a re-stamp), never reaches here. MissingLocal means the record has not arrived.
                ApplyOutcome.MissingLocal -> Processed.Parked("missing-local")
                ApplyOutcome.Unsupported -> Processed.Parked("unsupported")
            }
            MergeDecision.SkipAlreadyPresent -> Processed.AlreadyPresent
            MergeDecision.SkipConflict -> Processed.KeptLocal
            MergeDecision.SkipUnsupported -> Processed.Parked("unsupported-operation")
        }
    }

    private fun parkedRow(change: SyncChangeRecord, reason: String) = SyncParkedEntity(
        originDeviceId = change.deviceId,
        originSequence = change.sequence,
        entityType = change.entityType,
        entityId = change.entityId,
        operation = change.operation,
        fieldPatchJson = change.fieldPatchJson,
        lamport = change.lamport,
        at = change.at,
        deviceDisplayName = change.deviceDisplayName,
        reason = reason,
        firstSeenAt = clock.millis(),
    )

    private fun SyncParkedEntity.toChange() = SyncChangeRecord(
        sequence = originSequence,
        deviceId = originDeviceId,
        deviceDisplayName = deviceDisplayName ?: originDeviceId,
        entityType = entityType,
        entityId = entityId,
        operation = operation,
        fieldPatchJson = fieldPatchJson,
        at = at,
        lamport = lamport,
    )

    private sealed interface Processed {
        data object Applied : Processed
        data object AlreadyPresent : Processed
        data object KeptLocal : Processed
        data object DeviceLocal : Processed
        data class Parked(val reason: String) : Processed
    }

    private class ImportTally {
        var applied = 0
        var alreadyApplied = 0
        var conflict = 0
        var unsupported = 0
        var parked = 0
        var parkedResolved = 0
        var dualEditNotices = 0
        val derivation = DerivationInputs()
    }

    /**
     * The records an import changed that derived reminders are computed from. Each phone regenerates its own SCHEDULED
     * reminders, so after the import the same regeneration a local edit runs is run once per id.
     */
    private class DerivationInputs {
        val plans = linkedSetOf<String>()
        val inventoryItems = linkedSetOf<String>()
        val immunizations = linkedSetOf<String>()
        val standingOrders = linkedSetOf<String>()
        val people = linkedSetOf<String>()

        fun note(change: SyncChangeRecord) {
            when (change.entityType) {
                "MedicationPlan" -> plans += change.entityId
                "InventoryItem" -> inventoryItems += change.entityId
                // A stock event moves the count that the stock-low reminder is derived from; its patch names the item.
                "InventoryEvent" -> runCatching {
                    databaseJson.parseToJsonElement(change.fieldPatchJson).jsonObject["inventoryItemId"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()?.let { inventoryItems += it }
                "Immunization" -> immunizations += change.entityId
                "StandingOrder" -> standingOrders += change.entityId
                "Person" -> people += change.entityId
            }
        }

        val isEmpty get() = plans.isEmpty() && inventoryItems.isEmpty() && immunizations.isEmpty() && standingOrders.isEmpty() && people.isEmpty()
    }

    /** This device's id and sync cursors, for [com.familyhealth.app.data.sync.RepositorySyncLedger]. */
    internal val syncDeviceId: String get() = deviceId
    internal val syncState: SyncStateStore get() = syncStateStore

    /**
     * Up to [limit] of this device's own rows after [afterSequence], ascending, ready to push. Rows that must never be sent
     * ([isLegacyDerivedScheduled]) are skipped. Skipping can never stall a push: a batch that is filtered away entirely is
     * followed by the next batch, so the result is empty only when nothing sendable is left. Then, if rows were skipped, the
     * acknowledged cursor is moved past them here (forward only, they are never sent), so the next push does not scan them
     * again. When rows are returned, the caller acknowledges through the last one, which also passes any skipped rows before it.
     */
    internal suspend fun syncOwnChangesAfter(afterSequence: Long, limit: Int): List<SyncChangeRecord> = withContext(ioDispatcher) {
        require(limit > 0) { "limit must be positive" }
        val marker = dao.meta(DERIVED_REMINDER_LOG_SINCE)?.toLongOrNull()
        var cursor = afterSequence
        while (true) {
            val batch = dao.ownChangesAfterLimited(deviceId, cursor, limit)
            if (batch.isEmpty()) break
            val sendable = batch.filterNot { it.isLegacyDerivedScheduled(marker) }
            if (sendable.isNotEmpty()) return@withContext sendable.map { it.toSyncRecord() }
            cursor = batch.last().sequence
            if (batch.size < limit) break
        }
        if (cursor > afterSequence) syncStateStore.acknowledgeExportedThrough(cursor)
        emptyList()
    }

    /**
     * True for an own row that an older build logged as a record and that is derived state now: a full Reminder UPSERT of a
     * derived kind, state SCHEDULED, whose lamport is at or below the [marker] recorded by [initialize] on the first launch of
     * this build. Receivers would insert it as a live SCHEDULED reminder (a ghost notification for a past or regenerated
     * slot). Own rows of that shape written after the marker are only logged by an undo that reopens a reminder, and are sent.
     * Every pre-marker row has a lamport at or below the marker (the clock was seeded above them all) and every later row
     * is above it (a tick is strictly above the clock), so `<=` separates them exactly. No marker, no filtering.
     */
    private fun ChangeLogEntity.isLegacyDerivedScheduled(marker: Long?): Boolean {
        if (marker == null || entityType != "Reminder" || operation != "UPSERT" || lamport > marker) return false
        val reminder = runCatching { fieldPatchJson.fromJson<Reminder>() }.getOrNull() ?: return false
        return DerivedReminders.isDerived(reminder.kind) && reminder.state == ReminderState.SCHEDULED
    }

    /** The row as sent to a peer. A row this device wrote is identified to peers by its origin sequence (its own sequence). */
    private fun ChangeLogEntity.toSyncRecord() = SyncChangeRecord(
        sequence = originSequence ?: sequence,
        deviceId = deviceId,
        deviceDisplayName = deviceDisplayName,
        entityType = entityType,
        entityId = entityId,
        operation = operation,
        fieldPatchJson = fieldPatchJson,
        at = at,
        lamport = lamport,
    )

    private suspend fun loadState(): HealthState = database.withTransaction {
        val people = dao.people().map(PersonEntity::domain)
        val activePersonIds = people.mapTo(mutableSetOf()) { it.id }
        val selectedId = dao.meta(SELECTED_PERSON)?.takeIf(String::isNotBlank)?.takeIf { id -> people.any { it.id == id } }
        val documents = dao.documents().map(DocumentEntity::domain).filter { it.personId in activePersonIds }
        val extractions = dao.extractions().map(ExtractionEntity::domain).sortedWith(
            compareByDescending<Extraction> { it.runAt }
                .thenByDescending { it.audit.createdAt }
                .thenByDescending { it.id },
        )
        val reviews = documents.filter { it.status == DocumentStatus.NEEDS_REVIEW }.mapNotNull { document ->
            extractions.firstOrNull { it.documentId == document.id && it.status == ExtractionStatus.DRAFT }?.let { ReviewDraft(document, it) }
        }
        val plans = dao.medicationPlans().map(MedicationPlanEntity::domain).filter { it.personId in activePersonIds }
        val appointments = dao.appointments().map(AppointmentEntity::domain).filter { it.personId in activePersonIds }
        HealthState(
            people = people,
            allergies = dao.allergies().map(AllergyEntity::domain).filter { it.personId in activePersonIds },
            conditions = dao.conditions().map(ConditionEntity::domain).filter { it.personId in activePersonIds },
            events = dao.healthEvents().map(HealthEventEntity::domain).filter { it.personId in activePersonIds },
            selectedPersonId = selectedId,
            lastScopedPersonId = dao.meta(LAST_SCOPED_PERSON)?.takeIf(String::isNotBlank)?.takeIf { id -> people.any { it.id == id } },
            documents = documents,
            documentPages = dao.allDocumentPages().map { it.domain() }.filter { page ->
                documents.any { it.id == page.documentId }
            },
            extractions = extractions.filter { extraction -> documents.any { it.id == extraction.documentId } },
            reviewQueue = reviews,
            pendingReviewCount = reviews.size,
            visits = dao.visits().map(VisitEntity::domain).filter { it.personId in activePersonIds },
            medicines = dao.medicines().map(MedicineEntity::domain),
            prescriptions = dao.prescriptions().map(PrescriptionEntity::domain).filter { it.personId in activePersonIds },
            prescriptionItems = dao.prescriptionItems().map(PrescriptionItemEntity::domain),
            allPlans = plans,
            activePlans = plans.filter { it.isCurrentOn(today()) },
            recentDoseEvents = dao.doseEvents().map(DoseEventEntity::domain).filter { it.personId in activePersonIds },
            inventory = dao.inventory().map(InventoryItemEntity::domain).filter { it.personId in activePersonIds },
            inventoryEvents = run {
                val itemsById = dao.inventory().associateBy { it.id }
                dao.inventoryEvents().map(InventoryEventEntity::domain).filter { event ->
                    itemsById[event.inventoryItemId]?.personId in activePersonIds
                }
            },
            upcomingAppointments = appointments.filter { it.status in setOf(AppointmentStatus.PLANNED, AppointmentStatus.BOOKED) },
            appointments = appointments,
            pendingOrders = dao.orders().map(MedicalOrderEntity::domain).filter { it.personId in activePersonIds },
            recentLabs = dao.labResults().map(LabResultEntity::domain).filter { it.personId in activePersonIds },
            labCatalog = fullLabCatalog(),
            labTestAliases = dao.labTestAliases().map(LabTestAliasEntity::domain),
            labCustomTests = dao.labCustomTests().map(LabCustomTestEntity::domain),
            medicineCatalogCustom = dao.medicineCatalogCustom().map(MedicineCatalogEntity::domain),
            labReports = dao.labReports().map(LabReportEntity::domain).filter { it.personId in activePersonIds },
            recentVitals = dao.vitals().map(VitalEntity::domain).filter { it.personId in activePersonIds },
            symptoms = dao.symptoms().map(SymptomEntity::domain).filter { it.personId in activePersonIds },
            medicationSideEffects = dao.medicationSideEffects().map(MedicationSideEffectEntity::domain).filter { it.personId in activePersonIds },
            feverEpisodes = dao.feverEpisodes().map(FeverEpisodeEntity::domain).filter { it.personId in activePersonIds },
            feverReadings = dao.feverReadings().map(FeverReadingEntity::domain).filter { it.personId in activePersonIds },
            immunizations = dao.immunizations().map(ImmunizationEntity::domain).filter { it.personId in activePersonIds },
            bills = dao.bills().map(BillEntity::domain).filter { it.personId in activePersonIds },
            billLineItems = run {
                val billsById = dao.bills().associateBy { it.id }
                dao.billLineItems().map(BillLineItemEntity::domain).filter { item ->
                    billsById[item.billId]?.personId in activePersonIds
                }
            },
            doctors = dao.doctors().map(DoctorEntity::domain),
            facilities = dao.facilities().map(FacilityEntity::domain),
            emergencyCards = dao.emergencyCards().map(EmergencyCardEntity::domain).filter { it.personId in activePersonIds },
            emergencyContacts = dao.emergencyContacts().map(EmergencyContactEntity::domain).filter { it.personId in activePersonIds },
            reminders = dao.reminders().map(ReminderEntity::domain).filter { it.personId in activePersonIds },
            coverage = Coverage.byDocumentDate(documents),
            auditEntries = dao.auditEntries().map(ChangeLogEntity::domain),
            isDemoDataVisible = false,
            demoLabel = null,
            labRangeNoticeCounts = labRangeNoticeStore.pendingCounts().filterKeys { it in activePersonIds },
            standingOrders = dao.standingOrders().map(StandingOrderEntity::domain).filter { it.personId in activePersonIds },
            iapScheduleVersion = IapSchedule.version,
            iapScheduleVersionLabel = IapSchedule.label,
            iapScheduleVerificationPendingPersonIds = people.filter(IapSchedule::eligible).map(Person::id)
                .filter { iapScheduleVerificationStore.needsVerification(it, IapSchedule.version) }
                .toSet(),
            reminderPersonPreferences = ReminderPersonPreferences.resolve(
                activePersonIds,
                reminderPersonPreferencesStore.stored(activePersonIds),
            ),
            das28FeatureEnabled = das28FeatureFlagStore.enabled(),
            largeTextEnabled = largeTextPreferencesStore.enabled(),
        )
    }

    private suspend fun validateLabFulfilments(document: HealthDocument, report: LabReport, payload: ConfirmationPayload) {
        require(document.type == DocumentType.LAB_REPORT) { "Order fulfilment requires a lab report source" }
        val sampleDate = java.time.LocalDate.parse(report.sampleDate)
        val resultCodes = payload.labResults.map { it.code.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        val appointments = dao.appointments().map(AppointmentEntity::domain).filter { it.personId == document.personId }
        val catalog = fullLabCatalog()
        val documents = dao.documents().map { it.domain() }.associateBy { it.id }
        val visits = dao.visits().map(VisitEntity::domain).filter { it.personId == document.personId }.associateBy { it.id }
        val context = OrderFulfilmentContext(
            personId = document.personId,
            sampleDate = sampleDate,
            resultCodes = resultCodes,
            orders = emptyList(),
            appointments = appointments,
            catalog = catalog,
            documents = documents,
            visits = visits,
        )
        payload.fulfilledOrders.forEach { fulfilled ->
            require(fulfilled.personId == document.personId) { "Fulfilled order belongs to another patient" }
            require(fulfilled.status == OrderStatus.DONE) { "Fulfilled order must be marked done" }
            require(fulfilled.fulfilledByDocumentId == document.id) { "Fulfilled order must link this lab document" }
            require(fulfilled.fulfilledAt != null) { "Fulfilled order needs a completion time" }
            val existing = requireNotNull(dao.order(fulfilled.id)?.domain()) { "Unknown fulfilled order ${fulfilled.id}" }
            require(existing.personId == document.personId) { "Fulfilled order belongs to another patient" }
            require(existing.appointmentId == fulfilled.appointmentId) { "Fulfilled order cannot change appointment" }
            require(existing.status in setOf(OrderStatus.PENDING, OrderStatus.BOOKED)) {
                "Only pending or booked orders can be fulfilled by a lab report"
            }
            val appointment = requireNotNull(appointments.firstOrNull { it.id == existing.appointmentId }) {
                "Fulfilled order appointment is missing"
            }
            val orderCode = requireNotNull(OrderFulfilment.resolveOrderCode(existing, catalog)) {
                "Fulfilled order does not map to the lab catalog"
            }
            requireNotNull(OrderFulfilment.matchCoverage(orderCode, catalog, resultCodes)) {
                "Fulfilled order no longer matches this report"
            }
            val blocked = OrderFulfilment.eligibility(context, existing, appointment)
            require(blocked == null) { blocked ?: "Fulfilled order is outside visit/sample safeguards" }
        }
    }

    private suspend fun validateConfirmation(document: HealthDocument, payload: ConfirmationPayload) {
        val personIds = buildList {
            payload.visit?.let { add(it.personId) }; payload.appointment?.let { add(it.personId) }; addAll(payload.orders.map { it.personId })
            addAll(payload.fulfilledOrders.map { it.personId })
            payload.labReport?.let { add(it.personId) }; addAll(payload.labResults.map { it.personId }); addAll(payload.plans.map { it.personId })
            payload.prescription?.let { add(it.personId) }
            addAll(payload.inventory.map { it.personId }); addAll(payload.vitals.map { it.personId }); addAll(payload.immunizations.map { it.personId }); payload.bill?.let { add(it.personId) }
        }
        require(personIds.all { it == document.personId }) { "Confirmed data must belong to the document person" }
        payload.visit?.let { visit ->
            java.time.LocalDate.parse(visit.date)
            require(document.id in visit.documentIds) { "Confirmed visit must link its source document" }
            require(visit.episodeId == null || visit.episodeId == document.episodeId) {
                "Confirmed visit cannot move the source document to another health event"
            }
            require(visit.diagnoses.all { it.isNotBlank() } && visit.procedures.all { it.isNotBlank() }) {
                "Diagnoses and procedures cannot contain blank entries"
            }
            visit.documentIds.forEach { documentId ->
                val linked = requireNotNull(dao.document(documentId)) { "Unknown visit document $documentId" }.domain()
                require(linked.personId == document.personId) { "Visit documents must belong to the same person" }
            }
        }
        payload.vitals.forEach { vital ->
            VitalRules.preparedForUpsert(vital, dao.person(vital.personId)?.domain())
            require(vital.documentId == document.id) { "Confirmed vital must link its source document" }
            require(vital.visitId != null && vital.visitId == payload.visit?.id) {
                "Confirmed vital must link the source visit"
            }
            val visitDate = java.time.LocalDate.parse(requireNotNull(payload.visit).date)
            val vitalDate = Instant.ofEpochMilli(vital.at).atZone(ZoneId.systemDefault()).toLocalDate()
            require(vitalDate == visitDate) { "Confirmed vital date must match the source visit date" }
            require(!vitalDate.isAfter(java.time.LocalDate.now(clock.withZone(ZoneId.systemDefault())))) {
                "Confirmed vital cannot be dated in the future"
            }
            dao.person(vital.personId)?.domain()?.dateOfBirth?.takeIf(String::isNotBlank)?.let { dateOfBirth ->
                require(!vitalDate.isBefore(java.time.LocalDate.parse(dateOfBirth))) {
                    "Confirmed vital cannot predate the patient"
                }
            }
        }
        val person = requireNotNull(dao.person(document.personId)).domain()
        val existingImmunizations = dao.immunizations().map(ImmunizationEntity::domain).filter { it.personId == person.id }
        val today = java.time.LocalDate.now(clock.withZone(ZoneId.systemDefault()))
        val immunizationAudit = writtenAudit(null)
        val resolvedImmunizations = IapSchedule.resolveIncoming(
            person,
            document,
            payload.immunizations,
            existingImmunizations,
            today,
            immunizationAudit,
        )
        val vaccineKeys = resolvedImmunizations.map { VaccineKey.of(it) }
        require(vaccineKeys.distinct().size == vaccineKeys.size) { "The same vaccine dose cannot be confirmed twice" }
        resolvedImmunizations.forEach { immunization ->
            require(immunization.code.isNotBlank() && immunization.doseNumber > 0) {
                "Vaccine name and positive dose number are required"
            }
            require(immunization.documentId == document.id) { "Confirmed vaccine must link its source document" }
            java.time.LocalDate.parse(immunization.dueDate)
            when (immunization.status) {
                ImmunizationStatus.GIVEN -> {
                    require(document.type == DocumentType.GROWTH_SHEET || document.type == DocumentType.VACCINE_CARD) {
                        "Reviewed given vaccines require a growth sheet or vaccine card source"
                    }
                    val dateGiven = java.time.LocalDate.parse(requireNotNull(immunization.dateGiven) { "Date given is required" })
                    if (document.type == DocumentType.GROWTH_SHEET) {
                        require(dateGiven == java.time.LocalDate.parse(requireNotNull(payload.visit).date)) {
                            "Confirmed vaccine date must match the source visit date"
                        }
                    }
                    require(!dateGiven.isAfter(java.time.LocalDate.now(clock.withZone(ZoneId.systemDefault())))) {
                        "Confirmed vaccine cannot be dated in the future"
                    }
                    dao.person(immunization.personId)?.domain()?.dateOfBirth?.takeIf(String::isNotBlank)?.let { dateOfBirth ->
                        require(!dateGiven.isBefore(java.time.LocalDate.parse(dateOfBirth))) {
                            "Confirmed vaccine cannot predate the patient"
                        }
                    }
                }
                ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE -> {
                    require(document.type == DocumentType.GROWTH_SHEET) {
                        "Reviewed next vaccines require a growth sheet source"
                    }
                    require(immunization.dateGiven == null) { "Next vaccines must not include a given date" }
                    require(!document.isBackfill) { "Backfill confirmation cannot schedule next vaccines" }
                    val dueDate = java.time.LocalDate.parse(immunization.dueDate)
                    dao.person(immunization.personId)?.domain()?.dateOfBirth?.takeIf(String::isNotBlank)?.let { dateOfBirth ->
                        require(!dueDate.isBefore(java.time.LocalDate.parse(dateOfBirth))) {
                            "Next vaccine due date cannot predate the patient"
                        }
                    }
                    val expectedStatus = if (dueDate.isBefore(java.time.LocalDate.now(clock.withZone(ZoneId.systemDefault())))) {
                        ImmunizationStatus.OVERDUE
                    } else {
                        ImmunizationStatus.DUE
                    }
                    require(immunization.status == expectedStatus) { "Next vaccine status must match its due date" }
                }
                else -> error("Unsupported immunization status ${immunization.status}")
            }
        }
        payload.appointment?.let { appointment ->
            require(payload.orders.all { it.appointmentId == appointment.id })
            if (document.type == DocumentType.GROWTH_SHEET) {
                require(appointment.sourceVisitId == payload.visit?.id) {
                    "Growth-sheet next visit must link the confirmed visit"
                }
            }
        }
        require(payload.appointment != null || payload.orders.isEmpty())
        payload.labReport?.let { report ->
            require(report.documentId == document.id)
            require(payload.labResults.all { it.labReportId == report.id })
            validateLabFulfilments(document, report, payload)
        }
        require(payload.labReport != null || payload.labResults.isEmpty())
        require(payload.fulfilledOrders.isEmpty() || payload.labReport != null)
        payload.prescription?.let { prescription ->
            require(prescription.documentId == document.id)
            require(payload.prescriptionItems.all { it.prescriptionId == prescription.id })
        }
        require(payload.prescription != null || payload.prescriptionItems.isEmpty())
        require(payload.medicines.map { it.id }.distinct().size == payload.medicines.size)
        payload.bill?.let { bill ->
            require(document.type == DocumentType.BILL) { "Bill data requires a bill source document" }
            require(bill.documentId == document.id) { "Confirmed bill must link its source document" }
            require(bill.episodeId == null || bill.episodeId == document.episodeId) {
                "Confirmed bill cannot move the source document to another health event"
            }
            require(bill.amount.isFinite() && bill.amount >= 0.0) { "Bill total must be finite and non-negative" }
            require(bill.currency.matches(Regex("[A-Z]{3}"))) { "Bill currency must use a three-letter code" }
            val billDate = java.time.LocalDate.parse(bill.date)
            require(!billDate.isAfter(java.time.LocalDate.now(clock.withZone(ZoneId.systemDefault())))) {
                "Confirmed bill cannot be dated in the future"
            }
            dao.person(bill.personId)?.domain()?.dateOfBirth?.takeIf(String::isNotBlank)?.let { dateOfBirth ->
                require(!billDate.isBefore(java.time.LocalDate.parse(dateOfBirth))) {
                    "Confirmed bill cannot predate the patient"
                }
            }
            bill.facilityId?.let { facilityId ->
                val facility = requireNotNull(dao.facility(facilityId)) { "Unknown facility $facilityId" }
                require(facility.audit.deletedAt == null) { "Facility is no longer available" }
            }
            require(payload.billLineItems.all { it.billId == bill.id }) {
                "Bill line items must belong to the confirmed bill"
            }
            payload.billLineItems.forEach { item ->
                require(item.description.isNotBlank()) { "Bill line item description is required" }
                require(item.lineIndex >= 0) { "Bill line item order must be non-negative" }
                item.amount?.let { amount ->
                    require(amount.isFinite() && amount >= 0.0) { "Bill line item amounts must be finite and non-negative" }
                }
            }
            val lineIndexes = payload.billLineItems.map { it.lineIndex }
            require(lineIndexes.distinct().size == lineIndexes.size) { "Bill line items must have unique order values" }
        }
        if (document.isBackfill) {
            require(payload.appointment == null && payload.orders.isEmpty() && payload.plans.isEmpty() && payload.inventory.isEmpty()) {
                "Backfill confirmation cannot create appointments, orders, active plans, or inventory"
            }
            require(payload.fulfilledOrders.isEmpty()) {
                "Backfill confirmation cannot fulfil pending orders"
            }
            require(payload.immunizations.none { it.status in setOf(ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE) }) {
                "Backfill confirmation cannot schedule next vaccines"
            }
        }
        require(payload.planReplacements.keys.all { key -> payload.plans.any { it.id == key } })
        require(payload.plans.map { it.medicineId }.distinct().size == payload.plans.size) { "Only one new active plan per medicine can be confirmed" }
        payload.plans.forEach { validatePlan(it) }
    }

    private suspend fun requireCurrentReviewDraft(extractionId: String): Pair<HealthDocument, Extraction> {
        val extraction = requireNotNull(dao.extraction(extractionId)) { "Unknown or deleted extraction $extractionId" }.domain()
        require(extraction.status == ExtractionStatus.DRAFT) { "Only a draft can be reviewed" }
        val document = requireNotNull(dao.document(extraction.documentId)) { "The source document is missing or deleted" }.domain()
        require(document.status == DocumentStatus.NEEDS_REVIEW) { "Document is not awaiting review" }
        val current = requireNotNull(currentDraftForDocument(document.id)) { "Document has no reviewable draft" }
        require(current.id == extraction.id) { "This extraction has been superseded by a newer draft" }
        return document to extraction
    }

    private suspend fun currentDraftForDocument(documentId: String): Extraction? = dao.extractions()
        .asSequence()
        .map(ExtractionEntity::domain)
        .filter { it.documentId == documentId && it.status == ExtractionStatus.DRAFT }
        .maxWithOrNull(compareBy<Extraction> { it.runAt }.thenBy { it.audit.createdAt }.thenBy { it.id })

    private suspend fun validatePlan(plan: MedicationPlan) {
        require(plan.doseAmount.isFinite() && plan.doseAmount > 0.0) { "Dose amount must be finite and positive" }
        requireNotNull(dao.person(plan.personId)) { "Unknown person ${plan.personId}" }
        java.time.LocalDate.parse(plan.startDate)
        plan.endDate?.let { require(!java.time.LocalDate.parse(it).isBefore(java.time.LocalDate.parse(plan.startDate))) { "Plan end date cannot be before its start" } }
        require(plan.scheduleType == ScheduleType.AS_NEEDED || plan.times.isNotEmpty()) { "Scheduled plans need at least one time" }
        require(plan.scheduleType != ScheduleType.AS_NEEDED || plan.times.isEmpty()) { "As-needed plans cannot have scheduled times" }
        plan.times.forEach(java.time.LocalTime::parse)
        if (plan.scheduleType == ScheduleType.WEEKLY) require(plan.daysOfWeek.isNotEmpty() && plan.daysOfWeek.all { it in 1..7 })
        if (plan.scheduleType == ScheduleType.EVERY_N_DAYS) require((plan.everyNDays ?: 0) > 0)
        if (plan.scheduleType == ScheduleType.TAPER) require(plan.taperSteps.isNotEmpty() && plan.taperSteps.all { it.days > 0 && it.doseAmount.isFinite() && it.doseAmount > 0.0 })
    }

    private suspend fun validateEventOwner(eventId: String?, personId: String) {
        if (eventId == null) return
        val event = requireNotNull(dao.healthEvent(eventId)) { "Unknown health event $eventId" }
        require(event.personId == personId) { "A record can only link to a health event for the same person" }
    }

    private suspend fun validateAppointment(appointment: Appointment) {
        requireNotNull(dao.person(appointment.personId)) { "Unknown person ${appointment.personId}" }
        java.time.LocalDate.parse(appointment.date)
        require(appointment.leadDaysForTests >= 0) { "Test lead days cannot be negative" }
        appointment.doctorId?.let { doctorId ->
            require(dao.doctors().any { it.id == doctorId }) { "Unknown doctor $doctorId" }
        }
        appointment.sourceVisitId?.let { visitId ->
            val visit = requireNotNull(dao.visit(visitId)) { "Unknown source visit $visitId" }
            require(visit.personId == appointment.personId) { "Source visit belongs to another patient" }
        }
    }

    private suspend fun requireMutableAppointment(appointmentId: EntityId): Appointment {
        val appointment = requireNotNull(dao.appointment(appointmentId)) { "Unknown appointment $appointmentId" }.domain()
        validateAppointment(appointment)
        require(appointment.status in setOf(AppointmentStatus.PLANNED, AppointmentStatus.BOOKED)) { "Only an active appointment can be changed" }
        return appointment
    }

    private suspend fun prepareOrder(order: MedicalOrder, isNew: Boolean): MedicalOrder {
        dao.order(order.id)?.let { existing ->
            require(existing.personId == order.personId && existing.appointmentId == order.appointmentId) { "An order cannot change patient or appointment" }
        }
        val appointment = requireNotNull(dao.appointment(order.appointmentId)) { "Unknown appointment ${order.appointmentId}" }.domain()
        requireNotNull(dao.person(order.personId)) { "Unknown person ${order.personId}" }
        require(appointment.personId == order.personId) { "Order and appointment must belong to the same patient" }
        require(order.freeText.isNotBlank() || !order.labTestCode.isNullOrBlank()) { "Order description is required" }
        require(order.turnaroundDays >= 0) { "Turnaround days cannot be negative" }
        order.bookedFor?.let(java.time.LocalDate::parse)
        require(order.status != OrderStatus.BOOKED || order.bookedFor != null) { "Booked date is required" }
        require(order.status != OrderStatus.SKIPPED || !order.skipReason.isNullOrBlank()) { "Skip reason is required" }
        // Only the owner is compared, so a document the user has since deleted still counts: the order outlives it.
        order.sourceDocumentId?.let { documentId ->
            val document = requireNotNull(dao.documentIncludingDeleted(documentId)) { "Unknown source document $documentId" }
            require(document.personId == order.personId) { "Source document belongs to another patient" }
        }
        order.fulfilledByDocumentId?.let { documentId ->
            val document = requireNotNull(dao.documentIncludingDeleted(documentId)) { "Unknown fulfilment document $documentId" }
            require(document.personId == order.personId) { "Fulfilment document belongs to another patient" }
        }
        val catalog = order.labTestCode?.let { code -> fullLabCatalog().firstOrNull { it.code.equals(code, ignoreCase = true) } }
        return order.copy(
            labTestCode = order.labTestCode?.trim()?.takeIf(String::isNotEmpty),
            freeText = order.freeText.trim(),
            fasting = if (isNew && catalog != null) order.fasting || catalog.fastingRequired else order.fasting,
            turnaroundDays = if (isNew && catalog != null && order.turnaroundDays == 0) catalog.defaultTurnaroundDays else order.turnaroundDays,
            skipReason = order.skipReason?.trim()?.takeIf(String::isNotEmpty),
        )
    }

    private fun normalizeQuestions(questions: List<String>): List<String> = questions
        .map { it.trim() }
        .filter(String::isNotEmpty)
        .distinctBy { it.lowercase() }

    private fun orderMatchKeys(order: MedicalOrder): Set<String> = buildSet {
        order.labTestCode?.trim()?.takeIf(String::isNotEmpty)?.let { add("${order.kind}:code:${it.lowercase()}") }
        order.freeText.trim().takeIf(String::isNotEmpty)?.let { add("${order.kind}:text:${it.lowercase().replace(Regex("\\s+"), " ")}") }
    }

    private suspend fun freshOrderId(): String {
        repeat(100) {
            val id = idGenerator()
            if (dao.order(id) == null) return id
        }
        error("Unable to allocate a unique order id")
    }

    private fun validateTemperature(value: Double, unit: TemperatureUnit) {
        require(value.isFinite())
        when (unit) {
            TemperatureUnit.CELSIUS -> require(value in 25.0..50.0) { "Temperature is outside the supported Celsius range" }
            TemperatureUnit.FAHRENHEIT -> require(value in 77.0..122.0) { "Temperature is outside the supported Fahrenheit range" }
        }
    }

    private suspend fun endReplacedPlan(previous: MedicationPlan, replacement: MedicationPlan, clearInventoryLink: Boolean, timing: PlanRevisionRules.Timing) {
        val effectiveDate = java.time.LocalDate.parse(replacement.startDate)
        val endDate = PlanRevisionRules.previousEndDate(java.time.LocalDate.parse(previous.startDate), effectiveDate).toString()
        val ended = previous.copy(
            // A future-effective replacement keeps the current plan active until its end date.
            active = !PlanRevisionRules.endsPreviousImmediately(timing),
            endDate = endDate,
            effectiveTime = replacement.effectiveTime,
            replacedByPlanId = replacement.id,
            inventoryItemId = previous.inventoryItemId.takeUnless { clearInventoryLink },
            audit = writtenAudit(previous.audit),
        )
        dao.putMedicationPlan(ended.entity())
        if (PlanRevisionRules.dismissPreviousReminders(timing)) {
            dismissDoseReminders(previous.id)
        }
        appendChange("MedicationPlan", ended.id, "UPSERT", ended.asJson(), ended.audit.hlc)
    }

    private suspend fun dismissDoseReminders(planId: String) {
        dao.activeDoseReminders(planId).forEach { row ->
            transitionReminder(row.domain()) { it.copy(state = ReminderState.DISMISSED) }
        }
    }

    /**
     * Moves a reminder to another state and logs the whole row. A state change of a derived reminder is the only thing about
     * it that syncs, and a bare `{state}` patch could not create the row on a phone that never materialized the slot.
     */
    private suspend fun transitionReminder(current: Reminder, change: (Reminder) -> Reminder): Reminder {
        val updated = change(current).copy(audit = writtenAudit(current.audit))
        dao.putReminder(updated.entity())
        appendChange("Reminder", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        return updated
    }

    /** The version of a reminder row this phone materializes by itself: the lowest, so a logged transition from any phone beats it. */
    private fun derivedAudit(retained: AuditStamp?): AuditStamp {
        if (retained != null) return retained
        val now = clock.millis()
        return AuditStamp(now, now, deviceId, deviceDisplayName, hlc = 0, hlcDevice = "")
    }

    /**
     * Deletes the SCHEDULED rows of a derived kind, without logging: every phone regenerates its own. Returns the versions of
     * the rows that held a real one (an undo reopened them), so that a row regenerated for the same slot keeps it. Otherwise a
     * regeneration would reset it to 0 and a stale transition from a third phone could then beat it here but not elsewhere.
     */
    private suspend fun clearScheduledReminders(kind: ReminderKind, refId: String): Map<String, AuditStamp> {
        val retained = dao.versionedScheduledReminders(kind.name, refId).associate { it.id to it.audit.domain() }
        dao.deleteScheduledReminders(kind.name, refId)
        return retained
    }

    /**
     * After an import: runs, once per id, the regeneration a local edit of that record runs. Only SCHEDULED rows are
     * touched and slots that already have a row are kept, so a transition that synced in (done, snoozed, dismissed) survives.
     * Nothing is logged: the other phones do the same from the same records.
     */
    private suspend fun regenerateDerivedReminders(inputs: DerivationInputs) {
        if (inputs.isEmpty) return
        val inventoryItems = LinkedHashSet(inputs.inventoryItems)
        val standingOrders = LinkedHashSet(inputs.standingOrders)
        inputs.plans.forEach { planId ->
            val plan = dao.medicationPlan(planId)?.domain() ?: return@forEach
            regenerateDoseReminders(plan)
            inventoryLinkedToPlan(plan)?.let { inventoryItems += it.id }
            dao.standingOrders().filter { it.planId == planId }.forEach { standingOrders += it.id }
        }
        inventoryItems.forEach { itemId -> dao.inventoryItem(itemId)?.domain()?.let { syncInventoryReminders(it) } }
        inputs.immunizations.forEach { immunizationId ->
            val immunization = dao.immunization(immunizationId)?.domain() ?: return@forEach
            val person = dao.person(immunization.personId)?.domain() ?: return@forEach
            syncVaccineReminders(person, immunization)
        }
        inputs.people.forEach { personId ->
            val person = dao.person(personId)?.domain() ?: return@forEach
            regenerateIapVaccineReminders(person, dao.immunizations().map(ImmunizationEntity::domain).filter { it.personId == person.id })
        }
        standingOrders.forEach { orderId ->
            val order = dao.standingOrder(orderId)?.domain() ?: return@forEach
            val plan = dao.medicationPlan(order.planId)?.domain() ?: return@forEach
            syncStandingOrderReminders(order, java.time.LocalDate.parse(plan.startDate))
        }
    }

    private suspend fun maybeSuggestMonitoringStandingOrders(plan: MedicationPlan) {
        if (!plan.active) return
        val medicine = dao.medicine(plan.medicineId)?.domain() ?: return
        val salt = medicine.salt.trim()
        if (salt.isEmpty()) return
        val existing = dao.standingOrders().map(StandingOrderEntity::domain).filter { it.planId == plan.id }
        MonitoringStandingOrders.suggestionsForPlan(plan, salt, existing).forEach { suggested ->
            val value = suggested.copy(audit = writtenAudit(suggested.audit))
            dao.putStandingOrder(value.entity())
            appendChange("StandingOrder", value.id, "UPSERT", value.asJson(), value.audit.hlc)
        }
    }

    private suspend fun deactivateStandingOrdersForPlan(planId: String) {
        val plan = dao.medicationPlan(planId)?.domain() ?: return
        val planStart = java.time.LocalDate.parse(plan.startDate)
        val orders = dao.standingOrders().map(StandingOrderEntity::domain).filter { it.planId == planId }
        MonitoringStandingOrders.deactivateForPlan(orders, planId).forEach { deactivated ->
            val value = deactivated.copy(audit = writtenAudit(deactivated.audit))
            dao.putStandingOrder(value.entity())
            appendChange("StandingOrder", value.id, "UPSERT", value.asJson(), value.audit.hlc)
            syncStandingOrderReminders(value, planStart)
        }
    }

    private suspend fun syncStandingOrderReminders(order: StandingOrder, planStartDate: java.time.LocalDate) {
        val retained = clearScheduledReminders(ReminderKind.TEST_DUE_STANDING, order.id)
        if (order.status != StandingOrderStatus.ACTIVE) return
        StandingOrderReminders.create(order, planStartDate, ZoneId.systemDefault(), today()).forEach { draft ->
            materializeInventoryReminderDraft(order.personId, draft, "standing:${order.id}", retained)
        }
    }

    private suspend fun maybeRecordStandingOrderFulfilment(order: MedicalOrder) {
        if (order.status != OrderStatus.DONE) return
        val standingOrders = dao.standingOrders().map(StandingOrderEntity::domain)
        val standingOrderId = StandingOrderFulfilment.standingOrderIdForAttachedOrder(order.id, order.appointmentId, standingOrders) ?: return
        val standingOrder = standingOrders.firstOrNull { it.id == standingOrderId } ?: return
        val plan = dao.medicationPlan(standingOrder.planId)?.domain() ?: return
        if (!plan.active) return
        val fulfilledAt = order.fulfilledAt ?: clock.millis()
        val updated = standingOrder.copy(lastDoneAt = fulfilledAt, audit = writtenAudit(standingOrder.audit))
        dao.putStandingOrder(updated.entity())
        appendChange("StandingOrder", updated.id, "UPSERT", updated.asJson(), updated.audit.hlc)
        syncStandingOrderReminders(updated, java.time.LocalDate.parse(plan.startDate))
    }

    private fun MedicationPlan.isCurrentOn(date: java.time.LocalDate): Boolean =
        active && !java.time.LocalDate.parse(startDate).isAfter(date) && (endDate == null || !java.time.LocalDate.parse(endDate).isBefore(date))

    private fun today(): java.time.LocalDate = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()

    private fun MedicationPlan.sameTreatmentAs(other: MedicationPlan): Boolean =
        personId == other.personId && medicineId == other.medicineId && prescriptionItemId == other.prescriptionItemId &&
            label == other.label && doseAmount == other.doseAmount && doseUnit == other.doseUnit && scheduleType == other.scheduleType &&
            times == other.times && daysOfWeek == other.daysOfWeek && everyNDays == other.everyNDays && startDate == other.startDate &&
            endDate == other.endDate && taperSteps == other.taperSteps && timingRelativeToFood == other.timingRelativeToFood &&
            instructions == other.instructions && active == other.active && replacedByPlanId == other.replacedByPlanId

    private fun inventoryUnit(doseUnit: String): InventoryUnit = when (doseUnit.trim().lowercase()) {
        "tablet", "tablets", "tab" -> InventoryUnit.TABLET
        "ml" -> InventoryUnit.ML
        "puff", "puffs" -> InventoryUnit.PUFF
        "drop", "drops" -> InventoryUnit.DROP
        "sachet", "sachets" -> InventoryUnit.SACHET
        else -> error("Unsupported inventory unit: $doseUnit")
    }

    private fun normalizeLabResult(result: LabResult, test: LabTest?): LabResult {
        require(listOfNotNull(result.valueNumber, result.referenceLow, result.referenceHigh).all { it.isFinite() }) { "Lab values and range limits must be finite numbers" }
        require(result.referenceLow == null || result.referenceHigh == null || result.referenceLow <= result.referenceHigh) { "Lab reference range is reversed" }
        if (test == null) return result.copy(valueCanonical = null, unitCanonical = null, flag = LabCalculations.printedFlag(result.valueNumber, result.valueText, result.referenceLow, result.referenceHigh))
        val normalized = LabCalculations.normalizeAndFlag(result.valueNumber, result.valueText, result.unitAsPrinted, result.referenceLow, result.referenceHigh, test)
        require(normalized.valueCanonical == null || normalized.valueCanonical.isFinite()) { "Lab value is too large to convert" }
        return result.copy(valueCanonical = normalized.valueCanonical, unitCanonical = normalized.unitCanonical, flag = normalized.flag)
    }

    /** Materializes this phone's own dose reminders. Local derived state: not logged, and at version 0. */
    private suspend fun materializeDoseReminders(plan: MedicationPlan, fromInclusive: Instant, toExclusive: Instant, retained: Map<String, AuditStamp> = emptyMap()) {
        if (!plan.active || plan.scheduleType == ScheduleType.AS_NEEDED) return
        val occurrences = MedicationSchedule.occurrences(plan, fromInclusive, toExclusive, ZoneId.systemDefault())
        occurrences.forEach { occurrence ->
            val reminder = derivedDoseReminder(plan, occurrence, retained)
            if (dao.reminder(reminder.id) != null) return@forEach
            dao.putReminder(reminder.entity())
        }
    }

    /**
     * The SCHEDULED dose reminder of one slot, as this phone derives it. It is the one place that builds it, for the
     * materializer and for a dose logged on a phone that holds no row for the slot, so both give the same id
     * ([DoseReminderCompletion.reminderId], which every phone computes) and the same message. At version 0 unless a retained
     * version is given.
     */
    private fun derivedDoseReminder(plan: MedicationPlan, occurrence: com.familyhealth.app.domain.logic.ScheduledDose, retained: Map<String, AuditStamp> = emptyMap()): Reminder {
        val fireAt = occurrence.at.toEpochMilli()
        val id = DoseReminderCompletion.reminderId(plan.id, fireAt)
        val weekly = if (plan.scheduleType == ScheduleType.WEEKLY) " once a week" else ""
        return Reminder(id, plan.personId, ReminderKind.DOSE, plan.id, fireAt, fireAt, message = "${plan.label}: ${occurrence.amount} ${plan.doseUnit}$weekly", audit = derivedAudit(retained[id]))
    }

    private suspend fun regenerateDoseReminders(plan: MedicationPlan) {
        val retained = clearScheduledReminders(ReminderKind.DOSE, plan.id)
        materializeDoseReminders(plan, clock.instant(), clock.instant().plus(Duration.ofHours(48)), retained)
    }

    private suspend fun syncVaccineReminders(person: Person, immunization: Immunization) {
        val retained = clearScheduledReminders(ReminderKind.VACCINE_DUE, immunization.id)
        if (IapSchedule.eligible(person) && VaccineReminders.eligibleForReminders(immunization)) {
            materializeVaccineReminders(immunization, retained)
        }
    }

    private suspend fun regenerateIapVaccineReminders(person: Person, immunizations: List<Immunization>) {
        if (!IapSchedule.eligible(person)) return
        immunizations.filter { it.personId == person.id }.forEach { immunization ->
            when (immunization.status) {
                ImmunizationStatus.GIVEN, ImmunizationStatus.SKIPPED ->
                    clearScheduledReminders(ReminderKind.VACCINE_DUE, immunization.id)
                ImmunizationStatus.DUE, ImmunizationStatus.OVERDUE ->
                    syncVaccineReminders(person, immunization)
                else -> Unit
            }
        }
    }

    private suspend fun materializeVaccineReminders(immunization: Immunization, retained: Map<String, AuditStamp>) {
        if (!VaccineReminders.eligibleForReminders(immunization)) return
        val zoneId = ZoneId.systemDefault()
        val today = java.time.LocalDate.now(clock.withZone(zoneId))
        VaccineReminders.create(immunization, zoneId, today).forEach { draft ->
            materializeInventoryReminderDraft(immunization.personId, draft, "vaccine:${immunization.id}", retained)
        }
    }

    private suspend fun inventoryLinkedToPlan(plan: MedicationPlan): InventoryItem? =
        (plan.inventoryItemId?.let { dao.inventoryItem(it) } ?: dao.inventoryForPlan(plan.id))?.domain()

    private suspend fun syncInventoryReminders(item: InventoryItem) {
        val retained = clearScheduledReminders(ReminderKind.STOCK_LOW, item.id) + clearScheduledReminders(ReminderKind.EXPIRY, item.id)
        val plans = dao.medicationPlans().map(MedicationPlanEntity::domain)
        val plan = item.planId?.let { planId -> plans.firstOrNull { it.id == planId } }
        val medicine = dao.medicine(item.medicineId)?.domain()
        val label = plan?.label?.takeIf { it.isNotBlank() }
            ?: medicine?.brandName?.takeIf { !it.isNullOrBlank() }
            ?: medicine?.salt
            ?: "Medicine"
        val zoneId = ZoneId.systemDefault()
        val today = java.time.LocalDate.now(clock.withZone(zoneId))
        StockReminders.create(item, plans, label, zoneId, today).forEach { draft ->
            materializeInventoryReminderDraft(item.personId, draft, "inventory:${draft.kind.name.lowercase()}:${item.id}", retained)
        }
    }

    /** Stock, expiry, vaccine and standing-order reminders: this phone's own derived rows, not logged, at version 0. */
    private suspend fun materializeInventoryReminderDraft(personId: EntityId, draft: ReminderDraft, idPrefix: String, retained: Map<String, AuditStamp> = emptyMap()) {
        val fireAt = draft.fireAt.toEpochMilli()
        val id = stableId("$idPrefix:$fireAt")
        if (dao.reminder(id) != null) return
        val reminder = Reminder(
            id,
            personId,
            draft.kind,
            draft.refId,
            fireAt,
            fireAt,
            message = draft.message,
            audit = derivedAudit(retained[id]),
        )
        dao.putReminder(reminder.entity())
    }

    private suspend fun completeReminder(reminderId: EntityId) {
        val current = requireNotNull(dao.reminder(reminderId)).domain()
        if (current.state == ReminderState.DONE) return
        transitionReminder(current) { it.copy(state = ReminderState.DONE) }
    }

    private suspend fun materializeAppointmentReminders(appointment: Appointment) {
        dao.activeAppointmentReminders(appointment.id).forEach { row ->
            val cancelled = row.domain().copy(state = ReminderState.DISMISSED, audit = writtenAudit(row.audit.domain()))
            dao.putReminder(cancelled.entity())
            appendChange("Reminder", cancelled.id, "UPSERT", cancelled.asJson(), cancelled.audit.hlc)
        }
        AppointmentReminders.create(appointment, dao.ordersForAppointment(appointment.id).map(MedicalOrderEntity::domain), ZoneId.systemDefault()).forEach { draft ->
            val reminder = Reminder(idGenerator(), appointment.personId, draft.kind, draft.refId, draft.fireAt.toEpochMilli(), message = draft.message, audit = writtenAudit(null))
            dao.putReminder(reminder.entity())
            appendChange("Reminder", reminder.id, "UPSERT", reminder.asJson(), reminder.audit.hlc)
        }
    }

    private suspend fun setDocumentStatus(documentId: String, status: DocumentStatus) = database.withTransaction {
        val current = requireNotNull(dao.document(documentId)).domain()
        val updated = current.copy(status = status, audit = writtenAudit(current.audit))
        dao.putDocument(updated.entity())
        appendChange("Document", documentId, "UPSERT", updated.asJson(), updated.audit.hlc)
    }

    private suspend fun <E> put(type: String, id: String, patch: String, lamport: Long, entity: E, insert: suspend HealthDao.(E) -> Unit) = database.withTransaction {
        dao.insert(entity)
        appendChange(type, id, "UPSERT", patch, lamport)
    }

    private suspend fun mutate(type: String, id: String, operation: String, patch: String, lamport: Long, block: suspend () -> Unit) = database.withTransaction {
        block()
        appendChange(type, id, operation, patch, lamport)
    }

    /**
     * Logs one change. [lamport] has no default on purpose: it is the tick the write stamped on the row (`audit.hlc`,
     * from [writtenAudit]) or, for a write without an audit, one [nextTick], so the row's version and the change's
     * lamport are always the same number. The clock is persisted in the same transaction.
     */
    private suspend fun appendChange(type: String, id: String, operation: String, patch: String, lamport: Long) {
        val now = clock.millis()
        // The origin sequence of a row this device writes is its own sequence, which only the insert reveals, so it is
        // set right after the insert in the same transaction: no reader ever sees an own row without it.
        database.withTransaction {
            val sequence = dao.appendChange(ChangeLogEntity(deviceId = deviceId, deviceDisplayName = deviceDisplayName, entityType = type, entityId = id, operation = operation, fieldPatchJson = patch, at = now, lamport = lamport))
            dao.markOwnOrigin(sequence)
            persistClock()
        }
    }

    /** One tick of the sync clock, for a write that has no audit to carry it. */
    private fun nextTick(): Long = syncClock.tick(clock.millis())

    /** Stores the clock's current value, so a restart never goes back below a lamport this device issued or observed. */
    private suspend fun persistClock() = dao.putMeta(AppMetaEntity(SYNC_CLOCK, syncClock.current().toString()))

    /**
     * Raises the clock to the highest value this vault has ever held: the persisted clock, the change log, the parked
     * changes and every row version. Without it a restored vault or a phone that just joined, whose log is empty or short,
     * would issue versions below rows it already holds.
     */
    private suspend fun ensureClockSeeded() {
        if (clockSeeded) return
        val floor = listOfNotNull(
            dao.meta(SYNC_CLOCK)?.toLongOrNull(),
            dao.maxChangeLogLamport(),
            dao.maxParkedLamport(),
            dao.maxRowVersion(),
        ).maxOrNull()
        if (floor != null) syncClock.seed(floor)
        clockSeeded = true
    }

    /** The audit for a local write. Its `hlc` is a fresh tick, which the caller must log as the change's lamport. */
    private fun writtenAudit(previous: AuditStamp?): AuditStamp {
        val now = clock.millis()
        return AuditStamp(previous?.createdAt ?: now, now, deviceId, deviceDisplayName, previous?.deletedAt, hlc = syncClock.tick(now), hlcDevice = deviceId)
    }

    private fun writeOriginalAtomically(documentId: String, mimeType: String, bytes: ByteArray): File {
        val directory = File(context.filesDir, "documents/$documentId").apply { check(mkdirs() || isDirectory) }
        val extension = when (mimeType.lowercase()) { "application/pdf" -> "pdf"; "image/png" -> "png"; "image/jpeg", "image/jpg" -> "jpg"; else -> "bin" }
        val target = File(directory, "original.$extension")
        val temporary = File(directory, ".original-${idGenerator()}.tmp")
        FileOutputStream(temporary).use { stream -> stream.write(bytes); stream.fd.sync() }
        try {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return target
    }

    private fun ByteArray.sha256(): String = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }
    private fun stableId(value: String): String = UUID.nameUUIDFromBytes(value.toByteArray(Charsets.UTF_8)).toString()

    companion object {
        private const val SELECTED_PERSON = "selected_person"
        private const val LAST_SCOPED_PERSON = "last_scoped_person"
        private const val PLAN_FLAG_REPAIR = "plan_flag_repair_v1"
        private const val INVENTORY_OPENING = "inventory_opening_v1"
        private const val STOCK_EPSILON = 1e-9
        private const val SYNC_CLOCK = "sync_clock"
        private const val DERIVED_REMINDER_LOG_SINCE = "derived_reminder_log_since"
        private const val EXTERNAL_REVISION = "external_revision"
        private const val MAX_IMPORT_BYTES = 30 * 1024 * 1024

        /**
         * One sync lock per database, shared by every repository instance on it: two instances over the same database (a
         * worker's and the UI's) must not import or build a checkpoint at the same time. Weak keys, so a closed test database
         * and its lock are collected together.
         */
        private val syncLocks = WeakHashMap<HealthDatabase, Mutex>()
        private fun syncLockFor(database: HealthDatabase): Mutex = synchronized(syncLocks) { syncLocks.getOrPut(database) { Mutex() } }

        fun create(context: Context, deviceId: String, deviceDisplayName: String): RoomHealthRepository =
            RoomHealthRepository(context.applicationContext, HealthDatabase.create(context), deviceId, deviceDisplayName)
    }
}
