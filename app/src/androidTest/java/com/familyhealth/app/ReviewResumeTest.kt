package com.familyhealth.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.ReviewScreen
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewResumeTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    private var composedDatabase: HealthDatabase? = null
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { requireNotNull(composedDatabase) }
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun invalidUnfinishedReviewSurvivesDatabaseReopenWithoutClinicalSideEffects(): Unit = runBlocking {
        val name = "review-resume-${UUID.randomUUID()}.db"
        var database = TestDatabases.onDisk(context, name).build()
        var repository = RoomHealthRepository(context, database, "review-resume", "Review resume")
        repository.initialize()
        val document = addDraft(repository)
        val draft = requireNotNull(repository.getReviewDraft(document.id))
        val parsed = ReviewedExtractionMapper.parse(draft)
        repository.saveReviewCorrection(draft.extraction.id, ReviewedExtractionMapper.draftJson(parsed.copy(
            documentDate = "2026-0",
            medicines = parsed.medicines.map { it.copy(dose = "1.", times = "08:", durationDays = "3x", checked = true) },
            labResults = parsed.labResults.map { it.copy(refLow = "4.", refHigh = "??", verified = true) },
        )))
        database.close()

        database = TestDatabases.onDisk(context, name).build()
        repository = RoomHealthRepository(context, database, "review-resume", "Review resume")
        repository.initialize()
        val reopened = ReviewedExtractionMapper.parse(requireNotNull(repository.getReviewDraft(document.id)))
        assertEquals("2026-0", reopened.documentDate)
        assertEquals("1.", reopened.medicines.single().dose)
        assertEquals("08:", reopened.medicines.single().times)
        assertEquals("3x", reopened.medicines.single().durationDays)
        assertTrue(reopened.medicines.single().checked)
        assertEquals("4.", reopened.labResults.single().refLow)
        assertEquals("??", reopened.labResults.single().refHigh)
        assertTrue(reopened.labResults.single().verified)
        assertNoClinicalSideEffects(repository.healthState.first())
        database.close()
        context.deleteDatabase(name)
    }

    @Test fun saveForLaterClosesAndReopeningRestoresPartialText() {
        val database = TestDatabases.inMemory(context).build()
        composedDatabase = database
        val repository = RoomHealthRepository(context, database, "review-resume-ui", "Review resume UI")
        val document = runBlocking { repository.initialize(); addDraft(repository) }
        compose.setContent {
            val state by repository.healthState.collectAsState(HealthState())
            FamilyHealthTheme {
                ReviewScreen(
                    state, {}, repository, rememberCoroutineScope(), androidx.compose.material3.SnackbarHostState(),
                    onOpenDocument = {}, onRequestExtraction = {}, initialDocumentId = document.id,
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("review_editor").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_form_list").performScrollToNode(hasText("Dose"))
        compose.onNodeWithText("Dose").performTextClearance()
        compose.onNodeWithText("Dose").performTextInput("1.")
        compose.onNodeWithTag("review_save_close").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Review fields").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Review fields").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("review_form_list").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_form_list").performScrollToNode(hasText("Dose"))
        compose.onNodeWithText("1.").assertExists()
        assertNoClinicalSideEffects(runBlocking { repository.healthState.first() })
    }

    private suspend fun addDraft(repository: RoomHealthRepository): com.familyhealth.app.domain.model.HealthDocument {
        val personId = repository.healthState.first().people.first().id
        val document = (repository.importDocument(DocumentImport(
            personId, DocumentType.PRESCRIPTION, "Resume review test", "2026-09-16", source = DocumentSource.FILE_PICKER,
            isBackfill = false, originalMimeType = "application/pdf", originalBytes = testPdf("resume"),
        )) as DocumentImportResult.Imported).document
        repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test", promptVersion = "test", rawJson = rawJson))
        return document
    }

    private fun assertNoClinicalSideEffects(state: HealthState) {
        assertTrue(state.visits.isEmpty())
        assertTrue(state.prescriptions.isEmpty())
        assertTrue(state.prescriptionItems.isEmpty())
        assertTrue(state.medicines.isEmpty())
        assertTrue(state.allPlans.isEmpty())
        assertTrue(state.labReports.isEmpty())
        assertTrue(state.recentLabs.isEmpty())
        assertTrue(state.upcomingAppointments.isEmpty())
        assertTrue(state.pendingOrders.isEmpty())
    }

    private companion object {
        const val rawJson = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[{"nameVerbatim":"Medicine","brand":"Medicine","salt":"salt","doseAmount":1,"doseUnit":"tablet","frequencyCode":"OD","timesOfDay":["08:00"],"confidence":0.9}],"results":[{"testNameVerbatim":"ALT","catalogCode":"ALT","valueNumber":30,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9}],"nextVisit":{"date":"2026-11-01","orders":[]}}"""
    }
}
