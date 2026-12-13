package com.familyhealth.app.integration.gemini

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object GeminiStructuredOutput {
    private val json = Json { ignoreUnknownKeys = true }

    fun visibleText(parts: JsonArray): String = parts.map { it.jsonObject }
        .filterNot(::isThought)
        .mapNotNull { it["text"]?.jsonPrimitive?.content }
        .joinToString("")
        .trim()

    fun jsonPayload(text: String): String? {
        val stripped = stripFence(text)
        if (looksLikeJson(stripped)) return stripped
        val start = stripped.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val extracted = sliceBalanced(stripped, start) ?: return null
        return extracted.takeIf(::looksLikeJson)
    }

    private fun isThought(part: JsonObject): Boolean {
        val thought = part["thought"] as? JsonPrimitive ?: return false
        return thought.booleanOrNull == true || thought.content.equals("true", ignoreCase = true)
    }

    private fun stripFence(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val withoutOpen = trimmed.removePrefix("```").substringAfter('\n', trimmed.removePrefix("```")).trim()
        return withoutOpen.removeSuffix("```").trim()
    }

    private fun looksLikeJson(value: String): Boolean =
        value.isNotBlank() && runCatching { json.parseToJsonElement(value) }.isSuccess

    private fun sliceBalanced(text: String, start: Int): String? {
        val open = text[start]
        val close = if (open == '{') '}' else ']'
        var depth = 0
        var inString = false
        var escape = false
        for (index in start until text.length) {
            val ch = text[index]
            when {
                escape -> escape = false
                inString && ch == '\\' -> escape = true
                ch == '"' -> inString = !inString
                inString -> Unit
                ch == open -> depth += 1
                ch == close -> {
                    depth -= 1
                    if (depth == 0) return text.substring(start, index + 1)
                }
            }
        }
        return null
    }
}
