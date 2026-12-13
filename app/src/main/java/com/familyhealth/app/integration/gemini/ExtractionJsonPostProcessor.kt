package com.familyhealth.app.integration.gemini

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object ExtractionJsonPostProcessor {
    private val json = Json { ignoreUnknownKeys = true }

    fun fieldConfidenceMap(rawJson: String): Map<String, Double> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, Double>()
        collectConfidence("", root, out)
        return out
    }

    fun fieldRegions(rawJson: String): Map<String, FieldRegion> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, FieldRegion>()
        collectRegions("", root, out)
        return out
    }

    fun disagreements(primaryJson: String, secondJson: String): List<String> {
        val primary = runCatching { json.parseToJsonElement(primaryJson).jsonObject }.getOrNull() ?: return emptyList()
        val second = runCatching { json.parseToJsonElement(secondJson).jsonObject }.getOrNull() ?: return emptyList()
        val out = mutableListOf<String>()
        diffLeaves("", primary, second, out)
        return out
    }

    private fun collectConfidence(path: String, element: JsonElement, out: MutableMap<String, Double>) {
        when (element) {
            is JsonObject -> {
                element["confidence"]?.jsonPrimitive?.doubleOrNull?.let { out[path.ifBlank { "root" }] = it }
                element.forEach { (key, value) ->
                    if (key != "confidence" && key != "region") collectConfidence(join(path, key), value, out)
                }
            }
            is JsonArray -> element.forEachIndexed { index, value -> collectConfidence("$path[$index]", value, out) }
            else -> Unit
        }
    }

    private fun collectRegions(path: String, element: JsonElement, out: MutableMap<String, FieldRegion>) {
        when (element) {
            is JsonObject -> {
                element["region"]?.jsonObject?.let { region ->
                    val parsed = parseRegion(region)
                    if (parsed != null) out[path.ifBlank { "root" }] = parsed
                }
                element.forEach { (key, value) ->
                    if (key != "region") collectRegions(join(path, key), value, out)
                }
            }
            is JsonArray -> element.forEachIndexed { index, value -> collectRegions("$path[$index]", value, out) }
            else -> Unit
        }
    }

    private fun diffLeaves(path: String, left: JsonElement, right: JsonElement, out: MutableList<String>) {
        when {
            left is JsonObject && right is JsonObject -> {
                // Where two reads put a box is not a disagreement about what the page says.
                val keys = (left.keys + right.keys).filter { it != "region" }.sorted()
                keys.forEach { key ->
                    val l = left[key]
                    val r = right[key]
                    when {
                        l == null || r == null -> out += join(path, key)
                        l is JsonObject || l is JsonArray -> diffLeaves(join(path, key), l, r, out)
                        leafText(l) != leafText(r) -> out += join(path, key)
                    }
                }
            }
            left is JsonArray && right is JsonArray -> {
                val size = maxOf(left.size, right.size)
                for (index in 0 until size) {
                    val l = left.getOrNull(index)
                    val r = right.getOrNull(index)
                    when {
                        l == null || r == null -> out += "$path[$index]"
                        l is JsonObject || l is JsonArray -> diffLeaves("$path[$index]", l, r, out)
                        leafText(l) != leafText(r) -> out += "$path[$index]"
                    }
                }
            }
            leafText(left) != leafText(right) -> out += path.ifBlank { "root" }
        }
    }

    private fun parseRegion(region: JsonObject): FieldRegion? {
        val page = region["page"]?.jsonPrimitive?.content?.toIntOrNull() ?: return null
        val x = region["x"]?.jsonPrimitive?.doubleOrNull ?: return null
        val y = region["y"]?.jsonPrimitive?.doubleOrNull ?: return null
        val width = region["width"]?.jsonPrimitive?.doubleOrNull ?: return null
        val height = region["height"]?.jsonPrimitive?.doubleOrNull ?: return null
        return FieldRegion(page, x, y, width, height)
    }

    private fun leafText(element: JsonElement): String = when (element) {
        is JsonPrimitive -> element.content
        else -> element.toString()
    }

    private fun join(path: String, key: String): String = if (path.isBlank()) key else "$path.$key"
}

data class FieldRegion(val page: Int, val x: Double, val y: Double, val width: Double, val height: Double)
