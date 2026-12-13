package com.familyhealth.app

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.logic.ImportBatch
import com.familyhealth.app.domain.logic.ImportBatchRules
import com.familyhealth.app.domain.logic.ImportBatchSettings
import com.familyhealth.app.domain.logic.ImportFileStatus
import com.familyhealth.app.domain.logic.ImportRejection
import com.familyhealth.app.domain.logic.ImportSummary
import com.familyhealth.app.domain.model.DatePrecision
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.platform.ImportBatchRunner
import com.familyhealth.app.platform.ImportBatchStore
import com.familyhealth.app.platform.PendingCaptureStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/**
 * Bulk import part 1: staging away from pending/, the manifest, and the import loop against the real repository.
 * File URIs stand in for the picker's content URIs; the Drive provider's authority is covered by the JVM rules tests.
 */
@RunWith(AndroidJUnit4::class)
class ImportBatchStoreTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val fixtures = File(context.cacheDir, "import-fixtures-${UUID.randomUUID()}").apply { mkdirs() }
    private val batchIds = mutableListOf<String>()
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String

    @Before fun setup() = runBlocking {
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "import-batch", "Import batch")
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    @After fun cleanUp() = runBlocking {
        batchIds.forEach { ImportBatchStore(context).delete(it) }
        fixtures.deleteRecursively()
        database.close()
    }

    private fun fixture(name: String, bytes: ByteArray) = Uri.fromFile(File(fixtures, name).apply { writeBytes(bytes) })

    private fun oversize(name: String): Uri {
        val file = File(fixtures, name)
        RandomAccessFile(file, "rw").use { it.setLength(ImportBatchRules.MAX_BYTES + 1) }
        return Uri.fromFile(file)
    }

    private suspend fun stage(store: ImportBatchStore, vararg uris: Uri): ImportBatch = store.stage(uris.toList()).also { batchIds += it.batchId }

    private val settings get() = ImportBatchSettings(personId, DocumentType.LAB_REPORT, "2019", true, DatePrecision.YEAR, isBackfill = true, readWithAi = false)

    @Test fun stagesAcceptedFilesAndRecordsOversizeAndWrongTypeAsRejectedNotFatal() = runBlocking {
        val store = ImportBatchStore(context)
        val batch = stage(
            store,
            fixture("Blood test.pdf", testPdf("a")),
            fixture("scan.png", byteArrayOf(1, 2, 3)),
            oversize("huge.pdf"),
            fixture("notes.txt", "hello".toByteArray()),
            fixture("empty.pdf", byteArrayOf()),
        )

        assertEquals(listOf("Blood test.pdf", "scan.png", "huge.pdf", "notes.txt", "empty.pdf"), batch.files.map { it.displayName })
        assertEquals(
            listOf(ImportFileStatus.STAGED, ImportFileStatus.STAGED, ImportFileStatus.REJECTED, ImportFileStatus.REJECTED, ImportFileStatus.REJECTED),
            batch.files.map { it.status },
        )
        assertEquals(listOf(null, null, ImportRejection.TOO_LARGE, ImportRejection.WRONG_TYPE, ImportRejection.EMPTY), batch.files.map { it.rejection })
        assertEquals(listOf("application/pdf", "image/png"), batch.stagedFiles.map { it.mime })
        assertTrue(batch.files.all { it.source == DocumentSource.FILE_PICKER })
        batch.stagedFiles.forEach { assertTrue(store.stagedFile(batch.batchId, it.id).isFile) }
        // A rejected file leaves no bytes behind, not even a partial copy.
        val onDisk = File(context.filesDir, "import/${batch.batchId}").listFiles().orEmpty().map { it.name }
        assertEquals(2, onDisk.count { it.endsWith(".original") })
        assertFalse(onDisk.any { it.endsWith(".partial") })
    }

    @Test fun manifestSurvivesReCreatingTheStoreIncludingAPartiallyFinishedBatch() = runBlocking {
        val first = ImportBatchStore(context)
        val staged = stage(first, fixture("a.pdf", testPdf("a")), fixture("b.pdf", testPdf("b")))
        first.saveSettings(staged.batchId, settings)
        first.recordOutcome(staged.batchId, staged.files[0].id, ImportFileStatus.IMPORTED, "doc-a")

        val recovered = ImportBatchStore(context).batch(staged.batchId)!!
        assertEquals(settings, recovered.settings)
        assertEquals(listOf(ImportFileStatus.IMPORTED, ImportFileStatus.STAGED), recovered.files.map { it.status })
        assertEquals("doc-a", recovered.files[0].documentId)
        assertEquals(listOf(staged.files[1].id), recovered.stagedFiles.map { it.id })
        assertTrue(ImportBatchStore(context).batches().any { it.batchId == staged.batchId })

        ImportBatchStore(context).delete(staged.batchId)
        assertEquals(null, ImportBatchStore(context).batch(staged.batchId))
        assertFalse(File(context.filesDir, "import/${staged.batchId}").exists())
    }

    @Test fun nothingLandsInPending() = runBlocking {
        val pendingBefore = PendingCaptureStore(context).pending().map { it.id }
        val pendingFilesBefore = File(context.filesDir, "pending").listFiles().orEmpty().map { it.name }.sorted()
        val store = ImportBatchStore(context)
        val batch = stage(store, fixture("a.pdf", testPdf("pending-check")))
        ImportBatchRunner(store, repository).run(batch.batchId, settings)

        assertEquals(pendingBefore, PendingCaptureStore(context).pending().map { it.id })
        assertEquals(pendingFilesBefore, File(context.filesDir, "pending").listFiles().orEmpty().map { it.name }.sorted())
    }

    @Test fun theSameBytesImportedTwiceCountAsOneImportAndOneDuplicateAndTheBatchSettingsApply() = runBlocking {
        val store = ImportBatchStore(context)
        val same = testPdf("same bytes")
        val batch = stage(store, fixture("Lipid panel.pdf", same), fixture("Lipid panel copy.pdf", same), fixture("Other.pdf", testPdf("other")), fixture("x.txt", byteArrayOf(9)))
        val chained = mutableListOf<String>()

        val finished = ImportBatchRunner(store, repository) { chained += it.id }.run(batch.batchId, settings)

        assertEquals(ImportSummary(imported = 2, duplicates = 1, unreadable = 1, anyFromDrive = false), ImportBatchRules.summarize(finished))
        assertEquals(2, chained.size)
        assertEquals(chained, finished.importedDocumentIds())
        val documents = repository.healthState.first().documents.filter { it.id in chained }
        assertEquals(setOf("Lipid panel", "Other"), documents.map { it.title }.toSet())
        documents.forEach {
            assertEquals(personId, it.personId)
            assertEquals(DocumentType.LAB_REPORT, it.type)
            assertTrue(it.isBackfill)
            assertEquals("2019-00-00", it.documentDate)
            assertEquals(DatePrecision.YEAR, it.datePrecision)
            assertTrue(it.documentDateApproximate)
            assertEquals(DocumentSource.FILE_PICKER, it.source)
        }
        // Every imported or duplicate file is deleted from staging as soon as its outcome is recorded.
        assertEquals(0, File(context.filesDir, "import/${batch.batchId}").listFiles().orEmpty().count { it.name.endsWith(".original") })
    }

    @Test fun aRestartedRunSkipsFilesWhoseOutcomeIsAlreadyRecorded() = runBlocking {
        val store = ImportBatchStore(context)
        val batch = stage(store, fixture("one.pdf", testPdf("one")), fixture("two.pdf", testPdf("two")))
        // File one finished before the "crash": recorded as imported, its staged copy gone.
        store.saveSettings(batch.batchId, settings)
        store.recordOutcome(batch.batchId, batch.files[0].id, ImportFileStatus.IMPORTED, "earlier-doc")
        store.discardFile(batch.batchId, batch.files[0].id)
        val chained = mutableListOf<String>()
        val progress = mutableListOf<Pair<Int, Int>>()

        val finished = ImportBatchRunner(ImportBatchStore(context), repository) { chained += it.title }
            .run(batch.batchId) { done, total -> progress += done to total }

        assertEquals(listOf("two"), chained)
        assertEquals(listOf(ImportFileStatus.IMPORTED, ImportFileStatus.IMPORTED), finished.files.map { it.status })
        assertEquals(listOf("earlier-doc"), finished.importedDocumentIds().take(1))
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        assertTrue(finished.isFinished)
    }

    @Test fun anImportThatFailsIsRecordedAsCouldNotBeReadAndTheOthersStillRun() = runBlocking {
        val store = ImportBatchStore(context)
        val batch = stage(store, fixture("good.pdf", testPdf("good")))
        // A date the repository refuses fails every file, but never the whole run.
        val finished = ImportBatchRunner(store, repository).run(batch.batchId, settings.copy(documentDate = "not a date"))
        assertEquals(listOf(ImportFileStatus.FAILED), finished.files.map { it.status })
        assertEquals(1, ImportBatchRules.summarize(finished).unreadable)
    }
}
