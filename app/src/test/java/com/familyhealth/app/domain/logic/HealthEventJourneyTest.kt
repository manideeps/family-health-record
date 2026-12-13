package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthEventJourneyTest {
    private val audit = AuditStamp(1, 1, "test", "Test")

    @Test
    fun motherBabyJourneyKeepsSeparateTimelines() {
        val delivery = event("delivery", "mother", HealthEventType.DELIVERY)
        val birth = event("birth", "baby", HealthEventType.BIRTH, "delivery")
        val motherDoc = document("mother-discharge", "mother", "delivery")
        val babyDoc = document("baby-discharge", "baby", "birth")
        val state = HealthState(
            events = listOf(delivery, birth),
            documents = listOf(motherDoc, babyDoc),
        )
        assertTrue(HealthEventJourney.motherBabyLinkPresent(state, "delivery", "birth"))
        assertTrue(HealthEventJourney.timelineScopedToOwner(state, "delivery"))
        assertTrue(HealthEventJourney.timelineScopedToOwner(state, "birth"))
        assertFalse(EventTimeline.build(state, "delivery").any { it.id == "baby-discharge" })
        assertFalse(EventTimeline.build(state, "birth").any { it.id == "mother-discharge" })
    }

    @Test
    fun samePersonRelatedSurgeryJourneyKeepsScopedTimelines() {
        val index = event("index", "person", HealthEventType.SURGERY)
        val followUp = event("follow-up", "person", HealthEventType.SURGERY, "index")
        val indexDoc = document("operative", "person", "index")
        val followUpDoc = document("review", "person", "follow-up")
        val state = HealthState(
            events = listOf(index, followUp),
            documents = listOf(indexDoc, followUpDoc),
        )
        assertTrue(HealthEventJourney.samePersonRelationPresent(state, "index", "follow-up"))
        assertTrue(HealthEventJourney.timelineScopedToOwner(state, "index"))
        assertTrue(HealthEventJourney.timelineScopedToOwner(state, "follow-up"))
        assertEquals(1, EventTimeline.build(state, "index").size)
        assertEquals(1, EventTimeline.build(state, "follow-up").size)
    }

    private fun event(id: String, personId: String, type: HealthEventType, related: String? = null) =
        HealthEvent(id, personId, id, type, "2025-01-02", relatedEventId = related, audit = audit)

    private fun document(id: String, personId: String, episodeId: String) = HealthDocument(
        id, personId, DocumentType.DISCHARGE_SUMMARY, id, "2025-01-02", episodeId = episodeId,
        source = DocumentSource.FILE_PICKER, isBackfill = true, status = DocumentStatus.CONFIRMED,
        contentHash = id, pageCount = 1, originalMimeType = "application/pdf", originalLocalPath = "/tmp/$id", audit = audit,
    )
}
