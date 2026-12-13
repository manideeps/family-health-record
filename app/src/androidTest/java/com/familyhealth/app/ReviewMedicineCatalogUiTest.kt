package com.familyhealth.app

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicineCatalogEntry
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.ReviewScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Spec 6.3 on the Review screen: "as written" beside "interpreted (brand to salt strength)", a salt that is only ever
 * offered (never filled), and "Add to catalog" for a brand nothing knows. The strength always comes from the paper.
 */
class ReviewMedicineCatalogUiTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "review-medicine-catalog", "Review medicine catalog")
        repository.initialize()
    }

    private fun stored() = runBlocking { repository.healthState.first() }

    @Test fun aKnownBrandShowsInterpretedWithTheStrengthFromThePaperAndOffersItsSaltOnlyOnTap() {
        val document = addDraft(medicineJson(nameVerbatim = "Tab. Dolo 650 mg", brand = "Dolo 650", salt = "", strength = "650 mg"))
        showReview(document.id)
        awaitEditor()

        formNode("review_medicine_interpreted_0").assertTextContains("Dolo 650", substring = true)
            .assertTextContains("paracetamol 650 mg", substring = true)
        // Offered, not applied: the salt field is still empty until the button is tapped.
        formNode("review_medicine_use_catalog_salt_0").assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("paracetamol")).fetchSemanticsNodes().size)
        compose.onAllNodesWithTag("review_medicine_add_catalog_0").assertCountEquals(0)

        formNode("review_medicine_use_catalog_salt_0").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("paracetamol")).fetchSemanticsNodes().isNotEmpty() }
        // Now the row says it, so nothing more is offered.
        compose.onAllNodesWithTag("review_medicine_use_catalog_salt_0").assertCountEquals(0)
        assertEquals(0, stored().medicineCatalogCustom.size)
    }

    @Test fun aSeedBrandWithTwoSaltsOffersBothJoined() {
        val document = addDraft(medicineJson(nameVerbatim = "Tab Combiflam", brand = "Combiflam", salt = "ibuprofen", strength = "400 mg + 325 mg"))
        showReview(document.id)
        awaitEditor()
        formNode("review_medicine_interpreted_0").assertTextContains("ibuprofen + paracetamol 400 mg + 325 mg", substring = true)
        formNode("review_medicine_use_catalog_salt_0").assertTextContains("Use ibuprofen + paracetamol")
    }

    @Test fun anUnknownBrandOffersAddToCatalogPrefilledAndSavingOnlyAddsTheSuggestion() {
        val document = addDraft(medicineJson(nameVerbatim = "Tab. Zorbex 10 mg", brand = "Tab. Zorbex mg", salt = "zorbexine", strength = "10 mg"))
        showReview(document.id)
        awaitEditor()

        formNode("review_medicine_add_catalog_0").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicine_catalog_sheet_brand").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("medicine_catalog_sheet_brand").assertTextContains("Zorbex")
        compose.onNodeWithTag("medicine_catalog_sheet_salt").assertTextContains("zorbexine")

        // The salt is required.
        compose.onNodeWithTag("medicine_catalog_sheet_salt").performTextReplacement("")
        compose.onNodeWithTag("medicine_catalog_sheet_save").assertIsNotEnabled()
        compose.onNodeWithTag("medicine_catalog_sheet_salt").performTextReplacement("zorbexine hydrochloride")
        compose.onNodeWithTag("medicine_catalog_sheet_save").assertIsEnabled().performClick()

        compose.waitUntil(10_000) { stored().medicineCatalogCustom.isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("medicine_catalog_sheet_brand").fetchSemanticsNodes().isEmpty() }
        val saved = stored().medicineCatalogCustom.single()
        assertEquals("Zorbex", saved.brand)
        assertEquals("zorbexine hydrochloride", saved.salt)
        assertEquals(1, runBlocking { database.healthDao().changesForEntity("MedicineCatalogEntry", saved.id).size })

        // The row is now matched, and still carries the salt it was read with: adding never changed it.
        formNode("review_medicine_interpreted_0").assertTextContains("Zorbex → zorbexine hydrochloride 10 mg", substring = true)
        formNode("review_medicine_use_catalog_salt_0").assertTextContains("Use zorbexine hydrochloride")
        compose.onAllNodesWithTag("review_medicine_add_catalog_0").assertCountEquals(0)
        assertTrue(compose.onAllNodes(hasText("zorbexine")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun takingAMethotrexateSaltFromTheCatalogTurnsTheHighAlertChecksOn() {
        runBlocking {
            repository.upsertMedicineCatalogEntry(
                MedicineCatalogEntry("", "Folitrax", "", "methotrexate", audit = AuditStamp(1, 1, "local", "Test")),
            )
        }
        val document = addDraft(
            medicineJson(nameVerbatim = "Tab Folitrax 7.5", brand = "Folitrax", salt = "folic acid", strength = "7.5 mg", frequency = "OD"),
        )
        showReview(document.id)
        awaitEditor()
        // Before the tap the row is not high alert, so no daily acknowledgement is asked for.
        assertEquals(0, compose.onAllNodesWithTag("review_daily_ack").fetchSemanticsNodes().size)

        formNode("review_medicine_use_catalog_salt_0").performClick()
        formNode("review_daily_ack").assertIsDisplayed()
    }

    private fun scrollFormTo(matcher: SemanticsMatcher) {
        compose.onNodeWithTag("review_form_list").performScrollToNode(matcher)
    }

    private fun formNode(tag: String) = compose.also { scrollFormTo(hasTestTag(tag)) }.onNodeWithTag(tag)

    private fun awaitEditor() =
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("review_editor").fetchSemanticsNodes().isNotEmpty() }

    private fun showReview(documentId: String) = compose.setContent { ReviewContent(documentId) }

    @Composable
    private fun ReviewContent(documentId: String) {
        val state by repository.healthState.collectAsState(HealthState())
        FamilyHealthTheme {
            ReviewScreen(
                state, {}, repository, rememberCoroutineScope(), SnackbarHostState(),
                onOpenDocument = {}, onRequestExtraction = {}, initialDocumentId = documentId,
            )
        }
    }

    private fun addDraft(rawJson: String): HealthDocument = runBlocking {
        val person = repository.healthState.first().people.first()
        val document = (repository.importDocument(
            DocumentImport(
                person.id, DocumentType.PRESCRIPTION, "Catalog review record", "2026-09-16", source = DocumentSource.FILE_PICKER,
                isBackfill = false, originalMimeType = "application/pdf", originalBytes = testPdf("review catalog ${System.nanoTime()}"),
            ),
        ) as DocumentImportResult.Imported).document
        repository.storeExtractionDraft(ExtractionDraftInput(document.id, "test", promptVersion = "test", rawJson = rawJson))
        document
    }

    private fun medicineJson(nameVerbatim: String, brand: String, salt: String, strength: String, frequency: String = "BD") =
        """{"documentDate":{"value":"2026-09-16"},"patientNameMatches":"true","medicines":[{"nameVerbatim":"$nameVerbatim","brand":"$brand","salt":"$salt","strength":"$strength","doseAmount":1,"doseUnit":"tablet","frequencyCode":"$frequency","timesOfDay":["08:00","20:00"],"confidence":0.95}],"results":[]}"""

}
