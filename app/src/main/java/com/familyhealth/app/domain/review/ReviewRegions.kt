package com.familyhealth.app.domain.review

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** A row's place on the original, in 0..1 of the page. [page] is 0-based here, whatever the model's numbering was. */
data class ReviewRegion(val page: Int, val x: Double, val y: Double, val width: Double, val height: Double)

/** Row regions by the row's original index, the same index the mapper keeps for every presentation row. */
data class ReviewRowRegions(
    val medicines: Map<Int, ReviewRegion> = emptyMap(),
    val labResults: Map<Int, ReviewRegion> = emptyMap(),
    val vitals: Map<Int, ReviewRegion> = emptyMap(),
    val vaccinesGiven: Map<Int, ReviewRegion> = emptyMap(),
) {
    /** The region for a Review list key such as `lab_1` (see `ReviewBlocker.itemKey`); null when there is none. */
    fun forKey(key: String): ReviewRegion? {
        val index = key.substringAfterLast('_').toIntOrNull() ?: return null
        return when (key.substringBeforeLast('_')) {
            "medicine" -> medicines[index]
            "lab" -> labResults[index]
            "vital" -> vitals[index]
            "vaccine" -> vaccinesGiven[index]
            else -> null
        }
    }

    companion object {
        val None = ReviewRowRegions()
    }
}

/**
 * Reads the `region {page,x,y,width,height}` the model may return on a medicine, lab result, vital or vaccine row
 * from the stored raw model JSON (nothing is persisted separately). Returns only boxes that make sense; a row without
 * a usable box simply has no "Show on page" action.
 *
 * Page numbering: prompt version 2 and later ask for 1-based pages (first page = 1). Older extractions never said, so
 * if any of their boxes names page 0 the whole extraction is read as 0-based, otherwise as 1-based. A page past the
 * end is clamped to the last page when the page count is known.
 */
object ReviewRegions {
    private val json = Json { ignoreUnknownKeys = true }
    private val versionNumber = Regex("""medical-extraction-v(\d+)""")

    private class Raw(val section: String, val index: Int, val page: Int, val x: Double, val y: Double, val w: Double, val h: Double)

    fun parse(rawJson: String, promptVersion: String, pageCount: Int?): ReviewRowRegions {
        val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return ReviewRowRegions.None
        val vaccineKey = if (root["entries"] is JsonArray) "entries" else "vaccinesGivenToday"
        val raw = buildList {
            collect("medicine", root["medicines"], this)
            collect("lab", root["results"], this)
            collect("vital", root["vitals"], this)
            collect("vaccine", root[vaccineKey], this)
        }
        if (raw.isEmpty()) return ReviewRowRegions.None
        val oneBased = isOneBased(promptVersion, raw.map { it.page })
        val last = pageCount?.takeIf { it > 0 }?.minus(1)
        val bySection = raw.mapNotNull { box ->
            val page = if (oneBased) box.page - 1 else box.page
            if (page < 0) return@mapNotNull null
            box.section to (box.index to ReviewRegion(last?.let { page.coerceAtMost(it) } ?: page, box.x, box.y, box.w, box.h))
        }.groupBy({ it.first }, { it.second }).mapValues { it.value.toMap() }
        return ReviewRowRegions(
            medicines = bySection["medicine"].orEmpty(),
            labResults = bySection["lab"].orEmpty(),
            vitals = bySection["vital"].orEmpty(),
            vaccinesGiven = bySection["vaccine"].orEmpty(),
        )
    }

    /** Version 2 and later say 1-based in the prompt; before that, a page 0 anywhere means the model counted from 0. */
    internal fun isOneBased(promptVersion: String, pages: Collection<Int>): Boolean {
        val version = versionNumber.find(promptVersion)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        return version >= 2 || pages.none { it == 0 }
    }

    private fun collect(section: String, rows: JsonElement?, out: MutableList<Raw>) {
        (rows as? JsonArray)?.forEachIndexed { index, row ->
            val region = (row as? JsonObject)?.get("region") as? JsonObject ?: return@forEachIndexed
            val page = region.number("page")?.takeIf { it == Math.rint(it) && it >= 0 && it < 100_000 }?.toInt() ?: return@forEachIndexed
            val x = region.number("x") ?: return@forEachIndexed
            val y = region.number("y") ?: return@forEachIndexed
            val width = region.number("width") ?: return@forEachIndexed
            val height = region.number("height") ?: return@forEachIndexed
            if (x < 0.0 || x >= 1.0 || y < 0.0 || y >= 1.0 || width <= 0.0 || height <= 0.0 || width > 1.0 || height > 1.0) return@forEachIndexed
            out += Raw(section, index, page, x, y, minOf(width, 1.0 - x), minOf(height, 1.0 - y))
        }
    }

    private fun JsonObject.number(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
}
