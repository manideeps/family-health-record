package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.ExtractionStatus
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.ConfirmExtraction
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewLifecycleTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private val clock = MutableClock(Instant.parse("2026-09-16T09:00:00Z"))

    @Before
    fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "review-test", "Review test", clock = clock)
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    @After
    fun close() {
        database.close()
    }

    @Test
    fun onlyLatestEligibleDraftCanChangeReviewAndRejectionPreservesOriginal() = runBlocking {
        val originalBytes = testPdf("immutable review ${UUID.randomUUID()}")
        val document = capture(originalBytes)
        val originalPath = document.originalLocalPath
        val originalHash = document.contentHash

        val first = repository.storeExtractionDraft(draftInput(document, "{\"run\":1}"))
        repository.saveReviewCorrection(first.id, "{\"run\":1,\"humanChecked\":true}")
        assertTrue(repository.getReviewDraft(document.id)?.correctedJson?.contains("humanChecked") == true)

        repository.markExtracting(document.id)
        val second = repository.storeExtractionDraft(draftInput(document, "{\"run\":2}"))
        assertTrue(second.runAt > first.runAt)
        assertEquals(second.id, repository.getReviewDraft(document.id)?.extraction?.id)

        assertTrue(runCatching { repository.saveReviewCorrection(first.id, "{\"stale\":true}") }.isFailure)
        assertTrue(runCatching { repository.rejectExtraction(first.id) }.isFailure)
        assertTrue(runCatching { repository.confirmExtraction(ConfirmExtraction(document.id, first.id, "{}")) }.isFailure)
        assertEquals(DocumentStatus.NEEDS_REVIEW, repository.healthState.first().documents.single().status)
        assertTrue(runCatching { repository.saveReviewCorrection(second.id, "[]") }.isFailure)
        assertTrue(runCatching { repository.confirmExtraction(ConfirmExtraction(document.id, second.id, "[]")) }.isFailure)
        assertEquals(second.rawJson, repository.getReviewDraft(document.id)?.correctedJson)

        repository.rejectExtraction(second.id)
        val state = repository.healthState.first()
        val rejectedDocument = state.documents.single()
        assertEquals(DocumentStatus.CAPTURED, rejectedDocument.status)
        assertEquals(originalPath, rejectedDocument.originalLocalPath)
        assertEquals(originalHash, rejectedDocument.contentHash)
        assertArrayEquals(originalBytes, File(rejectedDocument.originalLocalPath).readBytes())
        assertNull(repository.getReviewDraft(document.id))
        assertEquals(ExtractionStatus.REJECTED, state.extractions.single { it.id == second.id }.status)
        assertEquals(ExtractionStatus.DRAFT, state.extractions.single { it.id == first.id }.status)
        assertNoDerivedClinicalRecords(state)

        assertTrue(runCatching { repository.rejectExtraction(second.id) }.isFailure)
        assertTrue(runCatching { repository.saveReviewCorrection(second.id, "{}") }.isFailure)
        assertTrue(runCatching { repository.confirmExtraction(ConfirmExtraction(document.id, second.id, "{}")) }.isFailure)
        assertNoDerivedClinicalRecords(repository.healthState.first())
    }

    @Test
    fun deletedDocumentMakesItsDraftIneligible() = runBlocking {
        val document = capture(testPdf("deleted review ${UUID.randomUUID()}"))
        val draft = repository.storeExtractionDraft(draftInput(document, "{}"))
        repository.softDeleteDocument(document.id)

        assertNull(repository.getReviewDraft(document.id))
        assertTrue(runCatching { repository.saveReviewCorrection(draft.id, "{}") }.isFailure)
        assertTrue(runCatching { repository.rejectExtraction(draft.id) }.isFailure)
        assertTrue(runCatching { repository.confirmExtraction(ConfirmExtraction(document.id, draft.id, "{}")) }.isFailure)
        assertTrue(repository.healthState.first().documents.isEmpty())
        assertNoDerivedClinicalRecords(repository.healthState.first())
    }

    @Test
    fun deletingADocumentUnderReviewTakesItOutOfTheQueueAndRemovesItsDraftButKeepsTheStatus() = runBlocking {
        val document = capture(testPdf("delete under review ${UUID.randomUUID()}"))
        val draft = repository.storeExtractionDraft(draftInput(document, "{}"))
        val dao = database.healthDao()
        assertEquals(1, repository.healthState.first().pendingReviewCount)
        val pagesBefore = dao.documentPages(document.id).map { it.id }
        assertTrue(pagesBefore.isNotEmpty())

        repository.softDeleteDocument(document.id)

        val state = repository.healthState.first()
        assertEquals(0, state.pendingReviewCount)
        assertTrue(state.reviewQueue.isEmpty())
        assertTrue(state.documents.isEmpty())
        // The row is kept, marked deleted, and its status is not reset: only the draft and the document leave.
        val row = checkNotNull(dao.documentIncludingDeleted(document.id)).domain()
        assertNotNull(row.audit.deletedAt)
        assertEquals(DocumentStatus.NEEDS_REVIEW, row.status)
        assertNotNull(checkNotNull(dao.extractionIncludingDeleted(draft.id)).domain().audit.deletedAt)
        assertNull(dao.draftExtraction(document.id))
        assertEquals(pagesBefore, dao.documentPages(document.id).map { it.id })
        // Both removals are logged as whole-row DELETEs, so the other phone drops the draft as well.
        val changes = dao.changesAfter(0)
        assertTrue(changes.any { it.entityType == "Document" && it.entityId == document.id && it.operation == "DELETE" })
        assertTrue(changes.any { it.entityType == "Extraction" && it.entityId == draft.id && it.operation == "DELETE" })
        assertTrue(changes.none { it.entityType == "DocumentPage" && it.operation == "DELETE" })
        assertNoDerivedClinicalRecords(state)
    }

    private suspend fun capture(bytes: ByteArray): HealthDocument {
        val result = repository.importDocument(
            DocumentImport(
                personId = personId,
                type = DocumentType.PRESCRIPTION,
                title = "Review lifecycle test",
                documentDate = "2026-09-16",
                source = DocumentSource.FILE_PICKER,
                isBackfill = false,
                originalMimeType = "application/pdf",
                originalBytes = bytes,
            ),
        )
        return (result as DocumentImportResult.Imported).document
    }

    private fun draftInput(document: HealthDocument, rawJson: String) = ExtractionDraftInput(
        documentId = document.id,
        model = "test-model",
        promptVersion = "review-lifecycle-test",
        rawJson = rawJson,
    )

    private fun assertNoDerivedClinicalRecords(state: com.familyhealth.app.domain.model.HealthState) {
        assertTrue(state.visits.isEmpty())
        assertTrue(state.prescriptions.isEmpty())
        assertTrue(state.prescriptionItems.isEmpty())
        assertTrue(state.medicines.isEmpty())
        assertTrue(state.activePlans.isEmpty())
        assertTrue(state.allPlans.isEmpty())
        assertTrue(state.inventory.isEmpty())
        assertTrue(state.labReports.isEmpty())
        assertTrue(state.recentLabs.isEmpty())
        assertTrue(state.recentVitals.isEmpty())
        assertTrue(state.immunizations.isEmpty())
        assertTrue(state.bills.isEmpty())
        assertTrue(state.upcomingAppointments.isEmpty())
        assertTrue(state.pendingOrders.isEmpty())
        assertFalse(state.documents.any { it.status == DocumentStatus.CONFIRMED })
    }

    private class MutableClock(
        private val current: Instant,
        private val zone: ZoneId = ZoneOffset.UTC,
    ) : Clock() {
        override fun getZone(): ZoneId = zone
        override fun withZone(zone: ZoneId): Clock = MutableClock(current, zone)
        override fun instant(): Instant = current
    }
}
