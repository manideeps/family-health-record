package com.familyhealth.app

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.logic.ImportBatchRules
import com.familyhealth.app.domain.logic.ImportBatchSettings
import com.familyhealth.app.domain.logic.ImportFileStatus
import com.familyhealth.app.domain.logic.ImportSummary
import com.familyhealth.app.domain.logic.LeftoverAction
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import com.familyhealth.app.platform.ImportBatchActivity
import com.familyhealth.app.platform.ImportBatchRunner
import com.familyhealth.app.platform.ImportBatchStore
import com.familyhealth.app.platform.PdfPageCounter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Bulk import part 2: a batch the process died in is found, tidied and finished by a second store and runner, page counts of
 * staged PDFs, Retry of failed files, and an interrupted run's saved document counted as imported rather than a duplicate.
 * Batches live in a private folder, so nothing here touches the app's real `import/` directory.
 */
@RunWith(AndroidJUnit4::class)
class ImportBatchResumeTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val fixtures = File(context.cacheDir, "import-resume-fixtures-${UUID.randomUUID()}").apply { mkdirs() }
    private val root = File(context.cacheDir, "import-resume-root-${UUID.randomUUID()}")
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String

    @Before fun setup() = runBlocking {
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "import-resume", "Import resume")
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    @After fun cleanUp() {
        fixtures.deleteRecursively()
        root.deleteRecursively()
        database.close()
    }

    /** A new store over the same folder: what the next process sees. */
    private fun store() = ImportBatchStore(context, root)

    private fun fixture(name: String, bytes: ByteArray) = Uri.fromFile(File(fixtures, name).apply { writeBytes(bytes) })

    private val settings get() = ImportBatchSettings(personId, DocumentType.LAB_REPORT, "2019", true, DatePrecision.YEAR, isBackfill = true, readWithAi = false)

    private fun pdfWithPages(count: Int, label: String): ByteArray {
        val pdf = PdfDocument()
        try {
            repeat(count) { index ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                page.canvas.drawText("$label page ${index + 1}", 36f, 60f, Paint().apply { textSize = 16f; color = Color.BLACK })
                pdf.finishPage(page)
            }
            return ByteArrayOutputStream().use { output -> pdf.writeTo(output); output.toByteArray() }
        } finally {
            pdf.close()
        }
    }

    private fun testPng(): ByteArray = ByteArrayOutputStream().use { output ->
        android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
        output.toByteArray()
    }

    /** What the runner would send for [file]; used to play the part of an import that finished just before the crash. */
    private fun requestFor(bytes: ByteArray, name: String) = DocumentImport(
        personId = personId, type = DocumentType.LAB_REPORT, title = ImportBatchRules.titleFromFileName(name),
        documentDate = "2019", documentDateApproximate = true, datePrecision = DatePrecision.YEAR,
        source = DocumentSource.FILE_PICKER, isBackfill = true, originalMimeType = "application/pdf", originalBytes = bytes,
    )

    @Test fun aSecondStoreAndRunnerImportOnlyTheFilesThatWereNotFinished() = runBlocking {
        val first = store()
        val batch = first.stage(listOf(fixture("one.pdf", testPdf("one")), fixture("two.pdf", testPdf("two")), fixture("three.pdf", testPdf("three"))))
        first.saveSettings(batch.batchId, settings)
        // File one finished before the crash: imported, outcome recorded, staged copy gone.
        val one = (repository.importDocument(requestFor(testPdf("one"), "one.pdf")) as DocumentImportResult.Imported).document
        first.recordOutcome(batch.batchId, batch.files[0].id, ImportFileStatus.IMPORTED, one.id)
        first.discardFile(batch.batchId, batch.files[0].id)

        val plans = store().recoverLeftovers()
        assertEquals(listOf(LeftoverAction.RESUME), plans.map { it.action })
        assertEquals(listOf("two", "three"), plans.single().batch.stagedFiles.map { it.displayName.removeSuffix(".pdf") })

        val chained = mutableListOf<String>()
        val finished = ImportBatchRunner(store(), repository) { chained += it.title }.run(batch.batchId)

        assertEquals(listOf("two", "three"), chained)
        assertEquals(ImportSummary(imported = 3, duplicates = 0, unreadable = 0, anyFromDrive = false), ImportBatchRules.summarize(finished))
        assertEquals(one.id, finished.importedDocumentIds().first())
        assertEquals(3, repository.healthState.first().documents.count { it.title in setOf("one", "two", "three") })
        assertTrue(finished.isFinished)
        // The saved settings were used, and the end-of-batch reading step has all three still to queue.
        assertEquals(3, finished.documentsToRead().size)
    }

    @Test fun aFileSavedJustBeforeTheCrashButNeverRecordedCountsAsImportedNotADuplicate() = runBlocking {
        val first = store()
        // createdAt 0 so the repository's clock is certainly after the batch began.
        val savedBytes = testPdf("saved")
        val batch = first.stage(listOf(fixture("saved.pdf", savedBytes), fixture("next.pdf", testPdf("next"))), now = 0L)
        first.saveSettings(batch.batchId, settings)
        val saved = (repository.importDocument(requestFor(savedBytes, "saved.pdf")) as DocumentImportResult.Imported).document
        val chained = mutableListOf<String>()

        val finished = ImportBatchRunner(store(), repository) { chained += it.id }.run(batch.batchId)

        assertEquals(ImportSummary(imported = 2, duplicates = 0, unreadable = 0, anyFromDrive = false), ImportBatchRules.summarize(finished))
        assertEquals(saved.id, finished.files[0].documentId)
        assertTrue(saved.id in chained)
        // Still exactly one document for it.
        assertEquals(1, repository.healthState.first().documents.count { it.title == "saved" })
    }

    @Test fun aFileAlreadyInTheVaultFromBeforeTheBatchStaysADuplicate() = runBlocking {
        val bytes = testPdf("old copy")
        repository.importDocument(requestFor(bytes, "old copy.pdf"))
        val first = store()
        // The batch "began" a minute from now, so the earlier document is older than it.
        val batch = first.stage(listOf(fixture("old copy.pdf", bytes), fixture("fresh.pdf", testPdf("fresh"))), now = System.currentTimeMillis() + 60_000)

        val finished = ImportBatchRunner(first, repository).run(batch.batchId, settings)

        assertEquals(ImportSummary(imported = 1, duplicates = 1, unreadable = 0, anyFromDrive = false), ImportBatchRules.summarize(finished))
        assertEquals(ImportFileStatus.DUPLICATE, finished.files[0].status)
    }

    @Test fun twoIdenticalFilesInOneRunAreOneImportAndOneDuplicate() = runBlocking {
        val bytes = testPdf("twin")
        val first = store()
        val batch = first.stage(listOf(fixture("twin.pdf", bytes), fixture("twin copy.pdf", bytes)), now = 0L)
        val finished = ImportBatchRunner(first, repository).run(batch.batchId, settings)
        assertEquals(listOf(ImportFileStatus.IMPORTED, ImportFileStatus.DUPLICATE), finished.files.map { it.status })
    }

    @Test fun recoveryTidiesPartialBatchesAndSkipsOnesThisProcessIsRunning() = runBlocking {
        val first = store()
        val withSettings = first.stage(listOf(fixture("a.pdf", testPdf("a")), fixture("b.pdf", testPdf("b"))))
        first.saveSettings(withSettings.batchId, settings)
        val noSettings = first.stage(listOf(fixture("c.pdf", testPdf("c")), fixture("d.pdf", testPdf("d"))))
        val empty = first.stage(emptyList())
        val finishedBatch = first.stage(listOf(fixture("e.pdf", testPdf("e"))))
        first.saveSettings(finishedBatch.batchId, settings)
        first.recordOutcome(finishedBatch.batchId, finishedBatch.files[0].id, ImportFileStatus.IMPORTED, "doc-e")
        first.discardFile(finishedBatch.batchId, finishedBatch.files[0].id)
        val running = first.stage(listOf(fixture("f.pdf", testPdf("f"))))
        ImportBatchActivity.begin(running.batchId)

        // The crash left debris: a half-copied file, a temporary manifest, a copy no manifest entry names, and one entry
        // whose copy never made it to disk.
        val directory = File(root, noSettings.batchId)
        File(directory, "half.partial").writeBytes(byteArrayOf(1, 2, 3))
        File(directory, "manifest.json.tmp").writeText("{")
        File(directory, "orphan.original").writeBytes(byteArrayOf(4, 5))
        first.stagedFile(noSettings.batchId, noSettings.files[1].id).delete()

        val plans = try { store().recoverLeftovers() } finally { ImportBatchActivity.end(running.batchId) }
        val byId = plans.associateBy { it.batch.batchId }

        assertEquals(LeftoverAction.RESUME, byId.getValue(withSettings.batchId).action)
        val choose = byId.getValue(noSettings.batchId)
        assertEquals(LeftoverAction.CHOOSE, choose.action)
        assertEquals(listOf("c.pdf"), choose.batch.files.map { it.displayName })
        assertEquals(choose.batch, store().batch(noSettings.batchId))
        assertEquals(listOf("${noSettings.files[0].id}.original", "manifest.json"), directory.list().orEmpty().sorted())
        assertFalse(File(root, empty.batchId).exists())
        assertFalse(File(root, finishedBatch.batchId).exists())
        // A batch this process is running is neither offered nor touched.
        assertFalse(running.batchId in byId)
        assertTrue(first.stagedFile(running.batchId, running.files[0].id).isFile)
        assertNotNull(store().batch(running.batchId))
    }

    @Test fun aBatchWhoseFirstManifestWasNeverWrittenIsRemoved() = runBlocking {
        val directory = File(root, "dead-batch").apply { mkdirs() }
        File(directory, "x.partial").writeBytes(byteArrayOf(1))
        assertEquals(emptyList<LeftoverAction>(), store().recoverLeftovers().map { it.action })
        assertFalse(directory.exists())
    }

    @Test fun aStagedPdfIsCountedPageByPageAndTheImportedDocumentRecordsIt() = runBlocking {
        assertEquals(3, PdfPageCounter.count(File(fixtures, "three.pdf").apply { writeBytes(pdfWithPages(3, "three")) }))
        assertEquals(1, PdfPageCounter.count(File(fixtures, "not-a-pdf.pdf").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }))
        assertEquals(1, PdfPageCounter.count(File(fixtures, "missing.pdf")))

        val store = store()
        val batch = store.stage(listOf(fixture("Three pages.pdf", pdfWithPages(3, "doc")), fixture("scan.png", testPng())))
        ImportBatchRunner(store, repository).run(batch.batchId, settings)
        val documents = repository.healthState.first().documents
        assertEquals(3, documents.single { it.title == "Three pages" }.pageCount)
        assertEquals(1, documents.single { it.title == "scan" }.pageCount)
    }

    @Test fun failedFilesKeepTheirCopyAndRetryImportsOnlyThose() = runBlocking {
        val store = store()
        val batch = store.stage(listOf(fixture("a.pdf", testPdf("a")), fixture("b.pdf", testPdf("b"))))
        // A date the repository refuses fails every file, but their copies stay for Retry.
        val failed = ImportBatchRunner(store, repository).run(batch.batchId, settings.copy(documentDate = "not a date"))
        assertEquals(listOf(ImportFileStatus.FAILED, ImportFileStatus.FAILED), failed.files.map { it.status })
        failed.files.forEach { assertTrue(store.stagedFile(batch.batchId, it.id).isFile) }
        assertEquals(2, store.retryableCount(failed))

        // One copy is lost: only the other can be retried.
        store.stagedFile(batch.batchId, failed.files[1].id).delete()
        assertEquals(1, store.retryableCount(failed))
        val retried = store.retryFailed(batch.batchId)
        assertEquals(listOf(ImportFileStatus.STAGED, ImportFileStatus.FAILED), retried.files.map { it.status })

        val chained = mutableListOf<String>()
        val finished = ImportBatchRunner(store, repository) { chained += it.title }.run(batch.batchId, settings)
        assertEquals(listOf("a"), chained)
        assertEquals(listOf(ImportFileStatus.IMPORTED, ImportFileStatus.FAILED), finished.files.map { it.status })
        assertEquals(ImportSummary(imported = 1, duplicates = 0, unreadable = 1, anyFromDrive = false), ImportBatchRules.summarize(finished))
        assertEquals(0, store.retryableCount(finished))
    }

    @Test fun aFailedFileWithACopyIsOfferedAgainAfterARestart() = runBlocking {
        val first = store()
        val batch = first.stage(listOf(fixture("a.pdf", testPdf("a"))))
        val failed = ImportBatchRunner(first, repository).run(batch.batchId, settings.copy(documentDate = "not a date"))
        assertEquals(ImportFileStatus.FAILED, failed.files.single().status)

        val plan = store().recoverLeftovers().single { it.batch.batchId == batch.batchId }
        assertEquals(LeftoverAction.RESUME, plan.action)
        assertEquals(ImportFileStatus.STAGED, plan.batch.files.single().status)
    }

    @Test fun readingIsQueuedOnceEvenWhenTheManifestIsReadAgain() = runBlocking {
        val first = store()
        val batch = first.stage(listOf(fixture("a.pdf", testPdf("a")), fixture("b.pdf", testPdf("b"))))
        val finished = ImportBatchRunner(first, repository).run(batch.batchId, settings)
        assertEquals(2, finished.documentsToRead().size)
        first.markReadingQueued(batch.batchId, finished.documentsToRead())
        assertEquals(emptyList<String>(), store().batch(batch.batchId)!!.documentsToRead())
    }
}
