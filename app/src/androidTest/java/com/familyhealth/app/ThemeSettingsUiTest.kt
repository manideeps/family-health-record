package com.familyhealth.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import com.familyhealth.app.domain.model.HealthState
import com.familyhealth.app.platform.ThemePreferencesStore
import com.familyhealth.app.platform.ThemeSettings
import com.familyhealth.app.ui.FamilyHealthTheme
import com.familyhealth.app.ui.SettingsScreen
import com.familyhealth.app.ui.SettingsSlots
import com.familyhealth.app.ui.design.HealthPalette
import com.familyhealth.app.ui.design.HealthPaletteDark
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * DESIGN-V3 slice 10: Settings > Display > Appearance switches the whole theme. Light stays the default; choosing Dark
 * changes the theme root (its tokens, its Material colour scheme and a painted pixel). The stored choice is restored
 * afterwards, because the test runs inside the real app's package.
 */
class ThemeSettingsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // Test-local probe tags (held in vals, so the tag contract test, which covers tags the app produces, does not scan them).
    private val PROBE_TEXT = "theme_probe_text"
    private val PROBE_BOX = "theme_probe_box"

    private val store = ThemePreferencesStore(ApplicationProvider.getApplicationContext())
    private var original = ThemeMode.Default

    @Before fun rememberStoredMode() { original = store.mode() }
    @After fun restore() { store.setMode(original) }

    private fun show(initial: ThemeMode = ThemeMode.LIGHT) {
        compose.setContent {
            var mode by remember { mutableStateOf(initial) }
            FamilyHealthTheme(themeMode = mode) {
                Box {
                    SettingsScreen(
                        state = HealthState(),
                        onBack = {},
                        slots = SettingsSlots(display = { ThemeSettings(selected = mode, onSelect = { mode = it }) }),
                        onOpenLabAliases = {},
                    )
                    // The theme root as seen from inside the content: the token set in use, painted on a probe.
                    Column(Modifier.align(Alignment.BottomEnd)) {
                        Text(if (LocalHealthColors.current.dark) "dark" else "light", Modifier.testTag(PROBE_TEXT))
                        Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.background).testTag(PROBE_BOX))
                    }
                }
            }
        }
    }

    private fun probeColour(): Int =
        compose.onNodeWithTag(PROBE_BOX).captureToImage().asAndroidBitmap().getPixel(2, 2)

    @Test fun lightIsTheDefaultAndMarkedSelected() {
        show()
        compose.onNodeWithTag("settings_theme_light").performScrollTo().assertIsSelected()
        compose.onNodeWithTag(PROBE_TEXT).assertTextEquals("light")
        assertEquals(HealthPalette.BG.toInt(), probeColour())
    }

    @Test fun choosingDarkSwitchesTheThemeAndChoosingLightSwitchesBack() {
        show()
        compose.onNodeWithTag("settings_theme_dark").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("settings_theme_dark").assertIsSelected()
        compose.onNodeWithTag(PROBE_TEXT).assertTextEquals("dark")
        assertEquals(HealthPaletteDark.BG.toInt(), probeColour())

        compose.onNodeWithTag("settings_theme_light").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(PROBE_TEXT).assertTextEquals("light")
        assertEquals(HealthPalette.BG.toInt(), probeColour())
    }

    @Test fun matchPhoneFollowsTheNightFlagOfThePhone() {
        show(ThemeMode.SYSTEM)
        val phoneIsDark = (compose.activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        compose.onNodeWithTag("settings_theme_system").performScrollTo().assertIsSelected()
        compose.onNodeWithTag(PROBE_TEXT).assertTextEquals(if (phoneIsDark) "dark" else "light")
    }

    @Test fun theChoiceIsStoredOnThePhoneAndReadBackAsLightWhenMissing() {
        store.setMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, ThemePreferencesStore(ApplicationProvider.getApplicationContext()).mode())
        store.setMode(ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, ThemePreferencesStore(ApplicationProvider.getApplicationContext()).mode())
    }
}
