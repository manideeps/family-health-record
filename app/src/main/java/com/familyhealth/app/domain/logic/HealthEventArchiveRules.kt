package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.HealthState

data class HealthEventArchiveSummary(
    val eventId: String,
    val eventTitle: String,
    val documentCount: Int,
    val visitCount: Int,
    val billCount: Int,
    val relatedFromCount: Int,
)

/** Read-only helpers for explicit health-event archival UI. */
object HealthEventArchiveRules {
    const val confirmationHint =
        "The event is hidden from your list. Linked documents, visits and bills stay in your vault but are unlinked from this grouping."

    fun summarize(state: HealthState, eventId: String): HealthEventArchiveSummary {
        val event = requireNotNull(state.events.find { it.id == eventId }) { "This event is no longer available." }
        val documents = state.documents.count { it.personId == event.personId && it.episodeId == eventId }
        val visits = state.visits.count { it.personId == event.personId && it.episodeId == eventId }
        val bills = state.bills.count { it.personId == event.personId && it.episodeId == eventId }
        val relatedFrom = state.events.count { it.relatedEventId == eventId }
        return HealthEventArchiveSummary(
            eventId = event.id,
            eventTitle = event.title,
            documentCount = documents,
            visitCount = visits,
            billCount = bills,
            relatedFromCount = relatedFrom,
        )
    }
}
