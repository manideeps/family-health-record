package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class EventTimelineTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    private fun person(id: String) = Person(id, id, dateOfBirth = "2000-01-01", colorArgb = 0L, audit = audit)

    private fun event(id: String, personId: String) =
        HealthEvent(id, personId, "Stay", HealthEventType.HOSPITAL_STAY, "2025-01-01", audit = audit)

    private fun document(id: String, personId: String, eventId: String?, date: String) = HealthDocument(
        id, personId, DocumentType.DISCHARGE_SUMMARY, id, date, episodeId = eventId,
        source = DocumentSource.FILE_PICKER, isBackfill = false, status = DocumentStatus.CONFIRMED,
        contentHash = id, pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/tmp/$id.pdf", audit = audit,
    )

    @Test
    fun mixesDocumentsVisitsAndBillsInDescendingDateOrder() {
        val stay = event("stay", "person")
        val doc = document("doc", "person", "stay", "2025-01-05")
        val visit = Visit("v1", "person", date = "2025-01-04", episodeId = "stay", audit = audit)
        val bill = Bill("b1", "person", doc.id, "2025-01-03", amount = 100.0, category = BillCategory.HOSPITAL, episodeId = "stay", audit = audit)
        val state = HealthState(
            people = listOf(person("person")),
            events = listOf(stay),
            documents = listOf(doc),
            visits = listOf(visit),
            bills = listOf(bill),
        )
        val timeline = EventTimeline.build(state, "stay")
        assertEquals(listOf(EventTimelineKind.DOCUMENT, EventTimelineKind.VISIT, EventTimelineKind.BILL), timeline.map { it.kind })
        assertEquals(listOf("2025-01-05", "2025-01-04", "2025-01-03"), timeline.map { it.date })
    }

    @Test
    fun sameDateUsesStableKindThenLabelOrdering() {
        val stay = event("stay", "person")
        val doc = document("alpha", "person", "stay", "2025-01-02")
        val visit = Visit("v1", "person", date = "2025-01-02", reason = "Follow-up", episodeId = "stay", audit = audit)
        val bill = Bill("b1", "person", doc.id, "2025-01-02", amount = 50.0, category = BillCategory.PHARMACY, episodeId = "stay", audit = audit)
        val state = HealthState(
            people = listOf(person("person")),
            events = listOf(stay),
            documents = listOf(doc),
            visits = listOf(visit),
            bills = listOf(bill),
        )
        val timeline = EventTimeline.build(state, "stay")
        assertEquals(listOf(EventTimelineKind.DOCUMENT, EventTimelineKind.VISIT, EventTimelineKind.BILL), timeline.map { it.kind })
    }

    @Test
    fun includesVisitLinkedDocumentsWithoutEpisodeId() {
        val linked = document("linked", "person", null, "2025-01-02")
        val stay = event("stay", "person")
        val visit = Visit("v1", "person", date = "2025-01-02", documentIds = listOf(linked.id), episodeId = "stay", audit = audit)
        val state = HealthState(
            people = listOf(person("person")),
            events = listOf(stay),
            documents = listOf(linked),
            visits = listOf(visit),
        )
        val timeline = EventTimeline.build(state, "stay")
        assertTrue(timeline.any { it is EventTimelineEntry.DocumentEntry && it.document.id == "linked" })
    }

    @Test
    fun excludesOtherPersonAndOtherEpisodeRecords() {
        val stay = event("stay", "person")
        val own = document("own", "person", "stay", "2025-01-02")
        val foreignPerson = document("foreign", "other", "stay", "2025-01-02")
        val otherEpisode = document("other", "person", "other-event", "2025-01-02")
        val state = HealthState(
            people = listOf(person("person"), person("other")),
            events = listOf(stay, event("other-event", "person")),
            documents = listOf(own, foreignPerson, otherEpisode),
        )
        val timeline = EventTimeline.build(state, "stay")
        assertEquals(1, timeline.size)
        assertEquals("own", timeline.single().id)
    }
}
