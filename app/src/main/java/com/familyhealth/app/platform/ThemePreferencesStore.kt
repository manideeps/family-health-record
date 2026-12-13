package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.ui.design.ThemeMode

/**
 * The appearance choice (Light, Dark, Match phone), kept in this phone's SharedPreferences only: it is a
 * per-device display preference, so unlike large text it is not an audited, synced record.
 */
class ThemePreferencesStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mode(): ThemeMode = ThemeMode.fromKey(preferences.getString(KEY_MODE, null))

    fun setMode(mode: ThemeMode) {
        preferences.edit().putString(KEY_MODE, mode.key).apply()
    }

    private companion object {
        const val PREFS = "theme"
        const val KEY_MODE = "mode"
    }
}
