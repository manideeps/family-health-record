package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.domain.model.Person

/**
 * Which person a person-only screen (Medicines, Labs, Vitals, Emergency card, Summary, ...) opens on.
 * DESIGN-V3 section 4: the selected person wins; under Everyone the last person used on such a screen;
 * otherwise the first person [prefer] accepts (e.g. someone with current medicines), then the first person.
 * It only reads the scope and never changes it.
 */
object PersonScope {
    fun resolve(
        people: List<Person>,
        selectedPersonId: EntityId?,
        lastScopedPersonId: EntityId?,
        prefer: (EntityId) -> Boolean = { false },
    ): EntityId? =
        listOfNotNull(selectedPersonId, lastScopedPersonId).firstOrNull { id -> people.any { it.id == id } }
            ?: people.firstOrNull { prefer(it.id) }?.id
            ?: people.firstOrNull()?.id

    fun resolve(state: HealthState, prefer: (EntityId) -> Boolean = { false }): EntityId? =
        resolve(state.people, state.selectedPersonId, state.lastScopedPersonId, prefer)
}
