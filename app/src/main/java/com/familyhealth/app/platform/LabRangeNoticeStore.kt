package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.domain.model.EntityId

/** Persists pending in-app lab-range notices per person; never schedules push reminders. */
class LabRangeNoticeStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun pendingCounts(): Map<EntityId, Int> = preferences.all.mapNotNull { (key, value) ->
        if (!key.startsWith(PREFIX)) return@mapNotNull null
        val count = (value as? Int) ?: return@mapNotNull null
        if (count <= 0) return@mapNotNull null
        key.removePrefix(PREFIX) to count
    }.toMap()

    fun setNotice(personId: EntityId, count: Int) {
        if (count <= 0) dismiss(personId)
        else preferences.edit().putInt(PREFIX + personId, count).apply()
    }

    fun dismiss(personId: EntityId) {
        preferences.edit().remove(PREFIX + personId).apply()
    }

    private companion object {
        private const val PREFS = "lab_range_notices"
        private const val PREFIX = "count:"
    }
}
