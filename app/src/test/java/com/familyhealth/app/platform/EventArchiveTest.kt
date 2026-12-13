package com.familyhealth.app.platform

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class EventArchiveTest {
    @get:Rule val temporary = TemporaryFolder()
    private val audit = AuditStamp(1, 1, "test")
    private fun person(id: String) = Person(id, id, dateOfBirth = "2000-01-01", colorArgb = 0L, audit = audit)
    private fun event(id: String, personId: String, related: String? = null) = HealthEvent(id = id, personId = personId, title = "Care event", type = HealthEventType.SURGERY, startDate = "2025-01-01", relatedEventId = related, audit = audit)
    private fun document(id: String, personId: String, eventId: String?, date: String = "2025-01-01"): HealthDocument {
        val original = temporary.newFile("$id.pdf").apply { writeText("Original $id") }
        return HealthDocument(id, personId, DocumentType.DISCHARGE_SUMMARY, id, date, episodeId = eventId, source = DocumentSource.FILE_PICKER, isBackfill = true, status = DocumentStatus.CAPTURED, contentHash = id, pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = original.absolutePath, audit = audit)
    }
    @Test fun bundleContainsOnlyPatientEventRecordsInDateOrderWithUnchangedOriginals() {
        val own = document("discharge", "mother", "delivery", "2025-01-04")
        val earlier = document("report", "mother", "delivery", "2025-01-02")
        val other = document("baby-report", "baby", "birth")
        val unrelated = document("unrelated", "mother", null)
        val state = HealthState(people = listOf(person("mother"), person("baby")), events = listOf(event("delivery", "mother", "birth"), event("birth", "baby")), documents = listOf(own, other, unrelated, earlier))
        val bundle = EventArchive.create(state, "delivery", File(temporary.root, "event.zip"))
        ZipFile(bundle).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            assertEquals(2, names.count { it.startsWith("originals/") })
            val first = names.first { it.startsWith("originals/") }
            assertEquals("Original report", zip.getInputStream(zip.getEntry(first)).reader().readText())
            val metadata = zip.getInputStream(zip.getEntry("event.json")).reader().readText()
            assertTrue(metadata.contains("discharge"))
            assertFalse(metadata.contains("baby-report"))
            assertFalse(metadata.contains("unrelated"))
        }
    }
    @Test fun billsCsvUsesTheSharedColumns() {
        val doc = document("bill-doc", "person", "surgery")
        val bill = Bill("b1", "person", doc.id, "2025-01-02", facilityId = "f1", amount = 75.0, category = BillCategory.LAB, episodeId = "surgery", audit = audit)
        val state = HealthState(
            people = listOf(person("person")), events = listOf(event("surgery", "person")), documents = listOf(doc),
            bills = listOf(bill), facilities = listOf(Facility("f1", "Central Lab", FacilityType.LAB, audit = audit)),
            billLineItems = listOf(BillLineItem("l1", "b1", 0, "CBC", 75.0, audit)),
        )
        ZipFile(EventArchive.create(state, "surgery", File(temporary.root, "billed.zip"))).use { zip ->
            val csv = zip.getInputStream(zip.getEntry("bills.csv")).reader().readText().trim().split("\r\n")
            assertTrue(csv[0].startsWith("\"date\",\"person\",\"facility\",\"category\""))
            assertEquals("\"2025-01-02\",\"person\",\"Central Lab\",\"LAB\",\"75.0\",\"INR\",\"NONE\",\"CBC: 75.0\",\"bill-doc\",\"b1\"", csv[1])
        }
    }
    @Test fun missingOriginalFailsWithoutPublishingAnIncompleteBundle() {
        val doc = document("missing", "person", "surgery")
        File(doc.originalLocalPath).delete()
        val output = File(temporary.root, "incomplete.zip")
        val state = HealthState(people = listOf(person("person")), events = listOf(event("surgery", "person")), documents = listOf(doc))
        assertTrue(runCatching { EventArchive.create(state, "surgery", output) }.isFailure)
        assertFalse(output.exists())
    }
}
