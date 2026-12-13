package com.familyhealth.app.data.sync

import com.familyhealth.app.data.local.AuditColumns
import com.familyhealth.app.data.local.ChangeLogEntity
import com.familyhealth.app.data.local.ChangeStamp
import com.familyhealth.app.data.local.HealthDao
import com.familyhealth.app.data.local.asJson
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.domain.model.ReminderState
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.domain.sync.SyncFormat
import com.familyhealth.app.integration.sync.checkpoint.CheckpointSource
import com.familyhealth.app.integration.sync.checkpoint.SyncCheckpoint

/**
 * The checkpoint content of one Room database, read in the caller's transaction (see `RoomHealthRepository.buildCheckpoint`,
 * which holds the sync lock and one read transaction, so rows, events, tombstones, parked rows and the vector agree).
 *
 * Every table is read in keyset pages and each page is turned into records at once, so no table is ever held as entities in full;
 * the records themselves are kept (the builder needs them all).
 *
 * What goes in, by entity type (the names the repository logs, which `ChangeLogApplier` understands):
 * - rows, one UPSERT per row, soft-deleted ones included: Person, Allergy, Condition, HealthEvent, Document, DocumentPage,
 *   Extraction, Doctor, Facility, Visit, Appointment, MedicalOrder, StandingOrder, LabTestAlias, LabCustomTest, MedicineCatalogEntry, LabReport, LabResult, Medicine,
 *   Prescription, PrescriptionItem, MedicationPlan, InventoryItem, Vital, SymptomEntry, MedicationSideEffect, FeverEpisode,
 *   FeverReading, Immunization, Bill, BillLineItem, EmergencyCardSettings, EmergencyContact, Reminder;
 * - events: every DoseEvent and InventoryEvent;
 * - tombstones: the DoseEvent DELETE rows of the change log;
 * - parked: the `sync_parked` rows.
 *
 * Left out: the device-local types (AppMeta, LabRangeNotice, ReminderPreference, Das28Feature, LargeText, IapScheduleVerification;
 * settings kept in `app_meta` or preferences, with no synced table), the lab catalog (reference seed data) and derived reminders
 * in state SCHEDULED, which every phone derives for itself. Appointment reminders and derived reminders in any other state are included.
 */
internal class RepositoryCheckpointSource private constructor(
    override val schemaVersion: Int,
    override val deviceId: String,
    override val deviceDisplayName: String,
    private val rows: List<SyncChangeRecord>,
    private val events: List<SyncChangeRecord>,
    private val tombstones: List<SyncChangeRecord>,
    private val parked: List<SyncChangeRecord>,
    private val vector: Map<String, Long>,
    /** Rows that had no version (`hlc` 0) and were stamped from `updatedAt`/`updatedBy`. None are expected after the v22 backfill. */
    val unversionedRows: Int,
) : CheckpointSource {
    override fun syncedRows(): Sequence<SyncChangeRecord> = rows.asSequence()
    override fun appendOnlyEvents(): Sequence<SyncChangeRecord> = events.asSequence()
    override fun doseTombstones(): Sequence<SyncChangeRecord> = tombstones.asSequence()
    override fun parked(): Sequence<SyncChangeRecord> = parked.asSequence()
    override fun vector(): Map<String, Long> = vector

    private class Row(val entityId: String, val audit: AuditColumns, val json: String)

    private class Reader(private val dao: HealthDao, private val deviceId: String) {
        val rows = ArrayList<SyncChangeRecord>()
        var unversioned = 0

        /** Reads one table page by page and adds a record for every entity [row] does not return null for. */
        suspend fun <E> table(type: String, page: suspend (String, Int) -> List<E>, key: (E) -> String, row: (E) -> Row?) {
            var after = ""
            while (true) {
                val entities = page(after, PAGE_SIZE)
                for (entity in entities) {
                    val value = row(entity) ?: continue
                    rows += record(type, value)
                }
                if (entities.size < PAGE_SIZE) break
                after = key(entities.last())
            }
        }

        private fun record(type: String, row: Row): SyncChangeRecord {
            val audit = row.audit
            val versioned = audit.hlc > 0
            if (!versioned) unversioned++
            return SyncChangeRecord(
                sequence = 0,
                deviceId = (if (versioned) audit.hlcDevice else audit.updatedBy).ifBlank { audit.updatedBy.ifBlank { deviceId } },
                deviceDisplayName = audit.updatedByName,
                entityType = type,
                entityId = row.entityId,
                operation = SyncCheckpoint.OP_UPSERT,
                fieldPatchJson = row.json,
                at = audit.updatedAt,
                lamport = if (versioned) audit.hlc else maxOf(audit.updatedAt, 1L),
            )
        }

        /** An append-only table: each page's records take the writer, clock and time of the change that logged them. */
        suspend fun <E> events(
            type: String,
            page: suspend (String, Int) -> List<E>,
            key: (E) -> String,
            json: (E) -> String,
            fallbackDevice: (E) -> String,
            fallbackAt: (E) -> Long,
        ): List<SyncChangeRecord> {
            val out = ArrayList<SyncChangeRecord>()
            var after = ""
            while (true) {
                val entities = page(after, PAGE_SIZE)
                if (entities.isNotEmpty()) {
                    val stamps: Map<String, ChangeStamp> = dao.upsertStamps(type, entities.map(key)).associateBy { it.entityId }
                    for (entity in entities) {
                        val id = key(entity)
                        val stamp = stamps[id]
                        out += SyncChangeRecord(
                            sequence = 0,
                            deviceId = stamp?.deviceId ?: fallbackDevice(entity).ifBlank { deviceId },
                            deviceDisplayName = stamp?.deviceDisplayName ?: "",
                            entityType = type,
                            entityId = id,
                            operation = SyncCheckpoint.OP_UPSERT,
                            fieldPatchJson = json(entity),
                            at = stamp?.at ?: fallbackAt(entity),
                            lamport = stamp?.lamport ?: 0L,
                        )
                    }
                }
                if (entities.size < PAGE_SIZE) break
                after = key(entities.last())
            }
            return out
        }
    }

    companion object {
        private const val PAGE_SIZE = 200

        /** Reads the whole checkpoint content. The caller holds the sync lock and a transaction. */
        suspend fun read(dao: HealthDao, deviceId: String, deviceDisplayName: String, appliedCursors: Map<String, Long>): RepositoryCheckpointSource {
            val reader = Reader(dao, deviceId)
            with(reader) {
                table("Person", dao::pagePeople, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Allergy", dao::pageAllergies, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Condition", dao::pageConditions, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("HealthEvent", dao::pageHealthEvents, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Document", dao::pageDocuments, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("DocumentPage", dao::pageDocumentPages, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Extraction", dao::pageExtractions, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Doctor", dao::pageDoctors, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Facility", dao::pageFacilities, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Visit", dao::pageVisits, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Appointment", dao::pageAppointments, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("MedicalOrder", dao::pageOrders, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("StandingOrder", dao::pageStandingOrders, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("LabTestAlias", dao::pageLabTestAliases, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                // Keyed by the test's code, which is also the id it is logged under.
                table("LabCustomTest", dao::pageLabCustomTests, { it.code }) { Row(it.code, it.audit, it.domain().asJson()) }
                table("MedicineCatalogEntry", dao::pageMedicineCatalogCustom, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("LabReport", dao::pageLabReports, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("LabResult", dao::pageLabResults, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Medicine", dao::pageMedicines, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Prescription", dao::pagePrescriptions, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("PrescriptionItem", dao::pagePrescriptionItems, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("MedicationPlan", dao::pageMedicationPlans, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("InventoryItem", dao::pageInventoryItems, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Vital", dao::pageVitals, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("SymptomEntry", dao::pageSymptoms, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("MedicationSideEffect", dao::pageMedicationSideEffects, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("FeverEpisode", dao::pageFeverEpisodes, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("FeverReading", dao::pageFeverReadings, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Immunization", dao::pageImmunizations, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Bill", dao::pageBills, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("BillLineItem", dao::pageBillLineItems, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                // The emergency card is keyed by its person, and logged under that id.
                table("EmergencyCardSettings", dao::pageEmergencyCards, { it.personId }) { Row(it.personId, it.audit, it.domain().asJson()) }
                table("EmergencyContact", dao::pageEmergencyContacts, { it.id }) { Row(it.id, it.audit, it.domain().asJson()) }
                table("Reminder", dao::pageReminders, { it.id }) {
                    val reminder = it.domain()
                    // Derived reminders in state SCHEDULED are local state: every phone regenerates its own.
                    if (reminder.kind in DerivedReminders.kinds && reminder.state == ReminderState.SCHEDULED) null
                    else Row(it.id, it.audit, reminder.asJson())
                }
            }

            val doseEvents = reader.events("DoseEvent", dao::pageDoseEvents, { it.id }, { it.domain().asJson() }, { it.loggedByDeviceId }, { it.loggedAt })
            val inventoryEvents = reader.events("InventoryEvent", dao::pageInventoryEvents, { it.id }, { it.domain().asJson() }, { deviceId }, { it.at })

            // An undo tombstone for a dose that is present anyway would be ambiguous; the row wins. One tombstone per dose.
            val presentDoses = doseEvents.mapTo(HashSet()) { it.entityId }
            val tombstones = LinkedHashMap<String, SyncChangeRecord>()
            for (row in dao.doseUndoTombstones()) {
                if (row.entityId in presentDoses || row.entityId in tombstones) continue
                tombstones[row.entityId] = row.toRecord()
            }

            val parked = dao.parkedChanges().map { row ->
                SyncChangeRecord(
                    sequence = row.originSequence,
                    deviceId = row.originDeviceId,
                    deviceDisplayName = row.deviceDisplayName ?: row.originDeviceId,
                    entityType = row.entityType,
                    entityId = row.entityId,
                    operation = row.operation,
                    fieldPatchJson = row.fieldPatchJson,
                    at = row.at,
                    lamport = row.lamport,
                )
            }

            // Own origin: the highest sequence this device wrote. Every other origin: how far this device has applied it.
            val vector = LinkedHashMap<String, Long>()
            appliedCursors.forEach { (origin, sequence) -> if (origin != deviceId) vector[origin] = sequence }
            vector[deviceId] = dao.maxOriginSequence(deviceId)

            return RepositoryCheckpointSource(
                schemaVersion = SyncFormat.CURRENT_SCHEMA_VERSION,
                deviceId = deviceId,
                deviceDisplayName = deviceDisplayName,
                rows = reader.rows,
                events = doseEvents + inventoryEvents,
                tombstones = tombstones.values.toList(),
                parked = parked,
                vector = vector,
                unversionedRows = reader.unversioned,
            )
        }

        private fun ChangeLogEntity.toRecord() = SyncChangeRecord(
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
    }
}
