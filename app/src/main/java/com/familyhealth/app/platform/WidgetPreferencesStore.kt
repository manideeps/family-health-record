package com.familyhealth.app.platform

import android.content.Context
import com.familyhealth.app.domain.model.CaptureMode

class WidgetPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun todayDosesPerson(appWidgetId: Int): String? = prefs.getString(todayKey(appWidgetId), null)

    fun setTodayDosesPerson(appWidgetId: Int, personId: String) {
        prefs.edit().putString(todayKey(appWidgetId), personId).apply()
    }

    fun emergencyPerson(appWidgetId: Int): String? = prefs.getString(emergencyKey(appWidgetId), null)

    fun setEmergencyPerson(appWidgetId: Int, personId: String) {
        prefs.edit().putString(emergencyKey(appWidgetId), personId).apply()
    }

    fun rememberCaptureMode(mode: CaptureMode) {
        prefs.edit()
            .putString(KEY_CAPTURE_PERSON, mode.personId)
            .putBoolean(KEY_CAPTURE_BACKFILL, mode.isBackfill)
            .apply()
    }

    fun lastCaptureMode(): CaptureMode = CaptureMode(
        personId = prefs.getString(KEY_CAPTURE_PERSON, null),
        isBackfill = prefs.getBoolean(KEY_CAPTURE_BACKFILL, false),
    )

    private fun todayKey(appWidgetId: Int) = "today_person_$appWidgetId"
    private fun emergencyKey(appWidgetId: Int) = "emergency_person_$appWidgetId"

    companion object {
        private const val PREFS = "home_widgets"
        private const val KEY_CAPTURE_PERSON = "capture_person"
        private const val KEY_CAPTURE_BACKFILL = "capture_backfill"
    }
}
