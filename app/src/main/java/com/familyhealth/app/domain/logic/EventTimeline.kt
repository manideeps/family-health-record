package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.Bill
import com.familyhealth.app.domain.model.HealthDocument
import com.familyhealth.app.domain.model.HealthEvent
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Visit

enum class EventTimelineKind { DOCUMENT, VISIT, BILL }

sealed class EventTimelineEntry {
    abstract val kind: EventTimelineKind
    abstract val date: String
    abstract val sortLabel: String
    abstract val id: String

    data class DocumentEntry(val document: HealthDocument) : EventTimelineEntry() {
        override val kind = EventTimelineKind.DOCUMENT
        override val date = document.documentDate
        override val sortLabel = document.title
        override val id = document.id
    }

    data class VisitEntry(val visit: Visit) : EventTimelineEntry() {
        override val kind = EventTimelineKind.VISIT
        override val date = visit.date
        override val sortLabel = visit.reason ?: visit.complaint ?: "Visit"
        override val id = visit.id
    }

    data class BillEntry(val bill: Bill) : EventTimelineEntry() {
        override val kind = EventTimelineKind.BILL
        override val date = bill.date
        override val sortLabel = bill.id
        override val id = bill.id
    }
}

/** Read-only mixed timeline for one health event; scopes to the event owner only. */
object EventTimeline {
    fun build(state: HealthState, eventId: String): List<EventTimelineEntry> {
        val event = requireNotNull(state.events.find { it.id == eventId }) { "This event is no longer available." }
        val personId = event.personId
        val visits = state.visits.filter { it.personId == personId && it.episodeId == eventId }
        val bills = state.bills.filter { it.personId == personId && it.episodeId == eventId }
        val linkedDocumentIds = visits.flatMap { it.documentIds }.toSet() + bills.mapNotNull { it.documentId.takeIf(String::isNotBlank) }
        val documents = state.documents.filter { document ->
            document.personId == personId && (document.episodeId == eventId || document.id in linkedDocumentIds)
        }
        return buildList {
            documents.forEach { add(EventTimelineEntry.DocumentEntry(it)) }
            visits.forEach { add(EventTimelineEntry.VisitEntry(it)) }
            bills.forEach { add(EventTimelineEntry.BillEntry(it)) }
        }.sortedWith(timelineOrder())
    }

    internal fun timelineOrder(): Comparator<EventTimelineEntry> =
        compareByDescending<EventTimelineEntry> { it.date }
            .thenBy { it.kind.ordinal }
            .thenBy { it.sortLabel.lowercase() }
            .thenBy { it.id }
}
