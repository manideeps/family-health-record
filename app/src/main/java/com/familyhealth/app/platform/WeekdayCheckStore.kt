package com.familyhealth.app.platform

import android.content.Context
import android.content.SharedPreferences
import com.familyhealth.app.domain.logic.WeekdayCheckRules

/**
 * Which weekly high-alert plans this phone has had their weekday confirmed for (see [WeekdayCheckRules]).
 * Device-local and not synced: each phone asks once. Entries are `planId:days` keys, so a plan whose days
 * change is asked again. Holds no medical content beyond opaque ids and day numbers.
 */
class WeekdayCheckStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    fun confirmed(): Set<String> = preferences.getStringSet(KEY, emptySet()).orEmpty().toSet()

    fun confirm(planId: String, days: Collection<Int>) {
        val updated = confirmed() + WeekdayCheckRules.confirmationKey(planId, days)
        preferences.edit().putStringSet(KEY, updated).apply()
    }

    companion object {
        const val PREFS = "weekday_check"
        private const val KEY = "confirmed"
    }
}
