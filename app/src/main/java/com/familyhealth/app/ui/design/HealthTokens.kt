package com.familyhealth.app.ui.design

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * DESIGN-V3 §3 light tokens ("Clinical Paper"), frozen 2026-11-02. Plain ARGB numbers so contrast and
 * person-colour assignment are unit-testable without Compose.
 */
object HealthPalette {
    const val BG = 0xFFF3F5F5
    const val S1 = 0xFFFFFFFF
    const val S2 = 0xFFE9EDED
    const val LINE = 0xFFDDE3E3
    const val FIELD = 0xFF7E8A8A
    const val T1 = 0xFF11191B
    const val T2 = 0xFF45524F
    const val T3 = 0xFF5F6B6D
    const val ACC = 0xFF0E5E5A
    const val ON_ACC = 0xFFFFFFFF
    const val ACC_SOFT = 0xFFDCEFEC
    const val CRIT = 0xFFB3261E
    const val CRIT_BG = 0xFFFCEBEA
    const val WARN = 0xFF8A5300
    const val WARN_BG = 0xFFFFF4DE
    const val ATT = 0xFF4A3AB5
    const val ATT_BG = 0xFFEEEBFC
    const val OK = 0xFF1D6B43
    const val OK_BG = 0xFFE5F3EA
    const val INFO = 0xFF1F57A3
    const val INFO_BG = 0xFFE7EEF9

    /** Muted person identity colours, in assignment order; initials on them are white. */
    val PERSON = longArrayOf(0xFF6A5FA3, 0xFF3D6F86, 0xFF9A5A72, 0xFF5B6E3A, 0xFF80602F, 0xFF4F5D78)
    const val ON_PERSON = 0xFFFFFFFF
}

/**
 * DESIGN-V3 §3 dark column (slice 10). Available but off by default until the owner chooses it in Settings.
 * Same names as [HealthPalette]; the light values above stay frozen.
 */
object HealthPaletteDark {
    const val BG = 0xFF0E1316
    const val S1 = 0xFF161D21
    const val S2 = 0xFF1F282D
    const val LINE = 0xFF2A353B
    const val FIELD = 0xFF64737B
    const val T1 = 0xFFE7EDEF
    const val T2 = 0xFFAEBBC1
    const val T3 = 0xFF8D9AA1
    const val ACC = 0xFF9AD4CB
    const val ON_ACC = 0xFF0E1316
    const val ACC_SOFT = 0xFF1C3532
    const val CRIT = 0xFFF4978E
    const val CRIT_BG = 0xFF3A1E1C
    const val WARN = 0xFFEBC06A
    const val WARN_BG = 0xFF33291A
    const val ATT = 0xFFBDB2F7
    const val ATT_BG = 0xFF282443
    const val OK = 0xFF8ED3A6
    const val OK_BG = 0xFF183022
    const val INFO = 0xFFA3C3EE
    const val INFO_BG = 0xFF1A2A3F

    /**
     * Lighter tints of the six light person colours, same order, with [ON_PERSON] initials. Each is at least
     * 3:1 against dark `s1` and gives the initials at least 4.5:1 (see `HealthTokensTest`).
     */
    val PERSON = longArrayOf(0xFFB3A9E8, 0xFF7FB3CC, 0xFFD793AE, 0xFFA5BC7A, 0xFFC9A566, 0xFF9DAECF)
    const val ON_PERSON = 0xFF0E1316
}

@Immutable
data class HealthColors(
    val bg: Color, val s1: Color, val s2: Color, val line: Color, val field: Color,
    val t1: Color, val t2: Color, val t3: Color,
    val acc: Color, val onAcc: Color, val accSoft: Color,
    val crit: Color, val critBg: Color, val warn: Color, val warnBg: Color,
    val att: Color, val attBg: Color, val ok: Color, val okBg: Color, val info: Color, val infoBg: Color,
    val onPerson: Color,
    val dark: Boolean = false,
) {
    /**
     * A person's avatar colour for this theme. [PersonColors] always assigns light-palette entries; in the dark theme the
     * matching dark tint is shown instead. Any other colour (a fallback token) passes through unchanged.
     */
    fun personTint(assigned: Color): Color {
        if (!dark) return assigned
        val index = HealthPalette.PERSON.indexOfFirst { Color(it) == assigned }
        return if (index >= 0) Color(HealthPaletteDark.PERSON[index]) else assigned
    }
}

val LightHealthColors = HealthColors(
    bg = Color(HealthPalette.BG), s1 = Color(HealthPalette.S1), s2 = Color(HealthPalette.S2),
    line = Color(HealthPalette.LINE), field = Color(HealthPalette.FIELD),
    t1 = Color(HealthPalette.T1), t2 = Color(HealthPalette.T2), t3 = Color(HealthPalette.T3),
    acc = Color(HealthPalette.ACC), onAcc = Color(HealthPalette.ON_ACC), accSoft = Color(HealthPalette.ACC_SOFT),
    crit = Color(HealthPalette.CRIT), critBg = Color(HealthPalette.CRIT_BG),
    warn = Color(HealthPalette.WARN), warnBg = Color(HealthPalette.WARN_BG),
    att = Color(HealthPalette.ATT), attBg = Color(HealthPalette.ATT_BG),
    ok = Color(HealthPalette.OK), okBg = Color(HealthPalette.OK_BG),
    info = Color(HealthPalette.INFO), infoBg = Color(HealthPalette.INFO_BG),
    onPerson = Color(HealthPalette.ON_PERSON),
)

val DarkHealthColors = HealthColors(
    bg = Color(HealthPaletteDark.BG), s1 = Color(HealthPaletteDark.S1), s2 = Color(HealthPaletteDark.S2),
    line = Color(HealthPaletteDark.LINE), field = Color(HealthPaletteDark.FIELD),
    t1 = Color(HealthPaletteDark.T1), t2 = Color(HealthPaletteDark.T2), t3 = Color(HealthPaletteDark.T3),
    acc = Color(HealthPaletteDark.ACC), onAcc = Color(HealthPaletteDark.ON_ACC), accSoft = Color(HealthPaletteDark.ACC_SOFT),
    crit = Color(HealthPaletteDark.CRIT), critBg = Color(HealthPaletteDark.CRIT_BG),
    warn = Color(HealthPaletteDark.WARN), warnBg = Color(HealthPaletteDark.WARN_BG),
    att = Color(HealthPaletteDark.ATT), attBg = Color(HealthPaletteDark.ATT_BG),
    ok = Color(HealthPaletteDark.OK), okBg = Color(HealthPaletteDark.OK_BG),
    info = Color(HealthPaletteDark.INFO), infoBg = Color(HealthPaletteDark.INFO_BG),
    onPerson = Color(HealthPaletteDark.ON_PERSON),
    dark = true,
)

val LocalHealthColors =staticCompositionLocalOf { LightHealthColors }

/** State roles (DESIGN-V3 §3). Every use also carries an icon and words (P-4). */
enum class StatusRole(val spoken: String) {
    Critical("Alert"), Warn("Warning"), Attention("Needs review"), Ok("Done"), Info("Note");

    fun content(c: HealthColors): Color = when (this) {
        Critical -> c.crit; Warn -> c.warn; Attention -> c.att; Ok -> c.ok; Info -> c.info
    }

    fun container(c: HealthColors): Color = when (this) {
        Critical -> c.critBg; Warn -> c.warnBg; Attention -> c.attBg; Ok -> c.okBg; Info -> c.infoBg
    }
}

/** Spacing scale: 4, 8, 12, 16, 20, 24, 32 dp only. */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}

object Radius {
    val card = 16.dp
    val control = 12.dp
    val track = 14.dp
    val segment = 10.dp
    val badge = 8.dp
}

object Sizes {
    val button = 48.dp
    val compactButton = 44.dp
    val barAction = 44.dp
    val badge = 28.dp
    val listRow = 60.dp
    val avatar = 28.dp
}
