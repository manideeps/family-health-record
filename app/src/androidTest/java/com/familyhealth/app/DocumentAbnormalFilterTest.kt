package com.familyhealth.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.familyhealth.app.data.local.HealthDatabase
import com.familyhealth.app.data.local.entity
import com.familyhealth.app.data.repository.RoomHealthRepository
import com.familyhealth.app.domain.logic.DocumentSearchRules
import com.familyhealth.app.domain.model.AuditStamp
import com.familyhealth.app.domain.model.DocumentSource
import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.LabFlag
import com.familyhealth.app.domain.model.LabReport
import com.familyhealth.app.domain.model.LabResult
import com.familyhealth.app.domain.repository.DocumentImport
import com.familyhealth.app.domain.repository.DocumentImportResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Search "abnormal results only" (spec 6.16 R2): a document counts when a live lab result on it is LOW, HIGH or ABNORMAL_TEXT. */
@RunWith(AndroidJUnit4::class)
class DocumentAbnormalFilterTest {
    private lateinit var database: HealthDatabase
    private lateinit var repository: RoomHealthRepository
    private lateinit var personId: String
    private val instant = Instant.parse("2026-09-16T09:00:00Z")
    private val stamp = AuditStamp(instant.toEpochMilli(), instant.toEpochMilli(), "test", "Test device")
    private val abnormalOnly = DocumentSearchRules.DocumentSearchFilters(abnormalOnly = true)

    @Before fun setup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database = TestDatabases.inMemory(context).build()
        repository = RoomHealthRepository(context, database, "abnormal-filter", "Abnormal filter", clock = Clock.fixed(instant, ZoneOffset.UTC))
        repository.initialize()
        personId = repository.healthState.first().people.first().id
    }

    @After fun close() = database.close()

    private suspend fun capture(title: String): HealthDocument = (repository.importDocument(
        DocumentImport(
            personId = personId, type = DocumentType.LAB_REPORT, title = title, documentDate = "2026-09-16",
            source = DocumentSource.FILE_PICKER, isBackfill = false, originalMimeType = "application/pdf",
            originalBytes = testPdf("$title ${UUID.randomUUID()}"),
        ),
    ) as DocumentImportResult.Imported).document

    /** A report on [document] with one result at [value] against the printed range 1..5 (so 12 is HIGH, 0.5 is LOW, 3 is NORMAL). */
    private suspend fun report(document: HealthDocument, key: String, value: Double): Pair<LabReport, LabResult> {
        val report = LabReport("report-$key", personId, document.id, sampleDate = "2026-09-16", audit = stamp)
        val result = LabResult(
            "result-$key", report.id, personId, "ZZ_$key", valueNumber = value, unitAsPrinted = "u",
            referenceLow = 1.0, referenceHigh = 5.0, sampleDate = report.sampleDate, verified = true, audit = stamp,
        )
        repository.upsertLabReport(report, listOf(result))
        return report to result
    }

    private suspend fun ids(filters: DocumentSearchRules.DocumentSearchFilters = abnormalOnly, query: String = "") =
        repository.searchDocuments(query, personId = null, filters = filters).map { it.id }.toSet()

    @Test fun onlyDocumentsWithAnOutOfRangeResultAreReturned() = runBlocking {
        val high = capture("High panel")
        val low = capture("Low panel")
        val normal = capture("Normal panel")
        val noLabs = capture("Plain scan")
        report(high, "high", 12.0)
        report(low, "low", 0.5)
        report(normal, "normal", 3.0)

        assertEquals(setOf(high.id, low.id), ids())
        // Without the toggle the same search still sees every document.
        assertEquals(setOf(high.id, low.id, normal.id, noLabs.id), ids(DocumentSearchRules.DocumentSearchFilters(type = DocumentType.LAB_REPORT)))
    }

    @Test fun theToggleNarrowsATextSearchToo() = runBlocking {
        val high = capture("Kidney high")
        val normal = capture("Kidney normal")
        report(high, "high", 12.0)
        report(normal, "normal", 3.0)

        assertEquals(setOf(high.id, normal.id), ids(DocumentSearchRules.DocumentSearchFilters(type = DocumentType.LAB_REPORT), query = "kidney"))
        assertEquals(setOf(high.id), ids(query = "kidney"))
    }

    @Test fun aSoftDeletedReportOrResultNoLongerCounts() = runBlocking {
        val deletedReport = capture("Deleted report")
        val deletedResult = capture("Deleted result")
        val live = capture("Live report")
        val (reportRow, _) = report(deletedReport, "dr", 12.0)
        val (_, resultRow) = report(deletedResult, "dx", 12.0)
        report(live, "live", 12.0)
        assertEquals(setOf(deletedReport.id, deletedResult.id, live.id), ids())

        val gone = stamp.copy(deletedAt = instant.toEpochMilli() + 1)
        database.healthDao().putLabReport(reportRow.copy(audit = gone).entity())
        database.healthDao().putLabResults(listOf(resultRow.copy(audit = gone, flag = LabFlag.HIGH).entity()))

        assertEquals(setOf(live.id), ids())
    }

    @Test fun aSoftDeletedDocumentIsNotReturned() = runBlocking {
        val document = capture("Soon deleted")
        report(document, "sd", 12.0)
        assertEquals(setOf(document.id), ids())

        repository.softDeleteDocument(document.id)

        assertEquals(emptySet<String>(), ids())
    }
}
