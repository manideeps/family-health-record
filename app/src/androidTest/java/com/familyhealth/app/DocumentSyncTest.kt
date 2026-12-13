package com.familyhealth.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.asJson
import com.familyhealth.app.data.local.domain
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.data.sync.ApplyOutcome
import com.familyhealth.app.data.sync.ChangeLogApplier
import com.familyhealth.app.data.sync.DocumentLocalFiles
import com.familyhealth.app.data.sync.DocumentSearchSync
import com.familyhealth.app.domain.logic.DocumentFileAvailability
import com.familyhealth.app.domain.model.*
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.domain.repository.ExtractionDraftInput
import com.familyhealth.app.domain.sync.SyncChangeRecord
import com.familyhealth.app.integration.documents.DocumentFetcher
import com.familyhealth.app.integration.documents.DriveFileDownloader
import com.familyhealth.app.integration.documents.OriginalAvailability
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * SYNC-PLAN W6 on real databases. Documents that arrive through sync carry another phone's file paths (identical strings on
 * every phone), no page files, and no search-index row. Both phones of a test share one app files directory, so "phone B has
 * no files" is made true by deleting them after the sync.
 *
 * The search tests on a repository (`aRemoteDocumentIsFoundBySearchOnTheOtherPhone`) need the repository to hand a
 * [DocumentSearchSync] to its [ChangeLogApplier]; the applier tests below prove the applier side on its own.
 */
@RunWith(AndroidJUnit4::class)
class DocumentSyncTest {
    private lateinit var context: Context
    private lateinit var databaseA: HealthDatabase
    private lateinit var databaseB: HealthDatabase
    private lateinit var a: RoomHealthRepository
    private lateinit var b: RoomHealthRepository
    private val passphrase = "family sync passphrase".toCharArray()
    private val bundles = mutableListOf<File>()
    private val remote = AuditStamp(10L, 10L, "remote-device", "Remote Phone")

    @Before fun setup() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        clearSyncCursors()
        databaseA = TestDatabases.inMemory(context).build()
        databaseB = TestDatabases.inMemory(context).build()
        a = RoomHealthRepository(context, databaseA, "device-a", "Device A")
        b = RoomHealthRepository(context, databaseB, "device-b", "Device B")
        a.initialize()
    }

    @After fun close() {
        databaseA.close()
        databaseB.close()
        bundles.forEach { it.delete() }
        clearSyncCursors()
    }

    private fun clearSyncCursors() {
        context.getSharedPreferences("sync_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun send(from: RoomHealthRepository, to: RoomHealthRepository) {
        val file = File(context.cacheDir, "document-sync-${bundles.size}.fhsync").also { bundles += it }
        from.exportSyncBundle(passphrase.copyOf(), file)
        to.importSyncBundle(file, passphrase.copyOf())
    }

    private suspend fun captureOnA(label: String, ocrText: String? = null): HealthDocument {
        val personId = a.healthState.first().people.first().id
        val result = a.importDocument(
            DocumentImport(
                personId = personId, type = DocumentType.OTHER, title = "Scan $label", documentDate = "2026-01-01",
                source = DocumentSource.FILE_PICKER, isBackfill = false, originalMimeType = "application/pdf",
                originalBytes = testPdf(label),
            ),
        ) as DocumentImportResult.Imported
        if (ocrText != null) a.updateSearchablePdf(result.document.id, "/other-phone/searchable.pdf", ocrText)
        return result.document
    }

    /** Phone B never received the files: remove what the shared directory holds for the document. */
    private suspend fun removeFilesPhoneBNeverHad(document: HealthDocument) {
        a.documentPages(document.id).forEach { File(it.localPath).delete() }
        File(document.originalLocalPath).delete()
    }

    private fun matches(database: HealthDatabase, word: String): List<String> =
        database.openHelper.readableDatabase
            .query("SELECT documentId FROM documents_fts WHERE documents_fts MATCH ?", arrayOf<Any?>(word))
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    private fun change(type: String, id: String, operation: String, json: String, lamport: Long) = SyncChangeRecord(
        sequence = 1L, deviceId = "remote-device", deviceDisplayName = "Remote Phone", entityType = type, entityId = id,
        operation = operation, fieldPatchJson = json, at = lamport, lamport = lamport,
    )

    private fun remoteDocument(id: String, title: String, ocrText: String?) = HealthDocument(
        id = id, personId = "person-1", type = DocumentType.OTHER, title = title, documentDate = "2026-01-01",
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED, contentHash = "hash-$id", pageCount = 1,
        originalMimeType = "application/pdf", originalLocalPath = "/remote/$id.pdf", ocrText = ocrText, audit = remote,
    )

    // ---- repository level: viewer and page-edit state on a phone that only has the rows -------------------------------

    @Test fun aRemoteDocumentNeedsItsOriginalAndPageEditingIsOffNotACrash() = runBlocking {
        val document = captureOnA("needs-original")
        send(a, b)
        val onB = b.healthState.first().documents.single { it.id == document.id }
        removeFilesPhoneBNeverHad(document)

        // The other phone's path string is here and looks usable; only isFile says it is not.
        assertEquals(document.originalLocalPath, onB.originalLocalPath)
        assertFalse(File(onB.originalLocalPath).isFile)

        // It has not been uploaded yet (no Drive file id): the viewer waits, with no network call and no exception.
        val fetcher = DocumentFetcher(context.filesDir, DriveFileDownloader { error("must not download without a Drive file id") })
        assertEquals(OriginalAvailability.WaitingForOtherPhone, fetcher.ensureLocalOriginal(onB))

        // The page rows came through sync, but their files did not: editing is off.
        val pages = b.documentPages(document.id)
        assertTrue(pages.isNotEmpty())
        assertEquals(
            DocumentFileAvailability.PageEditing.PageImagesOnOtherPhone,
            DocumentFileAvailability.pageEditing(onB, pages),
        )
        // And a page edit that is attempted anyway fails with the handled message instead of rebuilding from nothing.
        val failure = runCatching { b.reorderDocumentPages(document.id, pages.map { it.id }.reversed()) }.exceptionOrNull()
        assertTrue("page edits must stop on a missing page file, not crash: $failure", failure is com.familyhealth.app.integration.documents.MissingPageFilesException)
    }

    @Test fun onceTheOtherPhoneHasUploadedTheOriginalIsDownloadedVerifiedAndKeptLocal() = runBlocking {
        val document = captureOnA("download")
        val originalBytes = File(document.originalLocalPath).readBytes()
        a.updateDriveState(document.id, "drive-file-1", "Family Health/Inbox/x.pdf", DriveState.INBOX)
        send(a, b)
        val onB = b.healthState.first().documents.single { it.id == document.id }
        assertEquals("drive-file-1", onB.driveFileId)
        removeFilesPhoneBNeverHad(document)

        val changesBefore = databaseB.healthDao().changesAfter(0).size
        var downloads = 0
        val fetcher = DocumentFetcher(
            context.filesDir,
            DriveFileDownloader { id -> assertEquals("drive-file-1", id); downloads++; originalBytes },
            DocumentLocalFiles(databaseB.healthDao()),
        )

        val ready = fetcher.ensureLocalOriginal(onB) as OriginalAvailability.Ready

        assertTrue(ready.isOriginal)
        assertTrue(ready.file.isFile)
        assertArrayEquals(originalBytes, ready.file.readBytes())
        assertEquals(1, downloads)
        // A second look finds the file where it is: no second download.
        assertTrue(fetcher.ensureLocalOriginal(onB) is OriginalAvailability.Ready)
        assertEquals(1, downloads)
        // Device-local bookkeeping logs nothing.
        assertEquals(changesBefore, databaseB.healthDao().changesAfter(0).size)
    }

    @Test fun aRemoteDocumentIsFoundBySearchOnTheOtherPhone() = runBlocking {
        val document = captureOnA("searchable", ocrText = "zephyrine quokka discharge advice")
        send(a, b)

        val found = b.searchDocuments("quokka").map { it.id }

        assertEquals(listOf(document.id), found)
    }

    @Test fun aDocumentDeletedOnOnePhoneIsHiddenOnTheOther() = runBlocking {
        val document = captureOnA("deleted-on-a", ocrText = "narwhal discharge advice")
        send(a, b)
        assertTrue(b.healthState.first().documents.any { it.id == document.id })
        assertEquals(listOf(document.id), b.searchDocuments("narwhal").map { it.id })

        a.softDeleteDocument(document.id)
        send(a, b)

        assertTrue(b.healthState.first().documents.none { it.id == document.id })
        assertTrue(b.searchDocuments("narwhal").isEmpty())
        assertTrue(matches(databaseB, "narwhal").isEmpty())
        assertNotNull(databaseB.healthDao().documentIncludingDeleted(document.id)?.domain()?.audit?.deletedAt)
    }

    @Test fun aDocumentDeletedWhileUnderReviewLeavesTheReviewQueueOnTheOtherPhone() = runBlocking {
        val document = captureOnA("deleted-in-review")
        val draft = a.storeExtractionDraft(ExtractionDraftInput(document.id, "test-model", promptVersion = "sync-test", rawJson = "{}"))
        send(a, b)
        assertEquals(1, b.healthState.first().pendingReviewCount)

        a.softDeleteDocument(document.id)
        send(a, b)

        assertEquals(0, b.healthState.first().pendingReviewCount)
        assertTrue(b.healthState.first().documents.none { it.id == document.id })
        assertNotNull(databaseB.healthDao().extractionIncludingDeleted(draft.id)?.domain()?.audit?.deletedAt)
    }

    @Test fun aDriveRecordThatArrivesAfterTheDeleteDoesNotBringTheDocumentBack() = runBlocking {
        val document = captureOnA("late-drive-record")
        send(a, b)
        a.softDeleteDocument(document.id)
        // The upload finished after the delete on A: its Drive id is recorded, and the row stays deleted.
        a.updateDriveState(document.id, "drive-late", "Family Health/Inbox/late.pdf", DriveState.INBOX)

        send(a, b)

        assertTrue(b.healthState.first().documents.none { it.id == document.id })
        val row = checkNotNull(databaseB.healthDao().documentIncludingDeleted(document.id)).domain()
        assertNotNull(row.audit.deletedAt)
        assertEquals("drive-late", row.driveFileId)
    }

    // ---- applier level: the hook that makes the search work, and the device-local path writer --------------------------

    @Test fun anAppliedDocumentIsIndexedByTitleAndOcrTextAndRemovedWhenDeleted() = runBlocking {
        val applier = ChangeLogApplier(databaseB.healthDao(), DocumentSearchSync(databaseB))

        val doc = remoteDocument("doc-1", "Discharge summary", ocrText = "hemoglobin marmoset")
        assertEquals(ApplyOutcome.Applied, applier.apply(change("Document", "doc-1", "UPSERT", doc.asJson(), 100L)))
        assertEquals(listOf("doc-1"), matches(databaseB, "marmoset"))
        assertEquals(listOf("doc-1"), matches(databaseB, "Discharge"))

        // A newer upsert replaces the row: the old word is gone, the new one is found, and there is still one row.
        val renamed = doc.copy(title = "Radiology report", ocrText = "pangolin")
        assertEquals(ApplyOutcome.Applied, applier.apply(change("Document", "doc-1", "UPSERT", renamed.asJson(), 200L)))
        assertTrue(matches(databaseB, "marmoset").isEmpty())
        assertEquals(listOf("doc-1"), matches(databaseB, "pangolin"))
        assertEquals(listOf("doc-1"), matches(databaseB, "Radiology"))

        assertEquals(ApplyOutcome.Applied, applier.apply(change("Document", "doc-1", "DELETE", "{\"deletedAt\":300}", 300L)))
        assertTrue(matches(databaseB, "pangolin").isEmpty())
    }

    @Test fun anAppliedExtractionIsIndexedWithItsDocument() = runBlocking {
        val applier = ChangeLogApplier(databaseB.healthDao(), DocumentSearchSync(databaseB))
        applier.apply(change("Document", "doc-1", "UPSERT", remoteDocument("doc-1", "Report", null).asJson(), 100L))
        val extraction = Extraction(
            id = "extraction-1", documentId = "doc-1", model = "test-model", promptVersion = "v1", runAt = 1_000L,
            rawJson = "{\"note\":\"axolotl\"}", status = ExtractionStatus.DRAFT, audit = remote,
        )

        assertEquals(ApplyOutcome.Applied, applier.apply(change("Extraction", "extraction-1", "UPSERT", extraction.asJson(), 200L)))

        assertEquals(listOf("doc-1"), matches(databaseB, "axolotl"))
    }

    @Test fun withoutTheHookNothingIsIndexedOnApply() = runBlocking {
        val applier = ChangeLogApplier(databaseB.healthDao())
        applier.apply(change("Document", "doc-1", "UPSERT", remoteDocument("doc-1", "Report", "lemur").asJson(), 100L))

        assertTrue(matches(databaseB, "lemur").isEmpty())
    }

    @Test fun recordingAFetchedPathChangesOnlyThePathAndLogsNothing() = runBlocking {
        val dao = databaseB.healthDao()
        val applier = ChangeLogApplier(dao)
        applier.apply(change("Document", "doc-1", "UPSERT", remoteDocument("doc-1", "Report", null).asJson(), 100L))
        val before = checkNotNull(dao.document("doc-1"))
        val changesBefore = dao.changesAfter(0).size

        val files = DocumentLocalFiles(dao)
        files.recordOriginalPath("doc-1", "/this/phone/original.pdf")
        files.recordSearchablePdfPath("doc-1", "/this/phone/searchable.pdf")
        files.recordOriginalPath("missing-document", "/ignored")

        val after = checkNotNull(dao.document("doc-1"))
        assertEquals("/this/phone/original.pdf", after.originalLocalPath)
        assertEquals("/this/phone/searchable.pdf", after.searchablePdfPath)
        assertEquals(before.copy(originalLocalPath = after.originalLocalPath, searchablePdfPath = after.searchablePdfPath), after)
        assertEquals(before.audit, after.audit)
        assertEquals(changesBefore, dao.changesAfter(0).size)
    }
}
