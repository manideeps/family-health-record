package com.familyhealth.app.domain.logic

import com.familyhealth.app.domain.model.DocumentType
import com.familyhealth.app.domain.model.HealthDocument
import java.time.LocalDate
import java.time.YearMonth

/** Escapes and validates document FTS queries. Search never mutates records. */
object DocumentSearchRules {
    private val tokenPattern = Regex("""[\p{L}\p{N}_]+""")

    data class DocumentSearchFilters(
        val type: DocumentType? = null,
        val dateFrom: String? = null,
        val dateTo: String? = null,
        val tag: String? = null,
        val doctorId: String? = null,
        /** Only documents with at least one lab result outside the printed range (spec 6.16 R2). */
        val abnormalOnly: Boolean = false,
    ) {
        fun isActive(): Boolean =
            abnormalOnly ||
                type != null ||
                !dateFrom.isNullOrBlank() ||
                !dateTo.isNullOrBlank() ||
                !tag.isNullOrBlank() ||
                !doctorId.isNullOrBlank()
    }

    fun normalizeQuery(raw: String): String? {
        val tokens = tokenPattern.findAll(raw.trim()).map { it.value }.filter { it.length >= 2 }.take(8).toList()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { token -> "$token*" }
    }

    fun matchesQuery(query: String?, haystack: String): Boolean {
        val normalized = query?.let(::normalizeQuery) ?: return true
        val terms = normalized.split(' ').map { it.removeSuffix("*").lowercase() }
        val text = haystack.lowercase()
        return terms.all { term -> text.contains(term) }
    }

    fun matchesFilters(
        document: HealthDocument,
        filters: DocumentSearchFilters,
        linkedVisitDoctorId: String? = null,
    ): Boolean {
        if (filters.type != null && document.type != filters.type) return false
        if (!matchesDoctor(document.doctorId, linkedVisitDoctorId, filters.doctorId)) return false
        if (!matchesTag(document.tags, filters.tag)) return false
        if (!matchesDateRange(document.documentDate, filters.dateFrom, filters.dateTo)) return false
        return true
    }

    fun matchesDoctor(documentDoctorId: String?, linkedVisitDoctorId: String?, filterDoctorId: String?): Boolean {
        val doctorId = filterDoctorId?.trim()?.takeIf { it.isNotBlank() } ?: return true
        return documentDoctorId == doctorId || linkedVisitDoctorId == doctorId
    }

    fun matchesTag(tags: List<String>, filter: String?): Boolean {
        val needle = filter?.trim()?.lowercase().orEmpty()
        if (needle.isBlank()) return true
        return tags.any { it.lowercase().contains(needle) }
    }

    fun matchesDateRange(documentDate: String, from: String?, to: String?): Boolean {
        if (from.isNullOrBlank() && to.isNullOrBlank()) return true
        val documentBounds = documentDateBounds(documentDate)
        val filterStart = from?.trim()?.takeIf { it.isNotBlank() }?.let { LocalDate.parse(it) } ?: LocalDate.MIN
        val filterEnd = to?.trim()?.takeIf { it.isNotBlank() }?.let { LocalDate.parse(it) } ?: LocalDate.MAX
        return !documentBounds.end.isBefore(filterStart) && !documentBounds.start.isAfter(filterEnd)
    }

    internal data class DateBounds(val start: LocalDate, val end: LocalDate)

    internal fun documentDateBounds(iso: String): DateBounds {
        val parts = iso.split('-')
        return when {
            parts.size >= 3 && parts[1] == "00" && parts[2] == "00" -> {
                val year = parts[0].toInt()
                DateBounds(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
            }
            parts.size >= 3 && parts[2] == "00" -> {
                val yearMonth = YearMonth.of(parts[0].toInt(), parts[1].toInt())
                DateBounds(yearMonth.atDay(1), yearMonth.atEndOfMonth())
            }
            else -> {
                val day = LocalDate.parse(iso)
                DateBounds(day, day)
            }
        }
    }
}
