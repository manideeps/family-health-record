package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class HealthEventRepositoryTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var firstPersonId: String
    private lateinit var secondPersonId: String
    private val instant = Instant.parse("2026-09-16T09:00:00Z")
    private val audit = AuditStamp(instant.toEpochMilli(), instant.toEpochMilli(), "test", "Test device")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "test", "Test device", clock = Clock.fixed(instant, ZoneOffset.UTC))
        repository.initialize()
        val people = repository.healthState.first().people
        firstPersonId = people[0].id
        secondPersonId = people[1].id
    }

    @After fun close() = database.close()

    @Test fun persistsEventAndLinksRecordsWithoutChangingOriginal() = runBlocking {
        val event = event(firstPersonId, HealthEventType.SURGERY)
        repository.upsertHealthEvent(event)
        val document = capture(firstPersonId, backfill = false)
        val originalPath = document.originalLocalPath
        val originalHash = document.contentHash
        repository.linkDocumentToEvent(document.id, event.id)
        val linked = repository.healthState.first().documents.single { it.id == document.id }
        assertEquals(event.id, linked.episodeId)
        assertEquals(originalPath, linked.originalLocalPath)
        assertEquals(originalHash, linked.contentHash)
        assertEquals(event.id, repository.healthState.first().events.single { it.id == event.id }.id)
    }

    @Test fun rejectsCrossPatientLinkAndOwnerChangeAfterLink() = runBlocking {
        val firstEvent = event(firstPersonId, HealthEventType.HOSPITAL_STAY)
        val secondEvent = event(secondPersonId, HealthEventType.BIRTH)
        repository.upsertHealthEvent(firstEvent)
        repository.upsertHealthEvent(secondEvent)
        val document = capture(firstPersonId, backfill = false)
        assertTrue(runCatching { repository.linkDocumentToEvent(document.id, secondEvent.id) }.isFailure)
        repository.linkDocumentToEvent(document.id, firstEvent.id)
        assertTrue(runCatching { repository.upsertHealthEvent(firstEvent.copy(personId = secondPersonId)) }.isFailure)
        assertEquals(firstEvent.id, repository.healthState.first().documents.single { it.id == document.id }.episodeId)
    }

    @Test fun relatedEventsMayCrossPeopleAndBackfillCreatesNoAutomation() = runBlocking {
        val delivery = event(firstPersonId, HealthEventType.DELIVERY)
        repository.upsertHealthEvent(delivery)
        val birth = event(secondPersonId, HealthEventType.BIRTH).copy(relatedEventId = delivery.id)
        repository.upsertHealthEvent(birth)
        val captured = capture(secondPersonId, backfill = true, eventId = birth.id)
        val state = repository.healthState.first()
        assertEquals(birth.id, state.documents.single { it.id == captured.id }.episodeId)
        assertTrue(state.events.any { it.relatedEventId == delivery.id })
        assertTrue(state.activePlans.isEmpty())
        assertTrue(state.pendingOrders.isEmpty())
        assertTrue(state.reminders.isEmpty())
    }

    @Test fun healthEventAndLinkSurviveDiskReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val databaseName = "health-event-reopen-${UUID.randomUUID()}.db"
        context.deleteDatabase(databaseName)
        var diskDatabase = TestDatabases.onDisk(context, databaseName)
            .addMigrations(HealthDatabase.MIGRATION_1_2, HealthDatabase.MIGRATION_2_3)
            .build()
        try {
            var diskRepository = RoomHealthRepository(context, diskDatabase, "test", "Test device", clock = Clock.fixed(instant, ZoneOffset.UTC))
            diskRepository.initialize()
            val person = diskRepository.healthState.first().people.first()
            val persistedEvent = event(person.id, HealthEventType.SURGERY)
            diskRepository.upsertHealthEvent(persistedEvent)
            val persistedDocument = (diskRepository.importDocument(
                DocumentImport(
                    person.id, DocumentType.DISCHARGE_SUMMARY, "Persisted event record", "2024-01-10",
                    source = DocumentSource.FILE_PICKER, isBackfill = true, originalMimeType = "application/pdf",
                    originalBytes = testPdf("reopen ${UUID.randomUUID()}"), episodeId = persistedEvent.id,
                ),
            ) as DocumentImportResult.Imported).document
            diskDatabase.close()

            diskDatabase = TestDatabases.onDisk(context, databaseName)
                .addMigrations(HealthDatabase.MIGRATION_1_2, HealthDatabase.MIGRATION_2_3)
                .build()
            diskRepository = RoomHealthRepository(context, diskDatabase, "test", "Test device", clock = Clock.fixed(instant, ZoneOffset.UTC))
            val reopened = diskRepository.healthState.first()
            assertEquals(persistedEvent.id, reopened.events.single { it.id == persistedEvent.id }.id)
            assertEquals(persistedEvent.id, reopened.documents.single { it.id == persistedDocument.id }.episodeId)
        } finally {
            if (diskDatabase.isOpen) diskDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun confirmationCopiesDocumentEventToDerivedVisitAndBill() = runBlocking {
        val healthEvent = event(firstPersonId, HealthEventType.HOSPITAL_STAY)
        val otherEvent = event(firstPersonId, HealthEventType.OTHER)
        repository.upsertHealthEvent(healthEvent)
        repository.upsertHealthEvent(otherEvent)
        val document = capture(firstPersonId, backfill = true, eventId = healthEvent.id, type = DocumentType.BILL)
        val extraction = repository.storeExtractionDraft(
            com.familyhealth.app.domain.repository.ExtractionDraftInput(
                document.id, "test", promptVersion = "test",
                rawJson = "{\"documentDate\":{\"value\":\"2024-01-10\"}}",
            ),
        )
        val visit = Visit(UUID.randomUUID().toString(), firstPersonId, date = "2024-01-10", documentIds = listOf(document.id), audit = audit)
        val bill = Bill(UUID.randomUUID().toString(), firstPersonId, document.id, "2024-01-10", amount = 500.0, category = BillCategory.HOSPITAL, episodeId = otherEvent.id, audit = audit)
        val command = com.familyhealth.app.domain.repository.ConfirmExtraction(
            document.id, extraction.id, extraction.rawJson,
            com.familyhealth.app.domain.repository.ConfirmationPayload(visit = visit, bill = bill),
        )
        assertTrue(runCatching { repository.confirmExtraction(command) }.isFailure)
        repository.confirmExtraction(command.copy(payload = command.payload.copy(bill = bill.copy(episodeId = null))))
        val state = repository.healthState.first()
        assertEquals(healthEvent.id, state.visits.single { it.id == visit.id }.episodeId)
        assertEquals(healthEvent.id, state.bills.single { it.id == bill.id }.episodeId)
        assertTrue(state.activePlans.isEmpty())
        assertTrue(state.pendingOrders.isEmpty())
    }

    @Test fun confirmationPersistsStructuredVisitWithoutMovingItsEvent() = runBlocking {
        val sourceEvent = event(firstPersonId, HealthEventType.HOSPITAL_STAY)
        val otherEvent = event(firstPersonId, HealthEventType.SURGERY)
        repository.upsertHealthEvent(sourceEvent)
        repository.upsertHealthEvent(otherEvent)
        val document = capture(firstPersonId, backfill = true, eventId = sourceEvent.id)
        val extraction = repository.storeExtractionDraft(
            com.familyhealth.app.domain.repository.ExtractionDraftInput(
                document.id, "test", promptVersion = "test",
                rawJson = "{\"documentDate\":{\"value\":\"2024-01-10\"}}",
            ),
        )
        val visit = Visit(
            UUID.randomUUID().toString(),
            firstPersonId,
            date = "2024-01-10",
            documentIds = listOf(document.id),
            episodeId = otherEvent.id,
            audit = audit,
            diagnoses = listOf("Recorded diagnosis"),
            procedures = listOf("Recorded procedure"),
        )
        val invalid = com.familyhealth.app.domain.repository.ConfirmExtraction(
            document.id,
            extraction.id,
            extraction.rawJson,
            com.familyhealth.app.domain.repository.ConfirmationPayload(
                visit = visit,
                vitals = listOf(
                    Vital(
                        UUID.randomUUID().toString(),
                        firstPersonId,
                        LocalDate.parse("2024-01-10").atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                        VitalType.WEIGHT,
                        64.2,
                        unit = "kg",
                        source = VitalSource.VISIT_SHEET,
                        visitId = visit.id,
                        documentId = document.id,
                        audit = audit,
                    ),
                ),
            ),
        )
        assertTrue(runCatching { repository.confirmExtraction(invalid) }.isFailure)

        val eventCorrect = invalid.copy(
            payload = invalid.payload.copy(visit = visit.copy(episodeId = null)),
        )
        assertTrue(runCatching {
            repository.confirmExtraction(eventCorrect.copy(
                payload = eventCorrect.payload.copy(
                    vitals = eventCorrect.payload.vitals.map { it.copy(at = instant.toEpochMilli()) },
                ),
            ))
        }.isFailure)

        repository.confirmExtraction(eventCorrect)
        val persisted = repository.healthState.first().visits.single { it.id == visit.id }
        assertEquals(sourceEvent.id, persisted.episodeId)
        assertEquals(listOf("Recorded diagnosis"), persisted.diagnoses)
        assertEquals(listOf("Recorded procedure"), persisted.procedures)
        val persistedVital = repository.healthState.first().recentVitals.single { it.visitId == visit.id }
        assertEquals(firstPersonId, persistedVital.personId)
        assertEquals(document.id, persistedVital.documentId)
        assertEquals(VitalSource.VISIT_SHEET, persistedVital.source)
        assertTrue(repository.healthState.first().activePlans.isEmpty())
        assertTrue(repository.healthState.first().pendingOrders.isEmpty())
    }

    @Test fun associatesFollowUpAppointmentWithBidirectionalLinks() = runBlocking {
        val healthEvent = event(firstPersonId, HealthEventType.SURGERY)
        repository.upsertHealthEvent(healthEvent)
        val visit = Visit(
            UUID.randomUUID().toString(),
            firstPersonId,
            date = "2024-01-10",
            episodeId = healthEvent.id,
            audit = audit,
        )
        repository.upsertVisit(visit)
        val appointment = Appointment(
            UUID.randomUUID().toString(),
            firstPersonId,
            date = "2024-02-01",
            audit = audit,
        )
        repository.upsertAppointment(appointment)
        repository.associateFollowUpAppointment(visit.id, appointment.id)
        val state = repository.healthState.first()
        assertEquals(visit.id, state.appointments.single { it.id == appointment.id }.sourceVisitId)
        assertEquals(appointment.id, state.visits.single { it.id == visit.id }.nextAppointmentId)
        repository.clearFollowUpAppointment(visit.id)
        val cleared = repository.healthState.first()
        assertNull(cleared.appointments.single { it.id == appointment.id }.sourceVisitId)
        assertNull(cleared.visits.single { it.id == visit.id }.nextAppointmentId)
    }

    @Test fun rejectsFollowUpBeforeVisitDate() = runBlocking {
        val healthEvent = event(firstPersonId, HealthEventType.SURGERY)
        repository.upsertHealthEvent(healthEvent)
        val visit = Visit(
            UUID.randomUUID().toString(),
            firstPersonId,
            date = "2024-02-01",
            episodeId = healthEvent.id,
            audit = audit,
        )
        repository.upsertVisit(visit)
        val appointment = Appointment(
            UUID.randomUUID().toString(),
            firstPersonId,
            date = "2024-01-15",
            audit = audit,
        )
        repository.upsertAppointment(appointment)
        assertTrue(runCatching { repository.associateFollowUpAppointment(visit.id, appointment.id) }.isFailure)
    }

    @Test fun growthBackfillPersistsSourceLinkedVaccineWithoutReplacingDuplicate() = runBlocking {
        val healthEvent = event(firstPersonId, HealthEventType.OTHER)
        repository.upsertHealthEvent(healthEvent)
        val document = capture(firstPersonId, backfill = true, eventId = healthEvent.id, type = DocumentType.GROWTH_SHEET)
        val extraction = repository.storeExtractionDraft(
            com.familyhealth.app.domain.repository.ExtractionDraftInput(
                document.id, "test", promptVersion = "test",
                rawJson = "{\"documentDate\":{\"value\":\"2024-01-10\"}}",
            ),
        )
        val visit = Visit(
            UUID.randomUUID().toString(),
            firstPersonId,
            date = "2024-01-10",
            documentIds = listOf(document.id),
            audit = audit,
        )
        val vaccine = Immunization(
            UUID.randomUUID().toString(),
            firstPersonId,
            "MMR",
            2,
            dateGiven = "2024-01-10",
            dueDate = "2024-01-10",
            status = ImmunizationStatus.GIVEN,
            documentId = document.id,
            audit = audit,
        )
        repository.confirmExtraction(
            com.familyhealth.app.domain.repository.ConfirmExtraction(
                document.id,
                extraction.id,
                extraction.rawJson,
                com.familyhealth.app.domain.repository.ConfirmationPayload(
                    visit = visit,
                    immunizations = listOf(vaccine),
                ),
            ),
        )
        val persisted = repository.healthState.first()
        assertEquals(document.id, persisted.immunizations.single { it.id == vaccine.id }.documentId)
        assertEquals(healthEvent.id, persisted.visits.single { it.id == visit.id }.episodeId)
        assertTrue(persisted.activePlans.isEmpty())
        assertTrue(persisted.pendingOrders.isEmpty())

        val cardDocument = capture(firstPersonId, backfill = true, type = DocumentType.VACCINE_CARD)
        val cardExtraction = repository.storeExtractionDraft(
            com.familyhealth.app.domain.repository.ExtractionDraftInput(
                cardDocument.id, "test", promptVersion = "test",
                rawJson = "{\"documentDate\":{\"value\":\"2024-02-10\"}}",
            ),
        )
        val cardVaccine = vaccine.copy(
            id = UUID.randomUUID().toString(),
            code = "PENTA",
            doseNumber = 1,
            dateGiven = "2024-02-10",
            dueDate = "2024-02-10",
            documentId = cardDocument.id,
        )
        repository.confirmExtraction(
            com.familyhealth.app.domain.repository.ConfirmExtraction(
                cardDocument.id,
                cardExtraction.id,
                cardExtraction.rawJson,
                com.familyhealth.app.domain.repository.ConfirmationPayload(immunizations = listOf(cardVaccine)),
            ),
        )
        assertEquals(cardDocument.id, repository.healthState.first().immunizations.single { it.id == cardVaccine.id }.documentId)

        val duplicateDocument = capture(firstPersonId, backfill = true, type = DocumentType.VACCINE_CARD)
        val duplicateExtraction = repository.storeExtractionDraft(
            com.familyhealth.app.domain.repository.ExtractionDraftInput(
                duplicateDocument.id, "test", promptVersion = "test",
                rawJson = "{\"documentDate\":{\"value\":\"2024-02-10\"}}",
            ),
        )
        val duplicateVaccine = vaccine.copy(
            id = UUID.randomUUID().toString(),
            dateGiven = "2024-02-10",
            dueDate = "2024-02-10",
            documentId = duplicateDocument.id,
        )
        assertTrue(runCatching {
            repository.confirmExtraction(
                com.familyhealth.app.domain.repository.ConfirmExtraction(
                    duplicateDocument.id,
                    duplicateExtraction.id,
                    duplicateExtraction.rawJson,
                    com.familyhealth.app.domain.repository.ConfirmationPayload(
                        immunizations = listOf(duplicateVaccine),
                    ),
                ),
            )
        }.isFailure)
        assertEquals(DocumentStatus.NEEDS_REVIEW, repository.healthState.first().documents.single { it.id == duplicateDocument.id }.status)
        assertEquals(vaccine.id, repository.healthState.first().immunizations.single { it.code == "MMR" && it.doseNumber == 2 }.id)
    }

    private fun event(personId: String, type: HealthEventType) = HealthEvent(
        id = UUID.randomUUID().toString(), personId = personId, title = "Sample $type",
        type = type, startDate = "2024-01-10", endDate = "2024-01-12", audit = audit,
    )

    private suspend fun capture(
        personId: String,
        backfill: Boolean,
        eventId: String? = null,
        type: DocumentType = DocumentType.OTHER,
    ): HealthDocument {
        val input = DocumentImport(
            personId = personId, type = type, title = "Event record", documentDate = "2024-01-10",
            source = DocumentSource.FILE_PICKER, isBackfill = backfill, originalMimeType = "application/pdf",
            originalBytes = testPdf("event ${UUID.randomUUID()}"), episodeId = eventId,
        )
        return (repository.importDocument(input) as DocumentImportResult.Imported).document
    }
}
