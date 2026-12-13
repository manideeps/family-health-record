package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.EntityId
import com.familyhealth.app.domain.model.Reminder

/** Resolves which household members this phone should alarm for; review/backfill never change preferences. */
object ReminderPersonPreferences {
    fun resolve(activePersonIds: Collection<EntityId>, stored: Map<EntityId, Boolean>): Map<EntityId, Boolean> =
        activePersonIds.associateWith { personId -> stored[personId] ?: true }

    fun enabledPersonIds(preferences: Map<EntityId, Boolean>): Set<EntityId> =
        preferences.filterValues { it }.keys

    fun filter(reminders: List<Reminder>, preferences: Map<EntityId, Boolean>): List<Reminder> =
        reminders.filter { preferences[it.personId] != false }
}
