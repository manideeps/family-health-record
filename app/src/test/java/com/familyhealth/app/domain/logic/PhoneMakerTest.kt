package com.familyhealth.app.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneMakerTest {
    @Test fun xiaomiFamilyShareOneAdvice() {
        listOf("Xiaomi", "Redmi", "POCO", "poco").forEach { maker ->
            val advice = PhoneMaker.autostartAdvice(maker)
            assertNotNull(maker, advice)
            assertEquals("Xiaomi", advice!!.maker)
            assertTrue(advice.path, advice.path.contains("Autostart"))
        }
    }

    @Test fun oppoRealmeOnePlusAndVivoEachGetTheirOwn() {
        assertEquals("Oppo", PhoneMaker.autostartAdvice("OPPO")!!.maker)
        assertEquals("Realme", PhoneMaker.autostartAdvice("realme")!!.maker)
        assertEquals("OnePlus", PhoneMaker.autostartAdvice("OnePlus")!!.maker)
        assertEquals("Vivo", PhoneMaker.autostartAdvice("vivo")!!.maker)
        assertEquals("Vivo", PhoneMaker.autostartAdvice("iQOO")!!.maker)
    }

    @Test fun matchingIgnoresCaseAndSurroundingSpaces() {
        assertEquals(PhoneMaker.autostartAdvice("xiaomi"), PhoneMaker.autostartAdvice("  XIAOMI "))
    }

    @Test fun otherMakersAndBlankGetNothing() {
        listOf("samsung", "Samsung", "Google", "motorola", "").forEach { assertNull(it, PhoneMaker.autostartAdvice(it)) }
    }

    @Test fun everyPathNamesTheAppAndStaysShort() {
        listOf("xiaomi", "oppo", "realme", "oneplus", "vivo").forEach {
            val path = PhoneMaker.autostartAdvice(it)!!.path
            assertTrue(path, path.contains("Family Health") && path.length < 120)
        }
    }
}
