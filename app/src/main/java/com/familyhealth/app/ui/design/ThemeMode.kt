package com.familyhealth.app.ui.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Appearance choice (DESIGN-V3 slice 10). [LIGHT] is the default and ships unchanged; [DARK] and [SYSTEM] are the
 * owner's opt-in. The choice is device-local (see `ThemePreferencesStore`) and never synced.
 */
enum class ThemeMode(val key: String) {
    LIGHT("light"), DARK("dark"), SYSTEM("system");

    /** Whether the dark tokens apply, given the phone's current night flag. */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        LIGHT -> false
        DARK -> true
        SYSTEM -> systemDark
    }

    /**
     * Whether the Glance widgets may use their night colours. Widgets can only follow the phone's night flag, not the
     * app's own choice, so [DARK] on a light phone still shows light widgets; [LIGHT] never shows dark ones.
     */
    val widgetsFollowSystemNight: Boolean get() = this != LIGHT

    companion object {
        val Default = LIGHT

        /** Unknown or missing values fall back to light, so a bad stored value can never leave the app unreadable. */
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: Default
    }
}

/** The mode chosen for this composition; [HealthTheme] provides it so nested themes inherit the outer choice. */
val LocalThemeMode = staticCompositionLocalOf { ThemeMode.Default }

/** True when this mode shows the dark tokens right now ([ThemeMode.SYSTEM] follows the phone). */
@Composable
@ReadOnlyComposable
fun ThemeMode.resolveDark(): Boolean = isDark(isSystemInDarkTheme())
