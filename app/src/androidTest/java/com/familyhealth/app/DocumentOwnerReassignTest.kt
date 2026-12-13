package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.model.HealthEventType
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Review "Change owner": an unconfirmed document can be refiled under another person; a confirmed one cannot. */
@RunWith(AndroidJUnit4::class)
class DocumentOwnerReassignTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var a: String
    private lateinit var b: String

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "reassign-test", "Reassign test")
        repository.initialize()
        val people = repository.healthState.first().people
        a = people[0].id
        b = people[1].id
    }

    @After fun close() = database.close()

    @Test fun reassignsAnUnconfirmedDocumentAndLeavesTheOriginalAlone() = runBlocking {
        val document = capture(a)
        val draft = repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test", promptVersion = "test", rawJson = LAB_JSON))
        val pagesBefore = repository.documentPages(document.id).map { it.id to it.localPath }
        val changesBefore = database.healthDao().changesAfter(0).maxOfOrNull { it.sequence } ?: 0L

        repository.reassignDocumentOwner(document.id, b)

        val after = stored(document.id)
        assertEquals(b, after.personId)
        assertEquals(DocumentStatus.NEEDS_REVIEW, after.status)
        assertEquals(document.originalLocalPath, after.originalLocalPath)
        assertEquals(document.contentHash, after.contentHash)
        assertTrue(File(after.originalLocalPath).isFile)
        assertEquals(pagesBefore, repository.documentPages(document.id).map { it.id to it.localPath })
        assertEquals(draft.id, requireNotNull(repository.getReviewDraft(document.id)).extraction.id)
        assertTrue(after.audit.updatedAt >= document.audit.updatedAt)
        assertEquals("reassign-test", after.audit.updatedBy)
        val changes = database.healthDao().changesAfter(changesBefore).filter { it.entityType == "Document" && it.entityId == document.id }
        assertEquals(1, changes.size)
        assertEquals("UPSERT", changes.single().operation)
        assertTrue(changes.single().fieldPatchJson.contains(b))
    }

    @Test fun reassigningToTheSamePersonWritesNothing() = runBlocking {
        val document = capture(a)
        val changesBefore = database.healthDao().changesAfter(0).maxOfOrNull { it.sequence } ?: 0L
        repository.reassignDocumentOwner(document.id, a)
        assertEquals(a, stored(document.id).personId)
        assertTrue(database.healthDao().changesAfter(changesBefore).isEmpty())
    }

    @Test fun refusesAnUnknownOrRemovedPerson() = runBlocking {
        val document = capture(a)
        assertTrue(runCatching { repository.reassignDocumentOwner(document.id, UUID.randomUUID().toString()) }.isFailure)
        repository.softDeletePerson(b)
        assertTrue(runCatching { repository.reassignDocumentOwner(document.id, b) }.isFailure)
        assertEquals(a, stored(document.id).personId)
    }

    @Test fun refusesAConfirmedDocument() = runBlocking {
        val document = capture(a)
        repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test", promptVersion = "test", rawJson = LAB_JSON))
        val draft = requireNotNull(repository.getReviewDraft(document.id))
        val parsed = ReviewedExtractionMapper.parse(draft)
        val confirmed = parsed.copy(
            patientNameMatches = "true",
            labResults = parsed.labResults.map { it.copy(verified = true) },
        )
        repository.confirmExtraction(ReviewedExtractionMapper.toCommand(draft, confirmed))
        assertEquals(DocumentStatus.CONFIRMED, stored(document.id).status)

        val error = runCatching { repository.reassignDocumentOwner(document.id, b) }.exceptionOrNull()
        assertTrue("A confirmed document must not be reassigned", error is IllegalArgumentException)
        assertEquals(a, stored(document.id).personId)
        assertTrue(repository.healthState.first().labReports.all { it.personId == a })
    }

    @Test fun anotherPersonsHealthEventDoesNotFollowTheDocument() = runBlocking {
        val now = System.currentTimeMillis()
        val event = HealthEvent(
            id = UUID.randomUUID().toString(), personId = a, title = "Sample stay", type = HealthEventType.HOSPITAL_STAY,
            startDate = "2024-01-10", audit = AuditStamp(now, now, "reassign-test", "Reassign test"),
        )
        repository.upsertHealthEvent(event)
        val document = capture(a)
        repository.linkDocumentToEvent(document.id, event.id)
        assertEquals(event.id, stored(document.id).episodeId)

        repository.reassignDocumentOwner(document.id, b)

        assertEquals(b, stored(document.id).personId)
        assertNull(stored(document.id).episodeId)
    }

    private fun stored(documentId: String): HealthDocument =
        runBlocking { repository.healthState.first().documents.first { it.id == documentId } }

    private suspend fun capture(personId: String): HealthDocument =
        (repository.importDocument(
            DocumentImport(
                personId, DocumentType.LAB_REPORT, "Owner change record", "2026-09-16", source = DocumentSource.FILE_PICKER,
                isBackfill = false, originalMimeType = "application/pdf", originalBytes = testPdf("owner change ${System.nanoTime()}"),
            ),
        ) as DocumentImportResult.Imported).document

    private companion object {
        const val LAB_JSON = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[],"results":[{"testNameVerbatim":"ALT","catalogCode":"ALT","valueNumber":30,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9}]}"""
    }
}
