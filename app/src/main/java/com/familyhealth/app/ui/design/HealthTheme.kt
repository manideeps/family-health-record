package com.familyhealth.app.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.familyhealth.app.R
import com.familyhealth.app.ui.LargeTextScale
import com.familyhealth.app.ui.LocalLargeTextScale

@OptIn(ExperimentalTextApi::class)
private fun plex(weight: Int) =
    Font(R.font.ibm_plex_sans, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** IBM Plex Sans; its digits are tabular by default (DESIGN-V3 VIS-02). */
val PlexSans = FontFamily(plex(400), plex(500), plex(600), plex(700))

/** DESIGN-V3 §3 type scale at 1× scale. */
object HealthType {
    val display = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 46.sp)
    val screenTitle = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp)
    val barTitle = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp)
    val cardTitle = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 24.sp)
    val rowTitle = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val body = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val meta = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp)
    val label = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.06.em)
    val badge = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
    val button = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val axis = TextStyle(fontFamily = PlexSans, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp)
}

/**
 * DESIGN-V3 VIS-08: `sp` already follows the system font scale, so the in-app large-text option only
 * tops the effective scale up to 1.3 and never multiplies on top of a larger system setting.
 */
fun largeTextMultiplier(largeText: Boolean, systemFontScale: Float): Float =
    if (largeText) maxOf(1f, LargeTextScale.CLINICAL / systemFontScale) else 1f

private fun TextStyle.times(scale: Float): TextStyle =
    if (scale == 1f) this else copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)

/** A [HealthType] style with the VIS-08 large-text multiplier applied. */
@Composable
@ReadOnlyComposable
fun TextStyle.scaled(): TextStyle = times(LocalLargeTextScale.current)

private fun healthTypography(scale: Float) = Typography(
    displayLarge = HealthType.display.times(scale),
    displayMedium = HealthType.display.times(scale),
    displaySmall = HealthType.display.times(scale),
    headlineLarge = HealthType.screenTitle.times(scale),
    headlineMedium = HealthType.screenTitle.times(scale),
    headlineSmall = HealthType.barTitle.times(scale),
    titleLarge = HealthType.barTitle.times(scale),
    titleMedium = HealthType.cardTitle.times(scale),
    titleSmall = HealthType.rowTitle.times(scale),
    bodyLarge = HealthType.body.times(scale),
    bodyMedium = HealthType.body.times(scale),
    bodySmall = HealthType.meta.times(scale),
    labelLarge = HealthType.button.times(scale),
    labelMedium = HealthType.label.copy(letterSpacing = 0.sp).times(scale),
    labelSmall = HealthType.axis.times(scale),
)

/**
 * Maps the tokens onto Material 3. Light: `error = crit`, scrim = `t1` (near black). Dark: `onError` is the dark ground,
 * and the scrim is black because `t1` is a light colour there. [HealthColors.dark] picks the base scheme.
 */
internal fun healthColorScheme(c: HealthColors): ColorScheme {
    val scrim = if (c.dark) Color.Black else c.t1
    return if (c.dark) darkColorScheme(
        primary = c.acc, onPrimary = c.onAcc, primaryContainer = c.accSoft, onPrimaryContainer = c.acc,
        inversePrimary = c.accSoft,
        secondary = c.acc, onSecondary = c.onAcc, secondaryContainer = c.accSoft, onSecondaryContainer = c.acc,
        tertiary = c.info, onTertiary = c.bg, tertiaryContainer = c.infoBg, onTertiaryContainer = c.info,
        background = c.bg, onBackground = c.t1,
        surface = c.s1, onSurface = c.t1, surfaceVariant = c.s2, onSurfaceVariant = c.t2,
        surfaceTint = c.s1, surfaceBright = c.s2, surfaceDim = c.bg,
        surfaceContainerLowest = c.bg, surfaceContainerLow = c.s1, surfaceContainer = c.s1,
        surfaceContainerHigh = c.s2, surfaceContainerHighest = c.s2,
        inverseSurface = c.t1, inverseOnSurface = c.bg,
        outline = c.field, outlineVariant = c.line,
        error = c.crit, onError = c.bg, errorContainer = c.critBg, onErrorContainer = c.crit,
        scrim = scrim,
    ) else lightColorScheme(
        primary = c.acc, onPrimary = c.onAcc, primaryContainer = c.accSoft, onPrimaryContainer = c.acc,
        inversePrimary = c.accSoft,
        secondary = c.acc, onSecondary = c.onAcc, secondaryContainer = c.accSoft, onSecondaryContainer = c.acc,
        tertiary = c.info, onTertiary = c.s1, tertiaryContainer = c.infoBg, onTertiaryContainer = c.info,
        background = c.bg, onBackground = c.t1,
        surface = c.s1, onSurface = c.t1, surfaceVariant = c.s2, onSurfaceVariant = c.t2,
        surfaceTint = c.s1, surfaceBright = c.s1, surfaceDim = c.s2,
        surfaceContainerLowest = c.s1, surfaceContainerLow = c.s1, surfaceContainer = c.s1,
        surfaceContainerHigh = c.s2, surfaceContainerHighest = c.s2,
        inverseSurface = c.t1, inverseOnSurface = c.s1,
        outline = c.field, outlineVariant = c.line,
        error = c.crit, onError = c.s1, errorContainer = c.critBg, onErrorContainer = c.crit,
        scrim = scrim,
    )
}

/**
 * The app theme: Plex type and no dynamic colour (DESIGN-V3 VIS-09). Light is the default; [themeMode] opts into the dark
 * column of §3 (slice 10). A nested theme without an explicit mode inherits the outer one through [LocalThemeMode].
 */
@Composable
fun HealthTheme(largeText: Boolean = false, themeMode: ThemeMode = LocalThemeMode.current, content: @Composable () -> Unit) {
    val colors = if (themeMode.resolveDark()) DarkHealthColors else LightHealthColors
    val scale = largeTextMultiplier(largeText, LocalDensity.current.fontScale)
    CompositionLocalProvider(LocalHealthColors provides colors, LocalLargeTextScale provides scale, LocalThemeMode provides themeMode) {
        MaterialTheme(
            colorScheme = healthColorScheme(colors),
            typography = healthTypography(scale),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(Radius.badge),
                small = RoundedCornerShape(Radius.control),
                medium = RoundedCornerShape(Radius.card),
                large = RoundedCornerShape(Radius.card),
                extraLarge = RoundedCornerShape(20.dp),
            ),
            content = content,
        )
    }
}
