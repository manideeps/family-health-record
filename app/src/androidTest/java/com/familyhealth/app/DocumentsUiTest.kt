package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.width
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.RecordsHubScreen
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.ui.FamilyHealthApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/**
 * DESIGN-V3 slice 5 / R-9: the Records hub's Inbox shows per-document states, and the Documents list keeps its
 * filters behind a Filter button instead of an always-open panel.
 */
class DocumentsUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private val extractionRequests = mutableListOf<String>()

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "documents-ui", "Documents UI")
        repository.initialize()
        repository.selectPerson(null)
        personId = repository.healthState.first().people.first().id
    }

    // ---------- Documents list ----------

    @Test fun noFilterFieldsAreShownByDefault() {
        seed("Kidney panel", DocumentType.LAB_REPORT)
        showApp()
        openDocuments()
        compose.onNodeWithTag("documents_search").assertIsDisplayed()
        compose.onNodeWithTag("documents_filter_button").assertIsDisplayed().assertTextContains("Filter")
        listOf(
            "documents_filter_type_all", "documents_filter_date_from", "documents_filter_date_to",
            "documents_filter_tag", "documents_filter_doctor_all", "documents_filter_apply",
        ).forEach { compose.onAllNodesWithTag(it).assertCountEquals(0) }
        compose.onNodeWithText("Kidney panel").assertIsDisplayed()
    }

    @Test fun theFilterSheetAppliesATypeFilterAndShowsTheCount() {
        seed("Kidney panel", DocumentType.LAB_REPORT)
        seed("Iron plan", DocumentType.PRESCRIPTION)
        showApp()
        openDocuments()
        compose.onNodeWithText("Iron plan").assertIsDisplayed()

        compose.onNodeWithTag("documents_filter_button").performClick()
        compose.onNodeWithTag("documents_filter_type_lab_report").performScrollTo().performClick()
        compose.onNodeWithTag("documents_filter_apply").performClick()
        waitUntilGone("documents_filter_apply")

        compose.onNodeWithTag("documents_filter_button").assertTextContains("Filter · 1")
        compose.onNodeWithTag("documents_active_type").assertIsDisplayed()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Iron plan").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Kidney panel").assertIsDisplayed()

        // The chip under the search removes the filter again.
        compose.onNodeWithTag("documents_active_type").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Iron plan").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("documents_filter_button").assertTextContains("Filter")
        compose.onAllNodesWithTag("documents_active_type").assertCountEquals(0)
    }

    @Test fun theAbnormalOnlyToggleFiltersAndItsChipClearsIt() {
        seed("Kidney panel", DocumentType.LAB_REPORT)
        seed("Iron plan", DocumentType.PRESCRIPTION)
        showApp()
        openDocuments()
        compose.onNodeWithText("Iron plan").assertIsDisplayed()

        compose.onNodeWithTag("documents_filter_button").performClick()
        compose.onNodeWithTag("documents_filter_abnormal").performScrollTo().performClick()
        compose.onNodeWithTag("documents_filter_apply").performClick()
        waitUntilGone("documents_filter_apply")

        compose.onNodeWithTag("documents_filter_button").assertTextContains("Filter · 1")
        compose.onNodeWithTag("documents_active_abnormal").assertIsDisplayed()
        // Neither seeded document has an out-of-range result, so neither matches.
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Iron plan").fetchSemanticsNodes().isEmpty() }
        compose.onAllNodesWithText("Kidney panel").assertCountEquals(0)

        compose.onNodeWithTag("documents_active_abnormal").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Iron plan").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("documents_active_abnormal").assertCountEquals(0)
        compose.onNodeWithTag("documents_filter_button").assertTextContains("Filter")
    }

    @Test fun anUnreadableDateRangeKeepsTheSheetOpenWithAnError() {
        seed("Kidney panel", DocumentType.LAB_REPORT)
        showApp()
        openDocuments()
        compose.onNodeWithTag("documents_filter_button").performClick()
        compose.onNodeWithTag("documents_filter_date_from").performScrollTo().performTextInput("1 March")
        compose.onNodeWithTag("documents_filter_apply").performClick()
        compose.onNodeWithTag("documents_filter_error").assertIsDisplayed()
        compose.onNodeWithTag("documents_filter_apply").assertIsDisplayed()

        // Clear empties the draft; with nothing typed the sheet applies an empty filter.
        compose.onNodeWithTag("documents_filter_clear").performClick()
        compose.onNodeWithTag("documents_filter_apply").performClick()
        waitUntilGone("documents_filter_apply")
        compose.onNodeWithTag("documents_filter_button").assertTextContains("Filter")
    }

    @Test fun eachRowShowsItsStateAndOneActionForIt() {
        val review = seed("Review me", DocumentType.PRESCRIPTION)
        runBlocking { repository.storeExtractionDraft(draft(review)) }
        val failed = seed("No key yet", DocumentType.LAB_REPORT)
        runBlocking { repository.markExtractionFailed(failed.id, "configuration") }
        showApp()
        openDocuments()
        compose.onNodeWithTag("document_action_${review.id}").assertTextContains("Review")
        compose.onNodeWithTag("document_action_${failed.id}").assertTextContains("Set up")
        compose.onAllNodesWithContentDescription("Needs review: Needs review").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Alert: Failed · No AI key").assertCountEquals(1)
        compose.onNodeWithTag("document_action_${failed.id}").performClick()
        compose.onNodeWithTag("settings_change_history").performScrollTo().assertIsDisplayed()
    }

    // ---------- Records hub ----------

    @Test fun theHubSearchEntryOpensDocumentsWithItsSearchFieldFocused() {
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag("records_search").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("documents_search").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("documents_search").assertIsFocused() }.isSuccess }
    }

    @Test fun openingDocumentsFromBrowseDoesNotStealFocus() {
        showApp()
        openDocuments()
        compose.onNodeWithTag("documents_search").assertIsNotFocused()
    }

    @Test fun theInboxShowsAFailedNoKeyDocumentAndSetUpOpensSettings() {
        val doc = seed("Blood test", DocumentType.LAB_REPORT)
        runBlocking { repository.markExtractionFailed(doc.id, "configuration") }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag("records_doc_${doc.id}").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Alert: Failed · No AI key").assertIsDisplayed()
        compose.onNodeWithTag("records_doc_action_${doc.id}").assertTextContains("Set up").performClick()
        compose.onNodeWithTag("settings_change_history").performScrollTo().assertIsDisplayed()
        assertEquals(emptyList<String>(), extractionRequests)
    }

    @Test fun anInboxRowSaysWhenAFilePickedDocumentWasAddedAndACameraOneWasScanned() {
        val picked = seed("Picked file", DocumentType.LAB_REPORT)
        val scanned = seed("Camera page", DocumentType.PRESCRIPTION, DocumentSource.CAMERA)
        listOf(picked, scanned).forEach { runBlocking { repository.markExtractionFailed(it.id, "configuration") } }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag("records_doc_meta_${picked.id}").performScrollTo().assertIsDisplayed().assertTextEquals("Added today")
        compose.onNodeWithTag("records_doc_meta_${scanned.id}").performScrollTo().assertIsDisplayed().assertTextEquals("Scanned today")
    }

    @Test fun theInboxMetaLineWrapsAtLargeFontScalesWithoutTruncating() {
        val doc = seed("A long clinic discharge summary title for the whole family", DocumentType.DISCHARGE_SUMMARY, DocumentSource.CAMERA)
        runBlocking { repository.markExtractionFailed(doc.id, "configuration") }
        val state = runBlocking { repository.healthState.first() }
        var scale by mutableStateOf(1.3f)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                FamilyHealthTheme { RecordsHubScreen(state, open = {}) }
            }
        }
        listOf(1.3f, 2f).forEach { fontScale ->
            compose.runOnIdle { scale = fontScale }
            val meta = compose.onNodeWithTag("records_doc_meta_${doc.id}").performScrollTo().assertIsDisplayed()
            meta.assertTextEquals("Scanned today")
            val rootWidth = compose.onRoot().getUnclippedBoundsInRoot().width
            assertTrue("meta must fit in $rootWidth at $fontScale", meta.getUnclippedBoundsInRoot().right <= rootWidth)
            compose.onNodeWithTag("records_doc_action_${doc.id}").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun anOfflineFailureOffersRetryWhichRequestsTheReadAgain() {
        val doc = seed("Scan from clinic", DocumentType.PRESCRIPTION)
        runBlocking { repository.markExtractionFailed(doc.id, "transient_network") }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithContentDescription("Alert: Failed · Offline").assertIsDisplayed()
        compose.onNodeWithTag("records_doc_action_${doc.id}").assertTextContains("Retry").performClick()
        assertEquals(listOf(doc.id), extractionRequests)
    }

    @Test fun anUnexplainedFailureSaysCouldntReadAndOffersRetry() {
        val doc = seed("Odd file", DocumentType.OTHER)
        runBlocking { repository.markExtractionFailed(doc.id, "prepare_or_response") }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithContentDescription("Warning: Couldn't read").assertIsDisplayed()
        compose.onNodeWithTag("records_doc_action_${doc.id}").assertTextContains("Retry")
    }

    @Test fun aDocumentBeingReadShowsReadingWithoutAnAction() {
        val doc = seed("Reading now", DocumentType.LAB_REPORT)
        runBlocking { repository.markExtracting(doc.id) }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithContentDescription("Note: Reading…").assertIsDisplayed()
        compose.onAllNodesWithTag("records_doc_action_${doc.id}").assertCountEquals(0)
    }

    @Test fun reviewDocumentsStayInTheReviewQueueRowAndAreNotRepeated() {
        val doc = seed("Needs a look", DocumentType.PRESCRIPTION)
        runBlocking { repository.storeExtractionDraft(draft(doc)) }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag("records_review_queue").assertIsDisplayed()
        compose.onAllNodesWithTag("records_doc_${doc.id}").assertCountEquals(0)
    }

    @Test fun theInboxListsAtMostThreeDocumentsAndLinksToTheRest() {
        val docs = (1..4).map { seed("Failed $it", DocumentType.OTHER) }
        docs.forEach { runBlocking { repository.markExtractionFailed(it.id, "transient_503") } }
        showApp()
        compose.onNodeWithTag("nav_records").performClick()
        val shown = docs.count { compose.onAllNodesWithTag("records_doc_${it.id}").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(3, shown)
        compose.onNodeWithTag("records_inbox_see_all").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("documents_search").assertIsDisplayed()
    }

    // ---------- helpers ----------

    private fun waitUntilGone(tag: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }

    private fun openDocuments() {
        compose.onNodeWithTag("nav_records").performClick()
        compose.onNodeWithTag("records_documents").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("documents_search").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun seed(title: String, type: DocumentType, source: DocumentSource = DocumentSource.FILE_PICKER): HealthDocument = runBlocking {
        val result = repository.importDocument(
            DocumentImport(
                personId = personId,
                type = type,
                title = title,
                documentDate = "2026-09-16",
                source = source,
                isBackfill = false,
                originalMimeType = "application/pdf",
                originalBytes = testPdf("$title ${UUID.randomUUID()}"),
            ),
        )
        (result as DocumentImportResult.Imported).document
    }

    private fun draft(document: HealthDocument) = ExtractionDraftInput(
        documentId = document.id,
        model = "test-model",
        promptVersion = "documents-ui-test",
        rawJson = "{}",
    )

    private fun showApp() = compose.setContent {
        FamilyHealthApp(
            repository = repository,
            onCapture = {},
            onPickFile = {},
            onOpenDocument = {},
            onRequestExtraction = { extractionRequests += it.id },
        )
    }
}
