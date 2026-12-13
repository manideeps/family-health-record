package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.model.Appointment
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.BillCategory
import com.familyhealth.app.domain.model.ClaimStatus
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.DriveState
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.MedicalOrder
import com.familyhealth.app.domain.model.OrderKind
import com.familyhealth.app.domain.model.OrderStatus
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.platform.DocumentPreview
import com.familyhealth.app.ui.DeleteDocumentDialog
import com.familyhealth.app.ui.DocumentsScreen
import com.familyhealth.app.ui.FamilyHealthTheme
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Deleting a document (spec §6.2 R8) must not break what was saved from it: orders that name it as their source or as the
 * document that fulfilled them stay editable, a late Drive record still lands without bringing the row back, and a bill
 * stays editable.
 */
@RunWith(AndroidJUnit4::class)
class DocumentDeleteTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private val instant = Instant.parse("2026-09-16T09:00:00Z")
    private val stamp = AuditStamp(instant.toEpochMilli(), instant.toEpochMilli(), "test", "Test device")

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "document-delete", "Document delete", clock = Clock.fixed(instant, ZoneOffset.UTC))
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    @After fun close() = database.close()

    private suspend fun capture(label: String): HealthDocument = (repository.importDocument(
        DocumentImport(
            personId = personId, type = DocumentType.LAB_REPORT, title = "Delete test $label", documentDate = "2026-09-16",
            source = DocumentSource.FILE_PICKER, isBackfill = false, originalMimeType = "application/pdf",
            originalBytes = testPdf("$label ${UUID.randomUUID()}"),
        ),
    ) as DocumentImportResult.Imported).document

    private suspend fun order(id: String) = checkNotNull(database.healthDao().order(id)) { "order $id is gone" }.domain()

    @Test fun anOrderWhoseSourceDocumentWasDeletedCanStillBeBookedDoneAndEdited() = runBlocking {
        val document = capture("order source")
        repository.upsertAppointment(Appointment("appointment", personId, date = "2026-10-14", audit = stamp))
        repository.upsertOrder(
            MedicalOrder("order", "appointment", personId, OrderKind.LAB_TEST, "CBC", "CBC", sourceDocumentId = document.id, audit = stamp),
        )

        repository.softDeleteDocument(document.id)

        repository.setOrderStatus("order", OrderStatus.BOOKED, bookedFor = "2026-10-06")
        assertEquals(OrderStatus.BOOKED, order("order").status)
        repository.setOrderStatus("order", OrderStatus.DONE)
        assertEquals(OrderStatus.DONE, order("order").status)
        repository.upsertOrder(order("order").copy(freeText = "CBC with differential"))
        val edited = order("order")
        assertEquals("CBC with differential", edited.freeText)
        assertEquals(document.id, edited.sourceDocumentId)
    }

    @Test fun anOrderFulfilledByADeletedDocumentCanStillBeEdited() = runBlocking {
        val document = capture("order fulfilment")
        repository.upsertAppointment(Appointment("appointment", personId, date = "2026-10-14", audit = stamp))
        repository.upsertOrder(
            MedicalOrder(
                "order", "appointment", personId, OrderKind.LAB_TEST, "LFT", "LFT", status = OrderStatus.DONE,
                bookedFor = "2026-10-06", fulfilledByDocumentId = document.id, fulfilledAt = instant.toEpochMilli(), audit = stamp,
            ),
        )

        repository.softDeleteDocument(document.id)

        repository.upsertOrder(order("order").copy(freeText = "LFT, fasting"))
        val edited = order("order")
        assertEquals("LFT, fasting", edited.freeText)
        assertEquals(OrderStatus.DONE, edited.status)
        assertEquals(document.id, edited.fulfilledByDocumentId)
        // Booking it again is also still possible: the other branch of the status change never needed the document.
        repository.setOrderStatus("order", OrderStatus.BOOKED, bookedFor = "2026-10-20")
        assertEquals(OrderStatus.BOOKED, order("order").status)
        assertNull(order("order").fulfilledByDocumentId)
    }

    @Test fun anOrderStillRejectsADocumentOfAnotherPatient() = runBlocking {
        val document = capture("other patient")
        val otherPersonId = repository.healthState.first().people[1].id
        repository.upsertAppointment(Appointment("appointment", otherPersonId, date = "2026-10-14", audit = stamp))
        repository.softDeleteDocument(document.id)

        // The owner check still runs against a deleted document.
        val failure = runCatching {
            repository.upsertOrder(
                MedicalOrder("order", "appointment", otherPersonId, OrderKind.NOTE, freeText = "Bring notes", sourceDocumentId = document.id, audit = stamp),
            )
        }.exceptionOrNull()
        assertEquals("Source document belongs to another patient", failure?.message)
    }

    @Test fun aDriveUploadThatFinishesAfterTheDeleteIsRecordedAndTheRowStaysDeleted() = runBlocking {
        val document = capture("late upload")
        repository.softDeleteDocument(document.id)
        val dao = database.healthDao()

        repository.updateDriveState(document.id, "drive-file-1", "Family Health/Inbox/late.pdf", DriveState.INBOX)

        val row = checkNotNull(dao.documentIncludingDeleted(document.id)).domain()
        assertEquals("drive-file-1", row.driveFileId)
        assertEquals("Family Health/Inbox/late.pdf", row.drivePath)
        assertEquals(DriveState.INBOX, row.driveState)
        assertNotNull(row.audit.deletedAt)
        assertTrue(repository.healthState.first().documents.isEmpty())
        // Logged as the whole-row DELETE, not an UPSERT, so the other phone cannot read it as "undeleted".
        val last = dao.changesAfter(0).last { it.entityType == "Document" && it.entityId == document.id }
        assertEquals("DELETE", last.operation)
        assertTrue(last.fieldPatchJson.contains("drive-file-1"))
    }

    @Test fun aLiveDocumentsDriveStateIsStillLoggedAsAnUpsert() = runBlocking {
        val document = capture("live upload")

        repository.updateDriveState(document.id, "drive-file-2", "Family Health/Inbox/live.pdf", DriveState.INBOX)

        val last = database.healthDao().changesAfter(0).last { it.entityType == "Document" && it.entityId == document.id }
        assertEquals("UPSERT", last.operation)
        assertNull(checkNotNull(database.healthDao().documentIncludingDeleted(document.id)).domain().audit.deletedAt)
    }

    @Test fun aBillStaysEditableAfterItsDocumentIsDeleted() = runBlocking {
        val document = capture("bill source")
        repository.upsertBill(
            Bill("bill", personId, document.id, "2026-09-16", amount = 1200.0, category = BillCategory.PHARMACY, audit = stamp),
        )

        repository.softDeleteDocument(document.id)

        repository.updateBillClaimStatus("bill", ClaimStatus.SUBMITTED)
        repository.updateBillFacility("bill", null)
        assertEquals(ClaimStatus.SUBMITTED, repository.healthState.first().bills.single { it.id == "bill" }.insuranceClaimStatus)
    }
}

/** The viewer's Delete document action and its confirmation, on the real Documents list. */
class DocumentDeleteUiTest {
    @get:org.junit.Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()
    @get:org.junit.Rule(order = 0) val closeDatabase = closeAfterComposition { database }
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var document: HealthDocument
    private var deleted = 0

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "document-delete-ui", "Document delete UI")
        repository.initialize()
        val personId = repository.healthState.first().people.first().id
        document = (repository.importDocument(
            DocumentImport(
                personId = personId, type = DocumentType.LAB_REPORT, title = "Kidney panel", documentDate = "2026-09-16",
                source = DocumentSource.FILE_PICKER, isBackfill = false, originalMimeType = "application/pdf",
                originalBytes = testPdf("Kidney panel"),
            ),
        ) as DocumentImportResult.Imported).document
    }

    /** The Documents list with the viewer on top of it, wired the way MainActivity wires them. */
    private fun setHost() = compose.setContent {
        val scope = rememberCoroutineScope()
        val state by repository.healthState.collectAsState(HealthState())
        val snackbars = remember { SnackbarHostState() }
        var viewingId by remember { mutableStateOf<String?>(null) }
        var showDelete by remember { mutableStateOf(false) }
        FamilyHealthTheme {
            DocumentsScreen(
                state = state, open = {}, onBack = {}, onCapture = {}, onPick = {}, onOpenDocument = { viewingId = it.id },
                onRequestExtraction = {}, repository = repository, scope = scope, snackbars = snackbars,
            )
            state.documents.firstOrNull { it.id == viewingId }?.let { doc ->
                DocumentPreview(doc, onClose = { viewingId = null }, onShare = {}, onDelete = { showDelete = true })
                if (showDelete) DeleteDocumentDialog(
                    document = doc, repository = repository, scope = scope,
                    onDismiss = { showDelete = false },
                    onDeleted = { showDelete = false; viewingId = null; deleted++ },
                )
            }
        }
    }

    private fun openViewerAndAskToDelete() {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("document_row_${document.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("document_row_${document.id}").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("document_preview_delete").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("document_preview_delete").performClick()
        compose.onNodeWithText("Delete this document?").assertIsDisplayed()
        compose.onNodeWithTag("document_delete_confirm").assertIsDisplayed()
    }

    @Test fun deleteAsksFirstAndCancelKeepsTheDocument() {
        setHost()
        openViewerAndAskToDelete()

        compose.onNodeWithTag("document_delete_cancel").performClick()

        compose.waitUntil(10_000) { compose.onAllNodesWithTag("document_delete_confirm").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf(document.id), runBlocking { repository.healthState.first() }.documents.map { it.id })
        assertEquals(0, deleted)
        // The viewer is still open on the same document.
        compose.onNodeWithTag("document_preview_delete").assertIsDisplayed()
    }

    @Test fun confirmingDeleteRemovesTheDocumentFromTheListAndClosesTheViewer() {
        setHost()
        openViewerAndAskToDelete()

        compose.onNodeWithTag("document_delete_confirm").performClick()

        compose.waitUntil(10_000) { deleted == 1 }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("document_row_${document.id}").fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("document_preview_delete").fetchSemanticsNodes().isEmpty() }
        assertTrue(runBlocking { repository.healthState.first() }.documents.isEmpty())
        // Soft delete: the row is still stored, marked deleted.
        assertNotNull(runBlocking { database.healthDao().documentIncludingDeleted(document.id) }?.domain()?.audit?.deletedAt)
    }
}
