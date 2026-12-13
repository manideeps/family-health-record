package com.familyhealth.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.ReviewScreen
import com.familyhealth.app.ui.StrongReadAction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ReviewFlowUiTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before
    fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "review-ui", "Review UI")
        repository.initialize()
    }


    @Test
    fun rejectRemovesQueueButKeepsOriginalAndFixedActionsRemainAccessible() {
        val document = addDraft("{\"documentDate\":{\"value\":\"2026-09-16\"},\"patientNameMatches\":\"true\",\"medicines\":[],\"results\":[]}")
        showReview()

        reviewFields().performClick()
        compose.onNodeWithTag("review_action_bar").assertExists()
        compose.onNodeWithTag("review_rerun").assertIsDisplayed()
        compose.onNodeWithTag("review_confirm").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("review_reject").performClick()
        compose.onNodeWithTag("review_reject_confirm").performClick()

        compose.waitUntil(5_000) { runBlocking { repository.healthState.first().reviewQueue.isEmpty() } }
        val state = runBlocking { repository.healthState.first() }
        assertTrue(state.documents.any { it.id == document.id })
    }

    @Test
    fun malformedDraftShowsRecoveryActionsInsteadOfCrashing() {
        addDraft("{not valid json")
        showReview()

        reviewFields().performClick()
        compose.onNodeWithTag("malformed_review").assertExists()
        compose.onNodeWithTag("review_action_bar").assertExists()
        compose.onNodeWithTag("review_rerun").assertIsDisplayed()
        compose.onNodeWithTag("review_confirm").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("review_reject").assertExists()
    }

    @Test
    fun initialDocumentIdOpensThatDocumentsCurrentEditor() {
        val document = addDraft("{\"documentDate\":{\"value\":\"2026-09-16\"},\"patientNameMatches\":\"true\",\"medicines\":[],\"results\":[]}")
        showReview(initialDocumentId = document.id)

        compose.waitUntil(5_000) { compose.onAllNodesWithTag("review_editor").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_editor").assertExists()
        compose.onNodeWithTag("review_original").assertExists()
    }

    @Test
    fun strongReadActionIsOfferedAndRequestsAStrongerReadForThatDocument() {
        val document = addDraft("{\"documentDate\":{\"value\":\"2026-09-16\"},\"patientNameMatches\":\"true\",\"medicines\":[],\"results\":[]}")
        val strongRequests = mutableListOf<String>()
        val plainRequests = mutableListOf<String>()
        showReview(
            onRequestExtraction = { plainRequests += it.id },
            strongRead = StrongReadAction(modelId = { "claude-opus-5-5" }, onRequest = { strongRequests += it.id }),
        )

        reviewFields().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("review_rerun_strong").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_rerun").assertIsDisplayed()
        compose.onNodeWithTag("review_rerun_strong").assertIsDisplayed().assertIsEnabled().performClick()

        compose.waitUntil(5_000) { strongRequests.isNotEmpty() }
        assertTrue(strongRequests == listOf(document.id))
        assertTrue(plainRequests.isEmpty())
    }

    @Test
    fun strongReadActionIsHiddenWhenTheLatestReadingAlreadyUsedThatModelOrNothingIsWired() {
        addDraft("{\"documentDate\":{\"value\":\"2026-09-16\"},\"patientNameMatches\":\"true\",\"medicines\":[],\"results\":[]}")
        // The draft's extraction was recorded with model "test"; a strong read with that same model would change nothing.
        showReview(strongRead = StrongReadAction(modelId = { "test" }, onRequest = {}))

        reviewFields().performClick()
        compose.onNodeWithTag("review_rerun").assertIsDisplayed()
        compose.waitForIdle()
        compose.onNodeWithTag("review_rerun_strong").assertDoesNotExist()
    }

    private fun addDraft(rawJson: String): HealthDocument = runBlocking {
        val personId = repository.healthState.first().people.first().id
        val document = (repository.importDocument(
            DocumentImport(
                personId = personId,
                type = DocumentType.PRESCRIPTION,
                title = "Review test record",
                documentDate = "2026-09-16",
                source = DocumentSource.FILE_PICKER,
                isBackfill = false,
                originalMimeType = "application/pdf",
                originalBytes = testPdf("review test"),
            ),
        ) as DocumentImportResult.Imported).document
        repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test", promptVersion = "test", rawJson = rawJson))
        document
    }

    /** The queue row appears once Room's flow re-emits after the draft is stored; wait for exactly one. */
    private fun reviewFields(): SemanticsNodeInteraction {
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Review fields").fetchSemanticsNodes().size == 1 }
        return compose.onNodeWithText("Review fields")
    }

    private fun showReview(
        initialDocumentId: String? = null,
        onRequestExtraction: (HealthDocument) -> Unit = {},
        strongRead: StrongReadAction? = null,
    ) {
        compose.setContent {
            val state by repository.healthState.collectAsState(HealthState())
            val scope = rememberCoroutineScope()
            FamilyHealthTheme {
                ReviewScreen(
                    state = state,
                    onBack = {},
                    repository = repository,
                    scope = scope,
                    snackbars = androidx.compose.material3.SnackbarHostState(),
                    onOpenDocument = {},
                    onRequestExtraction = onRequestExtraction,
                    initialDocumentId = initialDocumentId,
                    strongRead = strongRead,
                )
            }
        }
    }
}
