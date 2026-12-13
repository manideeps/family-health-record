package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentStatus
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportBatchRulesTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun file(id: String, status: ImportFileStatus, source: DocumentSource = DocumentSource.FILE_PICKER, rejection: ImportRejection? = null) =
        ImportBatchFile(id, "$id.pdf", if (status == ImportFileStatus.REJECTED) "" else "application/pdf", 10L, source, status, rejection)

    private val settings = ImportBatchSettings("p1", DocumentType.LAB_REPORT, "2019", true, DatePrecision.YEAR, isBackfill = true, readWithAi = false)

    @Test fun driveProviderAuthoritiesMeanDriveImportAndEverythingElseIsFilePicker() {
        assertEquals(DocumentSource.DRIVE_IMPORT, ImportBatchRules.sourceFor("com.google.android.apps.docs.storage"))
        assertEquals(DocumentSource.DRIVE_IMPORT, ImportBatchRules.sourceFor("com.google.android.apps.docs.storage.legacy"))
        assertEquals(DocumentSource.DRIVE_IMPORT, ImportBatchRules.sourceFor("COM.GOOGLE.ANDROID.APPS.DOCS.STORAGE"))
        assertEquals(DocumentSource.FILE_PICKER, ImportBatchRules.sourceFor("com.android.providers.downloads.documents"))
        assertEquals(DocumentSource.FILE_PICKER, ImportBatchRules.sourceFor("com.google.android.apps.docs.storage.other"))
        assertEquals(DocumentSource.FILE_PICKER, ImportBatchRules.sourceFor(null))
    }

    @Test fun acceptedMimeKeepsThePermittedTypesAndFallsBackToTheExtension() {
        assertEquals("application/pdf", ImportBatchRules.acceptedMime("application/pdf", "a.bin"))
        assertEquals("image/jpeg", ImportBatchRules.acceptedMime("image/jpg", "a"))
        assertEquals("image/png", ImportBatchRules.acceptedMime("IMAGE/PNG; charset=binary", null))
        assertEquals("application/pdf", ImportBatchRules.acceptedMime(null, "Report.PDF"))
        assertEquals("image/jpeg", ImportBatchRules.acceptedMime("application/octet-stream", "scan.jpeg"))
        assertEquals("image/png", ImportBatchRules.acceptedMime("", "scan.png"))
        assertNull(ImportBatchRules.acceptedMime("text/plain", "notes.pdf"))
        assertNull(ImportBatchRules.acceptedMime("image/gif", "a.png"))
        assertNull(ImportBatchRules.acceptedMime(null, "notes.txt"))
        assertNull(ImportBatchRules.acceptedMime(null, null))
    }

    @Test fun titleIsTheFileNameWithoutItsLastExtension() {
        assertEquals("Blood test Jan 2019", ImportBatchRules.titleFromFileName("Blood test Jan 2019.pdf"))
        assertEquals("scan.v2", ImportBatchRules.titleFromFileName("scan.v2.JPEG"))
        assertEquals("no extension", ImportBatchRules.titleFromFileName("no extension"))
        assertEquals(".hidden", ImportBatchRules.titleFromFileName(".hidden"))
        assertEquals("a long.name here", ImportBatchRules.titleFromFileName("  a long.name here  "))
        assertEquals(ImportBatchRules.FALLBACK_TITLE, ImportBatchRules.titleFromFileName(null))
        assertEquals(ImportBatchRules.FALLBACK_TITLE, ImportBatchRules.titleFromFileName("   "))
    }

    @Test fun summaryCountsEachOutcomeAndFlagsDriveOnlyWhenADriveFileWasImported() {
        val batch = ImportBatch(
            "b", 1L,
            listOf(
                file("a", ImportFileStatus.IMPORTED, DocumentSource.DRIVE_IMPORT),
                file("b", ImportFileStatus.IMPORTED),
                file("c", ImportFileStatus.DUPLICATE, DocumentSource.DRIVE_IMPORT),
                file("d", ImportFileStatus.REJECTED, rejection = ImportRejection.TOO_LARGE),
                file("e", ImportFileStatus.FAILED),
                file("f", ImportFileStatus.STAGED),
            ),
            settings,
        )
        val summary = ImportBatchRules.summarize(batch)
        assertEquals(ImportSummary(imported = 2, duplicates = 1, unreadable = 2, anyFromDrive = true), summary)

        val onlyDuplicateFromDrive = batch.copy(files = listOf(file("c", ImportFileStatus.DUPLICATE, DocumentSource.DRIVE_IMPORT), file("b", ImportFileStatus.IMPORTED)))
        assertFalse(ImportBatchRules.summarize(onlyDuplicateFromDrive).anyFromDrive)
    }

    @Test fun progressCountsIgnoreRejectedFiles() {
        val batch = ImportBatch(
            "b", 1L,
            listOf(
                file("a", ImportFileStatus.IMPORTED),
                file("b", ImportFileStatus.DUPLICATE),
                file("c", ImportFileStatus.REJECTED, rejection = ImportRejection.WRONG_TYPE),
                file("d", ImportFileStatus.STAGED),
            ),
        )
        assertEquals(3, ImportBatchRules.importableCount(batch))
        assertEquals(2, ImportBatchRules.finishedCount(batch))
    }

    @Test fun outcomesAreRecordedPerFileAndTheBatchFinishesWhenNothingIsStaged() {
        var batch = ImportBatch("b", 1L, listOf(file("a", ImportFileStatus.STAGED), file("b", ImportFileStatus.STAGED))).withSettings(settings)
        assertFalse(batch.isFinished)
        batch = batch.withOutcome("a", ImportFileStatus.IMPORTED, "doc-1")
        assertEquals(listOf("b"), batch.stagedFiles.map { it.id })
        assertEquals(listOf("doc-1"), batch.importedDocumentIds())
        batch = batch.withOutcome("b", ImportFileStatus.DUPLICATE, "doc-0")
        assertTrue(batch.isFinished)
        assertEquals(listOf("doc-1"), batch.importedDocumentIds())
        assertFalse(ImportBatch("c", 1L, emptyList()).isFinished)
    }

    @Test fun aPartiallyFinishedManifestSurvivesAJsonRoundTrip() {
        val batch = ImportBatch(
            "batch-1", 1_700_000_000_000L,
            listOf(
                file("a", ImportFileStatus.IMPORTED, DocumentSource.DRIVE_IMPORT).copy(documentId = "doc-a"),
                file("b", ImportFileStatus.REJECTED, rejection = ImportRejection.WRONG_TYPE),
                file("c", ImportFileStatus.STAGED),
            ),
            settings,
        )
        val decoded = json.decodeFromString<ImportBatch>(json.encodeToString(batch))
        assertEquals(batch, decoded)
        assertEquals(listOf("c"), decoded.stagedFiles.map { it.id })
        assertEquals(settings, decoded.settings)
        assertEquals(ImportSummary(1, 0, 1, true), ImportBatchRules.summarize(decoded))
    }

    private fun plan(batch: ImportBatch, vararg missingCopies: String) =
        ImportBatchRules.planLeftover(batch) { it.id !in missingCopies }

    @Test fun aBatchWithSettingsAndWaitingFilesIsOfferedForResume() {
        val batch = ImportBatch("b", 1L, listOf(file("a", ImportFileStatus.IMPORTED), file("b", ImportFileStatus.STAGED), file("c", ImportFileStatus.STAGED)), settings)
        val result = plan(batch)
        assertEquals(LeftoverAction.RESUME, result.action)
        assertEquals(batch, result.batch)
    }

    @Test fun aBatchWithoutSettingsReopensTheSheetForTheFilesFullyCopied() {
        val batch = ImportBatch("b", 1L, listOf(file("a", ImportFileStatus.STAGED), file("b", ImportFileStatus.REJECTED, rejection = ImportRejection.WRONG_TYPE)))
        val result = plan(batch)
        assertEquals(LeftoverAction.CHOOSE, result.action)
        assertEquals(batch, result.batch)
    }

    @Test fun aPartialManifestKeepsFullyCopiedFilesAndDropsHalfWrittenOnes() {
        val batch = ImportBatch("b", 1L, listOf(file("a", ImportFileStatus.STAGED), file("half", ImportFileStatus.STAGED), file("c", ImportFileStatus.STAGED)))
        val result = plan(batch, "half")
        assertEquals(LeftoverAction.CHOOSE, result.action)
        assertEquals(listOf("a", "c"), result.batch.files.map { it.id })
    }

    @Test fun aBatchWithNothingUsableIsDiscarded() {
        val onlyHalfWritten = ImportBatch("b", 1L, listOf(file("half", ImportFileStatus.STAGED)))
        assertEquals(LeftoverAction.DISCARD, plan(onlyHalfWritten, "half").action)
        assertEquals(LeftoverAction.DISCARD, plan(ImportBatch("e", 1L, emptyList())).action)
        val onlyRejected = ImportBatch("r", 1L, listOf(file("a", ImportFileStatus.REJECTED, rejection = ImportRejection.EMPTY)))
        assertEquals(LeftoverAction.DISCARD, plan(onlyRejected).action)
        val finished = ImportBatch("f", 1L, listOf(file("a", ImportFileStatus.IMPORTED), file("b", ImportFileStatus.DUPLICATE)), settings)
        assertEquals(LeftoverAction.DISCARD, plan(finished).action)
    }

    @Test fun afterSettingsAWaitingFileWithNoCopyCanOnlyFailAndAFailedFileWithACopyWaitsAgain() {
        val batch = ImportBatch(
            "b", 1L,
            listOf(file("lost", ImportFileStatus.STAGED), file("kept", ImportFileStatus.FAILED), file("gone", ImportFileStatus.FAILED), file("ok", ImportFileStatus.STAGED)),
            settings,
        )
        val result = plan(batch, "lost", "gone")
        assertEquals(LeftoverAction.RESUME, result.action)
        assertEquals(
            listOf(ImportFileStatus.FAILED, ImportFileStatus.STAGED, ImportFileStatus.FAILED, ImportFileStatus.STAGED),
            result.batch.files.map { it.status },
        )
        // Only failures remain with no copy: nothing to continue, so the batch goes.
        val allLost = ImportBatch("c", 1L, listOf(file("x", ImportFileStatus.STAGED)), settings)
        assertEquals(LeftoverAction.DISCARD, plan(allLost, "x").action)
    }

    @Test fun failedFilesGoBackToWaitingOnlyWhenTheirCopyExists() {
        val batch = ImportBatch("b", 1L, listOf(file("a", ImportFileStatus.FAILED), file("b", ImportFileStatus.FAILED), file("c", ImportFileStatus.IMPORTED)), settings)
        val retried = batch.withFailedRetried { it.id == "a" }
        assertEquals(listOf(ImportFileStatus.STAGED, ImportFileStatus.FAILED, ImportFileStatus.IMPORTED), retried.files.map { it.status })
    }

    @Test fun readingIsQueuedOnlyForImportedDocumentsNotQueuedBefore() {
        val batch = ImportBatch(
            "b", 1L,
            listOf(file("a", ImportFileStatus.IMPORTED).copy(documentId = "d1"), file("b", ImportFileStatus.IMPORTED).copy(documentId = "d2"), file("c", ImportFileStatus.DUPLICATE).copy(documentId = "d0")),
            settings,
        )
        assertEquals(listOf("d1", "d2"), batch.documentsToRead())
        assertEquals(listOf("d2"), batch.withReadingQueued(listOf("d1")).documentsToRead())
        assertEquals(emptyList<String>(), batch.withReadingQueued(listOf("d1", "d2", "d1")).documentsToRead())
    }

    private val stamp = AuditStamp(createdAt = 2_000L, updatedAt = 2_000L, updatedBy = "device")

    private fun savedDocument(
        id: String = "doc-1",
        title: String = "scan",
        createdAt: Long = 2_000L,
        source: DocumentSource = DocumentSource.FILE_PICKER,
        personId: String = "p1",
        type: DocumentType = DocumentType.LAB_REPORT,
        isBackfill: Boolean = true,
        deletedAt: Long? = null,
    ) = HealthDocument(
        id = id, personId = personId, type = type, title = title, documentDate = "2019-00-00", source = source, isBackfill = isBackfill,
        status = DocumentStatus.CAPTURED, contentHash = "h", pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/x",
        audit = stamp.copy(createdAt = createdAt, deletedAt = deletedAt),
    )

    private val interrupted = ImportBatch("b", 1_000L, listOf(file("scan", ImportFileStatus.STAGED), file("other", ImportFileStatus.STAGED)), settings)

    @Test fun aDuplicateSavedByThisSameBatchBeforeTheCrashCountsAsImported() {
        assertTrue(ImportBatchRules.createdByThisBatch(interrupted, interrupted.files[0], savedDocument()))
        // Created in the same millisecond the batch began still belongs to it.
        assertTrue(ImportBatchRules.createdByThisBatch(interrupted, interrupted.files[0], savedDocument(createdAt = 1_000L)))
    }

    @Test fun aDuplicateOfAnOlderOrDifferentDocumentStaysADuplicate() {
        val scan = interrupted.files[0]
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted, scan, savedDocument(createdAt = 999L)))
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted, scan, savedDocument(title = "Scan from yesterday")))
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted, scan, savedDocument(source = DocumentSource.CAMERA)))
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted, scan, savedDocument(personId = "p2")))
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted, scan, savedDocument(type = DocumentType.BILL)))
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted, scan, savedDocument(isBackfill = false)))
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted, scan, savedDocument(deletedAt = 3_000L)))
        assertFalse(ImportBatchRules.createdByThisBatch(interrupted.copy(settings = null), scan, savedDocument()))
    }

    @Test fun twoIdenticalFilesInOneBatchStayOneImportAndOneDuplicate() {
        // The first copy was imported in this run and owns the document; the second, same name and bytes, is a true duplicate.
        val batch = ImportBatch(
            "b", 1_000L,
            listOf(file("scan", ImportFileStatus.IMPORTED).copy(documentId = "doc-1"), file("scan", ImportFileStatus.STAGED).copy(id = "scan-2", displayName = "scan.pdf")),
            settings,
        )
        assertFalse(ImportBatchRules.createdByThisBatch(batch, batch.files[1], savedDocument()))
    }

    @Test fun aManifestBeforeSettingsDecodesWithNoSettings() {
        val decoded = json.decodeFromString<ImportBatch>("""{"batchId":"x","createdAt":5,"files":[]}""")
        assertNull(decoded.settings)
        assertFalse(decoded.isFinished)
    }
}
