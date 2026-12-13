package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.domain.model.EntityId

/** Per-phone reminder toggles for each household member; never set by review/backfill. */
class ReminderPersonPreferencesStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun stored(activePersonIds: Collection<EntityId>): Map<EntityId, Boolean> =
        activePersonIds.associateWith { personId -> preferences.getBoolean(key(personId), DEFAULT_ENABLED) }

    fun setEnabled(personId: EntityId, enabled: Boolean) {
        preferences.edit().putBoolean(key(personId), enabled).apply()
    }

    fun enabled(personId: EntityId): Boolean = preferences.getBoolean(key(personId), DEFAULT_ENABLED)

    private fun key(personId: EntityId) = "enabled:$personId"

    private companion object {
        private const val PREFS = "reminder_person_preferences"
        private const val DEFAULT_ENABLED = true
    }
}
