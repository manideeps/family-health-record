package com.familyhealth.app.integration.gemini

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeminiStructuredOutputTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun skipsThoughtPartsAndJoinsVisibleText() {
        val parts = json.parseToJsonElement(
            """[{"thought":true,"text":"planning"},{"text":"{\"ok\":true}"}]""",
        ).jsonArray
        assertEquals("""{"ok":true}""", GeminiStructuredOutput.visibleText(parts))
        assertEquals("""{"ok":true}""", GeminiStructuredOutput.jsonPayload(GeminiStructuredOutput.visibleText(parts)))
    }

    @Test fun extractsJsonFromMarkdownFence() {
        val payload = GeminiStructuredOutput.jsonPayload("```json\n{\"ok\": true}\n```")
        assertEquals("""{"ok": true}""", payload)
    }

    @Test fun rejectsTruncatedJson() {
        assertNull(GeminiStructuredOutput.jsonPayload("""{"ok":"""))
    }
}
