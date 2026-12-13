package com.familyhealth.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.familyhealth.app.ui.design.HealthTheme
import com.familyhealth.app.ui.design.LocalHealthColors
import com.familyhealth.app.ui.design.LocalThemeMode
import com.familyhealth.app.ui.design.ThemeMode

/**
 * Legacy colour names kept so existing screens restyle through the theme (DESIGN-V3 slice 1).
 * Every value resolves to a v3 token of the active theme (light or dark, slice 10), so each read is composable;
 * new code uses `LocalHealthColors` and `ui/design/`.
 */
object FamilyHealthColors {
    private val c @Composable @ReadOnlyComposable get() = LocalHealthColors.current

    val Background @Composable @ReadOnlyComposable get() = c.bg
    val Surface @Composable @ReadOnlyComposable get() = c.s1
    val Border @Composable @ReadOnlyComposable get() = c.line
    val BorderStrong @Composable @ReadOnlyComposable get() = c.field
    val ChipBorder @Composable @ReadOnlyComposable get() = c.field
    val Ink @Composable @ReadOnlyComposable get() = c.t1
    val Ink2 @Composable @ReadOnlyComposable get() = c.t2
    val Ink3 @Composable @ReadOnlyComposable get() = c.t3
    val Section @Composable @ReadOnlyComposable get() = c.t3
    val Controls @Composable @ReadOnlyComposable get() = c.acc
    val ControlSoft @Composable @ReadOnlyComposable get() = c.s2
    val StatusText @Composable @ReadOnlyComposable get() = c.t2
    val Accent @Composable @ReadOnlyComposable get() = c.acc
    val AccentSoft @Composable @ReadOnlyComposable get() = c.accSoft
    val AccentInk @Composable @ReadOnlyComposable get() = c.acc
    val Warning @Composable @ReadOnlyComposable get() = c.warn
    val WarningSoft @Composable @ReadOnlyComposable get() = c.warnBg
    val Danger @Composable @ReadOnlyComposable get() = c.crit
    val DangerSoft @Composable @ReadOnlyComposable get() = c.critBg
    val LowStockBorder @Composable @ReadOnlyComposable get() = c.warn
    val Success @Composable @ReadOnlyComposable get() = c.ok
    val SuccessSoft @Composable @ReadOnlyComposable get() = c.okBg
    val Grid @Composable @ReadOnlyComposable get() = c.line
    val Range @Composable @ReadOnlyComposable get() = c.okBg

    /** Text on a filled [Controls] button or chip: `onAcc` (white in light, the dark ground in dark). */
    val OnControls: Color @Composable @ReadOnlyComposable get() = c.onAcc
}

object LargeTextScale {
    const val CLINICAL = 1.3f
}

/** Extra text multiplier from the in-app large-text option; see `largeTextMultiplier` (VIS-08). */
val LocalLargeTextScale = staticCompositionLocalOf { 1f }

@Composable
internal fun scaledSp(base: Float) = (base * LocalLargeTextScale.current).sp

@Composable
fun FamilyHealthTheme(
    largeText: Boolean = false,
    themeMode: ThemeMode = LocalThemeMode.current,
    content: @Composable () -> Unit,
) = HealthTheme(largeText, themeMode, content)
