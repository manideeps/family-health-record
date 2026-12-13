package com.familyhealth.app.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as ColorProviderType
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import com.familyhealth.app.platform.ThemePreferencesStore
import com.familyhealth.app.ui.design.HealthPalette
import com.familyhealth.app.ui.design.HealthPaletteDark
import com.familyhealth.app.ui.design.ThemeMode

/**
 * The widgets' look, built from the DESIGN-V3 §3 tokens: the light column for day and the dark column for night.
 *
 * Night colours are used only when the owner chose Dark or Match phone (see [ThemeMode.widgetsFollowSystemNight]); with
 * the default Light mode every widget stays light, as before slice 10. Glance follows the phone's own night flag, not the
 * app's choice, so Dark chosen in the app while the phone is in day mode still shows light widgets. Widgets are
 * RemoteViews, so IBM Plex Sans cannot be used here: text uses the system font. Sizes stay at 12 sp or more, and a state
 * is always written in words next to its icon (P-4).
 */
object WidgetTheme {
    /** Set from the stored appearance choice each time a widget is drawn ([refresh]); Light until the owner opts in. */
    @Volatile
    private var nightAllowed = false

    /** Reads the stored appearance choice. Call before building widget content (each `provideGlance`). */
    fun refresh(context: Context) {
        nightAllowed = ThemePreferencesStore(context).mode().widgetsFollowSystemNight
    }

    private fun pair(light: Long, dark: Long) = ColorProvider(day = Color(light), night = Color(if (nightAllowed) dark else light))

    val bg get() = pair(HealthPalette.BG, HealthPaletteDark.BG)
    val surface get() = pair(HealthPalette.S1, HealthPaletteDark.S1)
    val tonal get() = pair(HealthPalette.S2, HealthPaletteDark.S2)
    val ink get() = pair(HealthPalette.T1, HealthPaletteDark.T1)
    val inkSecondary get() = pair(HealthPalette.T2, HealthPaletteDark.T2)
    val inkMuted get() = pair(HealthPalette.T3, HealthPaletteDark.T3)
    val accent get() = pair(HealthPalette.ACC, HealthPaletteDark.ACC)
    val onAccent get() = pair(HealthPalette.ON_ACC, HealthPaletteDark.ON_ACC)
    val critical get() = pair(HealthPalette.CRIT, HealthPaletteDark.CRIT)
    val criticalBg get() = pair(HealthPalette.CRIT_BG, HealthPaletteDark.CRIT_BG)
    val warn get() = pair(HealthPalette.WARN, HealthPaletteDark.WARN)
    val warnBg get() = pair(HealthPalette.WARN_BG, HealthPaletteDark.WARN_BG)
    val ok get() = pair(HealthPalette.OK, HealthPaletteDark.OK)
    val okBg get() = pair(HealthPalette.OK_BG, HealthPaletteDark.OK_BG)
    val info get() = pair(HealthPalette.INFO, HealthPaletteDark.INFO)

    /** Rows' and buttons' minimum height (VIS-06: 48 dp for frequent actions). */
    val tapTarget = 48.dp
    val padding = 12.dp
    val gap = 8.dp
    val gapSmall = 4.dp
    val cardRadius = 16.dp
    val controlRadius = 12.dp
    val badgeRadius = 8.dp
    val iconSize = 16.dp

    val labelStyle get() = TextStyle(color = inkMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    val titleStyle get() = TextStyle(color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    val rowTitleStyle get() = TextStyle(color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    val bodyStyle get() = TextStyle(color = ink, fontSize = 15.sp)
    val metaStyle get() = TextStyle(color = inkSecondary, fontSize = 13.sp)
    val captionStyle get() = TextStyle(color = inkMuted, fontSize = 12.sp)
    val buttonStyle get() = TextStyle(color = onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    val tonalButtonStyle get() = TextStyle(color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    val demoStyle get() = TextStyle(color = warn, fontSize = 12.sp, fontWeight = FontWeight.Bold)

    fun stateStyle(color: ColorProviderType) = TextStyle(color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
}
