package com.familyhealth.app.integration.gemini

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionJsonPostProcessorTest {
    @Test
    fun collectsConfidencePaths() {
        val json = """{"documentDate":{"value":"2026-01-01","precision":"DAY","confidence":0.8}}"""
        val map = ExtractionJsonPostProcessor.fieldConfidenceMap(json)
        assertEquals(0.8, map["documentDate"]!!, 0.001)
    }

    @Test
    fun findsDisagreements() {
        val primary = """{"medicines":[{"brand":"A"}]}"""
        val second = """{"medicines":[{"brand":"B"}]}"""
        val diffs = ExtractionJsonPostProcessor.disagreements(primary, second)
        assertTrue(diffs.any { it.contains("medicines") })
    }

    @Test
    fun twoReadsPuttingTheBoxElsewhereDoNotDisagreeAboutTheContent() {
        val primary = """{"medicines":[{"brand":"A","region":{"page":1,"x":0.1,"y":0.2,"width":0.3,"height":0.1}}]}"""
        val second = """{"medicines":[{"brand":"A","region":{"page":1,"x":0.12,"y":0.21,"width":0.3,"height":0.1}}]}"""
        assertEquals(emptyList<String>(), ExtractionJsonPostProcessor.disagreements(primary, second))
        assertEquals(listOf("medicines[0].brand"), ExtractionJsonPostProcessor.disagreements(primary, second.replace("\"A\"", "\"B\"")))
    }
}
