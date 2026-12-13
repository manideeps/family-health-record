package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.domain.model.EntityId

/** Persists explicit IAP schedule version acknowledgements per child; never set by review/backfill. */
class IapScheduleVerificationStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun acknowledgedVersion(personId: EntityId): String? =
        preferences.getString(versionKey(personId), null)?.takeIf { it.isNotBlank() }

    fun note(personId: EntityId): String? =
        preferences.getString(noteKey(personId), null)?.takeIf { it.isNotBlank() }

    fun needsVerification(personId: EntityId, scheduleVersion: String): Boolean =
        acknowledgedVersion(personId) != scheduleVersion

    fun acknowledge(personId: EntityId, scheduleVersion: String, note: String?) {
        preferences.edit()
            .putString(versionKey(personId), scheduleVersion)
            .putString(noteKey(personId), note?.trim()?.takeIf { it.isNotEmpty() })
            .apply()
    }

    fun pendingPersonIds(activePersonIds: Collection<EntityId>, scheduleVersion: String): Set<EntityId> =
        activePersonIds.filterTo(linkedSetOf()) { needsVerification(it, scheduleVersion) }

    private fun versionKey(personId: EntityId) = "version:$personId"
    private fun noteKey(personId: EntityId) = "note:$personId"

    private companion object {
        private const val PREFS = "iap_schedule_verification"
    }
}
