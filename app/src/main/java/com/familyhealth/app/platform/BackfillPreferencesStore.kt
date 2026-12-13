package com.familyhealth.app.platform

import android.content.Context

class BackfillPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun wifiOnly(): Boolean = prefs.getBoolean(KEY_WIFI_ONLY, true)

    fun setWifiOnly(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
    }

    fun requiresCharging(): Boolean = prefs.getBoolean(KEY_REQUIRES_CHARGING, true)

    fun setRequiresCharging(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REQUIRES_CHARGING, enabled).apply()
    }

    companion object {
        private const val PREFS = "backfill_preferences"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_REQUIRES_CHARGING = "requires_charging"
    }
}
