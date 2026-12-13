package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.HealthState

/** Acceptance-journey invariants for related health events (read-only). */
object HealthEventJourney {
    fun timelineScopedToOwner(state: HealthState, eventId: String): Boolean {
        val event = state.events.firstOrNull { it.id == eventId } ?: return false
        val timeline = EventTimeline.build(state, eventId)
        return timeline.all { entry ->
            when (entry.kind) {
                EventTimelineKind.DOCUMENT ->
                    state.documents.firstOrNull { it.id == entry.id }?.personId == event.personId
                EventTimelineKind.VISIT ->
                    state.visits.firstOrNull { it.id == entry.id }?.personId == event.personId
                EventTimelineKind.BILL ->
                    state.bills.firstOrNull { it.id == entry.id }?.personId == event.personId
            }
        }
    }

    fun motherBabyLinkPresent(state: HealthState, deliveryId: String, birthId: String): Boolean {
        val delivery = state.events.firstOrNull { it.id == deliveryId } ?: return false
        val birth = state.events.firstOrNull { it.id == birthId } ?: return false
        return birth.relatedEventId == delivery.id &&
            HealthEventRelationRules.scope(birth, delivery) == HealthEventRelationScope.OTHER_PERSON
    }

    fun samePersonRelationPresent(state: HealthState, earlierId: String, laterId: String): Boolean {
        val earlier = state.events.firstOrNull { it.id == earlierId } ?: return false
        val later = state.events.firstOrNull { it.id == laterId } ?: return false
        return later.relatedEventId == earlier.id &&
            HealthEventRelationRules.scope(later, earlier) == HealthEventRelationScope.SAME_PERSON
    }
}
