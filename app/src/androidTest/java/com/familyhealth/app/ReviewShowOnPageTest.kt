package com.familyhealth.app

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Spec 6.3: rows the second read disagreed on come first with a badge, and a row with a box can be shown on its page. */
class ReviewShowOnPageTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "review-locate", "Review locate")
        repository.initialize()
    }

    @Test fun aLabRowWithABoxOpensTheWholePageSheetOnItsPageWithTheBoxDrawn() {
        val document = addDraft(DocumentType.LAB_REPORT, LABS_JSON, promptVersion = "medical-extraction-v2")
        showReview(document.id)
        awaitEditor()

        // Row 1 has a box on (1-based) page 2; row 0 has none and so offers no action.
        scrollFormTo(hasTestTag("review_show_on_page_lab_1"))
        compose.onAllNodesWithTag("review_show_on_page_lab_0").assertCountEquals(0)
        compose.onNodeWithTag("review_show_on_page_lab_1").performClick()

        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_whole_page_sheet").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_whole_page_highlight").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
        compose.onNodeWithTag("review_whole_page_close").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_whole_page_sheet").fetchSemanticsNodes().isEmpty() }

        // The plain Whole page button still opens page 1, with nothing drawn on it.
        compose.onNodeWithTag("review_whole_page").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_whole_page_sheet").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("1 / 2").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("review_whole_page_highlight").assertCountEquals(0)
    }

    @Test fun anOlderExtractionWithoutRegionsOffersNoShowOnPageAction() {
        val document = addDraft(DocumentType.LAB_REPORT, LABS_JSON.replace("\"region\"", "\"unused\""), promptVersion = "medical-extraction-v1")
        showReview(document.id)
        awaitEditor()

        scrollFormTo(hasTestTag("review_lab_1"))
        compose.onAllNodesWithTag("review_show_on_page_lab_0").assertCountEquals(0)
        compose.onAllNodesWithTag("review_show_on_page_lab_1").assertCountEquals(0)
        compose.onNodeWithTag("review_whole_page").assertIsDisplayed()
    }

    @Test fun aMedicineTheSecondReadDisagreedOnIsListedFirstWithABadge() {
        val document = addDraft(
            DocumentType.PRESCRIPTION, MEDICINES_JSON, promptVersion = "medical-extraction-v2",
            disagreements = listOf("medicines[1].doseAmount"),
        )
        showReview(document.id)
        awaitEditor()

        scrollFormTo(hasTestTag("review_medicine_1"))
        val badge = hasText("Second read differs", substring = true) or hasContentDescription("Second read differs", substring = true)
        assertTrue("The badge must be shown", compose.onAllNodes(badge).fetchSemanticsNodes().isNotEmpty())
        // The difference is badged on the row, not repeated as a raw "Second read disagrees: <path>" line.
        compose.onAllNodes(hasText("Second read disagrees", substring = true)).assertCountEquals(0)

        // Listed first: Confirm's reason (and its "Show" action) name the first blocker as displayed, which is the flagged
        // medicine B, not medicine A that comes first in the data.
        scrollFormTo(hasTestTag("review_patient_check"))
        compose.onNodeWithTag("review_patient_check").performScrollTo().performClick()
        compose.onNodeWithTag("review_confirm_reason").assertIsDisplayed().assert(hasText("Brand B", substring = true))
    }

    private fun scrollFormTo(matcher: SemanticsMatcher) {
        compose.onNodeWithTag("review_form_list").performScrollToNode(matcher)
    }

    private fun awaitEditor() =
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_editor").fetchSemanticsNodes().isNotEmpty() }

    private fun showReview(documentId: String) = compose.setContent {
        val state by repository.healthState.collectAsState(HealthState())
        FamilyHealthTheme {
            ReviewScreen(
                state, {}, repository, rememberCoroutineScope(), androidx.compose.material3.SnackbarHostState(),
                onOpenDocument = {}, onRequestExtraction = {}, initialDocumentId = documentId,
            )
        }
    }

    private fun addDraft(
        type: DocumentType, rawJson: String, promptVersion: String, disagreements: List<String> = emptyList(),
    ): HealthDocument = runBlocking {
        val personId = repository.healthState.first().people.first().id
        val document = (repository.importDocument(
            DocumentImport(
                personId, type, "Review locate record", "2026-09-16", source = DocumentSource.FILE_PICKER,
                isBackfill = false, originalMimeType = "application/pdf", originalBytes = twoPagePdf(), pageCount = 2,
            ),
        ) as DocumentImportResult.Imported).document
        repository.storeExtractionDraft(
            ExtractionDraftInput(document.id, "test", promptVersion = promptVersion, rawJson = rawJson, disagreements = disagreements),
        )
        document
    }

    private fun twoPagePdf(): ByteArray {
        val pdf = PdfDocument()
        try {
            repeat(2) { number ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, number + 1).create())
                page.canvas.drawText("review locate ${System.nanoTime()} page ${number + 1}", 36f, 60f, Paint().apply { textSize = 16f; color = Color.BLACK })
                pdf.finishPage(page)
            }
            return ByteArrayOutputStream().use { output -> pdf.writeTo(output); output.toByteArray() }
        } finally {
            pdf.close()
        }
    }

    private companion object {
        const val LABS_JSON = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[],"results":[
            {"testNameVerbatim":"ALT","catalogCode":"ALT","valueNumber":30,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9},
            {"testNameVerbatim":"AST","catalogCode":"AST","valueNumber":28,"unitVerbatim":"U/L","refLow":0,"refHigh":40,"confidence":0.9,
             "region":{"page":2,"x":0.1,"y":0.3,"width":0.6,"height":0.05}}]}"""
        const val MEDICINES_JSON = """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","results":[],"medicines":[
            {"nameVerbatim":"Brand A","brand":"Brand A","salt":"Paracetamol","doseAmount":1,"doseUnit":"tablet","frequencyCode":"BD","timesOfDay":["08:00","20:00"],"confidence":0.95},
            {"nameVerbatim":"Brand B","brand":"Brand B","salt":"Ibuprofen","doseAmount":1,"doseUnit":"tablet","frequencyCode":"BD","timesOfDay":["08:00","20:00"],"confidence":0.95},
            {"nameVerbatim":"Brand C","brand":"Brand C","salt":"Cetirizine","doseAmount":1,"doseUnit":"tablet","frequencyCode":"OD","timesOfDay":["20:00"],"confidence":0.95}]}"""
    }
}
