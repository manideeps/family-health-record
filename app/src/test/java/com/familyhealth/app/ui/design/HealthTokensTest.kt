package com.familyhealth.app.ui.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** DESIGN-V3 VIS-01, VIS-08 and person-colour rules, checked on the frozen tokens. */
class HealthTokensTest {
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
        assertTrue("$name is %.2f:1, needs %.1f:1".format(ratio, minimum), ratio >= minimum)
    }

    @Test fun textTokensMeetBodyContrastOnEverySurfaceTheyUse() = with(HealthPalette) {
        listOf(BG, S1, S2).forEach { surface ->
            assertContrast("t1", T1, surface, 4.5)
            assertContrast("t2", T2, surface, 4.5)
            assertContrast("t3", T3, surface, 4.5)
        }
        assertContrast("acc on bg", ACC, BG, 4.5)
        assertContrast("acc on accSoft", ACC, ACC_SOFT, 4.5)
        assertContrast("t3 on accSoft", T3, ACC_SOFT, 4.5)
        assertContrast("onAcc on acc", ON_ACC, ACC, 4.5)
    }

    @Test fun stateColoursMeetBodyContrastOnTheirOwnTint() = with(HealthPalette) {
        assertContrast("crit", CRIT, CRIT_BG, 4.5)
        assertContrast("warn", WARN, WARN_BG, 4.5)
        assertContrast("att", ATT, ATT_BG, 4.5)
        assertContrast("ok", OK, OK_BG, 4.5)
        assertContrast("info", INFO, INFO_BG, 4.5)
        assertContrast("crit on card", CRIT, S1, 4.5)
        assertContrast("nav badge text", S1, ATT, 4.5)
    }

    @Test fun controlBoundariesMeetNonTextContrast() = with(HealthPalette) {
        assertContrast("field on bg", FIELD, BG, 3.0)
        assertContrast("field on card", FIELD, S1, 3.0)
    }

    @Test fun initialsAreReadableOnEveryPersonColour() {
        HealthPalette.PERSON.forEach { assertContrast("initials on %08X".format(it), HealthPalette.ON_PERSON, it, 4.5) }
    }

    @Test fun personColoursMapToNearestEntryWithoutClashes() {
        val palette = HealthPalette.PERSON
        val members = listOf(
            PersonColors.Member("me", 0xFF6C5CE7, createdAt = 1),
            PersonColors.Member("spouse", 0xFF6D5DE8, createdAt = 2),
            PersonColors.Member("child", 0xFFE17055, createdAt = 3),
        )
        val assigned = PersonColors.assign(members)
        assertEquals(palette[0], assigned["me"])
        assertTrue("later-created clash moves on", assigned["spouse"] != assigned["me"])
        assertEquals(3, assigned.values.toSet().size)
        assertEquals("assignment ignores input order", assigned, PersonColors.assign(members.reversed()))
        assertTrue(assigned.values.all { it in palette })
    }

    @Test fun moreMembersThanPaletteEntriesStillGetAColour() {
        val members = (1..8).map { PersonColors.Member("p$it", 0xFF6A5FA3, createdAt = it.toLong()) }
        val assigned = PersonColors.assign(members)
        assertEquals(8, assigned.size)
        assertEquals(HealthPalette.PERSON.size, assigned.values.toSet().size)
    }

    @Test fun largeTextTopsUpToClinicalScaleWithoutCompounding() {
        assertEquals(1f, largeTextMultiplier(largeText = false, systemFontScale = 1f), 0f)
        assertEquals(1.3f, largeTextMultiplier(largeText = true, systemFontScale = 1f), 0.0001f)
        assertEquals(1f, largeTextMultiplier(largeText = true, systemFontScale = 1.3f), 0.0001f)
        assertEquals(1f, largeTextMultiplier(largeText = true, systemFontScale = 2f), 0f)
        assertEquals(1.3f / 1.15f, largeTextMultiplier(largeText = true, systemFontScale = 1.15f), 0.0001f)
    }
}
