package com.familyhealth.app.ui.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** DESIGN-V3 VIS-01 recomputed for the dark column of §3 (slice 10), the dark person tints and the theme mode rules. */
class DarkHealthTokensTest {
    private fun luminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(a: Long, b: Long): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun assertContrast(name: String, fg: Long, bg: Long, minimum: Double) {
        val ratio = contrast(fg, bg)
        assertTrue("dark $name is %.2f:1, needs %.1f:1".format(ratio, minimum), ratio >= minimum)
    }

    @Test fun darkTextTokensMeetBodyContrastOnEverySurfaceTheyUse() = with(HealthPaletteDark) {
        listOf(BG, S1, S2).forEach { surface ->
            assertContrast("t1", T1, surface, 4.5)
            assertContrast("t2", T2, surface, 4.5)
            assertContrast("t3", T3, surface, 4.5)
        }
        assertContrast("acc on bg", ACC, BG, 4.5)
        assertContrast("acc on s1", ACC, S1, 4.5)
        assertContrast("acc on accSoft", ACC, ACC_SOFT, 4.5)
        assertContrast("t3 on accSoft", T3, ACC_SOFT, 4.5)
        assertContrast("onAcc on acc", ON_ACC, ACC, 4.5)
    }

    @Test fun darkTextPairsStayAtTheFloorRecordedInDesignDoc() = with(HealthPaletteDark) {
        // DESIGN-V3 VIS-01 records dark text pairs from 5.19:1 (t3 on s2).
        val lowest = listOf(BG, S1, S2).flatMap { s -> listOf(T1, T2, T3).map { contrast(it, s) } }.min()
        assertTrue("lowest %.2f".format(lowest), lowest >= 5.19)
    }

    @Test fun darkStateColoursMeetBodyContrastOnTheirOwnTintAndOnTheCard() = with(HealthPaletteDark) {
        assertContrast("crit", CRIT, CRIT_BG, 4.5)
        assertContrast("warn", WARN, WARN_BG, 4.5)
        assertContrast("att", ATT, ATT_BG, 4.5)
        assertContrast("ok", OK, OK_BG, 4.5)
        assertContrast("info", INFO, INFO_BG, 4.5)
        listOf(CRIT, WARN, ATT, OK, INFO).forEach { assertContrast("state on card %08X".format(it), it, S1, 4.5) }
        assertContrast("nav badge text (dark ground on att)", BG, ATT, 4.5)
    }

    @Test fun darkControlBoundariesMeetNonTextContrast() = with(HealthPaletteDark) {
        assertContrast("field on bg", FIELD, BG, 3.0)
        assertContrast("field on card", FIELD, S1, 3.0)
        assertContrast("field on tonal", FIELD, S2, 3.0)
    }

    @Test fun darkPersonTintsReadAgainstTheCardAndCarryReadableInitials() {
        assertEquals(HealthPalette.PERSON.size, HealthPaletteDark.PERSON.size)
        HealthPaletteDark.PERSON.forEach {
            assertContrast("avatar %08X vs s1".format(it), it, HealthPaletteDark.S1, 3.0)
            assertContrast("avatar %08X vs s2 ring".format(it), it, HealthPaletteDark.S2, 3.0)
            assertContrast("initials on %08X".format(it), HealthPaletteDark.ON_PERSON, it, 4.5)
        }
        assertEquals("tints are distinct", HealthPaletteDark.PERSON.size, HealthPaletteDark.PERSON.toSet().size)
    }

    @Test fun darkPersonTintsAreLighterThanTheirLightCounterparts() {
        HealthPalette.PERSON.indices.forEach { i ->
            assertTrue("tint $i is lighter", luminance(HealthPaletteDark.PERSON[i]) > luminance(HealthPalette.PERSON[i]))
        }
    }

    @Test fun personTintMapsLightEntriesToDarkOnesAndLeavesOtherColoursAlone() {
        val light = Color(HealthPalette.PERSON[2])
        assertEquals(light, LightHealthColors.personTint(light))
        assertEquals(Color(HealthPaletteDark.PERSON[2]), DarkHealthColors.personTint(light))
        val fallback = Color(HealthPaletteDark.ACC)
        assertEquals(fallback, DarkHealthColors.personTint(fallback))
    }

    @Test fun lightValuesAreUntouchedByTheDarkColumn() {
        assertEquals(0xFFF3F5F5, HealthPalette.BG)
        assertEquals(0xFFFFFFFF, HealthPalette.S1)
        assertEquals(0xFF0E5E5A, HealthPalette.ACC)
        assertEquals(0xFF6A5FA3, HealthPalette.PERSON[0])
        assertEquals(false, LightHealthColors.dark)
        assertEquals(true, DarkHealthColors.dark)
    }

    @Test fun themeModeDefaultsToLightAndOnlyFollowsThePhoneWhenAsked() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.Default)
        listOf(true, false).forEach { phoneDark ->
            assertEquals(false, ThemeMode.LIGHT.isDark(phoneDark))
            assertEquals(true, ThemeMode.DARK.isDark(phoneDark))
            assertEquals(phoneDark, ThemeMode.SYSTEM.isDark(phoneDark))
        }
    }

    @Test fun storedThemeKeysRoundTripAndBadValuesFallBackToLight() {
        ThemeMode.entries.forEach { assertEquals(it, ThemeMode.fromKey(it.key)) }
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey(""))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("sepia"))
    }

    @Test fun widgetsUseNightColoursOnlyWhenTheOwnerOptedIn() {
        assertEquals(false, ThemeMode.LIGHT.widgetsFollowSystemNight)
        assertEquals(true, ThemeMode.DARK.widgetsFollowSystemNight)
        assertEquals(true, ThemeMode.SYSTEM.widgetsFollowSystemNight)
    }
}
