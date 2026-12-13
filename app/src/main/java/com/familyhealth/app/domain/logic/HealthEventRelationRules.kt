package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.HealthEvent

enum class HealthEventRelationScope {
    SAME_PERSON,
    OTHER_PERSON,
}

/** Read-only helpers for explicit health-event relations. Never auto-links events. */
object HealthEventRelationRules {
    const val otherPersonHint =
        "Related events stay on their owner's timeline. Choose a mother/baby or other household link without moving clinical records."

    fun scope(event: HealthEvent, related: HealthEvent): HealthEventRelationScope =
        if (event.personId == related.personId) {
            HealthEventRelationScope.SAME_PERSON
        } else {
            HealthEventRelationScope.OTHER_PERSON
        }

    fun scopeLabel(scope: HealthEventRelationScope): String = when (scope) {
        HealthEventRelationScope.SAME_PERSON -> "Same person"
        HealthEventRelationScope.OTHER_PERSON -> "Other person"
    }

    fun validateRelation(event: HealthEvent, relatedEventId: String?, events: Collection<HealthEvent>) {
        if (relatedEventId.isNullOrBlank()) return
        require(relatedEventId != event.id) { "A health event cannot relate to itself." }
        val related = events.firstOrNull { it.id == relatedEventId && it.audit.deletedAt == null }
            ?: error("Choose an existing related event.")
        require(related.id != event.id) { "A health event cannot relate to itself." }
    }

    fun candidateGroups(
        event: HealthEvent,
        events: Collection<HealthEvent>,
    ): Pair<List<HealthEvent>, List<HealthEvent>> {
        val candidates = events.filter { it.id != event.id && it.audit.deletedAt == null }
        return candidates.filter { it.personId == event.personId } to
            candidates.filter { it.personId != event.personId }
    }

    fun inverseRelatedEvents(eventId: String, events: Collection<HealthEvent>): List<HealthEvent> =
        events.filter { it.relatedEventId == eventId && it.audit.deletedAt == null }
}
