package com.familyhealth.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.domain.review.ReviewedExtractionMapper
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.ReviewSavedState
import com.familyhealth.app.ui.ReviewScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Slice 7 guard tests, written before the Review UI changes (DESIGN-V3 section 7, R-8, VIS-05, section 6) and
 * enabled by the slice 7 UI rebuild. Slice 7 task C adds the restoration and original-pane tests.
 */
class ReviewGuardTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "review-guard", "Review guard")
        repository.initialize()
    }

    // Slice 7 UI guard: the owner header is bound to document.personId, never to the selected person.
    @Test fun scopeBDocumentAShowsAsNameAndFilesUnderA() {
        val (a, b) = runBlocking {
            val (first, second) = repository.healthState.first().people
            val renamedA = first.copy(name = "Aarav Alpha")
            val renamedB = second.copy(name = "Bina Bravo")
            repository.upsertPerson(renamedA)
            repository.upsertPerson(renamedB)
            renamedA to renamedB
        }
        val document = addDraft(a.id, DocumentType.LAB_REPORT, LAB_JSON, checkRows = true)
        runBlocking { repository.selectPerson(b.id) }
        showReview(document.id)
        awaitEditor()

        assertTrue("A's name must be shown", compose.onAllNodesWithText("Aarav Alpha", substring = true).fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodesWithText("Bina Bravo", substring = true).assertCountEquals(0)

        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { stored().documents.any { it.id == document.id && it.status == DocumentStatus.CONFIRMED } }
        val state = stored()
        assertTrue(state.labReports.isNotEmpty() && state.labReports.all { it.personId == a.id })
        assertEquals(b.id, state.selectedPersonId)
    }

    // Slice 7 UI guard: a disabled Confirm shows its reason (VIS-05), and the reason goes away once it is enabled.
    @Test fun confirmIsDisabledWithAReasonUntilThePatientIsConfirmed() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.LAB_REPORT, LAB_JSON, checkRows = true)
        showReview(document.id)
        awaitEditor()

        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("review_confirm_reason").assertIsDisplayed()

        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()
        compose.onAllNodesWithTag("review_confirm_reason").assertCountEquals(0)
    }

    // Slice 7 UI guard: no percentages, "Check this" instead (DESIGN-V3 section 7).
    @Test fun lowConfidenceMedicineShowsCheckThisAndNeverAPercentage() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, LOW_CONFIDENCE_JSON, checkRows = false)
        showReview(document.id)
        awaitEditor()

        scrollFormTo(hasTestTag("review_medicine_0"))
        // The kit's StatusBadge exposes its words as its content description ("Needs review: Check this"), not as Text.
        val checkThis = hasText("Check this", substring = true) or hasContentDescription("Check this", substring = true)
        assertTrue("Check this must be shown", compose.onAllNodes(checkThis).fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodes(hasText("%", substring = true)).assertCountEquals(0)
    }

    // Slice 7 UI guard: choosing a weekday resolves a daily-looking methotrexate row (the UI sets Weekly).
    @Test fun dailyMethotrexateNeedsAWeekdayOrAnAcknowledgementBeforeConfirm_weekday() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, MTX_DAILY_JSON, checkRows = true)
        showReview(document.id)
        awaitEditor()
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()

        formNode("review_weekday_TUE").assertIsDisplayed()
        formNode("review_daily_ack").assertIsDisplayed()
        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("review_confirm_reason").assertIsDisplayed()

        formNode("review_weekday_TUE").performClick()
        // The schedule changed, so the row must be checked against the original again before Confirm.
        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()
        formNode("review_medicine_check").performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()
    }

    // Slice 7 UI guard: ticking the daily acknowledgement is the other way to resolve it.
    @Test fun dailyMethotrexateNeedsAWeekdayOrAnAcknowledgementBeforeConfirm_acknowledgement() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, MTX_DAILY_JSON, checkRows = true)
        showReview(document.id)
        awaitEditor()
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()

        formNode("review_daily_ack").performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()
    }

    // Slice 7 UI guard: Reject stays reachable and confirmed through review_reject_confirm; the original is kept.
    @Test fun rejectStillWorksAndKeepsTheOriginalDocument() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, LOW_CONFIDENCE_JSON, checkRows = false)
        showReview(document.id)
        awaitEditor()

        compose.onNodeWithTag("review_reject").performClick()
        compose.onNodeWithTag("review_reject_confirm").performClick()
        compose.waitUntil(10_000) { stored().reviewQueue.isEmpty() }
        assertTrue(stored().documents.any { it.id == document.id })
    }

    // Slice 7 UI guard: an unsaved dose edit survives saved-state restoration with the editor still open.
    @Test fun unsavedDoseEditSurvivesStateRestoration() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, LOW_CONFIDENCE_JSON, checkRows = false)
        val tester = StateRestorationTester(compose)
        tester.setContent { ReviewContent(document.id) }
        awaitEditor()

        scrollFormTo(hasText("Dose"))
        compose.onNodeWithText("Dose").performTextClearance()
        compose.onNodeWithText("Dose").performTextInput("1.")
        tester.emulateSavedInstanceStateRestore()

        awaitEditor()
        compose.onNodeWithText("1.").assertExists()
    }

    // Slice 7 task C: a restored editor honours the "I checked this" flags that were set before the restore.
    @Test fun restoredCheckedFlagsAreHonoured() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, LOW_CONFIDENCE_JSON, checkRows = false)
        val tester = StateRestorationTester(compose)
        tester.setContent { ReviewContent(document.id) }
        awaitEditor()

        formNode("review_medicine_check").assertIsOff().performClick().assertIsOn()
        tester.emulateSavedInstanceStateRestore()

        awaitEditor()
        formNode("review_medicine_check").assertIsOn()
    }

    // Slice 7 task C: "this is the right person" survives a configuration change...
    @Test fun personCheckedSurvivesAConfigurationChange() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.LAB_REPORT, LAB_JSON, checkRows = true)
        val tester = StateRestorationTester(compose)
        tester.setContent { ReviewContent(document.id) }
        awaitEditor()
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()

        tester.emulateSavedInstanceStateRestore()

        awaitEditor()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()
    }

    // ...but not process death: a value saved by an earlier process is never trusted.
    @Test fun personCheckedIsNotRestoredAfterProcessDeath() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.LAB_REPORT, LAB_JSON, checkRows = true)
        val tester = StateRestorationTester(compose)
        tester.setContent { ReviewContent(document.id) }
        awaitEditor()
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()

        ReviewSavedState.simulateNewProcessForTest()
        tester.emulateSavedInstanceStateRestore()

        awaitEditor()
        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("review_confirm_reason").assertIsDisplayed()
    }

    // Slice 7 task C: the initial document is consumed once, so a restore keeps the document the person was on.
    @Test fun initialDocumentDoesNotSwapTheOpenDocumentAfterRestore() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val first = addDraft(person.id, DocumentType.PRESCRIPTION, LOW_CONFIDENCE_JSON, checkRows = false, title = "First guard record")
        // Different content, so neither draft is offered as a near duplicate of the other.
        val second = addDraft(person.id, DocumentType.PRESCRIPTION, MTX_DAILY_JSON, checkRows = false, title = "Second guard record")
        val tester = StateRestorationTester(compose)
        tester.setContent { ReviewContent(first.id) }
        awaitEditor()
        compose.onNodeWithText("First guard record", substring = true).assertExists()

        compose.onNodeWithTag("review_save_close").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_queue_${second.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_queue_${second.id}").performScrollTo().performClick()
        awaitEditor()
        compose.onNodeWithText("Second guard record", substring = true).assertExists()

        tester.emulateSavedInstanceStateRestore()

        awaitEditor()
        compose.onNodeWithText("Second guard record", substring = true).assertExists()
        compose.onAllNodesWithText("First guard record", substring = true).assertCountEquals(0)
    }

    // Slice 7 task C / R-8 v1: the original is pinned above the form and can be hidden.
    @Test fun theOriginalPaneIsPinnedAboveTheFormAndCanBeHidden() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, LOW_CONFIDENCE_JSON, checkRows = false)
        showReview(document.id)
        awaitEditor()

        compose.onNodeWithTag("review_original_pane").assertIsDisplayed()
        compose.onNodeWithTag("review_whole_page").assertIsDisplayed()
        compose.onNodeWithTag("review_original").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("review_original_toggle").assertIsDisplayed().performClick()
        compose.onNodeWithText("Show original").assertIsDisplayed()
        compose.onNodeWithTag("review_whole_page").assertIsDisplayed()
    }

    // Slice 7 task C / R-8 v1: "Whole page" opens over the editor and leaves the form state alone.
    @Test fun wholePageKeepsTheFormState() {
        val person = runBlocking { repository.healthState.first().people.first() }
        val document = addDraft(person.id, DocumentType.PRESCRIPTION, LOW_CONFIDENCE_JSON, checkRows = false)
        showReview(document.id)
        awaitEditor()
        scrollFormTo(hasText("Dose"))
        compose.onNodeWithText("Dose").performTextClearance()
        compose.onNodeWithText("Dose").performTextInput("1.")

        compose.onNodeWithTag("review_whole_page").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_whole_page_sheet").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_whole_page_close").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_whole_page_sheet").fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithText("1.").assertExists()
    }

    // Change owner: the document is explicitly reassigned, the person must be confirmed again, and records go to the new owner.
    @Test fun changingTheOwnerAsksForThePersonAgainAndFilesUnderTheNewOwner() {
        val (a, b) = runBlocking {
            val (first, second) = repository.healthState.first().people
            val renamedA = first.copy(name = "Aarav Alpha")
            val renamedB = second.copy(name = "Bina Bravo")
            repository.upsertPerson(renamedA)
            repository.upsertPerson(renamedB)
            renamedA to renamedB
        }
        val document = addDraft(a.id, DocumentType.LAB_REPORT, LAB_JSON, checkRows = true)
        showReview(document.id)
        awaitEditor()
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()

        compose.onNodeWithTag("review_change_owner").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_change_owner_sheet").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("review_owner_option_${b.id}").performClick()
        // Picking only asks: nothing changes until the confirmation.
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_change_owner_confirm").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(a.id, stored().documents.first { it.id == document.id }.personId)
        compose.onNodeWithTag("review_change_owner_confirm").performClick()
        compose.waitUntil(10_000) { stored().documents.first { it.id == document.id }.personId == b.id }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_change_owner_sheet").fetchSemanticsNodes().isEmpty() }

        // The header shows B, the person tick is off again and Confirm names B in its reason.
        compose.onNodeWithTag("review_owner").performScrollTo()
        assertTrue("B's name must be shown", compose.onAllNodesWithText("Bina Bravo", substring = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithTag("review_patient_check").performScrollTo().assertIsOff()
        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("review_confirm_reason").assertIsDisplayed()
        compose.onNodeWithText("Confirm that this is Bina Bravo’s document.", substring = true).assertExists()

        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { stored().documents.any { it.id == document.id && it.status == DocumentStatus.CONFIRMED } }
        val state = stored()
        assertTrue(state.labReports.isNotEmpty() && state.labReports.all { it.personId == b.id })
        assertTrue(state.labReports.none { it.personId == a.id })
    }

    // Change owner: a restore after the change does not resurrect the tick given to the previous owner.
    @Test fun personTickIsNotRestoredAfterTheOwnerChanged() {
        val (a, b) = runBlocking { repository.healthState.first().people.let { it[0] to it[1] } }
        val document = addDraft(a.id, DocumentType.LAB_REPORT, LAB_JSON, checkRows = true)
        val tester = StateRestorationTester(compose)
        tester.setContent { ReviewContent(document.id) }
        awaitEditor()
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm").assertIsEnabled()

        runBlocking { repository.reassignDocumentOwner(document.id, b.id) }
        compose.waitForIdle()
        compose.onNodeWithTag("review_patient_check").performScrollTo().assertIsOff()
        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()

        tester.emulateSavedInstanceStateRestore()

        awaitEditor()
        compose.onNodeWithTag("review_patient_check").performScrollTo().assertIsOff()
        compose.onNodeWithTag("review_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("review_confirm_reason").assertIsDisplayed()
    }

    // Change owner: a confirmed document was already filed under its owner, so the repository refuses to move it.
    @Test fun aConfirmedDocumentCannotBeReassigned() {
        val (a, b) = runBlocking { repository.healthState.first().people.let { it[0] to it[1] } }
        val document = addDraft(a.id, DocumentType.LAB_REPORT, LAB_JSON, checkRows = true)
        runBlocking {
            val draft = requireNotNull(repository.getReviewDraft(document.id))
            repository.confirmExtraction(
                ReviewedExtractionMapper.toCommand(draft, ReviewedExtractionMapper.parse(draft).copy(patientNameMatches = "true")),
            )
        }
        assertEquals(DocumentStatus.CONFIRMED, stored().documents.first { it.id == document.id }.status)

        val error = runCatching { runBlocking { repository.reassignDocumentOwner(document.id, b.id) } }.exceptionOrNull()
        assertTrue("A confirmed document must not be reassigned", error is IllegalArgumentException)
        assertEquals(a.id, stored().documents.first { it.id == document.id }.personId)
        assertTrue(stored().labReports.all { it.personId == a.id })
    }

    /** The form is a LazyColumn: a row is composed only once it has been scrolled near, so scroll to it first. */
    private fun scrollFormTo(matcher: SemanticsMatcher) {
        compose.onNodeWithTag("review_form_list").performScrollToNode(matcher)
    }

    private fun formNode(tag: String) = compose.also { scrollFormTo(hasTestTag(tag)) }.onNodeWithTag(tag)

    private fun awaitEditor() =
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_editor").fetchSemanticsNodes().isNotEmpty() }

    private fun stored() = runBlocking { repository.healthState.first() }

    private fun showReview(documentId: String) = compose.setContent { ReviewContent(documentId) }

    @androidx.compose.runtime.Composable
    private fun ReviewContent(documentId: String) {
        val state by repository.healthState.collectAsState(HealthState())
        FamilyHealthTheme {
            ReviewScreen(
                state, {}, repository, rememberCoroutineScope(), androidx.compose.material3.SnackbarHostState(),
                onOpenDocument = {}, onRequestExtraction = {}, initialDocumentId = documentId,
            )
        }
    }

    /** Imports a document for [personId] with an extraction; [checkRows] saves a draft with every row already checked. */
    private fun addDraft(
        personId: String, type: DocumentType, rawJson: String, checkRows: Boolean, title: String = "Review guard record",
    ): HealthDocument = runBlocking {
        val document = (repository.importDocument(
            DocumentImport(
                personId, type, title, "2026-09-16", source = DocumentSource.FILE_PICKER,
                isBackfill = false, originalMimeType = "application/pdf", originalBytes = testPdf("review guard ${System.nanoTime()}"),
            ),
        ) as DocumentImportResult.Imported).document
        val extraction = repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test", promptVersion = "test", rawJson = rawJson))
        if (checkRows) {
            val parsed = ReviewedExtractionMapper.parse(requireNotNull(repository.getReviewDraft(document.id)))
            repository.saveReviewCorrection(
                extraction.id,
                ReviewedExtractionMapper.draftJson(parsed.copy(
                    medicines = parsed.medicines.map { it.copy(checked = true) },
                    labResults = parsed.labResults.map { it.copy(verified = true) },
                )),
            )
        }
        document
    }

    private companion object {
        const val LAB_JSON = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[],"results":[{"testNameVerbatim":"ALT","catalogCode":"ALT","valueNumber":30,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9}]}"""
        const val LOW_CONFIDENCE_JSON = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[{"nameVerbatim":"Tab Calpol","brand":"Calpol","salt":"Paracetamol","strength":"500 mg","doseAmount":1,"doseUnit":"tablet","frequencyCode":"BD","timesOfDay":["08:00","20:00"],"confidence":0.55}],"results":[]}"""
        const val MTX_DAILY_JSON = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[{"nameVerbatim":"Tab Folitrax 7.5","brand":"Folitrax","salt":"Methotrexate","strength":"7.5 mg","doseAmount":1,"doseUnit":"tablet","frequencyCode":"OD","timesOfDay":["20:00"],"confidence":0.95}],"results":[]}"""
    }
}
