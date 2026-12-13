package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.DocumentMetadataUpdate
import com.familyhealth.app.domain.repository.HealthRepository
import com.familyhealth.app.platform.DocumentPreview
import com.familyhealth.app.ui.DocumentMetadataEditorDialog
import com.familyhealth.app.ui.DocumentPagesEditorDialog
import com.familyhealth.app.ui.FamilyHealthTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** DESIGN-V3 slice 5: the document editors are FormSheets whose fields survive recreation and which save once. */
class DocumentEditorsUiTest {
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var document: HealthDocument

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "document-editors-ui", "Document editors UI")
        repository.initialize()
        val personId = repository.healthState.first().people.first().id
        val imported = repository.importDocument(
            DocumentImport(
                personId = personId,
                type = DocumentType.LAB_REPORT,
                title = "Kidney panel",
                documentDate = "2026-09-16",
                source = DocumentSource.FILE_PICKER,
                isBackfill = false,
                originalMimeType = "application/pdf",
                originalBytes = testPdf("Kidney panel"),
            ),
        )
        document = (imported as DocumentImportResult.Imported).document
    }

    /** Holds the metadata save open until [release], and records every call, so a double tap cannot hide. */
    private class GatedRepository(private val delegate: HealthRepository) : HealthRepository by delegate {
        val calls = mutableListOf<DocumentMetadataUpdate>()
        val release = CompletableDeferred<Unit>()

        override suspend fun updateDocumentMetadata(documentId: EntityId, update: DocumentMetadataUpdate) {
            calls += update
            release.await()
            delegate.updateDocumentMetadata(documentId, update)
        }
    }

    @Test fun metadataSheetKeepsTheTypedFieldsAcrossRecreationAndSavesOnce() {
        val gated = GatedRepository(repository)
        var saved = 0
        val tester = StateRestorationTester(compose)
        tester.setContent {
            FamilyHealthTheme {
                DocumentMetadataEditorDialog(document, emptyList(), gated, onDismiss = {}, onSaved = { saved++ })
            }
        }
        compose.onNodeWithTag("document_metadata_title").assertTextContains("Kidney panel")
        compose.onNodeWithTag("document_metadata_title").performTextReplacement("Renamed scan")
        compose.onNodeWithTag("document_metadata_tags").performScrollTo().performTextReplacement("kidney, 2026")

        tester.emulateSavedInstanceStateRestore()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("document_metadata_title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("document_metadata_title").assertTextContains("Renamed scan")
        compose.onNodeWithTag("document_metadata_tags").performScrollTo().assertTextContains("kidney, 2026")

        compose.onNodeWithTag("document_metadata_save").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { gated.calls.size == 1 }
        // While the save is running the button and Cancel are off, so a second tap cannot save again.
        compose.onNodeWithTag("document_metadata_save").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("document_metadata_cancel").assertIsNotEnabled()
        gated.release.complete(Unit)
        compose.waitUntil(10_000) { saved == 1 }

        assertEquals(1, gated.calls.size)
        assertEquals("Renamed scan", gated.calls.single().title)
        assertEquals(listOf("kidney", "2026"), gated.calls.single().tags)
        assertEquals("Renamed scan", runBlocking { repository.healthState.first() }.documents.single { it.id == document.id }.title)
    }

    @Test fun metadataSaveIsOffWhileTheTitleIsBlank() {
        compose.setContent {
            FamilyHealthTheme {
                DocumentMetadataEditorDialog(document, emptyList(), repository, onDismiss = {}, onSaved = {})
            }
        }
        compose.onNodeWithTag("document_metadata_save").assertIsEnabled()
        compose.onNodeWithTag("document_metadata_title").performTextReplacement("")
        compose.onNodeWithTag("document_metadata_save").assertIsNotEnabled()
    }

    @Test fun viewerHeaderActionsAreLabelledIconsAndKeepTheirOrder() {
        val file = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "viewer-test.pdf")
            .also { it.writeBytes(testPdf("Viewer")) }
        val shown = document.copy(originalLocalPath = file.absolutePath, originalMimeType = "application/pdf")
        var shared = 0
        var closed = 0
        var edited = 0
        compose.setContent {
            FamilyHealthTheme {
                DocumentPreview(shown, onClose = { closed++ }, onShare = { shared++ }, onHistory = {}, onEditMetadata = { edited++ }, onManagePages = {})
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("1 / 1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Kidney panel").assertIsDisplayed()
        compose.onNodeWithContentDescription("Edit details").performClick()
        compose.onNodeWithContentDescription("Share original").performClick()
        compose.onNodeWithTag("document_preview_history").assertIsDisplayed()
        compose.onNodeWithTag("document_preview_pages").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf(1, 1, 1), listOf(edited, shared, closed))
    }

    @Test fun pagesSheetShowsThePagesAndCloseWithDone() {
        val pages = runBlocking { repository.documentPages(document.id) }
        var dismissed = 0
        compose.setContent {
            FamilyHealthTheme {
                DocumentPagesEditorDialog(document, pages, repository, onDismiss = { dismissed++ })
            }
        }
        compose.onNodeWithTag("document_pages_add").assertIsDisplayed()
        compose.onNodeWithTag("document_pages_done").performClick()
        assertEquals(1, dismissed)
    }
}
